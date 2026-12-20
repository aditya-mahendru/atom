# Rust (librespot embedding)

`librespot-bridge/` is a small `cdylib` crate wrapping librespot's session/connect/playback as a
Spotify Connect receiver, with a handful of JNI entry points Kotlin calls
(`com.atom.app.spotify.LibrespotBridge`). See its own `src/lib.rs` doc comment, and
`vendor/README.md` for why a patched local copy of `librespot-core` is needed.

librespot itself ships as a plain library with no JNI surface at all - this crate is exactly that
surface, nothing more.

## Rebuilding the `.so`

The compiled library is committed at `app/src/main/jniLibs/arm64-v8a/liblibrespot_bridge.so` -
Gradle just packages it, it's never rebuilt in CI (no Rust/NDK toolchain there, and this only needs
rebuilding when `librespot-bridge`'s own source changes). Rebuild it locally after any change:

```bash
# Toolchain (one-time setup, matches the NDK version pinned in CLAUDE.md's story 10/22 notes):
rustup target add aarch64-linux-android
sdkmanager "ndk;29.0.14206865"

export ANDROID_NDK_HOME="$(sdkmanager --list_installed | grep -oE '.*ndk/29\.0\.14206865' || true)"
# ...or wherever `sdkmanager --list_installed` shows "ndk;29.0.14206865" installed to.
TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64"  # darwin-arm64 on Apple Silicon hosts without Rosetta
export CC_aarch64_linux_android="$TOOLCHAIN/bin/aarch64-linux-android26-clang"
export CXX_aarch64_linux_android="$TOOLCHAIN/bin/aarch64-linux-android26-clang++"
export AR_aarch64_linux_android="$TOOLCHAIN/bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/bin/aarch64-linux-android26-clang"

cd rust/librespot-bridge
cargo build --target aarch64-linux-android --release
"$TOOLCHAIN/bin/llvm-strip" --strip-unneeded target/aarch64-linux-android/release/liblibrespot_bridge.so
cp target/aarch64-linux-android/release/liblibrespot_bridge.so ../../app/src/main/jniLibs/arm64-v8a/
```

`cargo check` (no `--target`, much faster) is enough to catch ordinary API-usage mistakes during
development; only cross-compile when ready to actually test on-device.
