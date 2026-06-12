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

#define LOG_TAG "ContentCaptureNative"
#include <jni.h>
#include <linux/futex.h>
#include <log/log.h>
#include <nativehelper/JNIHelp.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <atomic>
#include <cerrno>
#include <cstring> // For strerror
#include <limits>

#include "core_jni_helpers.h"

namespace android {

// Helper for futex syscall.
static long futex(int* uaddr, int futex_op, int val, const struct timespec* timeout, int* uaddr2,
                  int val3) {
    return syscall(SYS_futex, uaddr, futex_op, val, timeout, uaddr2, val3);
}

static jlong nativeGetDirectBufferAddress(JNIEnv* env, jclass thiz, jobject byteBuffer) {
    if (byteBuffer == nullptr) return 0;
    return reinterpret_cast<jlong>(env->GetDirectBufferAddress(byteBuffer));
}

// Get the address of the futex integer within the direct ByteBuffer
static int* GetFutexAddrFromLong(jlong address, jint offset) {
    return reinterpret_cast<int*>(static_cast<char*>(reinterpret_cast<void*>(address)) + offset);
}

static void nativeLock(JNIEnv* env, jclass clazz, jlong address, jint offset) {
    if (address == 0) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "address must not be zero");
        return;
    }
    if (offset < 0) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "offset must not be negative");
        return;
    }
    if ((address + offset) % 4 != 0) {
        jniThrowException(env, "java/lang/IllegalArgumentException",
                          "address + offset must be 4-byte aligned");
        return;
    }

    int* futex_addr = GetFutexAddrFromLong(address, offset);
    std::atomic_ref<int> lock_ref(*futex_addr);

    int expected = 0;
    while (!lock_ref.compare_exchange_strong(expected, 1, std::memory_order_acquire,
                                             std::memory_order_relaxed)) {
        expected = 0;
        long res = futex(futex_addr, FUTEX_WAIT, 1, nullptr, nullptr, 0);
        if (res == -1 && errno != EAGAIN && errno != EINTR) {
            ALOGE("nativeLock: FUTEX_WAIT failed: %s", strerror(errno));
            jniThrowException(env, "java/lang/IllegalStateException", "FUTEX_WAIT failed");
            return;
        }
    }
}

static void nativeUnlock(jlong address, jint offset) {
    int* futex_addr = GetFutexAddrFromLong(address, offset);
    std::atomic_ref<int> lock_ref(*futex_addr);

    lock_ref.store(0, std::memory_order_release);

    long res = futex(futex_addr, FUTEX_WAKE, 1, nullptr, nullptr, 0);
    if (res == -1) {
        ALOGE("nativeUnlock: FUTEX_WAKE failed: %s", strerror(errno));
    }
}

static jboolean nativeTryLock(jlong address, jint offset) {
    int* futex_addr = GetFutexAddrFromLong(address, offset);
    std::atomic_ref<int> lock_ref(*futex_addr);

    int expected = 0;
    if (lock_ref.compare_exchange_strong(expected, 1, std::memory_order_acquire,
                                         std::memory_order_relaxed)) {
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

static jint nativeWriteCharsToBuffer(JNIEnv* env, jclass thiz, jlong address, jint offset,
                                     jint capacity, jstring text, jint textLength) {
    if (address == 0) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "address must not be zero");
        return -1;
    }
    if (offset < 0 || capacity < 0 || textLength < 0) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "Invalid negative arguments");
        return -1;
    }
    if (text == nullptr) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "text is null");
        return 0;
    }
    if (textLength > std::numeric_limits<jint>::max() / static_cast<jint>(sizeof(jchar))) {
        jniThrowException(env, "java/lang/IllegalArgumentException",
                          "String length overflows byte size");
        return -1;
    }

    void* directBuf = reinterpret_cast<void*>(address);
    jsize sizeBytes = textLength * sizeof(jchar);

    if (offset > capacity || sizeBytes > capacity - offset) {
        jniThrowException(env, "java/lang/IndexOutOfBoundsException", "Not enough space in buffer");
        return -1;
    }

    jchar* bufferAddr = reinterpret_cast<jchar*>(static_cast<char*>(directBuf) + offset);
    env->GetStringRegion(text, 0, textLength, bufferAddr);

    if (env->ExceptionCheck()) {
        ALOGE("nativeWriteCharsToBuffer: GetStringRegion failed");
        return -1;
    }

    return sizeBytes;
}

static void nativeMemcpy(jlong destAddress, jlong srcAddress, jint length) {
    void* destBuf = reinterpret_cast<void*>(destAddress);
    void* srcBuf = reinterpret_cast<void*>(srcAddress);
    std::memmove(destBuf, srcBuf, length);
}

static const JNINativeMethod gMethods[] = {
        {"nativeLock", "(JI)V", (void*)nativeLock},
        {"nativeUnlock", "(JI)V", (void*)nativeUnlock},
        {"nativeTryLock", "(JI)Z", (void*)nativeTryLock},
        {"nativeGetDirectBufferAddress", "(Ljava/nio/ByteBuffer;)J",
         (void*)nativeGetDirectBufferAddress},
        {"nativeWriteCharsToBuffer", "(JIILjava/lang/String;I)I", (void*)nativeWriteCharsToBuffer},
        {"nativeMemcpy", "(JJI)V", (void*)nativeMemcpy},
};

int register_android_view_contentcapture_ContentCaptureNativeHelpers(JNIEnv* env) {
    return RegisterMethodsOrDie(env, "android/view/contentcapture/ContentCaptureNativeHelpers",
                                gMethods, NELEM(gMethods));
}

} // namespace android
