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
    P10Supported = 1 << 4,
    F16HardwareSupported = 1 << 5,
    MutableRequired = 1 << 6,
    UnpremultipliedRequired = 1 << 7,

    ftl_last = UnpremultipliedRequired
};

SkColorType computeOutputColorType(ImageDecoderAllocator allocator,
                                   SkColorType codecDefaultColorType, SkEncodedImageFormat format,
                                   bool isOpaque, bool isGray,
                                   const ftl::Flags<DecodeOptions> opts);

bool isHardwareConfigAllowed(SkColorType colorType, ImageDecoderAllocator allocator,
                             bool requireMutable);

}  // namespace android
