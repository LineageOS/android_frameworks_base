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

#pragma once

#include <algorithm>
#include <memory>
#include <stddef.h>
#include <stdint.h>
#include <utility>
#include <vector>

namespace android {

/**
 * @brief Arena allocator to eliminate individual heap allocation churn.
 *
 * Packs allocations into contiguous memory blocks that grow dynamically.
 * All memory is freed in bulk on Reset() or destruction.
 *
 * Not thread-safe. Synchronization must be provided by the caller.
 */
class ArenaAllocator final {
 public:
  constexpr ArenaAllocator() noexcept = default;
  ~ArenaAllocator() = default;

  ArenaAllocator(const ArenaAllocator&) = delete;
  ArenaAllocator& operator=(const ArenaAllocator&) = delete;

  ArenaAllocator(ArenaAllocator&& other) noexcept
      : current_block_(other.current_block_),
        current_offset_(other.current_offset_),
        current_block_capacity_(other.current_block_capacity_),
        next_block_size_(other.next_block_size_),
        blocks_(std::move(other.blocks_)) {
    other.current_block_ = nullptr;
    other.current_offset_ = 0;
    other.current_block_capacity_ = 0;
    other.next_block_size_ = kInitialBlockSize;
  }

  ArenaAllocator& operator=(ArenaAllocator&& other) noexcept {
    if (this == &other) {
      return *this;
    }
    Reset();
    current_block_ = other.current_block_;
    current_offset_ = other.current_offset_;
    current_block_capacity_ = other.current_block_capacity_;
    next_block_size_ = other.next_block_size_;
    blocks_ = std::move(other.blocks_);

    other.current_block_ = nullptr;
    other.current_offset_ = 0;
    other.current_block_capacity_ = 0;
    other.next_block_size_ = kInitialBlockSize;
    return *this;
  }

  /**
   * @brief Allocates `bytes` bytes aligned to `alignment`.
   *
   * @param bytes Number of bytes to allocate.
   * @param alignment Requested memory alignment in bytes (default: max_align_t alignment).
   * @return Pointer to allocated contiguous memory block.
   */
  [[nodiscard]] uint8_t* Allocate(std::size_t bytes,
                                  std::size_t alignment = alignof(std::max_align_t)) {
    const std::size_t aligned_offset = AlignUp(current_offset_, alignment);
    const std::size_t aligned_bytes = AlignUp(bytes, alignment);

    if (!current_block_ || aligned_offset + aligned_bytes > current_block_capacity_) {
      AllocateNewBlock(aligned_bytes);
      uint8_t* const ptr = current_block_;
      current_offset_ = aligned_bytes;
      return ptr;
    }

    uint8_t* const ptr = current_block_ + aligned_offset;
    current_offset_ = aligned_offset + aligned_bytes;
    return ptr;
  }

  /**
   * @brief Bulk-frees all allocated memory blocks and resets block growth.
   */
  void Reset() noexcept {
    blocks_.clear();
    current_block_ = nullptr;
    current_offset_ = 0;
    current_block_capacity_ = 0;
    next_block_size_ = kInitialBlockSize;
  }

  [[nodiscard]] std::size_t block_count() const noexcept { return blocks_.size(); }

 private:
  static constexpr std::size_t kInitialBlockSize = 1024;
  static constexpr std::size_t kMaxBlockSize = 16384;
  static constexpr std::size_t kGrowthFactor = 4;

  [[nodiscard]] static constexpr std::size_t AlignUp(std::size_t value,
                                                     std::size_t alignment) noexcept {
    return (value + alignment - 1) & ~(alignment - 1);
  }

  void AllocateNewBlock(std::size_t min_bytes) {
    const std::size_t actual_size = std::max(next_block_size_, min_bytes);

    auto new_block = std::make_unique<uint8_t[]>(actual_size);
    current_block_ = new_block.get();
    current_offset_ = 0;
    current_block_capacity_ = actual_size;

    blocks_.push_back(std::move(new_block));

    next_block_size_ = std::min(next_block_size_ * kGrowthFactor, kMaxBlockSize);
  }

  uint8_t* current_block_ = nullptr;
  std::size_t current_offset_ = 0;
  std::size_t current_block_capacity_ = 0;
  std::size_t next_block_size_ = kInitialBlockSize;

  std::vector<std::unique_ptr<uint8_t[]>> blocks_;
};

}  // namespace android
