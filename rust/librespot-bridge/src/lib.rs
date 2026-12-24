//! JNI bridge wrapping librespot's session/connect/playback as a Spotify Connect receiver.
//! librespot itself ships as a plain library with no Android/JNI entry point - this crate is
//! exactly that entry point, nothing more: start/stop, called from Kotlin's `LibrespotBridge`.

use std::net::{IpAddr, SocketAddr, UdpSocket};
use std::panic::AssertUnwindSafe;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, Once};

use futures_util::StreamExt;
use jni::objects::{JClass, JObject, JString};
use jni::sys::jboolean;
use jni::JNIEnv;
use librespot::connect::{ConnectConfig, Spirc};
use librespot::core::authentication::Credentials;
use librespot::core::{Session, SessionConfig};
use librespot::discovery::Builder as DiscoveryBuilder;
use librespot::playback::audio_backend;
use librespot::playback::config::{AudioFormat, PlayerConfig};
use librespot::playback::mixer::softmixer::SoftMixer;
use librespot::playback::mixer::{Mixer, MixerConfig};
use librespot::playback::player::Player;
use tokio::runtime::Runtime;
use tokio::sync::oneshot;

type BoxError = Box<dyn std::error::Error + Send + Sync>;

/// One of these exists from the moment `nativeStart` is called until `nativeStop` tears it down -
/// `Starting` while still waiting to be picked from Spotify's device list (nothing to actually
/// stop yet but a shutdown signal `nativeStop` can still fire), `Running` once connected. A plain
/// `Mutex<Option<_>>` rather than anything fancier: there is exactly one Spotify Connect session
/// per process, and nativeStart/nativeStop only ever run from Kotlin's own single-threaded service
/// lifecycle calls.
static SESSION: Mutex<Option<SessionHandle>> = Mutex::new(None);

/// `ndk_context::initialize_android_context` can only ever succeed once per process - its own
/// assertion panics (outside any catch_unwind boundary, which aborts the whole process) if called
/// twice. That's a process-lifetime constraint, not a "currently running" one: SESSION goes back
/// to `None` on every stop or failed start, so guarding on `SESSION.is_some()` alone isn't enough -
/// a *later* nativeStart call (after a stop/restart cycle, same process) would still reach it a
/// second time. This runs the real FFI call at most once per process no matter how many times
/// nativeStart itself is invoked; later calls just reuse the context from the first one, which
/// stays valid for as long as the process does.
static ANDROID_CONTEXT_INIT: Once = Once::new();

enum SessionHandle {
    Starting(StartupHandle),
    Running(RunningSession),
}

struct StartupHandle {
    shutdown_tx: oneshot::Sender<()>,
    /// Set by `nativeStop` under the same lock it uses to send `shutdown_tx` - checked by
    /// `nativeStart` right before publishing a newly-`Running` session, so a stop that arrives
    /// after `connect_session` has already finished (and so can't be caught by `shutdown_tx`/the
    /// `tokio::select!` in `start_session` any more) still prevents the just-connected session
    /// from being published and left running unmanaged.
    stopped: Arc<AtomicBool>,
}

struct RunningSession {
    runtime: Runtime,
    spirc: Spirc,
}

/// Only touches `SESSION` if it's still this call's own `Starting` entry (identified by `mine`,
/// the `Arc` each `nativeStart` call creates fresh for itself) - if a stop already took it, or a
/// newer `nativeStart` call (service destroyed and recreated while this one was still unwinding)
/// has since installed its own, this call has nothing left to clean up, and writing anyway would
/// clobber that newer attempt's handle instead - orphaning it, so a later `nativeStop` could never
/// reach it again. Hands `new_value` back when it *didn't* apply, so a rejected `Running` session
/// gets torn down properly by the caller instead of just dropped (which can hang or leak rather
/// than shut down cleanly).
fn finish_if_mine(
    mine: &Arc<AtomicBool>,
    new_value: Option<SessionHandle>,
) -> Option<SessionHandle> {
    let mut session = SESSION.lock().unwrap();
    let is_mine = matches!(
        session.as_ref(),
        Some(SessionHandle::Starting(h)) if Arc::ptr_eq(&h.stopped, mine)
    );
    if is_mine {
        *session = new_value;
        None
    } else {
        new_value
    }
}

/// # Safety
/// Called only from the JVM via `System.loadLibrary`-registered JNI dispatch; `context` must be a
/// valid Android `Context` object for the lifetime of this call.
#[no_mangle]
pub extern "system" fn Java_com_atom_app_spotify_LibrespotBridge_nativeStart<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    context: JObject<'local>,
    device_name: JString<'local>,
) -> jboolean {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );

    let (shutdown_tx, shutdown_rx) = oneshot::channel();
    let stopped = Arc::new(AtomicBool::new(false));
    {
        let mut session = SESSION.lock().unwrap();
        if session.is_some() {
            log::warn!("nativeStart: a session is already starting or running, ignoring");
            return 0;
        }
        *session = Some(SessionHandle::Starting(StartupHandle {
            shutdown_tx,
            stopped: stopped.clone(),
        }));
    }

    // cpal's Android audio backend (pulled in via rodio-backend) needs the JavaVM/Context this
    // way to open an output stream at all - nothing in librespot or rodio does this on its own.
    let vm = match env.get_java_vm() {
        Ok(vm) => vm,
        Err(e) => {
            log::error!("nativeStart: no JavaVM: {e}");
            let _ = finish_if_mine(&stopped, None);
            return 0;
        }
    };
    let context_global = match env.new_global_ref(&context) {
        Ok(r) => r,
        Err(e) => {
            log::error!("nativeStart: failed to pin Context: {e}");
            let _ = finish_if_mine(&stopped, None);
            return 0;
        }
    };
    // At most once ever, see ANDROID_CONTEXT_INIT's own doc comment - a second nativeStart later
    // in the same process (after a stop, or a failed first attempt) must not reach the real call.
    ANDROID_CONTEXT_INIT.call_once(|| unsafe {
        ndk_context::initialize_android_context(
            vm.get_java_vm_pointer() as *mut _,
            context_global.as_raw() as *mut _,
        );
    });

    let name: String = match env.get_string(&device_name) {
        Ok(s) => s.into(),
        Err(_) => "Atom".to_string(),
    };

    log::info!("nativeStart: starting Spotify Connect session as \"{name}\"");
    match std::panic::catch_unwind(AssertUnwindSafe(|| start_session(name, shutdown_rx))) {
        Ok(Ok(session)) => {
            // Rejected (handed back as Some) either because nativeStop fired after
            // connect_session had already finished (so shutdown_tx/the tokio::select! in
            // start_session couldn't catch it any more), or because a newer nativeStart call
            // superseded this one's slot while it was still connecting. Either way, this call no
            // longer owns the session and must tear down what it just built rather than leave it
            // running unmanaged, or silently drop a live Spirc/Runtime (which can hang or leak
            // instead of shutting down cleanly).
            let rejected = if stopped.load(Ordering::SeqCst) {
                Some(session)
            } else {
                finish_if_mine(&stopped, Some(SessionHandle::Running(session))).map(|handle| {
                    match handle {
                        SessionHandle::Running(session) => session,
                        SessionHandle::Starting(_) => {
                            unreachable!("finish_if_mine only ever hands back what it was given")
                        }
                    }
                })
            };
            match rejected {
                Some(session) => {
                    log::info!("nativeStart: session no longer wanted, tearing down");
                    let _ = session.spirc.shutdown();
                    session.runtime.shutdown_background();
                    0
                }
                None => {
                    log::info!("nativeStart: Spotify Connect session established");
                    1
                }
            }
        }
        Ok(Err(e)) => {
            log::error!("nativeStart: failed to start Spotify Connect session: {e}");
            let _ = finish_if_mine(&stopped, None);
            0
        }
        Err(_) => {
            log::error!("nativeStart: panicked while starting session");
            let _ = finish_if_mine(&stopped, None);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_atom_app_spotify_LibrespotBridge_nativeStop<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) {
    match SESSION.lock().unwrap().take() {
        Some(SessionHandle::Starting(handle)) => {
            // The flag is the durable signal (checked by nativeStart right before it would
            // publish a Running session, however far along connect_session already is);
            // shutdown_tx is just the fast path while still actually waiting in discovery; sending
            // on it can fail harmlessly if connect_session already won the race in start_session's
            // tokio::select! - the flag still catches that case.
            handle.stopped.store(true, Ordering::SeqCst);
            let _ = handle.shutdown_tx.send(());
        }
        Some(SessionHandle::Running(running)) => {
            let _ = running.spirc.shutdown();
            running.runtime.shutdown_background();
        }
        None => {}
    }
}

fn start_session(
    device_name: String,
    shutdown_rx: oneshot::Receiver<()>,
) -> Result<RunningSession, BoxError> {
    let runtime = Runtime::new()?;
    let (spirc, spirc_task) = runtime.block_on(async {
        tokio::select! {
            result = connect_session(device_name) => result,
            _ = shutdown_rx => Err("stopped before connecting".into()),
        }
    })?;
    runtime.spawn(spirc_task);
    Ok(RunningSession { runtime, spirc })
}

async fn connect_session(
    device_name: String,
) -> Result<(Spirc, impl std::future::Future<Output = ()>), BoxError> {
    // SessionConfig::default() picks a client_id based on the compile-target OS (Android's, here).
    // Tried forcing this to librespot's original desktop-style client_id to test whether it was
    // behind a separate audio_key failure (every per-track key request was denied identically
    // regardless of which track - see the CLAUDE.md note on this) - that made things strictly
    // worse: login itself got denied ("BAD_REQUEST") at a later stage even though raw AP
    // authentication succeeded, where the Android client_id at least gets a connected session
    // (playback just can't decrypt yet). Reverted; the audio_key issue needs a different fix.
    let session_config = SessionConfig::default();
    let connect_config = ConnectConfig {
        name: device_name,
        ..ConnectConfig::default()
    };

    let credentials = discover_credentials(&session_config, &connect_config).await?;
    let session = Session::new(session_config, None);

    let player_config = PlayerConfig::default();
    let soft_mixer = SoftMixer::open(MixerConfig::default())?;
    let volume_getter = soft_mixer.get_soft_volume();
    let mixer: Arc<dyn Mixer> = Arc::new(soft_mixer);
    let backend = audio_backend::find(None).ok_or("no audio backend available")?;
    let player = Player::new(player_config, session.clone(), volume_getter, move || {
        backend(None, AudioFormat::default())
    });

    Ok(Spirc::new(connect_config, session, credentials, player, mixer).await?)
}

/// Blocks until this device is chosen from Spotify's device list - mDNS discovery (`with-libmdns`)
/// needs Android's `WifiManager.MulticastLock` held while listening, which is the Kotlin service's
/// job (multicast is dropped by Android's WiFi stack otherwise), not something this crate can do.
async fn discover_credentials(
    session_config: &SessionConfig,
    connect_config: &ConnectConfig,
) -> Result<Credentials, BoxError> {
    let mut builder = DiscoveryBuilder::new(
        session_config.device_id.clone(),
        session_config.client_id.clone(),
    )
    .name(connect_config.name.clone())
    .device_type(connect_config.device_type);

    // Without this, libmdns falls back to the OS-reported hostname for the record it advertises -
    // on Android that's literally "localhost" (there's no real per-device hostname the way a
    // desktop OS has one). Any client that only browses for the record (like `dns-sd -B`) sees it
    // fine either way, but one that actually needs to *connect* to it (Spotify's own app, for the
    // zeroconf HTTP handshake that hands over credentials) gets redirected to its own loopback
    // instead of this device - "localhost" is a reserved name most resolvers special-case to
    // 127.0.0.1 without even consulting mDNS. Advertising the real LAN IP directly avoids relying
    // on hostname resolution at all. Found live: the record was fully correct and visible via
    // `dns-sd -L` (host "localhost.local.", right IP otherwise unreachable through it), yet never
    // showed up as a usable device in Spotify's own app.
    match local_ip() {
        Ok(ip) => {
            log::info!("discover_credentials: advertising zeroconf_ip {ip}");
            builder = builder.zeroconf_ip(vec![ip]);
        }
        Err(e) => {
            log::warn!("discover_credentials: couldn't determine a local IP ({e}), falling back to OS hostname resolution");
        }
    }

    let mut discovery = builder.launch()?;
    log::info!(
        "discover_credentials: advertising \"{}\", waiting to be selected from Spotify's device list",
        connect_config.name
    );
    let credentials = discovery.next().await.ok_or("discovery stream ended")?;
    log::info!("discover_credentials: received credentials, connecting");
    Ok(credentials)
}

/// The device's own LAN IP, found the usual cross-platform way: ask the OS which local address it
/// would use to route toward some public address, without actually sending anything (UDP has no
/// handshake, so `connect` here only resolves a route - no packet leaves the device).
fn local_ip() -> Result<IpAddr, BoxError> {
    let socket = UdpSocket::bind("0.0.0.0:0")?;
    socket.connect(SocketAddr::from(([8, 8, 8, 8], 80)))?;
    Ok(socket.local_addr()?.ip())
}

#[cfg(test)]
mod tests {
    use super::*;

    // Which exact address comes back is route-dependent (whatever interface the OS's routing
    // table picks), so this can't assert a specific IP - but connect()'ing a UDP socket never
    // actually sends a packet (no handshake), so the *result itself* doesn't depend on real
    // network reachability, only on a routing table existing at all, which every sandbox/CI
    // container has (even an isolated one still routes loopback/its own interface).
    #[test]
    fn local_ip_resolves_to_a_real_address_not_unspecified() {
        let ip = local_ip().expect("local_ip should resolve via the OS routing table");
        assert!(!ip.is_unspecified(), "got the unspecified address 0.0.0.0, not a real local IP: {ip}");
    }
}
