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

#define LOG_TAG "AudioRoutingCache-JNI"

#include <android_media_AudioAttributes.h>
#include <android_media_AudioDeviceAttributes.h>
#include <jni.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedLocalRef.h>
#include <unistd.h>
#include <utils/Log.h>

#include <algorithm>
#include <mutex>
#include <vector>

#include "AudioRoutingCache.h"
#include "core_jni_helpers.h"

extern int register_android_media_AudioAttributes(JNIEnv* env);
extern int register_android_media_AudioDeviceAttributes(JNIEnv* env);

namespace android {

struct AudioRoutingCacheFields {
    jclass mapClass;
    jmethodID mapPut;
    jclass arrayListClass;
    jmethodID arrayListInit;
    jmethodID arrayListAdd;
};

static const AudioRoutingCacheFields& getAudioRoutingCacheFields(JNIEnv* env) {
    static const AudioRoutingCacheFields fields = [&]() {
        AudioRoutingCacheFields res;
        jclass mapClass = FindClassOrDie(env, "java/util/Map");
        res.mapClass = MakeGlobalRefOrDie(env, mapClass);
        res.mapPut = GetMethodIDOrDie(env, mapClass, "put",
                                      "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");

        jclass arrayListClass = FindClassOrDie(env, "java/util/ArrayList");
        res.arrayListClass = MakeGlobalRefOrDie(env, arrayListClass);
        res.arrayListInit = GetMethodIDOrDie(env, arrayListClass, "<init>", "(I)V");
        res.arrayListAdd = GetMethodIDOrDie(env, arrayListClass, "add", "(Ljava/lang/Object;)Z");

        register_android_media_AudioAttributes(env);
        register_android_media_AudioDeviceAttributes(env);
        return res;
    }();
    return fields;
}

static inline bool clearPendingException(JNIEnv* env, const char* operation = nullptr) {
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        if (operation != nullptr) {
            ALOGW("%s: Pending Java exception cleared during %s", __func__, operation);
        }
        return true;
    }
    return false;
}

static jlong JNICALL com_android_server_audio_AudioRoutingCache_nativeGetSequenceNumber(
        JNIEnv* env, jclass /*clazz*/, jobject byteBuffer, jboolean forVolume) {
    if (byteBuffer == nullptr ||
        env->GetDirectBufferCapacity(byteBuffer) <
                static_cast<jlong>(sizeof(AudioRoutingStateQueueLayout))) {
        ALOGE("%s: Buffer capacity is smaller than required layout size %zu", __func__,
              sizeof(AudioRoutingStateQueueLayout));
        return -1;
    }
    auto* layout = reinterpret_cast<AudioRoutingStateQueueLayout*>(
            env->GetDirectBufferAddress(byteBuffer));
    if (layout == nullptr) {
        return -1;
    }
    auto* queue = forVolume ? &layout->queueForVolume : &layout->queue;
    const SequenceLock& lock = queue->getActiveData().sequenceLock;
    return static_cast<jlong>(lock.read_begin());
}

static jlong JNICALL com_android_server_audio_AudioRoutingCache_nativeGetAttributeDeviceMapping(
        JNIEnv* env, jobject thiz, jobject byteBuffer, jboolean forVolume, jobject destMap) {
    if (byteBuffer == nullptr || destMap == nullptr ||
        env->GetDirectBufferCapacity(byteBuffer) <
                static_cast<jlong>(sizeof(AudioRoutingStateQueueLayout))) {
        ALOGE("%s: Buffer capacity is smaller than required layout size %zu or null args", __func__,
              sizeof(AudioRoutingStateQueueLayout));
        return -1;
    }
    auto* layout = reinterpret_cast<AudioRoutingStateQueueLayout*>(
            env->GetDirectBufferAddress(byteBuffer));
    if (layout == nullptr) {
        return -1;
    }
    auto* queue = forVolume ? &layout->queueForVolume : &layout->queue;

    uint64_t finalSeq;
    auto aaCache = queue->read(&finalSeq);
    if (!aaCache.has_value()) {
        return -1;
    }

    const auto& fields = getAudioRoutingCacheFields(env);
    constexpr jint kLocalFrameCapacity = 2 + kMaxDevicesPerAttribute;

    for (const auto& entry : aaCache.value()) {
        if (env->PushLocalFrame(kLocalFrameCapacity) < 0) {
            ALOGW("%s: Failed to push local frame with capacity %d", __func__, kLocalFrameCapacity);
            clearPendingException(env, "PushLocalFrame");
            continue;
        }

        // Create AudioAttributes
        jobject jAttr = nullptr;
        jint status = JNIAudioAttributeHelper::nativeToJava(env, &jAttr, entry.attr);
        bool hasEx = clearPendingException(env, "nativeToJava");
        if (status != 0 || jAttr == nullptr || hasEx) {
            env->PopLocalFrame(nullptr);
            continue;
        }

        // Create ArrayList<AudioDeviceAttributes>
        if (entry.numDevices > kMaxDevicesPerAttribute) {
            ALOGW("%s: numDevices %u exceeds max %u", __func__, entry.numDevices,
                  kMaxDevicesPerAttribute);
        }
        uint32_t numDevices = std::min(entry.numDevices, kMaxDevicesPerAttribute);
        jobject jDevices = env->NewObject(fields.arrayListClass, fields.arrayListInit,
                                          static_cast<jint>(numDevices));
        if (jDevices == nullptr || clearPendingException(env, "ArrayList::<init>")) {
            env->PopLocalFrame(nullptr);
            continue;
        }

        for (uint32_t d = 0; d < numDevices; d++) {
            size_t addrLen = strnlen(entry.deviceAddresses[d], kMaxDevicesAddressLen);
            std::string addressStr(entry.deviceAddresses[d], addrLen);
            AudioDeviceTypeAddr devTypeAddr(static_cast<audio_devices_t>(entry.deviceTypes[d]),
                                            addressStr);
            jobject jDevice = nullptr;
            jint devStatus = createAudioDeviceAttributesFromNative(env, &jDevice, &devTypeAddr);
            bool devEx = clearPendingException(env, "createAudioDeviceAttributes");
            if (devStatus == 0 && jDevice != nullptr && !devEx) {
                env->CallBooleanMethod(jDevices, fields.arrayListAdd, jDevice);
                clearPendingException(env, "ArrayList::add");
            }
        }

        env->CallObjectMethod(destMap, fields.mapPut, jAttr, jDevices);
        clearPendingException(env, "Map::put");

        env->PopLocalFrame(nullptr);
    }

    return static_cast<jlong>(finalSeq);
}

static const JNINativeMethod gMethods[] = {
        {"nativeGetSequenceNumber", "(Ljava/nio/ByteBuffer;Z)J",
         (void*)com_android_server_audio_AudioRoutingCache_nativeGetSequenceNumber},
        {"nativeGetAttributeDeviceMapping", "(Ljava/nio/ByteBuffer;ZLjava/util/Map;)J",
         (void*)com_android_server_audio_AudioRoutingCache_nativeGetAttributeDeviceMapping},
};

int register_com_android_server_audio_AudioRoutingCache(JNIEnv* env) {
    return RegisterMethodsOrDie(env, "com/android/server/audio/AudioRoutingCache", gMethods,
                                NELEM(gMethods));
}

} // namespace android
