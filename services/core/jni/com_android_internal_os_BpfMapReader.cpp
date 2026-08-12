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

#define LOG_TAG "BpfMapReader"

#include <BpfSyscallWrappers.h>
#include <android-base/unique_fd.h>
#include <android_os_Parcel.h>
#include <binder/Parcel.h>
#include <bpf_telemetry.h>
#include <linux/bpf.h>
#include <log/log.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedUtfChars.h>

#include <string_view>
#include <vector>

#include "BpfMapReader.h"

namespace android {

using namespace android::base;
using namespace android::bpf;

namespace {

using bucket_t = std::remove_reference_t<decltype(accumulator_value::counts[0])>;

static bool parcelizeBpfMapBatch(const borrowed_fd& map_fd, uint32_t key_size, uint32_t value_size,
                                 Parcel* out_parcel, BpfMapKeyType keyType, uint32_t max_entries) {
    if (keyType == BpfMapKeyType::INFER) {
        if (max_entries == 1) {
            keyType = BpfMapKeyType::NO_KEY;
        } else if (key_size == 4) {
            keyType = BpfMapKeyType::INT32;
        } else if (key_size == 8) {
            keyType = BpfMapKeyType::INT64;
        } else {
            keyType = BpfMapKeyType::STRING;
        }
    }

    constexpr uint32_t kMaxMapElementSize = 65536;
    if (key_size == 0 || key_size > kMaxMapElementSize || value_size == 0 ||
        value_size > kMaxMapElementSize || (value_size % sizeof(bucket_t)) != 0) {
        ALOGE("Invalid BPF map key/value size: key_size=%u, value_size=%u (must be non-zero <= %u "
              "and value a multiple of %zu)",
              key_size, value_size, kMaxMapElementSize, sizeof(bucket_t));
        return false;
    }
    uint32_t num_buckets = value_size / sizeof(bucket_t);

    constexpr size_t kBatchSize = 64;
    std::vector<uint8_t> keys_buf(kBatchSize * static_cast<size_t>(key_size));
    std::vector<bucket_t> values_buf((kBatchSize * static_cast<size_t>(value_size)) /
                                     sizeof(bucket_t));
    std::vector<uint8_t> batch_token_buf(key_size, 0);

    uint32_t total_count = 0;
    int32_t count_pos = out_parcel->dataPosition();
    if (out_parcel->writeInt32(0) != OK) {
        ALOGE("Failed to write initial entry count placeholder to Parcel");
        return false;
    }
    if (out_parcel->writeInt32(num_buckets) != OK) return false;
    if (out_parcel->writeInt32(static_cast<int32_t>(keyType)) != OK) return false;

    int res;
    bool first_batch = true;
    do {
        uint32_t count = kBatchSize;
        res = batchLookup(map_fd, first_batch ? nullptr : batch_token_buf.data(),
                          batch_token_buf.data(), keys_buf.data(), values_buf.data(), &count);

        if (res < 0 && errno != ENOENT) {
            ALOGE("BPF_MAP_LOOKUP_BATCH failed: %s", strerror(errno));
            return false;
        }

        for (uint32_t i = 0; i < count; i++) {
            const uint8_t* key_ptr = keys_buf.data() + (i * key_size);
            const uint8_t* val_ptr =
                    reinterpret_cast<const uint8_t*>(values_buf.data()) + (i * value_size);

            switch (keyType) {
                case BpfMapKeyType::NO_KEY:
                    // Single system-wide metric: no key written to parcel.
                    break;
                case BpfMapKeyType::INT32: {
                    int32_t key32;
                    memcpy(&key32, key_ptr, sizeof(key32));
                    if (out_parcel->writeInt32(key32) != OK) return false;
                    break;
                }
                case BpfMapKeyType::INT64: {
                    int64_t key64;
                    memcpy(&key64, key_ptr, sizeof(key64));
                    if (out_parcel->writeInt64(key64) != OK) return false;
                    break;
                }
                case BpfMapKeyType::STRING: {
                    const char* key_str = reinterpret_cast<const char*>(key_ptr);
                    size_t len = strnlen(key_str, key_size);
                    if (out_parcel->writeUtf8AsUtf16(std::string_view(key_str, len)) != OK)
                        return false;
                    break;
                }
                default:
                    break;
            }

            // Reinterpret values_buf directly as bucket_t* without per-entry memcpy.
            // This is safe and C++ alignment-compliant because:
            // 1) values_buf is backed by std::vector<bucket_t>, guaranteeing 8-byte base alignment.
            // 2) val_size is validated above to be a multiple of sizeof(bucket_t), so every
            //    entry at index (i * val_size) is naturally aligned.
            // 3) BPF map values from BPF_MAP_LOOKUP_BATCH are laid out contiguously in memory.
            const bucket_t* bucket_ptr = reinterpret_cast<const bucket_t*>(val_ptr);
            if (out_parcel->write(bucket_ptr, num_buckets * sizeof(bucket_t)) != OK) return false;

            total_count++;
        }
        first_batch = false;
    } while (res >= 0 || errno != ENOENT);

    int32_t end_pos = out_parcel->dataPosition();
    out_parcel->setDataPosition(count_pos);
    out_parcel->writeInt32(total_count);
    out_parcel->setDataPosition(end_pos);

    return true;
}

} // namespace

/**
 * Provides a pure C++ interface to retrieve and batch-read pinned eBPF maps without
 * requiring a JNIEnv context or Java object instances. Used directly by native unit
 * tests and wrapped by nativePullBpfMap() for Java access.
 */
bool pullBpfMapDirect(const char* path, Parcel* outParcel, BpfMapKeyType keyType) {
    if (!path || !outParcel) return false;

    unique_fd map_fd(mapRetrieveRO(path));
    if (!map_fd.ok()) {
        ALOGE("Failed to retrieve BPF map RO at %s: %s", path, strerror(errno));
        return false;
    }

    int key_size = bpfGetFdKeySize(map_fd);
    int value_size = bpfGetFdValueSize(map_fd);
    int max_entries = bpfGetFdMaxEntries(map_fd);
    if (key_size <= 0 || value_size <= 0 || max_entries <= 0) {
        ALOGE("Failed to get bpf map metadata for %s", path);
        return false;
    }

    return parcelizeBpfMapBatch(map_fd, key_size, value_size, outParcel, keyType, max_entries);
}

namespace {

static jboolean nativePullBpfMap(JNIEnv* env, jclass, jstring jPath, jobject jParcel) {
    if (!jPath || !jParcel) return JNI_FALSE;

    ScopedUtfChars path(env, jPath);
    if (!path.c_str()) return JNI_FALSE;

    Parcel* parcel = parcelForJavaObject(env, jParcel);
    if (!parcel) return JNI_FALSE;

    return pullBpfMapDirect(path.c_str(), parcel, BpfMapKeyType::INFER) ? JNI_TRUE : JNI_FALSE;
}

static const JNINativeMethod gMethods[] = {
        {"nativePullBpfMap", "(Ljava/lang/String;Landroid/os/Parcel;)Z",
         reinterpret_cast<void*>(nativePullBpfMap)},
};

} // namespace

int register_com_android_internal_os_BpfMapReader(JNIEnv* env) {
    return jniRegisterNativeMethods(env, "com/android/internal/os/BpfMapReader", gMethods,
                                    NELEM(gMethods));
}

} // namespace android
