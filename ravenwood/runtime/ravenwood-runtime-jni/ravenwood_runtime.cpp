/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include <android-base/properties.h>
#include <android_runtime/AndroidRuntime.h>
#include <android_view_KeyCharacterMap.h>
#include <utils/misc.h>
#include <nativehelper/ScopedUtfChars.h>

#include <unicode/putil.h>
#include <unicode/utypes.h>

#include "jni_helper.h"

// ---- Initialization ----

class RavenwoodRuntime : public android::AndroidRuntime {
public:
    RavenwoodRuntime() : AndroidRuntime(nullptr, 0) {}

    void onStarted() override {
        android::AndroidRuntime::onStarted();
    }
};

static void initFrameworkNativeCode(JNIEnv* env, jclass, jstring javaRuntimePath) {
    using namespace android;

    ScopedUtfChars runtimePath(env, javaRuntimePath);

    auto icuPath = std::string(runtimePath.c_str()) + "ravenwood-data/" U_ICUDATA_NAME ".dat";
    base::SetProperty("ro.icu.data.path", icuPath.c_str());

    auto hyphPath = std::string(runtimePath.c_str()) + "hyph-data";
    base::SetProperty("ro.hyphen.data.dir", hyphPath.c_str());

    Vector<String8> args;
    RavenwoodRuntime runtime;

    runtime.onVmCreated(env);
    runtime.start("RavenwoodRuntime", args, false);

    auto tzPath = std::string(runtimePath.c_str()) + "tzdata";
    UErrorCode status = U_ZERO_ERROR;
    u_setTimeZoneFilesDirectory(tzPath.c_str(), &status);
    if (U_FAILURE(status)) {
        ALOGE("Failed to set timezone files directory to %s: %s",
              tzPath.c_str(), u_errorName(status));
    }

    extern void register_libicu_jni(JNIEnv*);
    register_libicu_jni(env);
}

// Creates a KeyCharacterMap from a key character map file
static jobject createKeyCharacterMap(JNIEnv* env, jclass, jint deviceId, jstring keyboardPath) {
    using namespace android;

    ScopedUtfChars path(env, keyboardPath);
    base::Result<std::unique_ptr<KeyCharacterMap>> charMap =
            KeyCharacterMap::load(path.c_str(), KeyCharacterMap::Format::BASE);
    return android_view_KeyCharacterMap_create(env, deviceId, std::move(*charMap));
}

// ---- Registration ----

static const JNINativeMethod sLoaderMethods[] =
{
    { "initFrameworkNativeCode", "(Ljava/lang/String;)V", (void*)initFrameworkNativeCode },
    { "createKeyCharacterMap", "(ILjava/lang/String;)Landroid/view/KeyCharacterMap;",
        (void*)createKeyCharacterMap },
};

extern void register_libjavacore(JNIEnv*);

extern "C" jint JNI_OnLoad(JavaVM* vm, void* /* reserved */) {
    ALOGV("%s: JNI_OnLoad", __FILE__);

    JNIEnv* env = GetJNIEnvOrDie(vm);

    register_libjavacore(env);

    jint res = jniRegisterNativeMethods(env, kNativeLoader, sLoaderMethods, NELEM(sLoaderMethods));
    LOG_ALWAYS_FATAL_IF(res < 0, "Unable to register %s", kNativeLoader);

    return JNI_VERSION_1_4;
}
