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

#define LOG_TAG "AiSealOdimTestServiceJni"

#include <android/hardware_buffer.h>
#include <android/hardware_buffer_jni.h>
#include <cutils/native_handle.h>
#include <jni.h>
#include <log/log.h>
#include <stddef.h>
#include <string.h>
#include <unistd.h>
#include <vndk/hardware_buffer.h>

extern "C" JNIEXPORT jobject JNICALL
Java_android_aiseal_tests_odim_AiSealOdimTestService_extractHardwareBufferFd(
        JNIEnv* env, jclass, jobject hardwareBuffer) {
    AHardwareBuffer* buffer = AHardwareBuffer_fromHardwareBuffer(env, hardwareBuffer);
    if (!buffer) {
        ALOGE("Failed to get AHardwareBuffer from jobject");
        return nullptr;
    }

    const native_handle_t* handle = AHardwareBuffer_getNativeHandle(buffer);
    if (!handle || handle->numFds <= 0) {
        ALOGE("Native handle is invalid or has no file descriptors");
        return nullptr;
    }

    jclass pfdClass = env->FindClass("android/os/ParcelFileDescriptor");
    if (!pfdClass) {
        ALOGE("Failed to find ParcelFileDescriptor class");
        return nullptr;
    }

    jmethodID fromFdMethod =
            env->GetStaticMethodID(pfdClass, "fromFd", "(I)Landroid/os/ParcelFileDescriptor;");
    if (!fromFdMethod) {
        ALOGE("Failed to find ParcelFileDescriptor.fromFd method");
        return nullptr;
    }

    return env->CallStaticObjectMethod(pfdClass, fromFdMethod, handle->data[0]);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_android_aiseal_tests_odim_AiSealOdimTestService_writeHardwareBuffer(JNIEnv* env, jclass,
                                                                         jobject hardwareBuffer,
                                                                         jobject byteBuffer) {
    AHardwareBuffer* buffer = AHardwareBuffer_fromHardwareBuffer(env, hardwareBuffer);
    if (!buffer) {
        ALOGE("Failed to get AHardwareBuffer from jobject");
        return JNI_FALSE;
    }

    void* src_addr = env->GetDirectBufferAddress(byteBuffer);
    if (!src_addr) {
        ALOGE("ByteBuffer is not a direct buffer");
        return JNI_FALSE;
    }

    jlong capacity = env->GetDirectBufferCapacity(byteBuffer);
    if (capacity < 0) {
        ALOGE("Failed to get ByteBuffer capacity");
        return JNI_FALSE;
    }
    size_t size = static_cast<size_t>(capacity);

    AHardwareBuffer_Desc desc;
    AHardwareBuffer_describe(buffer, &desc);

    if (desc.format != AHARDWAREBUFFER_FORMAT_BLOB) {
        ALOGE("Buffer format is not BLOB (got %d)", desc.format);
        return JNI_FALSE;
    }

    if (desc.width < size) {
        ALOGE("HardwareBuffer size (%d) is smaller than ByteBuffer size (%zu)", desc.width, size);
        return JNI_FALSE;
    }

    void* dest_addr = nullptr;
    int result = AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr,
                                      &dest_addr);
    if (result != 0) {
        ALOGE("Failed to lock AHardwareBuffer: %d", result);
        return JNI_FALSE;
    }

    memcpy(dest_addr, src_addr, size);

    result = AHardwareBuffer_unlock(buffer, nullptr);
    if (result != 0) {
        ALOGE("Failed to unlock AHardwareBuffer: %d", result);
        return JNI_FALSE;
    }

    return JNI_TRUE;
}
