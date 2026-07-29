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
#include <SkAndroidCodec.h>
#include <SkAnimatedImage.h>
#include <SkCodecAnimation.h>

#include <mutex>

#ifdef __ANDROID__
#include <media/MediaCodecInfo.h>
#include <media/stagefright/MediaCodecConstants.h>
#include <media/stagefright/MediaCodecList.h>
#include <media/stagefright/foundation/MediaDefs.h>
#include <utils/StrongPointer.h>
#include <utils/Vector.h>
#endif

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

    if (colorType == kGray_8_SkColorType || colorType == kAlpha_8_SkColorType) {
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

    bool hasFP16Support = !opts.test(DecodeOptions::NoFp16Hardware);
    if (colorType == kRGBA_F16_SkColorType && isHardware && !hasFP16Support) {
        colorType = kN32_SkColorType;
    }

    // b/276879147, fallback to RGBA_8888 when decoding HEIF and P010 is not supported.
    if (colorType == kRGBA_1010102_SkColorType && format == SkEncodedImageFormat::kHEIF &&
            !isP010SupportedForHEVC()) {
        colorType = kN32_SkColorType;
    }

    return colorType;
}

static void checkP010SupportforAV1HEVC(bool& outSupportAV1, bool& outSupportHEVC) {
    static std::once_flag sInitOnce;
    static bool sIsP010SupportedForAV1 = false;
    static bool sIsP010SupportedForHEVC = false;

    std::call_once(sInitOnce, []() {
#ifdef __ANDROID__
        sp<IMediaCodecList> codecList = MediaCodecList::getInstance();
        if (codecList == nullptr) {
            return;
        }

        size_t numCodecs = codecList->countCodecs();
        for (size_t i = 0; i < numCodecs; ++i) {
            sp<MediaCodecInfo> codecInfo = codecList->getCodecInfo(i);
            if (codecInfo == nullptr || codecInfo->isEncoder()) {
                continue;
            }

            Vector<AString> mediaTypes;
            codecInfo->getSupportedMediaTypes(&mediaTypes);
            for (const AString& mediaType : mediaTypes) {
                bool isAV1 = (strcasecmp(mediaType.c_str(), MEDIA_MIMETYPE_VIDEO_AV1) == 0);
                bool isHEVC = (strcasecmp(mediaType.c_str(), MEDIA_MIMETYPE_VIDEO_HEVC) == 0);

                if (!isAV1 && !isHEVC) {
                    continue;
                }

                std::shared_ptr<CodecCapabilities> codecCaps =
                        codecInfo->getCodecCapsFor(mediaType.c_str());

                if (codecCaps == nullptr || !codecCaps->isRegular()) {
                    continue;
                }

                sp<MediaCodecInfo::Capabilities> caps =
                        codecInfo->getCapabilitiesFor(mediaType.c_str());

                if (caps == nullptr) {
                    continue;
                }

                Vector<uint32_t> colorFormats;
                caps->getSupportedColorFormats(&colorFormats);
                for (size_t j = 0; j < colorFormats.size(); ++j) {
                    if (colorFormats[j] == COLOR_FormatYUVP010) {
                        if (isAV1) {
                            sIsP010SupportedForAV1 = true;
                        } else {
                            sIsP010SupportedForHEVC = true;
                        }
                    }
                }
            }
        }
#endif
    });

    outSupportAV1 = sIsP010SupportedForAV1;
    outSupportHEVC = sIsP010SupportedForHEVC;
}

bool isP010SupportedForAV1() {
    bool supportAV1 = false;
    bool supportHEVC = false;
    checkP010SupportforAV1HEVC(supportAV1, supportHEVC);
    return supportAV1;
}

bool isP010SupportedForHEVC() {
    bool supportAV1 = false;
    bool supportHEVC = false;
    checkP010SupportforAV1HEVC(supportAV1, supportHEVC);
    return supportHEVC;
}

std::optional<bool> hasRestoreFrame(SkAndroidCodec& codec) {
    if (codec.getEncodedFormat() != SkEncodedImageFormat::kWEBP) {
        const int frameCount = codec.codec()->getFrameCount();
        for (int i = 0; i < frameCount; ++i) {
            SkCodec::FrameInfo frameInfo;
            if (!codec.codec()->getFrameInfo(i, &frameInfo)) {
                return std::nullopt;
            }
            if (frameInfo.fDisposalMethod == SkCodecAnimation::DisposalMethod::kRestorePrevious) {
                return true;
            }
        }
    }
    return false;
}

int adjustFrameDuration(int durationMs, SkEncodedImageFormat format) {
    if (durationMs == SkAnimatedImage::kFinished) {
        return SkAnimatedImage::kFinished;
    }

    // Match Chrome & Firefox behavior that gifs with a duration <= 10ms is bumped to 100ms
    if (format == SkEncodedImageFormat::kGIF) {
        return durationMs <= 10 ? 100 : durationMs;
    }
    return durationMs;
}

}  // namespace android
