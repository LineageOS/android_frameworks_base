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

#include <com_android_text_flags.h>
#include <flag_macros.h>
#include <gtest/gtest.h>

#include <string_view>
#include <vector>

#include "SkData.h"
#include "SkFont.h"
#include "SkStream.h"
#include "SkTypeface.h"
#include "hwui/MinikinSkia.h"
#include "utils/TypefaceUtils.h"

using namespace android;

namespace {

constexpr char kRobotoVariable[] = "/system/fonts/Roboto-Regular.ttf";

TEST_WITH_FLAGS(MinikinSkiaTest, LazyLoading,
                REQUIRES_FLAGS_ENABLED(ACONFIG_FLAG(com::android::text::flags,
                                                    lazy_font_loading))) {
    // Create MinikinFontSkia with nullptr data.
    auto font = std::make_shared<MinikinFontSkia>(
            1234, kRobotoVariable, 0, std::vector<minikin::FontVariation>(),
            []() { return SkData::MakeFromFileName(kRobotoVariable); });

    // Initially, mData is nullptr. But GetFontData() should trigger loading.
    const void* data = font->GetFontData();
    EXPECT_NE(nullptr, data);
    EXPECT_GT(font->GetFontSize(), 0u);

    // RefSkData should also return the loaded data.
    sk_sp<SkData> skData = font->RefSkData();
    EXPECT_NE(nullptr, skData.get());
    EXPECT_EQ(data, skData->data());
}

TEST(MinikinSkiaTest, ExplicitTypeface) {
    sk_sp<SkData> data = SkData::MakeFromFileName(kRobotoVariable);
    ASSERT_NE(nullptr, data.get());
    std::unique_ptr<SkStreamAsset> fontData(new SkMemoryStream(data));
    sk_sp<SkTypeface> typeface = makeSkTypeface(std::move(fontData), SkFontArguments());
    ASSERT_NE(nullptr, typeface.get());

    MinikinFontSkia font(1237, kRobotoVariable, 0, std::vector<minikin::FontVariation>(), typeface,
                         data);

    EXPECT_EQ(typeface.get(), font.GetSkTypeface());
    EXPECT_EQ(data->data(), font.GetFontData());
    EXPECT_EQ(data->size(), font.GetFontSize());
}

TEST(MinikinSkiaTest, Clone) {
    sk_sp<SkData> data = SkData::MakeFromFileName(kRobotoVariable);
    ASSERT_NE(nullptr, data.get());
    std::unique_ptr<SkStreamAsset> fontData(new SkMemoryStream(data));
    sk_sp<SkTypeface> typeface = makeSkTypeface(std::move(fontData), SkFontArguments());
    ASSERT_NE(nullptr, typeface.get());

    MinikinFontSkia font(1238, kRobotoVariable, 0, std::vector<minikin::FontVariation>(), typeface,
                         data);

    // Clone with different axes
    std::vector<minikin::FontVariation> axes = {
            {minikin::AxisTag(0x77676874), 700.0f}  // 'wght'
    };
    std::vector<SkFontArguments::VariationPosition::Coordinate> skVariation;
    skVariation.push_back({axes[0].axisTag, axes[0].value});
    SkFontArguments args;
    args.setVariationDesignPosition({skVariation.data(), static_cast<int>(skVariation.size())});

    sk_sp<SkTypeface> cloneTypeface = font.GetSkTypeface()->makeClone(args);
    ASSERT_NE(nullptr, cloneTypeface.get());
    EXPECT_NE(typeface.get(), cloneTypeface.get());

    MinikinFontSkia cloneFont(1238, kRobotoVariable, 0, minikin::VariationSettings(axes, false),
                              cloneTypeface, data);

    EXPECT_EQ(cloneTypeface.get(), cloneFont.GetSkTypeface());
    EXPECT_EQ(data->data(), cloneFont.GetFontData());
}

}  // namespace
