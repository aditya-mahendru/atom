// Zygisk module: grants Android audio focus to the Bluetooth A2DP sink stack.
//
// Root cause (confirmed via AOSP source, system/btif/src/btif_a2dp_sink.cc and
// android/app/src/com/android/bluetooth/a2dpsink/A2dpSinkStreamHandler.java):
// btif_a2dp_sink_audio_handle_start_decoding() only runs once Java-side code has
// called AudioManager.requestAudioFocus() and the grant has been reported back via
// informAudioFocusStateNative(). On a stock phone build, nothing reaches that call
// for a remote-initiated stream start (SRC_STR_START only requests focus if
// isTvDevice()/isIotDevice()/a resource flag is set, none of which apply here).
// A2dpSinkService.requestAudioFocus(BluetoothDevice, boolean) does request it
// unconditionally, but it is a plain in-process Java method with no Binder/AIDL
// exposure - only callable by code running inside com.android.bluetooth itself.
// This module injects into that process via Zygisk and calls it directly.
//
// On this build, A2dpSinkService has no public static singleton getter (R8
// evidently inlined it away - confirmed by reflecting over its declared
// methods/fields on-device, which showed no getA2dpSinkService() and no
// static instance field). The real path, found the same way, is:
//   AdapterService.deprecatedGetAdapterService()   (static)
//     .getA2dpSinkService()                        (instance, returns Optional<A2dpSinkService>)
//     .get().requestAudioFocus(device, true)
//
// postAppSpecialize runs extremely early in the forked process's lifetime -
// before ActivityThread.main() has loaded the app's own dex/classes - so a
// class lookup attempted right there fails even via the context ClassLoader.
// All resolution + the actual call happens in a background thread that retries
// for up to a minute, giving the app's runtime time to finish initializing.
//
// The thread does not exit once focus is first granted: Android audio focus is
// not sticky forever - another app (a call, a video, anything requesting
// AUDIOFOCUS_GAIN) can take it away permanently, after which the sink goes
// silent until something asks again. Nothing else on a stock build ever does,
// so this re-asserts focus periodically for as long as the process lives.

#include <jni.h>
#include <pthread.h>
#include <string.h>
#include <string>
#include <unistd.h>
#include <android/log.h>

#include "zygisk.hpp"

#define LOG_TAG "BtFocusZygisk"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static const char *kTargetProcess = "com.google.android.bluetooth";
static const char *kAdapterServiceClassName = "com/android/bluetooth/btservice/AdapterService";

// Clears a pending exception if the preceding JNI call threw one. JNI forbids
// most other JNI calls while an exception is pending, so this must run right
// after every call that can throw, before touching the environment again.
static bool checkAndClearException(JNIEnv *env, const char *what) {
    if (!env->ExceptionCheck()) return false;
    LOGE("exception during %s", what);
    env->ExceptionDescribe();
    env->ExceptionClear();
    return true;
}

// FindClass() alone uses the bootstrap classloader, which can't see app/APEX
// classes like AdapterService. Thread.currentThread().getContextClassLoader()
// doesn't work either from a thread we attached ourselves (AttachCurrentThread
// creates a brand new Thread object with no inherited context ClassLoader -
// only the app's original main thread ever gets one). Instead, go through
// android.app.ActivityThread.currentApplication() - a boot-classpath class
// visible from any thread/classloader - to reach the real app Application
// object once it exists, then use its ClassLoader. Returns a local ref the
// caller owns, or nullptr; never leaves an exception pending.
static jclass findAppClass(JNIEnv *env, const char *dotOrSlashName) {
    jclass activityThreadClass = env->FindClass("android/app/ActivityThread");
    if (activityThreadClass == nullptr) { env->ExceptionClear(); return nullptr; }
    jmethodID currentApplication = env->GetStaticMethodID(
        activityThreadClass, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(activityThreadClass);
        return nullptr;
    }
    jobject application = env->CallStaticObjectMethod(activityThreadClass, currentApplication);
    env->DeleteLocalRef(activityThreadClass);
    if (checkAndClearException(env, "ActivityThread.currentApplication()") || application == nullptr) {
        if (application != nullptr) env->DeleteLocalRef(application);
        return nullptr;
    }

    jclass contextClass = env->FindClass("android/content/Context");
    jmethodID getClassLoader = contextClass == nullptr ? nullptr : env->GetMethodID(
        contextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (contextClass != nullptr) env->DeleteLocalRef(contextClass);
    if (getClassLoader == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(application);
        return nullptr;
    }
    jobject classLoader = env->CallObjectMethod(application, getClassLoader);
    env->DeleteLocalRef(application);
    if (checkAndClearException(env, "Application.getClassLoader()") || classLoader == nullptr) {
        if (classLoader != nullptr) env->DeleteLocalRef(classLoader);
        return nullptr;
    }

    jclass classLoaderClass = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = classLoaderClass == nullptr ? nullptr : env->GetMethodID(
        classLoaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    if (classLoaderClass != nullptr) env->DeleteLocalRef(classLoaderClass);
    if (loadClass == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(classLoader);
        return nullptr;
    }

    std::string dotted(dotOrSlashName);
    for (auto &c : dotted) if (c == '/') c = '.';
    jstring nameStr = env->NewStringUTF(dotted.c_str());
    jobject result = env->CallObjectMethod(classLoader, loadClass, nameStr);
    env->DeleteLocalRef(classLoader);
    env->DeleteLocalRef(nameStr);
    if (checkAndClearException(env, "ClassLoader.loadClass()")) {
        if (result != nullptr) env->DeleteLocalRef(result);
        return nullptr;
    }
    return (jclass) result;
}

enum class FocusAttemptResult { kGranted, kNotReadyYet, kGivenUp, kNoDeviceConnected };

// One attempt at resolving the live A2dpSinkService instance and calling its
// requestAudioFocus(). Cleans up every local ref it creates on every path.
static FocusAttemptResult tryRequestAudioFocusOnce(JNIEnv *env, int attempt) {
    jclass adapterClass = findAppClass(env, kAdapterServiceClassName);
    if (adapterClass == nullptr) {
        LOGI("attempt %d: AdapterService class not resolvable yet via app ClassLoader", attempt);
        return FocusAttemptResult::kNotReadyYet;
    }

    jmethodID getAdapterService = env->GetStaticMethodID(
        adapterClass, "deprecatedGetAdapterService",
        "()Lcom/android/bluetooth/btservice/AdapterService;");
    jmethodID getA2dpSinkService = env->GetMethodID(
        adapterClass, "getA2dpSinkService", "()Ljava/util/Optional;");
    env->ExceptionClear();
    if (getAdapterService == nullptr || getA2dpSinkService == nullptr) {
        LOGE("GetMethodID failed (getAdapterService=%p getA2dpSinkService=%p) - method signatures may differ on this build",
             (void *) getAdapterService, (void *) getA2dpSinkService);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kGivenUp;
    }

    jobject adapter = env->CallStaticObjectMethod(adapterClass, getAdapterService);
    if (checkAndClearException(env, "AdapterService.deprecatedGetAdapterService()") || adapter == nullptr) {
        if (adapter != nullptr) env->DeleteLocalRef(adapter);
        env->DeleteLocalRef(adapterClass);
        LOGI("attempt %d: AdapterService.deprecatedGetAdapterService() returned null", attempt);
        return FocusAttemptResult::kNotReadyYet;
    }

    jobject optional = env->CallObjectMethod(adapter, getA2dpSinkService);
    env->DeleteLocalRef(adapter);
    if (checkAndClearException(env, "AdapterService.getA2dpSinkService()") || optional == nullptr) {
        if (optional != nullptr) env->DeleteLocalRef(optional);
        env->DeleteLocalRef(adapterClass);
        LOGI("attempt %d: getA2dpSinkService() returned null Optional", attempt);
        return FocusAttemptResult::kNotReadyYet;
    }

    jclass optionalClass = env->FindClass("java/util/Optional");
    jmethodID isPresent = optionalClass == nullptr ? nullptr : env->GetMethodID(optionalClass, "isPresent", "()Z");
    jmethodID get = optionalClass == nullptr ? nullptr : env->GetMethodID(optionalClass, "get", "()Ljava/lang/Object;");
    if (optionalClass != nullptr) env->DeleteLocalRef(optionalClass);
    if (isPresent == nullptr || get == nullptr) {
        env->ExceptionClear();
        LOGE("attempt %d: java.util.Optional method lookup failed", attempt);
        env->DeleteLocalRef(optional);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kGivenUp;
    }

    jboolean present = env->CallBooleanMethod(optional, isPresent);
    if (checkAndClearException(env, "Optional.isPresent()") || !present) {
        env->DeleteLocalRef(optional);
        env->DeleteLocalRef(adapterClass);
        LOGI("attempt %d: A2dpSinkService Optional is empty (service not up yet)", attempt);
        return FocusAttemptResult::kNotReadyYet;
    }

    jobject service = env->CallObjectMethod(optional, get);
    env->DeleteLocalRef(optional);
    if (checkAndClearException(env, "Optional.get()") || service == nullptr) {
        if (service != nullptr) env->DeleteLocalRef(service);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kNotReadyYet;
    }

    jclass serviceClass = env->GetObjectClass(service);

    // Only request focus while something is actually connected to sink audio from - otherwise
    // this runs forever regardless of Bluetooth even being in use, permanently stealing
    // AUDIOFOCUS_GAIN from whatever local app (music, etc.) is currently playing every
    // kMaintainIntervalSeconds. getConnectedDevices() is public and declared directly on
    // A2dpSinkService (confirmed via AOSP source, not assumed).
    jmethodID getConnectedDevices = env->GetMethodID(serviceClass, "getConnectedDevices", "()Ljava/util/List;");
    if (getConnectedDevices == nullptr) {
        env->ExceptionClear();
        LOGE("attempt %d: getConnectedDevices method not found on resolved A2dpSinkService instance", attempt);
        env->DeleteLocalRef(service);
        env->DeleteLocalRef(serviceClass);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kGivenUp;
    }
    jobject connectedDevices = env->CallObjectMethod(service, getConnectedDevices);
    if (checkAndClearException(env, "A2dpSinkService.getConnectedDevices()") || connectedDevices == nullptr) {
        if (connectedDevices != nullptr) env->DeleteLocalRef(connectedDevices);
        env->DeleteLocalRef(service);
        env->DeleteLocalRef(serviceClass);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kNotReadyYet;
    }
    jclass listClass = env->FindClass("java/util/List");
    jmethodID isEmpty = listClass == nullptr ? nullptr : env->GetMethodID(listClass, "isEmpty", "()Z");
    if (listClass != nullptr) env->DeleteLocalRef(listClass);
    if (isEmpty == nullptr) {
        env->ExceptionClear();
        LOGE("attempt %d: java.util.List method lookup failed", attempt);
        env->DeleteLocalRef(connectedDevices);
        env->DeleteLocalRef(service);
        env->DeleteLocalRef(serviceClass);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kGivenUp;
    }
    jboolean noDevices = env->CallBooleanMethod(connectedDevices, isEmpty);
    bool emptyCheckThrew = checkAndClearException(env, "List.isEmpty()");
    env->DeleteLocalRef(connectedDevices);
    if (emptyCheckThrew || noDevices) {
        env->DeleteLocalRef(service);
        env->DeleteLocalRef(serviceClass);
        env->DeleteLocalRef(adapterClass);
        LOGI("attempt %d: no A2DP sink device connected, not requesting focus", attempt);
        return FocusAttemptResult::kNoDeviceConnected;
    }

    jmethodID requestFocus = env->GetMethodID(
        serviceClass, "requestAudioFocus", "(Landroid/bluetooth/BluetoothDevice;Z)V");
    if (requestFocus == nullptr) {
        env->ExceptionClear();
        LOGE("attempt %d: requestAudioFocus method not found on resolved A2dpSinkService instance", attempt);
        env->DeleteLocalRef(service);
        env->DeleteLocalRef(serviceClass);
        env->DeleteLocalRef(adapterClass);
        return FocusAttemptResult::kGivenUp;
    }

    env->CallVoidMethod(service, requestFocus, nullptr, JNI_TRUE);
    bool threw = checkAndClearException(env, "requestAudioFocus()");
    env->DeleteLocalRef(service);
    env->DeleteLocalRef(serviceClass);
    env->DeleteLocalRef(adapterClass);

    if (threw) {
        LOGE("requestAudioFocus threw on attempt %d", attempt);
        return FocusAttemptResult::kNotReadyYet;
    }
    LOGI("requestAudioFocus(null, true) called successfully on attempt %d", attempt);
    return FocusAttemptResult::kGranted;
}

static void *focus_grant_thread(void *arg) {
    JavaVM *jvm = static_cast<JavaVM *>(arg);
    JNIEnv *env = nullptr;
    JavaVMAttachArgs attachArgs = { JNI_VERSION_1_6, "BtFocusGrantThread", nullptr };
    if (jvm->AttachCurrentThread(&env, &attachArgs) != JNI_OK) {
        LOGE("failed to attach thread to JVM");
        return nullptr;
    }

    const int kMaxAttemptsBeforeFirstGrant = 60;
    const int kMaintainIntervalSeconds = 5;
    bool everGranted = false;
    int attempt = 0;
    while (true) {
        attempt++;
        FocusAttemptResult result = tryRequestAudioFocusOnce(env, attempt);
        if (result == FocusAttemptResult::kGivenUp) {
            LOGE("giving up permanently: method signatures on this build don't match what this module expects");
            break;
        }
        if (result == FocusAttemptResult::kGranted) {
            everGranted = true;
        } else if (result == FocusAttemptResult::kNoDeviceConnected) {
            // Not a readiness problem - there may just never be a Bluetooth source connected
            // during this process's lifetime, which is a normal, unbounded-length state, not a
            // reason to ever give up: don't count this attempt toward the startup cap below, or
            // the module would permanently stop trying future connections just because none
            // happened to be connected in the first minute after boot.
            sleep(kMaintainIntervalSeconds);
            continue;
        } else if (!everGranted && attempt >= kMaxAttemptsBeforeFirstGrant) {
            LOGE("gave up after %d attempts to ever grant Bluetooth A2DP sink audio focus", kMaxAttemptsBeforeFirstGrant);
            break;
        }
        // Once granted at least once, keep re-asserting indefinitely: focus is
        // not sticky forever (another app can take AUDIOFOCUS_GAIN away for
        // good), and nothing else on a stock build ever asks for it again.
        sleep(everGranted ? kMaintainIntervalSeconds : 1);
    }

    jvm->DetachCurrentThread();
    return nullptr;
}

class BtFocusModule : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *api, JNIEnv *env) override {
        this->api = api;
        this->env = env;
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs *args) override {
        is_target = false;
        if (args == nullptr || args->nice_name == nullptr) {
            api->setOption(zygisk::DLCLOSE_MODULE_LIBRARY);
            return;
        }
        const char *name = env->GetStringUTFChars(args->nice_name, nullptr);
        if (name != nullptr) {
            is_target = strcmp(name, kTargetProcess) == 0;
            env->ReleaseStringUTFChars(args->nice_name, name);
        }
        if (!is_target) {
            // Not the process we care about - unload immediately, no overhead.
            api->setOption(zygisk::DLCLOSE_MODULE_LIBRARY);
        }
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs *args) override {
        if (!is_target) return;
        LOGI("loaded in target process %s, starting focus-grant retry thread", kTargetProcess);

        JavaVM *jvm = nullptr;
        env->GetJavaVM(&jvm);

        pthread_t thread;
        if (pthread_create(&thread, nullptr, focus_grant_thread, jvm) != 0) {
            LOGE("pthread_create failed");
            return;
        }
        pthread_detach(thread);
    }

private:
    zygisk::Api *api = nullptr;
    JNIEnv *env = nullptr;
    bool is_target = false;
};

REGISTER_ZYGISK_MODULE(BtFocusModule)
