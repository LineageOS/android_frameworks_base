/*
 * Copyright (C) 2025 The Android Open Source Project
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

#define LOG_TAG "ProtoLogNative"

#include <ProtoLog.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedUtfChars.h>
#include <utils/Log.h>

#include <cstring>
#include <string>
#include <vector>

#include "core_jni_helpers.h"
#include "jni.h"

namespace android::protolog {

static JavaVM* gVm = nullptr;
static jclass gProtoLogNativeClass = nullptr;
static jmethodID gOnTracingInstanceStartMethod = nullptr;
static jmethodID gOnTracingInstanceStopMethod = nullptr;
static bool gInitialized = false;

static void OnTracingInstanceStart(const std::string& ds_name, int inst_id, const void* config,
                                   size_t config_size) {
    JNIEnv* env = nullptr;
    bool attached = false;
    switch (gVm->GetEnv((void**)&env, JNI_VERSION_1_6)) {
        case JNI_OK:
            break;
        case JNI_EDETACHED:
            if (gVm->AttachCurrentThread(&env, nullptr) != 0) {
                ALOGE("Failed to attach current thread");
                return;
            }
            attached = true;
            break;
        case JNI_EVERSION:
            ALOGE("Invalid JNI version");
            return;
    }

    jstring jDsName = env->NewStringUTF(ds_name.c_str());
    if (jDsName == nullptr) {
        ALOGE("Failed to allocate jstring for dsName in OnTracingInstanceStart");
        env->ExceptionClear();
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    jbyteArray configArray = env->NewByteArray(config_size);
    if (configArray == nullptr) {
        ALOGE("Failed to allocate jbyteArray for config in OnTracingInstanceStart");
        env->ExceptionClear();
        env->DeleteLocalRef(jDsName);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    env->SetByteArrayRegion(configArray, 0, config_size, (const jbyte*)config);

    env->CallStaticVoidMethod(gProtoLogNativeClass, gOnTracingInstanceStartMethod, jDsName, inst_id,
                              configArray);

    if (env->ExceptionCheck()) {
        ALOGE("Exception occurred during OnTracingInstanceStart callback");
        env->ExceptionDescribe();
        env->ExceptionClear();
    }

    env->DeleteLocalRef(jDsName);
    env->DeleteLocalRef(configArray);

    if (attached) {
        gVm->DetachCurrentThread();
    }
}

static void OnTracingInstanceStop(const std::string& ds_name, int inst_id, const void* config,
                                  size_t config_size) {
    JNIEnv* env = nullptr;
    bool attached = false;
    switch (gVm->GetEnv((void**)&env, JNI_VERSION_1_6)) {
        case JNI_OK:
            break;
        case JNI_EDETACHED:
            if (gVm->AttachCurrentThread(&env, nullptr) != 0) {
                ALOGE("Failed to attach current thread");
                return;
            }
            attached = true;
            break;
        case JNI_EVERSION:
            ALOGE("Invalid JNI version");
            return;
    }

    jstring jDsName = env->NewStringUTF(ds_name.c_str());
    if (jDsName == nullptr) {
        ALOGE("Failed to allocate jstring for dsName in OnTracingInstanceStop");
        env->ExceptionClear();
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    jbyteArray configArray = env->NewByteArray(config_size);
    if (configArray == nullptr) {
        ALOGE("Failed to allocate jbyteArray for config in OnTracingInstanceStop");
        env->ExceptionClear();
        env->DeleteLocalRef(jDsName);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    env->SetByteArrayRegion(configArray, 0, config_size, (const jbyte*)config);

    env->CallStaticVoidMethod(gProtoLogNativeClass, gOnTracingInstanceStopMethod, jDsName, inst_id,
                              configArray);

    if (env->ExceptionCheck()) {
        ALOGE("Exception occurred during OnTracingInstanceStop callback");
        env->ExceptionDescribe();
        env->ExceptionClear();
    }

    env->DeleteLocalRef(jDsName);
    env->DeleteLocalRef(configArray);

    if (attached) {
        gVm->DetachCurrentThread();
    }
}

static void com_android_internal_protolog_setThreadLocalTestDataSourceActive(JNIEnv* env,
                                                                             jclass clazz,
                                                                             jboolean active) {
    SetThreadLocalTestDataSourceActive(active);
}

static void com_android_internal_protolog_init(JNIEnv* env, jclass clazz, jint backends) {
    if (gInitialized) {
        ALOGW("ProtoLog native library already initialized in this process.");
        return;
    }
    gInitialized = true;

    Initialize(static_cast<uint32_t>(backends));

    env->GetJavaVM(&gVm);
    gProtoLogNativeClass = (jclass)env->NewGlobalRef(clazz);
    gOnTracingInstanceStartMethod =
            env->GetStaticMethodID(clazz, "onTracingInstanceStart", "(Ljava/lang/String;I[B)V");
    gOnTracingInstanceStopMethod =
            env->GetStaticMethodID(clazz, "onTracingInstanceStop", "(Ljava/lang/String;I[B)V");

    RegisterOnTracingInstanceStartCallback(OnTracingInstanceStart);
    RegisterOnTracingInstanceStopCallback(OnTracingInstanceStop);
}

class JniArgumentProvider : public IArgumentProvider {
public:
    JniArgumentProvider(JNIEnv* env, long paramsMask, int argCount, jlongArray primitiveArgs,
                        jobjectArray stringArgs)
          : mEnv(env),
            mParamsMask(paramsMask),
            mArgCount(argCount),
            mPrimitiveArgsPtr(primitiveArgs && argCount > 0
                                            ? env->GetLongArrayElements(primitiveArgs, nullptr)
                                            : nullptr),
            mStringArgs(stringArgs),
            mPrimitiveArgs(primitiveArgs),
            mArgIndex(0) {}

    ~JniArgumentProvider() {
        if (mPrimitiveArgs && mPrimitiveArgsPtr) {
            mEnv->ReleaseLongArrayElements(mPrimitiveArgs, mPrimitiveArgsPtr, JNI_ABORT);
        }
    }

    void newPass() override {
        mArgIndex = 0;
        mLastJString = nullptr;
        mLastStr = nullptr;
    }

    void endPass() override {
        if (mArgIndex < mArgCount) {
            char errorMsg[256];
            snprintf(errorMsg, sizeof(errorMsg),
                     "Too many arguments provided for format string, provided %d, expected %d",
                     mArgCount, mArgIndex);
            reportArgumentError(errorMsg);
        }
    }

    long long nextInt() override {
        if (checkType(0b01)) {
            return mPrimitiveArgsPtr[mArgIndex++];
        }
        return 0;
    }

    double nextDouble() override {
        if (checkType(0b10)) {
            jlong bits = mPrimitiveArgsPtr[mArgIndex++];
            double res;
            std::memcpy(&res, &bits, sizeof(double));
            return res;
        }
        return 0.0;
    }

    const char* nextString() override {
        if (checkType(0b00)) {
            jobject arg = mEnv->GetObjectArrayElement(mStringArgs, mArgIndex++);
            if (!arg) {
                return "null";
            }
            mLastJString = (jstring)arg;
            mLastStr = mEnv->GetStringUTFChars(mLastJString, nullptr);
            return mLastStr;
        }
        return "null";
    }

    void releaseString() override {
        if (mLastJString && mLastStr) {
            mEnv->ReleaseStringUTFChars(mLastJString, mLastStr);
            mEnv->DeleteLocalRef(mLastJString);
            mLastJString = nullptr;
            mLastStr = nullptr;
        }
    }

    bool nextBool() override {
        if (checkType(0b11)) {
            return mPrimitiveArgsPtr[mArgIndex++] != 0;
        }
        return false;
    }

    void reportError(const std::string& message) override {
        reportArgumentError(message.c_str());
    }

private:
    bool checkType(int requestedType) {
        // If there is a pending exception (e.g. from a previous reportArgumentError), we must
        // return early to prevent further JNI calls which would crash the VM.
        if (mEnv->ExceptionCheck()) {
            return false;
        }
        if (mArgIndex >= mArgCount) {
            reportArgumentError("Too few arguments");
            return false;
        }

        int actualType = (mParamsMask >> (mArgIndex * 2)) & 0b11;
        if (requestedType != actualType) {
            // We might have a param maks with the argument as string which is null, in which case
            // it can be parsed and interpreted as any type.
            bool nullValue = actualType == 0 &&
                    mEnv->GetObjectArrayElement(mStringArgs, mArgIndex) == nullptr;

            if (nullValue) {
                return true;
            }

            char errorMsg[256];
            snprintf(errorMsg, sizeof(errorMsg),
                     "Cannot apply argument at index %d to ProtoLog format string", mArgIndex);
            reportArgumentError(errorMsg);
            return false;
        }

        return true;
    }

    // Only first error is reported, execution continues after reporting so handle appropriately.
    // The first reported exception will only be thrown when returning back to Java after execution
    // of the entire JNI function.
    // WARN: Most JNI functions cannot be called while an exception is pending. The caller is
    // responsible for checking for pending exceptions to avoid VM crashes.
    void reportArgumentError(const char* errorMsg) {
        if (mEnv->ExceptionCheck()) {
            return;
        }
        jniThrowException(mEnv, "java/lang/IllegalArgumentException", errorMsg);
    }

    JNIEnv* mEnv;
    long mParamsMask;
    int mArgCount;
    jlong* mPrimitiveArgsPtr;
    jobjectArray mStringArgs;
    jlongArray mPrimitiveArgs;

    int mArgIndex;

    jstring mLastJString = nullptr;
    const char* mLastStr = nullptr;
};

static inline bool isProtoLogActive() {
    if (__builtin_expect(datasource::tl_use_test_datasource, 0)) {
        return PERFETTO_ATOMIC_LOAD_EXPLICIT(datasource::gTestDataSource.enabled,
                                             PERFETTO_MEMORY_ORDER_RELAXED);
    }
    return PERFETTO_ATOMIC_LOAD_EXPLICIT(datasource::gDataSource.enabled,
                                         PERFETTO_MEMORY_ORDER_RELAXED);
}

static void com_android_internal_protolog_log_string(JNIEnv* env, jclass clazz,
                                                      jint level, jstring group, jstring message,
                                                      jlong paramsMask, jint argCount,
                                                      jlongArray primitiveArgs,
                                                      jobjectArray stringArgs) {
    if (!isProtoLogActive() || group == nullptr || message == nullptr) {
        return;
    }

    ScopedUtfChars groupStr(env, group);
    if (groupStr.c_str() == nullptr) {
        return;
    }

    ScopedUtfChars messageStr(env, message);
    if (messageStr.c_str() == nullptr) {
        return;
    }

    JniArgumentProvider argumentProvider(env, paramsMask, argCount, primitiveArgs, stringArgs);
    Log(nullptr, static_cast<ProtoLogLevel>(level), groupStr.c_str(),
        messageStr.c_str(), argumentProvider);
}

static void com_android_internal_protolog_log_hash(JNIEnv* env, jclass clazz,
                                                   jint level, jstring group, jlong messageHash,
                                                   jlong paramsMask, jint argCount,
                                                   jlongArray primitiveArgs,
                                                   jobjectArray stringArgs) {
    if (!isProtoLogActive() || group == nullptr) {
        return;
    }

    ScopedUtfChars groupStr(env, group);
    if (groupStr.c_str() == nullptr) {
        // OOM or other error, GetStringUTFChars threw an exception.
        // We just return to allow the exception to propagate.
        return;
    }

    JniArgumentProvider argumentProvider(env, paramsMask, argCount, primitiveArgs, stringArgs);

    Log(nullptr, static_cast<ProtoLogLevel>(level), groupStr.c_str(),
        (uint64_t)messageHash, paramsMask, argCount, argumentProvider);
}

static void com_android_internal_protolog_log_string_with_throwable(JNIEnv* env, jclass clazz,
                                                                     jstring stacktrace,
                                                                     jint level, jstring group,
                                                                     jstring message,
                                                                     jlong paramsMask,
                                                                     jint argCount,
                                                                     jlongArray primitiveArgs,
                                                                     jobjectArray stringArgs) {
    if (!isProtoLogActive() || group == nullptr || message == nullptr) {
        return;
    }

    const char* stacktraceChars = nullptr;
    std::optional<ScopedUtfChars> stacktraceStr;

    if (stacktrace != nullptr) {
        stacktraceStr.emplace(env, stacktrace);
        if (stacktraceStr->c_str() == nullptr) {
            return;
        }
        stacktraceChars = stacktraceStr->c_str();
    }

    ScopedUtfChars groupStr(env, group);
    if (groupStr.c_str() == nullptr) {
        return;
    }

    ScopedUtfChars messageStr(env, message);
    if (messageStr.c_str() == nullptr) {
        return;
    }

    JniArgumentProvider argumentProvider(env, paramsMask, argCount, primitiveArgs, stringArgs);
    Log(stacktraceChars, static_cast<ProtoLogLevel>(level), groupStr.c_str(),
        messageStr.c_str(), argumentProvider);
}

static void com_android_internal_protolog_log_hash_with_throwable(JNIEnv* env, jclass clazz,
                                                                   jstring stacktrace,
                                                                   jint level, jstring group,
                                                                   jlong messageHash,
                                                                   jlong paramsMask, jint argCount,
                                                                   jlongArray primitiveArgs,
                                                                   jobjectArray stringArgs) {
    if (!isProtoLogActive() || group == nullptr) {
        return;
    }

    const char* stacktraceChars = nullptr;
    std::optional<ScopedUtfChars> stacktraceStr;

    if (stacktrace != nullptr) {
        stacktraceStr.emplace(env, stacktrace);
        if (stacktraceStr->c_str() == nullptr) {
            return;
        }
        stacktraceChars = stacktraceStr->c_str();
    }

    ScopedUtfChars groupStr(env, group);
    if (groupStr.c_str() == nullptr) {
        // OOM or other error, GetStringUTFChars threw an exception.
        // We just return to allow the exception to propagate.
        return;
    }

    JniArgumentProvider argumentProvider(env, paramsMask, argCount, primitiveArgs, stringArgs);

    Log(stacktraceChars, static_cast<ProtoLogLevel>(level), groupStr.c_str(),
        (uint64_t)messageHash, paramsMask, argCount, argumentProvider);
}

static jboolean com_android_internal_protolog_isProtoLogActive() {
    return isProtoLogActive();
}

static const JNINativeMethod gMethods[] = {
        {"nativeInit", "(I)V", (void*)com_android_internal_protolog_init},
        {"log", "(ILjava/lang/String;Ljava/lang/String;JI[J[Ljava/lang/Object;)V",
         (void*)com_android_internal_protolog_log_string},
        {"log", "(ILjava/lang/String;JJI[J[Ljava/lang/Object;)V",
         (void*)com_android_internal_protolog_log_hash},
        {"logWithThrowable",
         "(Ljava/lang/String;ILjava/lang/String;Ljava/lang/String;JI[J[Ljava/lang/Object;)V",
         (void*)com_android_internal_protolog_log_string_with_throwable},
        {"logWithThrowable",
         "(Ljava/lang/String;ILjava/lang/String;JJI[J[Ljava/lang/Object;)V",
         (void*)com_android_internal_protolog_log_hash_with_throwable},
        {"setThreadLocalTestDataSourceActive", "(Z)V",
         (void*)com_android_internal_protolog_setThreadLocalTestDataSourceActive},
        {"isProtoLogActive", "()Z",
         (void*)com_android_internal_protolog_isProtoLogActive},
};

} // namespace android::protolog

namespace android {
int register_com_android_internal_protolog(JNIEnv* env) {
    return jniRegisterNativeMethods(env, "com/android/internal/protolog/ProtoLogNative",
                                    protolog::gMethods, NELEM(protolog::gMethods));
}
} // namespace android
