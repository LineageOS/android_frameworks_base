/*
 * Copyright (C) 2026 The Android Open Source Project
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

// Host-only JNI bridge for perfetto's trace_processor C++ library.
// Provides basic Parse and ExecuteQuery functionality for Ravenwood.

#include <jni.h>

#include <cstdint>
#include <limits>
#include <memory>
#include <string>
#include <vector>

#include "perfetto/trace_processor/basic_types.h"
#include "perfetto/trace_processor/iterator.h"
#include "perfetto/trace_processor/trace_processor.h"

namespace {

using ::perfetto::trace_processor::Config;
using ::perfetto::trace_processor::Iterator;
using ::perfetto::trace_processor::SqlValue;
using ::perfetto::trace_processor::TraceProcessor;

template <typename T>
inline T* FromHandle(jlong handle) {
    return reinterpret_cast<T*>(static_cast<uintptr_t>(handle));
}

template <typename T>
inline jlong ToHandle(T* ptr) {
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(ptr));
}

void ThrowIllegalState(JNIEnv* env, const std::string& msg) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    env->ThrowNew(cls, msg.c_str());
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_android_ravenwood_perfetto_TraceProcessor_nativeCreate(JNIEnv* /*env*/, jclass /*clazz*/) {
    Config config;
    std::unique_ptr<TraceProcessor> tp = TraceProcessor::CreateInstance(config);
    return ToHandle(tp.release());
}

JNIEXPORT void JNICALL Java_com_android_ravenwood_perfetto_TraceProcessor_nativeDestroy(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    delete FromHandle<TraceProcessor>(handle);
}

JNIEXPORT void JNICALL Java_com_android_ravenwood_perfetto_TraceProcessor_nativeParse(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jbyteArray data) {
    TraceProcessor* tp = FromHandle<TraceProcessor>(handle);
    const jsize size = env->GetArrayLength(data);
    std::unique_ptr<uint8_t[]> buf(new uint8_t[static_cast<size_t>(size)]);
    env->GetByteArrayRegion(data, 0, size, reinterpret_cast<jbyte*>(buf.get()));
    perfetto::base::Status status = tp->Parse(std::move(buf), static_cast<size_t>(size));
    if (!status.ok()) {
        ThrowIllegalState(env, "TraceProcessor.parse: " + status.message());
    }
}

JNIEXPORT void JNICALL Java_com_android_ravenwood_perfetto_TraceProcessor_nativeNotifyEndOfFile(
        JNIEnv* env, jclass /*clazz*/, jlong handle) {
    TraceProcessor* tp = FromHandle<TraceProcessor>(handle);
    perfetto::base::Status status = tp->NotifyEndOfFile();
    if (!status.ok()) {
        ThrowIllegalState(env, "TraceProcessor.notifyEndOfFile: " + status.message());
    }
}

JNIEXPORT jlong JNICALL Java_com_android_ravenwood_perfetto_TraceProcessor_nativeExecuteQuery(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jstring sql) {
    TraceProcessor* tp = FromHandle<TraceProcessor>(handle);
    const char* sql_chars = env->GetStringUTFChars(sql, nullptr);
    Iterator it = tp->ExecuteQuery(std::string(sql_chars));
    env->ReleaseStringUTFChars(sql, sql_chars);
    return ToHandle(new Iterator(std::move(it)));
}

JNIEXPORT void JNICALL Java_com_android_ravenwood_perfetto_QueryResult_nativeDestroy(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    delete FromHandle<Iterator>(handle);
}

JNIEXPORT jboolean JNICALL Java_com_android_ravenwood_perfetto_QueryResult_nativeNext(
        JNIEnv* env, jclass /*clazz*/, jlong handle) {
    Iterator* it = FromHandle<Iterator>(handle);
    const bool has_row = it->Next();
    if (!has_row) {
        perfetto::base::Status status = it->Status();
        if (!status.ok()) {
            ThrowIllegalState(env, "QueryResult.next: " + status.message());
            return JNI_FALSE;
        }
    }
    return has_row ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_com_android_ravenwood_perfetto_QueryResult_nativeColumnCount(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    Iterator* it = FromHandle<Iterator>(handle);
    return static_cast<jint>(it->ColumnCount());
}

JNIEXPORT jstring JNICALL Java_com_android_ravenwood_perfetto_QueryResult_nativeColumnName(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jint col) {
    Iterator* it = FromHandle<Iterator>(handle);
    return env->NewStringUTF(it->GetColumnName(static_cast<uint32_t>(col)).c_str());
}

// Maps SqlValue to Java objects: null, Long, Double, String, or byte[].
JNIEXPORT jobject JNICALL Java_com_android_ravenwood_perfetto_QueryResult_nativeGet(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jint col) {
    Iterator* it = FromHandle<Iterator>(handle);
    SqlValue v = it->Get(static_cast<uint32_t>(col));
    switch (v.type) {
        case SqlValue::kNull:
            return nullptr;
        case SqlValue::kLong: {
            jclass cls = env->FindClass("java/lang/Long");
            jmethodID ctor = env->GetMethodID(cls, "<init>", "(J)V");
            return env->NewObject(cls, ctor, static_cast<jlong>(v.long_value));
        }
        case SqlValue::kDouble: {
            jclass cls = env->FindClass("java/lang/Double");
            jmethodID ctor = env->GetMethodID(cls, "<init>", "(D)V");
            return env->NewObject(cls, ctor, v.double_value);
        }
        case SqlValue::kString:
            return env->NewStringUTF(v.string_value);
        case SqlValue::kBytes: {
            if (v.bytes_count > static_cast<size_t>(std::numeric_limits<jint>::max())) {
                ThrowIllegalState(env, "QueryResult.nativeGet: byte array too large");
                return nullptr;
            }
            jsize size = static_cast<jsize>(v.bytes_count);
            jbyteArray arr = env->NewByteArray(size);
            if (arr != nullptr) {
                env->SetByteArrayRegion(arr, 0, size,
                                        reinterpret_cast<const jbyte*>(v.bytes_value));
            }
            return arr;
        }
    }
    return nullptr;
}

} // extern "C"
