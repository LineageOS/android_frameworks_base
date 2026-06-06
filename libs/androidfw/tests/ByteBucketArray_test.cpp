/*
 * Copyright (C) 2014 The Android Open Source Project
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

#include "androidfw/ByteBucketArray.h"

#include "gtest/gtest.h"

namespace android {

TEST(ByteBucketArrayTest, TestSparseInsertion) {
  ByteBucketArray<int> bba;
  ASSERT_TRUE(bba.set(0, 1));
  ASSERT_TRUE(bba.set(10, 2));
  ASSERT_TRUE(bba.set(26, 3));
  ASSERT_TRUE(bba.set(129, 4));
  ASSERT_TRUE(bba.set(234, 5));

  for (size_t i = 0; i < bba.size(); i++) {
    switch (i) {
      case 0:
        EXPECT_EQ(1, bba[i]);
        break;
      case 10:
        EXPECT_EQ(2, bba[i]);
        break;
      case 26:
        EXPECT_EQ(3, bba[i]);
        break;
      case 129:
        EXPECT_EQ(4, bba[i]);
        break;
      case 234:
        EXPECT_EQ(5, bba[i]);
        break;
      default:
        EXPECT_EQ(0, bba[i]);
        break;
    }
  }
}

TEST(ByteBucketArrayTest, TestForEach) {
  ByteBucketArray<int> bba;
  ASSERT_TRUE(bba.set(0, 1));
  ASSERT_TRUE(bba.set(10, 2));
  ASSERT_TRUE(bba.set(26, 3));
  ASSERT_TRUE(bba.set(129, 4));
  ASSERT_TRUE(bba.set(234, 5));

  int count = 0;
  bba.forEachItem([&count](auto i, auto val) {
    ++count;
    switch (i) {
      case 0:
        EXPECT_EQ(1, val);
        break;
      case 10:
        EXPECT_EQ(2, val);
        break;
      case 26:
        EXPECT_EQ(3, val);
        break;
      case 129:
        EXPECT_EQ(4, val);
        break;
      case 234:
        EXPECT_EQ(5, val);
        break;
      default:
        EXPECT_EQ(0, val);
        break;
    }
  });
  ASSERT_EQ(4 * 16, count);
}

TEST(ByteBucketArrayTest, TestTrimBuckets) {
  ByteBucketArray<int> bba;
  ASSERT_TRUE(bba.set(0, 1));
  ASSERT_TRUE(bba.set(255, 2));
  {
    bba.trimBuckets([](auto val) { return val < 2; });
    int count = 0;
    bba.forEachItem([&count](auto, auto) { ++count; });
    ASSERT_EQ(1 * 16, count);
  }
  {
    bba.trimBuckets([](auto val) { return val < 3; });
    int count = 0;
    bba.forEachItem([&count](auto, auto) { ++count; });
    ASSERT_EQ(0, count);
  }
}

TEST(ByteBucketArrayTest, TestMoveConstructor) {
  ByteBucketArray<uint32_t> source;
  source.set(0, 100);
  source.set(255, 200);

  ByteBucketArray<uint32_t> destination(std::move(source));

  // Verify destination has the data
  EXPECT_EQ(100u, destination.get(0));
  EXPECT_EQ(200u, destination.get(255));

  // Verify source is empty (internal buckets should be null)
  EXPECT_EQ(0u, source.get(0));
  EXPECT_EQ(0u, source.get(255));
}

TEST(ByteBucketArrayTest, TestMoveAssignment) {
  ByteBucketArray<uint32_t> destination;
  destination.set(10, 500);

  ByteBucketArray<uint32_t> source;
  source.set(20, 999);

  destination = std::move(source);

  // Verify destination took source's data and cleaned its own
  EXPECT_EQ(999u, destination.get(20));
  EXPECT_EQ(0u, destination.get(10));

  // Verify source is empty
  EXPECT_EQ(0u, source.get(20));
}

TEST(ByteBucketArrayTest, TestVectorMoving) {
  std::vector<ByteBucketArray<uint32_t>> vec;

  // 1. Add an item and populate it
  vec.emplace_back();
  vec[0].set(0, 42);

  // 2. Force a move by exceeding capacity
  vec.reserve(100);
  vec.emplace_back();

  // 3. Verify the data in the first item survived the move
  EXPECT_EQ(42u, vec[0].get(0));
}

}  // namespace android
