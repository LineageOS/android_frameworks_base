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

#include "ImageDecoderCommon.h"

#include <HardwareBitmapUploader.h>

namespace android {

bool isHardwareConfigAllowed(SkColorType colorType, ImageDecoderAllocator allocator,
                             bool requireMutable) {
    if (requireMutable) {
        return false;
    }

    if (allocator != ImageDecoderAllocator::kDefault &&
        allocator != ImageDecoderAllocator::kHardware) {
        return false;
    }

    if (colorType == kGray_8_SkColorType) {
        return false;
    }

    return true;
}

SkColorType computeOutputColorType(ImageDecoderAllocator allocator,
                                   SkColorType codecDefaultColorType, SkEncodedImageFormat format,
                                   bool isOpaque, bool isGray,
                                   const ftl::Flags<DecodeOptions> opts) {
    SkColorType colorType = kN32_SkColorType;

    if (opts.test(DecodeOptions::AlphaMask) && isGray) {
        // We have to trick Skia to decode this to a single channel.
        colorType = kGray_8_SkColorType;
    } else if (opts.test(DecodeOptions::PreferRamOverQuality)) {
        // FIXME: The post-process might add alpha, which would make a 565
        // result incorrect. If we call the postProcess before now and record
        // to a picture, we can know whether alpha was added, and if not, we
        // can still use 565.
        if (isOpaque &&
                !opts.test(DecodeOptions::HasPostProcess)) {
            // If the final result will be hardware, decoding to 565 and then
            // uploading to the gpu as 8888 will not save memory. This still
            // may save us from using F16, but do not go down to 565.
            if (allocator != ImageDecoderAllocator::kHardware &&
                    (allocator != ImageDecoderAllocator::kDefault ||
                    opts.test(DecodeOptions::MutableRequired))) {
                colorType = kRGB_565_SkColorType;
            }
        }
        // Otherwise, stick with N32
    } else if (opts.test(DecodeOptions::Extended)) {
        colorType = kRGBA_F16_SkColorType;
    } else {
        colorType = codecDefaultColorType;
    }

    const bool isHardware = isHardwareConfigAllowed(colorType, allocator,
                                    opts.test(DecodeOptions::MutableRequired));

    if (colorType == kRGBA_F16_SkColorType && isHardware &&
            !uirenderer::HardwareBitmapUploader::hasFP16Support()) {
        colorType = kN32_SkColorType;
    }

    // b/276879147, fallback to RGBA_8888 when decoding HEIF and P010 is not supported.
    if (colorType == kRGBA_1010102_SkColorType && format == SkEncodedImageFormat::kHEIF &&
            !(opts.test(DecodeOptions::P10Supported))) {
        colorType = kN32_SkColorType;
    }

    return colorType;
}
}  // namespace android
