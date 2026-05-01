/*
 * Copyright (C) 2013 The Android Open Source Project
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

#ifndef _ANDROID_GRAPHICS_MINIKIN_SKIA_H_
#define _ANDROID_GRAPHICS_MINIKIN_SKIA_H_

#include <SkData.h>
#include <SkRefCnt.h>
#include <cutils/compiler.h>
#include <minikin/MinikinFont.h>

#include <functional>
#include <mutex>
#include <string>
#include <string_view>

class SkFont;
class SkTypeface;

namespace android {

class ANDROID_API MinikinFontSkia : public minikin::MinikinFont {
public:
    using DataLoader = std::function<sk_sp<SkData>()>;

    MinikinFontSkia(sk_sp<SkData> data, int sourceId, std::string_view filePath, int ttcIndex,
                    const minikin::VariationSettings& axes);

    MinikinFontSkia(sk_sp<SkTypeface> typeface, int sourceId, const void* fontData, size_t fontSize,
                    std::string_view filePath, int ttcIndex,
                    const minikin::VariationSettings& axes);

    // Constructor for lazy data/typeface loading.
    MinikinFontSkia(int sourceId, std::string_view filePath, int ttcIndex,
                    const minikin::VariationSettings& axes, DataLoader loader);

    // Constructor for cloning.
    MinikinFontSkia(int sourceId, std::string_view filePath, int ttcIndex,
                    const minikin::VariationSettings& axes, sk_sp<SkTypeface> typeface,
                    sk_sp<SkData> data);

    float GetHorizontalAdvance(uint32_t glyph_id, const minikin::MinikinPaint& paint,
                               const minikin::FontFakery& fakery) const override;

    void GetHorizontalAdvances(uint16_t* glyph_ids, uint32_t count,
                               const minikin::MinikinPaint& paint,
                               const minikin::FontFakery& fakery,
                               float* outAdvances) const override;

    void GetBounds(minikin::MinikinRect* bounds, uint32_t glyph_id,
                   const minikin::MinikinPaint& paint,
                   const minikin::FontFakery& fakery) const override;

    void GetFontExtent(minikin::MinikinExtent* extent, const minikin::MinikinPaint& paint,
                       const minikin::FontFakery& fakery) const override;

    const std::string& GetFontPath() const override { return mFilePath; }

    SkTypeface* GetSkTypeface() const;
    sk_sp<SkTypeface> RefSkTypeface() const;
    sk_sp<SkData> RefSkData() const;

    // Access to underlying raw font bytes
    const void* GetFontData() const;
    size_t GetFontSize() const;
    int GetFontIndex() const;
    const std::string& getFilePath() const { return mFilePath; }
    const minikin::VariationSettings& GetAxes() const;
    std::shared_ptr<minikin::MinikinFont> createFontWithVariation(
            const minikin::VariationSettings&) const;
    int GetSourceId() const override { return mSourceId; }

    static uint32_t packFontFlags(const SkFont&);
    static void unpackFontFlags(SkFont*, uint32_t fontFlags);

    // set typeface and fake bold/italic parameters
    static void populateSkFont(SkFont*, const minikin::MinikinFont* font,
                               minikin::FontFakery fakery);

private:
    void ensureTypeface() const;
    void ensureData() const;

    mutable sk_sp<SkData> mData;
    mutable sk_sp<SkTypeface> mTypeface;
    mutable std::once_flag mTypefaceOnceFlag;
    mutable std::once_flag mDataOnceFlag;

    int mSourceId;
    int mTtcIndex;
    minikin::VariationSettings mAxes;
    std::string mFilePath;

    mutable DataLoader mDataLoader;
};

}  // namespace android

#endif  // _ANDROID_GRAPHICS_MINIKIN_SKIA_H_
