/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the \"License\");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an \"AS IS\" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#pragma once

#include <SkColorType.h>
#include <SkEncodedImageFormat.h>
#include <ftl/flags.h>

#include <optional>

class SkAndroidCodec;

namespace android {

// These need to stay in sync with ImageDecoder.java's Allocator constants.
enum class ImageDecoderAllocator {
    kDefault = 0,
    kSoftware = 1,
    kSharedMemory = 2,
    kHardware = 3,
};

// These need to stay in sync with ImageDecoder.java's DecodeException constants.
enum class DecodeException {
    kSourceException = 1,
    kSourceIncomplete = 2,
    kSourceMalformedData = 3,
    kGainmapExtractionFailed = 4,
    kSandboxUnreachable = 5,
};

// These need to stay in sync with ImageDecoder.java's SandboxError
enum class SandboxError {
    kInputOutput = 1,
    kOutOfMemory = 2,
    kIllegalState = 3,
    kSourceException = 4,
    kSourceIncomplete = 5,
    kSourceMalformedData = 6,
    kGainmapExtractionFailed = 7,
    kSandboxUnreachable = 8,
    kHeifAvifImageFormat = 9,
};

// These need to stay in sync with PixelFormat.java's Format constants.
enum class ImageDecoderPixelFormat {
    kUnknown = 0,
    kTranslucent = -3,
    kOpaque = -1,
};

enum class DecodeOptions : uint32_t {
    None = 0,
    AlphaMask = 1 << 0,
    Extended = 1 << 1,
    PreferRamOverQuality = 1 << 2,
    HasPostProcess = 1 << 3,
    MutableRequired = 1 << 4,
    UnpremultipliedRequired = 1 << 5,
    NoFp16Hardware = 1 << 6,

    ftl_last = NoFp16Hardware
};

SkColorType computeOutputColorType(ImageDecoderAllocator allocator,
                                   SkColorType codecDefaultColorType, SkEncodedImageFormat format,
                                   bool isOpaque, bool isGray,
                                   const ftl::Flags<DecodeOptions> opts);

bool isHardwareConfigAllowed(SkColorType colorType, ImageDecoderAllocator allocator,
                             bool requireMutable);

bool isP010SupportedForAV1();
bool isP010SupportedForHEVC();

// returns true or false based on whether or not a restore frame was found,
// returns nullopt if an issue was encountered while retrieving frame info
std::optional<bool> hasRestoreFrame(SkAndroidCodec& codec);

int adjustFrameDuration(int durationMs, SkEncodedImageFormat format);

}  // namespace android
