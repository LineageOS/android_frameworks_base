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

#include <BpfSyscallWrappers.h>
#include <android-base/unique_fd.h>
#include <binder/Parcel.h>
#include <bpf_telemetry.h>
#include <android_bpfprogs_flags.h>
#include <gtest/gtest.h>
#include <linux/bpf.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstring>
#include <vector>

#include "BpfMapReader.h"

namespace android {

using namespace android::base;
using namespace android::bpf;

namespace {

class BpfMapReaderTest : public ::testing::Test {
protected:
    void SetUp() override {
        static std::atomic<uint32_t> sSeq{0};
        char tempPath[128];
        snprintf(tempPath, sizeof(tempPath), "/sys/fs/bpf/test_bpf_map_reader_%d_%u", getpid(),
                 sSeq.fetch_add(1));
        mTestMapPath = tempPath;
    }

    void TearDown() override {
        if (mMapFd.get() >= 0) {
            mMapFd.reset();
        }
        if (!mTestMapPath.empty()) {
            unlink(mTestMapPath.c_str());
        }
    }

    void createMap(uint32_t key_size, uint32_t value_size, uint32_t max_entries = 16) {
        int map_fd = bpf::createMap(BPF_MAP_TYPE_HASH, key_size, value_size, max_entries, 0);
        ASSERT_GE(map_fd, 0) << "createMap failed: " << strerror(errno);
        mMapFd.reset(map_fd);

        ASSERT_EQ(bpfFdPin(mMapFd, mTestMapPath.c_str()), 0)
                << "bpfFdPin failed: " << strerror(errno);
    }

    void insertRawEntry(const void* key, const void* value) {
        ASSERT_EQ(writeToMapEntry(mMapFd, key, value, BPF_ANY), 0)
                << "writeToMapEntry failed: " << strerror(errno);
    }

    int pullMapAndGetTotalEntries(Parcel* parcel, uint32_t expected_num_buckets = 0,
                                  BpfMapKeyType keyType = BpfMapKeyType::INFER) {
        bool result = pullBpfMapDirect(mTestMapPath.c_str(), parcel, keyType);
        EXPECT_TRUE(result);
        if (!result) return -1;

        parcel->setDataPosition(0);
        int total_entries = parcel->readInt32();
        uint32_t parsed_num_buckets = parcel->readUint32();
        int parsed_key_type = parcel->readInt32();
        (void)parsed_key_type;
        if (expected_num_buckets > 0) {
            EXPECT_EQ(parsed_num_buckets, expected_num_buckets);
        }
        return total_entries;
    }

    void verifyParcelBuckets(Parcel* parcel, uint32_t expected_num_buckets,
                             const uint32_t* expected_buckets) {
        for (uint32_t b = 0; b < expected_num_buckets; b++) {
            uint32_t val = parcel->readUint32();
            EXPECT_EQ(val, expected_buckets[b]) << "Mismatch at bucket index " << b;
        }
    }

    void verifyParcelEntry32(Parcel* parcel, uint32_t expected_key,
                             const uint32_t* expected_buckets, uint32_t num_buckets) {
        EXPECT_EQ(parcel->readUint32(), expected_key);
        verifyParcelBuckets(parcel, num_buckets, expected_buckets);
    }

    void verifyParcelEntry64(Parcel* parcel, uint64_t expected_key,
                             const uint32_t* expected_buckets, uint32_t num_buckets) {
        EXPECT_EQ(parcel->readUint64(), expected_key);
        verifyParcelBuckets(parcel, num_buckets, expected_buckets);
    }

    void verifyParcelEntryString(Parcel* parcel, const std::string& expected_key,
                                 const uint32_t* expected_buckets, uint32_t num_buckets) {
        String16 read_key = parcel->readString16();
        EXPECT_EQ(String8(read_key).c_str(), expected_key);
        verifyParcelBuckets(parcel, num_buckets, expected_buckets);
    }

    std::string mTestMapPath;
    base::unique_fd mMapFd;
};

// Parameterized test for integer key maps (32-bit and 64-bit keys)
class BpfMapReaderIntegerKeyTest : public BpfMapReaderTest,
                                   public ::testing::WithParamInterface<uint32_t> {};

TEST_P(BpfMapReaderIntegerKeyTest, PullsIntegerKeyMap) {
    uint32_t key_size = GetParam();
    constexpr uint32_t val_size = 128;
    constexpr uint32_t max_entries = 16;
    createMap(key_size, val_size, max_entries);

    constexpr uint32_t num_buckets = val_size / sizeof(uint32_t);
    uint32_t expected_buckets[num_buckets] = {};
    expected_buckets[0] = 500;
    expected_buckets[15] = 1200;
    expected_buckets[31] = 9999;

    if (key_size == 4) {
        uint32_t key = 42;
        insertRawEntry(&key, expected_buckets);
        Parcel parcel;
        EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, 0, BpfMapKeyType::INT32), 1);
        verifyParcelEntry32(&parcel, key, expected_buckets, num_buckets);
    } else {
        uint64_t key = 0x123456789ABCDEF0ULL;
        insertRawEntry(&key, expected_buckets);
        Parcel parcel;
        EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, 0, BpfMapKeyType::INT64), 1);
        verifyParcelEntry64(&parcel, key, expected_buckets, num_buckets);
    }
}

INSTANTIATE_TEST_SUITE_P(KeySizes, BpfMapReaderIntegerKeyTest, ::testing::Values(4, 8));

TEST_F(BpfMapReaderTest, PullsEmptyMap) {
    constexpr uint32_t key_size = 4;
    constexpr uint32_t val_size = 128;
    constexpr uint32_t max_entries = 16;
    createMap(key_size, val_size, max_entries);

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel), 0);
}

TEST_F(BpfMapReaderTest, PullsLargeValueBuckets) {
    constexpr uint32_t key_size = 4;
    constexpr uint32_t val_size = 1024; // 256 buckets
    constexpr uint32_t max_entries = 16;
    createMap(key_size, val_size, max_entries);

    uint32_t key = 99;
    constexpr uint32_t num_buckets = val_size / sizeof(uint32_t);
    uint32_t expected_buckets[num_buckets] = {};
    for (uint32_t i = 0; i < num_buckets; i++) {
        expected_buckets[i] = i * 1111U;
    }
    insertRawEntry(&key, expected_buckets);

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel), 1);
    verifyParcelEntry32(&parcel, key, expected_buckets, num_buckets);
}

TEST_F(BpfMapReaderTest, FailsForNonExistentMapPath) {
    Parcel parcel;
    EXPECT_FALSE(pullBpfMapDirect("/sys/fs/bpf/non_existent_map_12345", &parcel));
}

struct AccumulatorValue {
    uint32_t buckets[8];
};

TEST_F(BpfMapReaderTest, PullsNoKeyMap) {
    constexpr uint32_t key_size = 4;
    constexpr uint32_t val_size = 128; // 32 buckets
    constexpr uint32_t max_entries = 1; // 1-entry map -> inferred NO_KEY
    createMap(key_size, val_size, max_entries);

    uint32_t key = 1;
    constexpr uint32_t num_buckets = val_size / sizeof(uint32_t);
    uint32_t expected_buckets[num_buckets] = {};
    expected_buckets[0] = 42;
    expected_buckets[5] = 99;
    insertRawEntry(&key, expected_buckets);

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, num_buckets), 1);
    verifyParcelBuckets(&parcel, num_buckets, expected_buckets);
}

TEST_F(BpfMapReaderTest, PullsStructValueMap) {
    createMap(4, sizeof(AccumulatorValue), 16);
    uint32_t key = 88;
    AccumulatorValue val = {};
    for (size_t i = 0; i < 8; i++) {
        val.buckets[i] = (i + 1) * 100;
    }
    insertRawEntry(&key, &val);

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, 8), 1);
    verifyParcelEntry32(&parcel, 88, val.buckets, 8);
}

TEST_F(BpfMapReaderTest, FailsForInvalidValueSize) {
    createMap(4, 10, 16); // 10 bytes is not a multiple of 4
    uint32_t key = 1;
    uint8_t val[10] = {};
    insertRawEntry(&key, val);

    Parcel parcel;
    EXPECT_FALSE(pullBpfMapDirect(mTestMapPath.c_str(), &parcel));
}

TEST_F(BpfMapReaderTest, PullsBatchEntries) {
    using KeyType = char[32];
    using ValType = uint32_t[4];

    createMap(sizeof(KeyType), sizeof(ValType), 32);

    std::map<std::string, std::vector<uint32_t>> expected_entries;
    for (uint32_t i = 0; i < 20; i++) {
        char key[32] = {};
        snprintf(key, sizeof(key), "metric_stream_%u", i);
        std::vector<uint32_t> buckets = {i * 10, i * 20, i * 30, i * 40};
        insertRawEntry(key, buckets.data());
        expected_entries[key] = buckets;
    }

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, 0, BpfMapKeyType::STRING), 20);

    for (uint32_t i = 0; i < 20; i++) {
        String16 read_key = parcel.readString16();
        std::string key_str = String8(read_key).c_str();

        auto it = expected_entries.find(key_str);
        ASSERT_NE(it, expected_entries.end()) << "Unexpected key read from parcel: " << key_str;

        verifyParcelBuckets(&parcel, 4, it->second.data());
        expected_entries.erase(it);
    }
    EXPECT_TRUE(expected_entries.empty());
}

struct StringKeyTestCase {
    std::string test_name;
    std::vector<uint8_t> raw_key_bytes;
    std::string expected_key_str;
};

class BpfMapReaderStringKeyTest : public BpfMapReaderTest,
                                  public ::testing::WithParamInterface<StringKeyTestCase> {};

TEST_P(BpfMapReaderStringKeyTest, TrimsAndFormatsStringKeys) {
    const auto& param = GetParam();
    using KeyType = char[16];
    using ValType = uint32_t[2];

    createMap(sizeof(KeyType), sizeof(ValType), 16);

    char key[16] = {};
    memcpy(key, param.raw_key_bytes.data(), std::min(sizeof(key), param.raw_key_bytes.size()));

    uint32_t expected_buckets[2] = {777, 888};
    insertRawEntry(key, expected_buckets);

    Parcel parcel;
    EXPECT_EQ(pullMapAndGetTotalEntries(&parcel, 0, BpfMapKeyType::STRING), 1);
    verifyParcelEntryString(&parcel, param.expected_key_str, expected_buckets, 2);
}

INSTANTIATE_TEST_SUITE_P(StringKeyFormats, BpfMapReaderStringKeyTest,
                         ::testing::Values(
                                 StringKeyTestCase{
                                         .test_name = "NullTerminatedShort",
                                         .raw_key_bytes = {'s', 'h', 'o', 'r', 't', '\0', 0xFF,
                                                           0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF,
                                                           0xFF, 0xFF},
                                         .expected_key_str = "short",
                                 },
                                 StringKeyTestCase{
                                         .test_name = "FullLengthNonNullTerminated",
                                         .raw_key_bytes = {'1', '2', '3', '4', '5', '6', '7', '8',
                                                           '9', '0', '1', '2', '3', '4', '5', '6'},
                                         .expected_key_str = "1234567890123456",
                                 }));

class BpfMapReaderLiveKernelTest : public BpfMapReaderTest,
                                   public ::testing::WithParamInterface<const char*> {};

TEST_P(BpfMapReaderLiveKernelTest, PullsLiveKernelMap) {
    if (!android::bpfprogs::flags::load_kernel_telemetry_bpf()) {
        GTEST_SKIP() << "load_kernel_telemetry_bpf flag is disabled";
    }
    Parcel parcel;
    EXPECT_TRUE(pullBpfMapDirect(GetParam(), &parcel));
}

TEST_P(BpfMapReaderLiveKernelTest, PullsAndVerifiesLiveHistogramBuckets) {
    if (!android::bpfprogs::flags::load_kernel_telemetry_bpf()) {
        GTEST_SKIP() << "load_kernel_telemetry_bpf flag is disabled";
    }
    Parcel parcel;
    ASSERT_TRUE(pullBpfMapDirect(GetParam(), &parcel));

    parcel.setDataPosition(0);
    int32_t total_entries = parcel.readInt32();
    uint32_t num_buckets = parcel.readUint32();
    int32_t key_type = parcel.readInt32();

    EXPECT_EQ(num_buckets, BPF_TELEMETRY_NUM_BUCKETS)
            << "Map " << GetParam() << " did not return expected number of histogram buckets.";
    EXPECT_GE(total_entries, 0);

    for (int i = 0; i < total_entries; i++) {
        switch (key_type) {
            case static_cast<int32_t>(BpfMapKeyType::NO_KEY):
                // No key stored in parcel.
                break;
            case static_cast<int32_t>(BpfMapKeyType::STRING):
                EXPECT_FALSE(String8(parcel.readString16()).empty());
                break;
            case static_cast<int32_t>(BpfMapKeyType::INT32):
                (void)parcel.readInt32();
                break;
            case static_cast<int32_t>(BpfMapKeyType::INT64):
                (void)parcel.readInt64();
                break;
            default:
                FAIL() << "Unexpected key type " << key_type << " for map " << GetParam();
        }

        for (uint32_t b = 0; b < num_buckets; b++) {
            uint32_t count = parcel.readUint32();
            (void)count;
        }
    }
}

INSTANTIATE_TEST_SUITE_P(
        LiveKernelMaps, BpfMapReaderLiveKernelTest,
        ::testing::Values("/sys/fs/bpf/kernelstats/map_cmaAllocation_cma_alloc_latency_map",
                          "/sys/fs/bpf/kernelstats/map_compaction_compaction_latency_map",
                          "/sys/fs/bpf/kernelstats/map_directReclaim_direct_reclaim_latency_map",
                          "/sys/fs/bpf/kernelstats/map_dmabufStats_dmabuf_size_map",
                          "/sys/fs/bpf/kernelstats/map_kswapdLatency_kswapd_latency_map"));

} // namespace
} // namespace android
