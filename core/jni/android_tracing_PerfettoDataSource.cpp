/*
 * Copyright 2023 The Android Open Source Project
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
#undef ANDROID_UTILS_REF_BASE_DISABLE_IMPLICIT_CONSTRUCTION // TODO:remove this and fix code

#define LOG_TAG "NativeJavaPerfettoDs"

#include "android_tracing_PerfettoDataSource.h"

#include <android_runtime/AndroidRuntime.h>
#include <android_runtime/Log.h>
#include <nativehelper/JNIHelp.h>
#include <perfetto/public/data_source.h>
#include <perfetto/public/producer.h>
#include <perfetto/public/protos/trace/test_event.pzc.h>
#include <perfetto/public/protos/trace/trace_packet.pzc.h>
#include <utils/Log.h>
#include <utils/RefBase.h>

#include <atomic>
#include <sstream>
#include <thread>

#include "core_jni_helpers.h"

namespace android {

static struct {
    jclass clazz;
    jmethodID createInstance;
    jmethodID createTlsState;
    jmethodID createIncrementalState;
    jmethodID onInstanceCreateFailed;
} gPerfettoDataSourceClassInfo;

static struct {
    jclass clazz;
    jmethodID init;
} gCreateTlsStateArgsClassInfo;

static struct {
    jclass clazz;
    jmethodID init;
} gCreateIncrementalStateArgsClassInfo;

static JavaVM* gVm;

struct TlsState {
    jobject jobj;
};

struct IncrementalState {
    jobject jobj;
};

// In a single thread there can be only one trace point active across all data source, so we can use
// a single global thread_local variable to keep track of the active tracer iterator.
thread_local static bool gInIteration;
thread_local static struct PerfettoDsTracerIterator gIterator;

PerfettoDataSource::PerfettoDataSource(JNIEnv* env, jobject javaDataSource,
                                       std::string dataSourceName)
      : dataSourceName(std::move(dataSourceName)),
        mJavaDataSource(env->NewGlobalRef(javaDataSource)) {}

jobject PerfettoDataSource::newInstance(JNIEnv* env, void* ds_config, size_t ds_config_size,
                                        PerfettoDsInstanceIndex inst_id,
                                        std::string* out_error_msg) {
    // NewByteArray can return nullptr if the allocation fails
    // (e.g., due to a large configuration or system memory pressure).
    jbyteArray configArray = env->NewByteArray(ds_config_size);

    if (configArray == nullptr) {
        std::stringstream ss;
        ss << "Failed to allocate " << ds_config_size << " bytes for " << dataSourceName
           << " config.";
        *out_error_msg = ss.str();
        ALOGE("%s", out_error_msg->c_str());

        ScopedLocalRef<jstring> reasonStr(env, env->NewStringUTF(out_error_msg->c_str()));
        if (reasonStr.get()) {
            env->CallVoidMethod(mJavaDataSource,
                                gPerfettoDataSourceClassInfo.onInstanceCreateFailed, inst_id,
                                reasonStr.get());
            if (env->ExceptionCheck()) {
                LOGE_EX(env);
                env->ExceptionClear();
            }
        }
        return nullptr;
    }

    void* temp = env->GetPrimitiveArrayCritical((jarray)configArray, 0);
    memcpy(temp, ds_config, ds_config_size);
    env->ReleasePrimitiveArrayCritical(configArray, temp, 0);

    jobject instance =
            env->CallObjectMethod(mJavaDataSource, gPerfettoDataSourceClassInfo.createInstance,
                                  configArray, inst_id);

    if (env->ExceptionCheck()) {
        jthrowable exception = env->ExceptionOccurred();
        env->ExceptionClear();

        // Get exception message
        jclass throwable_class = env->FindClass("java/lang/Throwable");
        jmethodID get_message_method =
                env->GetMethodID(throwable_class, "toString", "()Ljava/lang/String;");
        jstring message_jstr = (jstring)env->CallObjectMethod(exception, get_message_method);
        const char* message_str = env->GetStringUTFChars(message_jstr, 0);
        std::stringstream ss;
        ss << "Java createInstance threw an exception: " << message_str;
        *out_error_msg = ss.str();
        env->ReleaseStringUTFChars(message_jstr, message_str);
        ALOGE("%s", out_error_msg->c_str());

        // Also call onInstanceCreateFailed from native
        ScopedLocalRef<jstring> reasonStr(env, env->NewStringUTF(out_error_msg->c_str()));
        if (reasonStr.get()) {
            env->CallVoidMethod(mJavaDataSource,
                                gPerfettoDataSourceClassInfo.onInstanceCreateFailed, inst_id,
                                reasonStr.get());
            if (env->ExceptionCheck()) {
                LOGE_EX(env);
                env->ExceptionClear();
            }
        }
        return nullptr;
    }

    if (instance == nullptr) {
        std::stringstream ss;
        ss << "Java createInstance for " << dataSourceName << " returned null.";
        *out_error_msg = ss.str();
        ALOGE("%s", out_error_msg->c_str());

        ScopedLocalRef<jstring> reasonStr(env, env->NewStringUTF(out_error_msg->c_str()));
        if (reasonStr.get()) {
            env->CallVoidMethod(mJavaDataSource,
                                gPerfettoDataSourceClassInfo.onInstanceCreateFailed, inst_id,
                                reasonStr.get());
            if (env->ExceptionCheck()) {
                LOGE_EX(env);
                env->ExceptionClear();
            }
        }
    }

    return instance;
}

void PerfettoDataSource::OnInstanceCreateFailed(JNIEnv* env, PerfettoDsInstanceIndex inst_id,
                                                std::string& reason) {
    ScopedLocalRef<jstring> reasonJString(env, env->NewStringUTF(reason.c_str()));
    if (!reasonJString.get()) {
        return;
    }

    env->CallVoidMethod(mJavaDataSource, gPerfettoDataSourceClassInfo.onInstanceCreateFailed,
                        inst_id, reasonJString.get());
    if (env->ExceptionCheck()) {
        LOGE_EX(env);
        env->ExceptionClear();
    }
}

bool PerfettoDataSource::TraceIterateBegin() {
    if (gInIteration) {
        ALOG(LOG_ERROR, LOG_TAG,
             "Tried calling TraceIterateBegin with an already active iterator for datasource %s.",
             dataSourceName.c_str());
        return false;
    }

    gIterator = PerfettoDsTraceIterateBegin(&dataSource);

    if (gIterator.impl.tracer == nullptr) {
        return false;
    }

    gInIteration = true;
    return true;
}

bool PerfettoDataSource::TraceIterateNext() {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried calling TraceIterateNext outside of a tracer iteration.");
        return false;
    }

    PerfettoDsTraceIterateNext(&dataSource, &gIterator);

    if (gIterator.impl.tracer == nullptr) {
        // Reached end of iterator. No more datasource instances.
        gInIteration = false;
        return false;
    }

    return true;
}

void PerfettoDataSource::TraceIterateBreak() {
    if (!gInIteration) {
        return;
    }

    PerfettoDsTraceIterateBreak(&dataSource, &gIterator);
    gInIteration = false;
}

PerfettoDsInstanceIndex PerfettoDataSource::GetInstanceIndex() {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried calling GetInstanceIndex outside of a tracer iteration.");
        return -1;
    }

    return gIterator.impl.inst_id;
}

jobject PerfettoDataSource::GetCustomTls() {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried getting CustomTls outside of a tracer iteration.");
        return nullptr;
    }

    TlsState* tls_state =
            reinterpret_cast<TlsState*>(PerfettoDsGetCustomTls(&dataSource, &gIterator));

    return tls_state->jobj;
}

void PerfettoDataSource::SetCustomTls(jobject tlsState) {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried getting CustomTls outside of a tracer iteration.");
        return;
    }

    TlsState* tls_state =
            reinterpret_cast<TlsState*>(PerfettoDsGetCustomTls(&dataSource, &gIterator));

    tls_state->jobj = tlsState;
}

jobject PerfettoDataSource::GetIncrementalState() {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried getting IncrementalState outside of a tracer iteration.");
        return nullptr;
    }

    IncrementalState* incr_state = reinterpret_cast<IncrementalState*>(
            PerfettoDsGetIncrementalState(&dataSource, &gIterator));

    return incr_state->jobj;
}

void PerfettoDataSource::SetIncrementalState(jobject incrementalState) {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried getting IncrementalState outside of a tracer iteration.");
        return;
    }

    IncrementalState* incr_state = reinterpret_cast<IncrementalState*>(
            PerfettoDsGetIncrementalState(&dataSource, &gIterator));

    incr_state->jobj = incrementalState;
}

void PerfettoDataSource::WritePackets(JNIEnv* env, jobjectArray packets) {
    if (!gInIteration) {
        LOG_ALWAYS_FATAL("Tried writing packets outside of a tracer iteration.");
        return;
    }

    int packets_count = env->GetArrayLength(packets);
    for (int i = 0; i < packets_count; i++) {
        jbyteArray packet_proto_buffer = (jbyteArray)env->GetObjectArrayElement(packets, i);

        jbyte* raw_proto_buffer = env->GetByteArrayElements(packet_proto_buffer, nullptr);
        if (!raw_proto_buffer) {
            return;
        }
        int buffer_size = env->GetArrayLength(packet_proto_buffer);

        struct PerfettoDsRootTracePacket trace_packet;
        PerfettoDsTracerPacketBegin(&gIterator, &trace_packet);
        PerfettoPbMsgAppendBytes(&trace_packet.msg.msg, (const uint8_t*)raw_proto_buffer,
                                 buffer_size);
        PerfettoDsTracerPacketEnd(&gIterator, &trace_packet);

        env->ReleaseByteArrayElements(packet_proto_buffer, raw_proto_buffer, 0 /* default mode */);
    }
}

void PerfettoDataSource::flushAll() {
    PERFETTO_DS_TRACE(dataSource, ctx) {
        PerfettoDsTracerFlush(&ctx, nullptr, nullptr);
    }
}

PerfettoDataSource::~PerfettoDataSource() {
    JNIEnv* env = AndroidRuntime::getJNIEnv();
    env->DeleteGlobalRef(mJavaDataSource);
}

jlong nativeCreate(JNIEnv* env, jclass clazz, jobject javaDataSource, jstring name) {
    const char* nativeString = env->GetStringUTFChars(name, 0);
    PerfettoDataSource* dataSource = new PerfettoDataSource(env, javaDataSource, nativeString);

    if (dataSource == nullptr) {
        ALOGE("Failed to allocate PerfettoDataSource");
        jniThrowException(env, "java/lang/OutOfMemoryError",
                          "Failed to allocate native PerfettoDataSource");
        env->ReleaseStringUTFChars(name, nativeString);
        return 0;
    }
    env->ReleaseStringUTFChars(name, nativeString);

    dataSource->incStrong((void*)nativeCreate);

    return reinterpret_cast<jlong>(dataSource);
}

void nativeDestroy(void* ptr) {
    PerfettoDataSource* dataSource = reinterpret_cast<PerfettoDataSource*>(ptr);
    dataSource->decStrong((void*)nativeCreate);
}

static jlong nativeGetFinalizer(JNIEnv* /* env */, jclass /* clazz */) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(&nativeDestroy));
}

void nativeWritePackets(JNIEnv* env, jclass clazz, jlong ds_ptr, jobjectArray packets) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(ds_ptr);
    datasource->WritePackets(env, packets);
}

void nativeFlushAll(JNIEnv* env, jclass clazz, jlong ptr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(ptr);
    datasource->flushAll();
}

template <bool PostponeStop>
void* onSetupCb(struct PerfettoDsImpl* ds, PerfettoDsInstanceIndex inst_id, void* ds_config,
                size_t ds_config_size, void* user_arg, struct PerfettoDsOnSetupArgs* args) {
    JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

    auto* datasource = reinterpret_cast<PerfettoDataSource*>(user_arg);

    std::string error_msg;
    ScopedLocalRef<jobject> java_data_source_instance(env,
                                                      datasource->newInstance(env, ds_config,
                                                                              ds_config_size,
                                                                              inst_id, &error_msg));

    // datasource->newInstance can now fail and return nullptr (e.g. on allocation failure).
    if (java_data_source_instance.get() == nullptr) {
        ALOGE("Failed to create java data source instance for %s. onSetupCb is failing.",
              datasource->dataSourceName.c_str());

        return nullptr;
    }

    PerfettoDataSourceInstance* datasource_instance =
            new PerfettoDataSourceInstance(env, java_data_source_instance.get(), inst_id,
                                           PostponeStop);
    if (datasource_instance == nullptr) {
        ALOGE("Failed to allocate PerfettoDataSourceInstance");

        std::stringstream ss;
        ss << "Failed to allocate native PerfettoDataSourceInstance for "
           << datasource->dataSourceName;
        error_msg = ss.str();
        datasource->OnInstanceCreateFailed(env, inst_id, error_msg);

        return nullptr;
    }

    return static_cast<void*>(datasource_instance);
};

void nativeRegisterDataSource(JNIEnv* env, jclass clazz, jlong datasource_ptr,
                              jint buffer_exhausted_policy, jboolean will_notify_on_stop,
                              jboolean no_flush, jboolean postpone_stop,
                              jbyteArray proto_vm_program) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(datasource_ptr);

    struct PerfettoDsParams params = PerfettoDsParamsDefault();
    params.will_notify_on_stop = will_notify_on_stop;
    params.buffer_exhausted_policy = (PerfettoDsBufferExhaustedPolicy)buffer_exhausted_policy;

    params.user_arg = reinterpret_cast<void*>(datasource.get());

    jbyte* raw_program = nullptr;
    int program_size = 0;
    if (proto_vm_program != nullptr) {
        raw_program = env->GetByteArrayElements(proto_vm_program, nullptr);
        if (!raw_program) {
            return;
        }
        program_size = env->GetArrayLength(proto_vm_program);
        // The Perfetto SDK receives the ProtoVM program (raw pointer) and makes a copy. So the
        // pointer must remain valid during PerfettoDsRegister() and can be freed afterwards.
        params.protovm_program = reinterpret_cast<const uint8_t*>(raw_program);
        params.protovm_program_size = program_size;
    }

    if (postpone_stop == JNI_TRUE) {
        params.on_setup_cb = onSetupCb<true>;
    } else {
        params.on_setup_cb = onSetupCb<false>;
    }

    params.on_create_tls_cb = [](struct PerfettoDsImpl* ds_impl, PerfettoDsInstanceIndex inst_id,
                                 struct PerfettoDsTracerImpl* tracer, void* user_arg) -> void* {
        // Populated later and only if required by the java side
        auto* tls_state = new TlsState(NULL);
        return static_cast<void*>(tls_state);
    };

    params.on_delete_tls_cb = [](void* ptr) {
        JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

        TlsState* tls_state = reinterpret_cast<TlsState*>(ptr);

        if (tls_state->jobj != NULL) {
            env->DeleteGlobalRef(tls_state->jobj);
        }
        delete tls_state;
    };

    params.on_create_incr_cb = [](struct PerfettoDsImpl* ds_impl, PerfettoDsInstanceIndex inst_id,
                                  struct PerfettoDsTracerImpl* tracer, void* user_arg) -> void* {
        // Populated later and only if required by the java side
        auto* incr_state = new IncrementalState(NULL);
        return static_cast<void*>(incr_state);
    };

    params.on_delete_incr_cb = [](void* ptr) {
        JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

        IncrementalState* incr_state = reinterpret_cast<IncrementalState*>(ptr);

        if (incr_state->jobj != NULL) {
            env->DeleteGlobalRef(incr_state->jobj);
        }
        delete incr_state;
    };

    params.on_start_cb = [](struct PerfettoDsImpl*, PerfettoDsInstanceIndex, void*, void* inst_ctx,
                            struct PerfettoDsOnStartArgs*) {
        if (inst_ctx == nullptr) {
            return;
        }
        JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

        auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(inst_ctx);
        datasource_instance->onStart(env);
    };

    if (!no_flush) {
        params.on_flush_cb = [](struct PerfettoDsImpl*, PerfettoDsInstanceIndex, void*,
                                void* inst_ctx, struct PerfettoDsOnFlushArgs*) {
            if (inst_ctx == nullptr) {
                return;
            }
            JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

            auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(inst_ctx);
            datasource_instance->onFlush(env);
        };
    }

    params.on_stop_cb = [](struct PerfettoDsImpl*, PerfettoDsInstanceIndex inst_id, void* user_arg,
                           void* inst_ctx, struct PerfettoDsOnStopArgs* args) {
        if (inst_ctx == nullptr) {
            return;
        }
        JNIEnv* env = GetOrAttachJNIEnvironment(gVm, JNI_VERSION_1_6);

        auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(inst_ctx);
        datasource_instance->onStop(env, args);
    };

    params.on_destroy_cb = [](struct PerfettoDsImpl* ds_impl, void* user_arg,
                              void* inst_ctx) -> void {
        if (inst_ctx == nullptr) {
            return;
        }
        auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(inst_ctx);

        delete datasource_instance;
    };

    PerfettoDsRegister(&datasource->dataSource, datasource->dataSourceName.c_str(), params);

    if (raw_program != nullptr) {
        env->ReleaseByteArrayElements(proto_vm_program, raw_program, JNI_ABORT);
    }
}

jobject nativeGetPerfettoInstanceLocked(JNIEnv* /* env */, jclass /* clazz */, jlong dataSourcePtr,
                                        PerfettoDsInstanceIndex instance_idx) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(
            PerfettoDsImplGetInstanceLocked(datasource->dataSource.impl, instance_idx));

    if (datasource_instance == nullptr) {
        // datasource instance doesn't exist
        ALOG(LOG_WARN, LOG_TAG,
             "DS instance invalid!! nativeGetPerfettoInstanceLocked returning NULL");
        return nullptr;
    }

    return datasource_instance->GetJavaDataSourceInstance();
}

void nativeReleasePerfettoInstanceLocked(JNIEnv* /* env */, jclass /* clazz */, jlong dataSourcePtr,
                                         PerfettoDsInstanceIndex instance_idx) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    PerfettoDsImplReleaseInstanceLocked(datasource->dataSource.impl, instance_idx);
}

void nativeStopDonePerfettoInstanceLocked(JNIEnv* /* env */, jclass /* clazz */,
                                          jlong dataSourcePtr,
                                          PerfettoDsInstanceIndex instance_idx) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    auto* datasource_instance = static_cast<PerfettoDataSourceInstance*>(
            PerfettoDsImplGetInstanceLocked(datasource->dataSource.impl, instance_idx));
    datasource_instance->stopDone();
    PerfettoDsImplReleaseInstanceLocked(datasource->dataSource.impl, instance_idx);
}

bool nativePerfettoDsTraceIterateBegin(CRITICAL_JNI_PARAMS_COMMA jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return datasource->TraceIterateBegin();
}

bool nativePerfettoDsTraceIterateNext(CRITICAL_JNI_PARAMS_COMMA jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return datasource->TraceIterateNext();
}

void nativePerfettoDsTraceIterateBreak(CRITICAL_JNI_PARAMS_COMMA jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return datasource->TraceIterateBreak();
}

jint nativeGetPerfettoDsInstanceIndex(CRITICAL_JNI_PARAMS_COMMA jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return (jint)datasource->GetInstanceIndex();
}

jobject nativeGetCustomTls(JNIEnv* /* env */, jclass /* clazz */, jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return datasource->GetCustomTls();
}

void nativeSetCustomTls(JNIEnv* env, jclass /* clazz */, jlong dataSourcePtr, jobject tlsState) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    tlsState = env->NewGlobalRef(tlsState);
    return datasource->SetCustomTls(tlsState);
}

jobject nativeGetIncrementalState(JNIEnv* /* env */, jclass /* clazz */, jlong dataSourcePtr) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    return datasource->GetIncrementalState();
}

void nativeSetIncrementalState(JNIEnv* env, jclass /* clazz */, jlong dataSourcePtr,
                               jobject incrementalState) {
    sp<PerfettoDataSource> datasource = reinterpret_cast<PerfettoDataSource*>(dataSourcePtr);
    incrementalState = env->NewGlobalRef(incrementalState);
    return datasource->SetIncrementalState(incrementalState);
}

const JNINativeMethod gMethods[] = {
        /* name, signature, funcPtr */
        {"nativeCreate", "(Landroid/tracing/perfetto/DataSource;Ljava/lang/String;)J",
         (void*)nativeCreate},
        {"nativeFlushAll", "(J)V", (void*)nativeFlushAll},
        {"nativeGetFinalizer", "()J", (void*)nativeGetFinalizer},
        {"nativeRegisterDataSource", "(JIZZZ[B)V", (void*)nativeRegisterDataSource},
        {"nativeGetPerfettoInstanceLocked", "(JI)Landroid/tracing/perfetto/DataSourceInstance;",
         (void*)nativeGetPerfettoInstanceLocked},
        {"nativeReleasePerfettoInstanceLocked", "(JI)V",
         (void*)nativeReleasePerfettoInstanceLocked},
        {"nativeStopDonePerfettoInstanceLocked", "(JI)V",
         (void*)nativeStopDonePerfettoInstanceLocked},

        {"nativeWritePackets", "(J[[B)V", (void*)nativeWritePackets},

        // ----------- @CriticalNative  ----------------
        {"nativePerfettoDsTraceIterateBegin", "(J)Z", (void*)nativePerfettoDsTraceIterateBegin},
        {"nativePerfettoDsTraceIterateNext", "(J)Z", (void*)nativePerfettoDsTraceIterateNext},
        {"nativePerfettoDsTraceIterateBreak", "(J)V", (void*)nativePerfettoDsTraceIterateBreak},
        {"nativeGetPerfettoDsInstanceIndex", "(J)I", (void*)nativeGetPerfettoDsInstanceIndex}};

const JNINativeMethod gMethodsTracingContext[] = {
        /* name, signature, funcPtr */
        {"nativeGetCustomTls", "(J)Ljava/lang/Object;", (void*)nativeGetCustomTls},
        {"nativeGetIncrementalState", "(J)Ljava/lang/Object;", (void*)nativeGetIncrementalState},
        {"nativeSetCustomTls", "(JLjava/lang/Object;)V", (void*)nativeSetCustomTls},
        {"nativeSetIncrementalState", "(JLjava/lang/Object;)V", (void*)nativeSetIncrementalState},
};

int register_android_tracing_PerfettoDataSource(JNIEnv* env) {
    int res = jniRegisterNativeMethods(env, "android/tracing/perfetto/DataSource", gMethods,
                                       NELEM(gMethods));

    LOG_ALWAYS_FATAL_IF(res < 0, "Unable to register native methods.");

    res = jniRegisterNativeMethods(env, "android/tracing/perfetto/TracingContext",
                                   gMethodsTracingContext, NELEM(gMethodsTracingContext));

    LOG_ALWAYS_FATAL_IF(res < 0, "Unable to register native methods.");

    if (env->GetJavaVM(&gVm) != JNI_OK) {
        LOG_ALWAYS_FATAL("Failed to get JavaVM from JNIEnv: %p", env);
    }

    jclass clazz = env->FindClass("android/tracing/perfetto/DataSource");
    gPerfettoDataSourceClassInfo.clazz = MakeGlobalRefOrDie(env, clazz);
    gPerfettoDataSourceClassInfo.createInstance =
            env->GetMethodID(gPerfettoDataSourceClassInfo.clazz, "createInstance",
                             "([BI)Landroid/tracing/perfetto/DataSourceInstance;");
    gPerfettoDataSourceClassInfo.createTlsState =
            env->GetMethodID(gPerfettoDataSourceClassInfo.clazz, "createTlsState",
                             "(Landroid/tracing/perfetto/CreateTlsStateArgs;)Ljava/lang/Object;");
    gPerfettoDataSourceClassInfo.createIncrementalState =
            env->GetMethodID(gPerfettoDataSourceClassInfo.clazz, "createIncrementalState",
                             "(Landroid/tracing/perfetto/CreateIncrementalStateArgs;)Ljava/lang/"
                             "Object;");
    gPerfettoDataSourceClassInfo.onInstanceCreateFailed =
            env->GetMethodID(gPerfettoDataSourceClassInfo.clazz, "onInstanceCreateFailed",
                             "(ILjava/lang/String;)V");

    clazz = env->FindClass("android/tracing/perfetto/CreateTlsStateArgs");
    gCreateTlsStateArgsClassInfo.clazz = MakeGlobalRefOrDie(env, clazz);
    gCreateTlsStateArgsClassInfo.init =
            env->GetMethodID(gCreateTlsStateArgsClassInfo.clazz, "<init>",
                             "(Landroid/tracing/perfetto/DataSource;I)V");

    clazz = env->FindClass("android/tracing/perfetto/CreateIncrementalStateArgs");
    gCreateIncrementalStateArgsClassInfo.clazz = MakeGlobalRefOrDie(env, clazz);
    gCreateIncrementalStateArgsClassInfo.init =
            env->GetMethodID(gCreateIncrementalStateArgsClassInfo.clazz, "<init>",
                             "(Landroid/tracing/perfetto/DataSource;I)V");

    return 0;
}

} // namespace android
