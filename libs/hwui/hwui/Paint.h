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

#ifndef ANDROID_GRAPHICS_PAINT_H_
#define ANDROID_GRAPHICS_PAINT_H_

#include <SkBlender.h>
#include <SkColorFilter.h>
#include <SkFont.h>
#include <SkImageFilter.h>
#include <SkMaskFilter.h>
#include <SkPaint.h>
#include <SkPathEffect.h>
#include <SkSamplingOptions.h>
#include <SkShader.h>
#include <cutils/compiler.h>
#include <minikin/FamilyVariant.h>
#include <minikin/FontFamily.h>
#include <minikin/FontFeature.h>
#include <minikin/Hyphenator.h>
#include <minikin/Layout.h>

#include <string>

#include "Typeface.h"

namespace android {

class BlurDrawLooper;

class Paint {
public:
    // Default values for underlined and strikethrough text,
    // as defined by Skia in SkTextFormatParams.h.
    constexpr static float kStdStrikeThru_Offset = (-6.0f / 21.0f);
    constexpr static float kStdUnderline_Offset = (1.0f / 9.0f);
    constexpr static float kStdUnderline_Thickness = (1.0f / 18.0f);

    constexpr static float kStdUnderline_Top =
            kStdUnderline_Offset - 0.5f * kStdUnderline_Thickness;

    constexpr static float kStdStrikeThru_Thickness = kStdUnderline_Thickness;
    constexpr static float kStdStrikeThru_Top =
            kStdStrikeThru_Offset - 0.5f * kStdStrikeThru_Thickness;

    using Style = SkPaint::Style;
    using Cap = SkPaint::Cap;
    using Join = SkPaint::Join;

    Paint();
    Paint(const Paint& paint);
    ~Paint();

    Paint& operator=(const Paint& other);

    friend bool operator==(const Paint& a, const Paint& b);
    friend bool operator!=(const Paint& a, const Paint& b) { return !(a == b); }

    // Direct access to underlying SkPaint for rendering backends
    SkPaint& toSkPaint() { return mSkPaint; }
    const SkPaint& toSkPaint() const { return mSkPaint; }

    // Forwarding methods for SkPaint API
    void reset();
    void setAntiAlias(bool);
    bool isAntiAlias() const { return mSkPaint.isAntiAlias(); }

    void setDither(bool dither) { mSkPaint.setDither(dither); }
    bool isDither() const { return mSkPaint.isDither(); }

    SkColor getColor() const { return mSkPaint.getColor(); }
    SkColor4f getColor4f() const { return mSkPaint.getColor4f(); }
    void setColor(SkColor color) { mSkPaint.setColor(color); }
    void setColor(const SkColor4f& color, SkColorSpace* cs = nullptr) {
        mSkPaint.setColor(color, cs);
    }
    void setColor4f(const SkColor4f& color, SkColorSpace* cs = nullptr) {
        mSkPaint.setColor4f(color, cs);
    }
    void setAlpha(U8CPU a) { mSkPaint.setAlpha(a); }
    void setAlphaf(float a) { mSkPaint.setAlphaf(a); }
    float getAlphaf() const { return mSkPaint.getAlphaf(); }
    uint8_t getAlpha() const { return mSkPaint.getAlpha(); }

    SkPaint::Style getStyle() const { return mSkPaint.getStyle(); }
    void setStyle(SkPaint::Style style) { mSkPaint.setStyle(style); }

    SkScalar getStrokeWidth() const { return mSkPaint.getStrokeWidth(); }
    void setStrokeWidth(SkScalar width) { mSkPaint.setStrokeWidth(width); }

    SkScalar getStrokeMiter() const { return mSkPaint.getStrokeMiter(); }
    void setStrokeMiter(SkScalar miter) { mSkPaint.setStrokeMiter(miter); }

    SkPaint::Cap getStrokeCap() const { return mSkPaint.getStrokeCap(); }
    void setStrokeCap(SkPaint::Cap cap) { mSkPaint.setStrokeCap(cap); }

    SkPaint::Join getStrokeJoin() const { return mSkPaint.getStrokeJoin(); }
    void setStrokeJoin(SkPaint::Join join) { mSkPaint.setStrokeJoin(join); }

    void setBlendMode(SkBlendMode mode) { mSkPaint.setBlendMode(mode); }
    std::optional<SkBlendMode> asBlendMode() const { return mSkPaint.asBlendMode(); }
    SkBlendMode getBlendMode_or(SkBlendMode defaultMode) const {
        return mSkPaint.getBlendMode_or(defaultMode);
    }

    SkShader* getShader() const { return mSkPaint.getShader(); }
    sk_sp<SkShader> refShader() const { return mSkPaint.refShader(); }
    void setShader(sk_sp<SkShader> shader) { mSkPaint.setShader(std::move(shader)); }

    SkColorFilter* getColorFilter() const { return mSkPaint.getColorFilter(); }
    sk_sp<SkColorFilter> refColorFilter() const { return mSkPaint.refColorFilter(); }
    void setColorFilter(sk_sp<SkColorFilter> filter) { mSkPaint.setColorFilter(std::move(filter)); }

    SkPathEffect* getPathEffect() const { return mSkPaint.getPathEffect(); }
    sk_sp<SkPathEffect> refPathEffect() const { return mSkPaint.refPathEffect(); }
    void setPathEffect(sk_sp<SkPathEffect> effect) { mSkPaint.setPathEffect(std::move(effect)); }

    SkMaskFilter* getMaskFilter() const { return mSkPaint.getMaskFilter(); }
    sk_sp<SkMaskFilter> refMaskFilter() const { return mSkPaint.refMaskFilter(); }
    void setMaskFilter(sk_sp<SkMaskFilter> filter) { mSkPaint.setMaskFilter(std::move(filter)); }

    SkImageFilter* getImageFilter() const { return mSkPaint.getImageFilter(); }
    sk_sp<SkImageFilter> refImageFilter() const { return mSkPaint.refImageFilter(); }
    void setImageFilter(sk_sp<SkImageFilter> filter) {
        mSkPaint.setImageFilter(std::move(filter));
    }

    SkBlender* getBlender() const { return mSkPaint.getBlender(); }
    sk_sp<SkBlender> refBlender() const { return mSkPaint.refBlender(); }
    void setBlender(sk_sp<SkBlender> blender) { mSkPaint.setBlender(std::move(blender)); }

    bool canComputeFastBounds() const { return mSkPaint.canComputeFastBounds(); }
    const SkRect& computeFastBounds(const SkRect& orig, SkRect* storage) const {
        return mSkPaint.computeFastBounds(orig, storage);
    }
    const SkRect& computeFastStrokeBounds(const SkRect& orig, SkRect* storage) const {
        return mSkPaint.computeFastStrokeBounds(orig, storage);
    }

    SkFont& getSkFont() { return mFont; }
    const SkFont& getSkFont() const { return mFont; }

    BlurDrawLooper* getLooper() const { return mLooper.get(); }
    void setLooper(sk_sp<BlurDrawLooper> looper);

    bool nothingToDraw() const { return !mLooper && mSkPaint.nothingToDraw(); }

    void setLetterSpacing(float letterSpacing) { mLetterSpacing = letterSpacing; }

    float getLetterSpacing() const { return mLetterSpacing; }

    void setWordSpacing(float wordSpacing) { mWordSpacing = wordSpacing; }

    float getWordSpacing() const { return mWordSpacing; }

    void setFontFeatureSettings(std::string_view fontFeatures) {
        mFontFeatureSettings = minikin::FontFeature::parse(fontFeatures);
    }

    void resetFontFeatures() { mFontFeatureSettings.clear(); }

    const std::vector<minikin::FontFeature>& getFontFeatureSettings() const {
        return mFontFeatureSettings;
    }

    void setMinikinLocaleListId(uint32_t minikinLocaleListId) {
        mMinikinLocaleListId = minikinLocaleListId;
    }

    uint32_t getMinikinLocaleListId() const { return mMinikinLocaleListId; }

    void resetFamilyVariant() { mFamilyVariant.reset(); }
    void setFamilyVariant(minikin::FamilyVariant variant) { mFamilyVariant = variant; }

    std::optional<minikin::FamilyVariant> getFamilyVariant() const { return mFamilyVariant; }

    void setStartHyphenEdit(uint32_t startHyphen) {
        mHyphenEdit = minikin::packHyphenEdit(
            static_cast<minikin::StartHyphenEdit>(startHyphen),
            minikin::endHyphenEdit(mHyphenEdit));
    }

    void setEndHyphenEdit(uint32_t endHyphen) {
        mHyphenEdit = minikin::packHyphenEdit(
            minikin::startHyphenEdit(mHyphenEdit),
            static_cast<minikin::EndHyphenEdit>(endHyphen));
    }

    minikin::StartHyphenEdit getStartHyphenEdit() const {
        return minikin::startHyphenEdit(mHyphenEdit);
    }

    minikin::EndHyphenEdit getEndHyphenEdit() const {
        return minikin::endHyphenEdit(mHyphenEdit);
    }

    void setAndroidTypeface(Typeface* typeface) { mTypeface = typeface; }

    const Typeface* getAndroidTypeface() const { return mTypeface; }

    enum Align {
        kLeft_Align,
        kCenter_Align,
        kRight_Align,
    };
    Align getTextAlign() const { return mAlign; }
    void setTextAlign(Align align) { mAlign = align; }

    bool isStrikeThru() const { return mStrikeThru; }
    void setStrikeThru(bool st) { mStrikeThru = st; }

    bool isUnderline() const { return mUnderline; }
    void setUnderline(bool u) { mUnderline = u; }

    bool isDevKern() const { return mDevKern; }
    void setDevKern(bool d) { mDevKern = d; }

    minikin::RunFlag getRunFlag() const { return mRunFlag; }
    void setRunFlag(minikin::RunFlag runFlag) { mRunFlag = runFlag; }

    // Deprecated -- bitmapshaders will be taking this flag explicitly
    bool isFilterBitmap() const { return mFilterBitmap; }
    void setFilterBitmap(bool filter) { mFilterBitmap = filter; }

    SkFilterMode filterMode() const {
        return mFilterBitmap ? SkFilterMode::kLinear : SkFilterMode::kNearest;
    }
    SkSamplingOptions sampling() const {
        return SkSamplingOptions(this->filterMode());
    }
    bool isVerticalText() const { return mVerticalText; }

    void setVariationOverride(minikin::VariationSettings&& varSettings) {
        mFontVariationOverride = std::move(varSettings);
    }

    const minikin::VariationSettings& getFontVariationOverride() const {
        return mFontVariationOverride;
    }

    // The Java flags (Paint.java) no longer fit into the native apis directly.
    // These methods handle converting to and from them and the native representations
    // in android::Paint.

    uint32_t getJavaFlags() const;
    void setJavaFlags(uint32_t);

    // Helpers that return or apply legacy java flags to SkPaint, ignoring all flags
    // that are meant for SkFont or Paint (e.g. underline, strikethru)
    // The only respected flags are : [ antialias, dither, filterBitmap ]
    static uint32_t GetSkPaintJavaFlags(const SkPaint&);
    static void SetSkPaintJavaFlags(SkPaint*, uint32_t flags);

private:
    SkPaint mSkPaint;
    SkFont mFont;
    sk_sp<BlurDrawLooper> mLooper;

    float mLetterSpacing = 0;
    float mWordSpacing = 0;
    std::vector<minikin::FontFeature> mFontFeatureSettings;
    minikin::VariationSettings mFontVariationOverride;
    uint32_t mMinikinLocaleListId;
    std::optional<minikin::FamilyVariant> mFamilyVariant;
    uint32_t mHyphenEdit = 0;
    // The native Typeface object has the same lifetime of the Java Typeface
    // object. The Java Paint object holds a strong reference to the Java Typeface
    // object. Thus, following pointer can never be a dangling pointer. Note that
    // nullptr is valid: it means the default typeface.
    const Typeface* mTypeface = nullptr;
    Align mAlign = kLeft_Align;
    bool mFilterBitmap = false;
    bool mStrikeThru = false;
    bool mUnderline = false;
    bool mDevKern = false;
    minikin::RunFlag mRunFlag = minikin::RunFlag::NONE;
    bool mVerticalText = false;
};

}  // namespace android

#endif  // ANDROID_GRAPHICS_PAINT_H_
