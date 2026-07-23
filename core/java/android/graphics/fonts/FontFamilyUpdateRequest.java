/*
 * Copyright (C) 2021 The Android Open Source Project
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

package android.graphics.fonts;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.SystemApi;

import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Request for updating or adding a font family on the system.
 *
 * <p>You can update or add a font family with custom style parameters. The following example
 * defines a font family called "roboto" using "Roboto-Regular" font file that is already available
 * on the system by preloading or {@link FontManager#updateFontFile}.
 *
 * <pre>
 * FontManager fm = getContext().getSystemService(FontManager.class);
 * fm.updateFontFamily(new FontFamilyUpdateRequest.Builder()
 *     .addFontFamily(new FontFamilyUpdateRequest.FontFamily("roboto", Arrays.asList(
 *         new FontFamilyUpdateRequest.Font(
 *             "Roboto-Regular",
 *             new FontStyle(FONT_WEIGHT_NORMAL, FONT_SLANT_UPRIGHT),
 *             Collections.emptyList()),
 *         new FontFamilyUpdateRequest.Font(
 *             "Roboto-Regular",
 *             new FontStyle(FONT_WEIGHT_NORMAL, FONT_SLANT_ITALIC),
 *             Collections.emptyList()))))
 *     .build(), fm.getFontConfig().getConfigVersion());
 * </pre>
 *
 * <p>You can update or add font files in the same request by calling
 * {@link FontFamilyUpdateRequest.Builder#addFontFileUpdateRequest(FontFileUpdateRequest)}.
 * The following example adds "YourFont" font file and defines "your-font" font family in the same
 * request. In this case, the font file represented by {@code yourFontFd} should be an OpenType
 * compliant font file and have "YourFont" as PostScript name (ID=6) in 'name' table.
 * <pre>
 * FontManager fm = getContext().getSystemService(FontManager.class);
 * fm.updateFontFamily(new FontFamilyUpdateRequest.Builder()
 *     .addFontFileUpdateRequest(new FontFileUpdateRequest(yourFontFd, signature))
 *     .addFontFamily(new FontFamilyUpdateRequest.FontFamily("your-font", Arrays.asList(
 *         new FontFamilyUpdateRequest.Font(
 *             "YourFont",
 *             new FontStyle(FONT_WEIGHT_NORMAL, FONT_SLANT_UPRIGHT),
 *             Collections.emptyList()))))
 *     .build(), fm.getFontConfig().getConfigVersion());
 * </pre>
 *
 * <p>You can update or add a supplemental font family so that it is used as a fallback font family,
 * which is appended to the bottom of the font fallback list. The supplemental font file must
 * supplement an existing base font on the system with the same PostScript name and must have a
 * strictly higher revision.
 *
 * <p>The font family must be flagged as supplemental by constructing the builder using {@link
 * FontFamilyUpdateRequest.FontFamily.Builder#Builder(List, int)} with {@code familyType} set to
 * {@link FontFamilyUpdateRequest.FontFamily#TYPE_FALLBACK_SUPPLEMENTAL}. The font file associated
 * with the supplemental family must also be updated with the request type {@link
 * FontFileUpdateRequest#TYPE_SUPPLEMENTAL}.
 *
 * <pre>
 * FontManager fm = getContext().getSystemService(FontManager.class);
 * fm.updateFontFamily(new FontFamilyUpdateRequest.Builder()
 *     .addFontFileUpdateRequest(new FontFileUpdateRequest(yourSupplementalFontFd, signature,
 *         FontFileUpdateRequest.TYPE_SUPPLEMENTAL))
 *     .addFontFamily(new FontFamilyUpdateRequest.FontFamily.Builder(
 *         Arrays.asList(
 *             new FontFamilyUpdateRequest.Font.Builder(
 *                 "YourSupplementalFont",
 *                 new FontStyle(FONT_WEIGHT_NORMAL, FONT_SLANT_UPRIGHT)
 *             ).build()),
 *         FontFamilyUpdateRequest.FontFamily.TYPE_FALLBACK_SUPPLEMENTAL)
 *         .build())
 *     .build(), fm.getFontConfig().getConfigVersion());
 * </pre>
 */
@SystemApi
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public final class FontFamilyUpdateRequest {

    /**
     * A font family definition.
     */
    public static final class FontFamily {

        /**
         * Indicates that the font family is a named font family.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        public static final int TYPE_NAMED = 0;

        /**
         * Indicates that the font family is a default fallback font family.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        public static final int TYPE_FALLBACK_DEFAULT = 1;

        /**
         * Indicates that the font family is a supplemental fallback font family.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        public static final int TYPE_FALLBACK_SUPPLEMENTAL = 2;

        /** @hide */
        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(prefix = { "TYPE_" }, value = {
                TYPE_NAMED,
                TYPE_FALLBACK_DEFAULT,
                TYPE_FALLBACK_SUPPLEMENTAL
        })
        public @interface FamilyType {}

        /**
         * Builds a {@link FontFamily}.
         */
        public static final class Builder {
            @NonNull private final String mName;
            @NonNull private final List<Font> mFonts;
            private @FamilyType int mFamilyType;

            /**
             * Constructs a {@link FontFamily.Builder} for a named font family.
             *
             * <p>A named font family is defined by a non-empty string identifier. This request
             * creates a new named fallback (for example, "sans-serif"). Because it always creates
             * a new named fallback, a named font family cannot be a supplemental font family.
             */
            public Builder(@NonNull String name, @NonNull List<Font> fonts) {
                Objects.requireNonNull(name);
                Preconditions.checkStringNotEmpty(name);
                Objects.requireNonNull(fonts);
                Preconditions.checkCollectionElementsNotNull(fonts, "fonts");
                Preconditions.checkCollectionNotEmpty(fonts, "fonts");
                mName = name;
                mFonts = new ArrayList<>(fonts);
                mFamilyType = TYPE_NAMED;
            }

            /**
             * Constructs a {@link FontFamily.Builder} for a fallback font family.
             *
             * <p>Both main fallback and supplemental font families are integrated into the system
             * fallback lists for all named fallbacks.
             *
             * <p>A supplemental font family coexists with the currently installed version and is
             * placed at the very bottom of the fallback stack with the lowest priority. Most text
             * will still be rendered by the original font; the supplemental font is only used as
             * a last resort if a code point is unsupported by both the original font and all other
             * system fonts. This is useful for adding new Unicode symbol coverage without
             * risking behavior changes in existing applications.
             *
             * <p>Note: A supplemental font family strictly requires a corresponding base fallback
             * font family to already be installed on the system; if the base font family is not
             * found, the installation of the supplemental font family will fail. Currently, only
             * installing or updating supplemental font families is supported. Attempting to
             * install or update a main fallback font family will fail with
             * {@link FontManager#RESULT_ERROR_OPERATION_NOT_SUPPORTED}.
             */
            @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
            public Builder(@NonNull List<Font> fonts, @FamilyType int familyType) {
                Objects.requireNonNull(fonts);
                Preconditions.checkCollectionElementsNotNull(fonts, "fonts");
                Preconditions.checkCollectionNotEmpty(fonts, "fonts");
                Preconditions.checkArgument(
                        familyType == TYPE_FALLBACK_DEFAULT
                                || familyType == TYPE_FALLBACK_SUPPLEMENTAL,
                        "Invalid fallback font family type");
                mName = "";
                mFonts = new ArrayList<>(fonts);
                mFamilyType = familyType;
            }

            /**
             * Adds a {@link Font} to the builder.
             *
             * @return This builder object.
             */
            public @NonNull Builder addFont(@NonNull Font font) {
                mFonts.add(font);
                return this;
            }

            /**
             * Builds a {@link FontFamily}.
             */
            public @NonNull FontFamily build() {
                return new FontFamily(mName, mFonts, mFamilyType);
            }
        }

        @NonNull
        private final String mName;
        @NonNull
        private final List<Font> mFonts;
        private final @FamilyType int mFamilyType;

        /**
         * Constructs a FontFamily.
         *
         * <p>A font family has a name to identify the font family. Apps can use {@link
         * android.graphics.Typeface#create(String, int)} or XML resources to use a specific font
         * family.
         *
         * <p>A font family consists of multiple fonts with different styles. The style information
         * can be specified by {@link Font}.
         *
         * @see android.graphics.Typeface#create(String, int)
         * @see Font
         */
        private FontFamily(
                @NonNull String name,
                @NonNull List<Font> fonts,
                @FamilyType int familyType) {
            mName = name;
            mFonts = fonts;
            mFamilyType = familyType;
        }

        /**
         * Returns whether the font family is a fallback font family or not.
         *
         * @return {@code true} if this font family is a fallback font family, {@code false}
         *     otherwise.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        @Hide
        public boolean isFallback() {
            return mFamilyType == TYPE_FALLBACK_DEFAULT ||
                    mFamilyType == TYPE_FALLBACK_SUPPLEMENTAL;
        }

        /**
         * Returns whether the font family is supplemental or not.
         *
         * @return {@code true} if this font family is supplemental, {@code false} otherwise.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        public boolean isSupplemental() {
            return mFamilyType == TYPE_FALLBACK_SUPPLEMENTAL;
        }

        /**
         * Returns the type of this font family.
         */
        @FlaggedApi(com.android.text.flags.Flags.FLAG_ADD_SUPPLEMENTAL_FONT)
        public @FamilyType int getFamilyType() {
            return mFamilyType;
        }

        /**
         * Returns the name of this family.
         */
        @NonNull
        public String getName() {
            return mName;
        }

        /**
         * Returns the fonts in this family.
         */
        @NonNull
        public List<Font> getFonts() {
            return mFonts;
        }
    }

    /**
     * A single entry in a font family representing a font.
     */
    public static final class Font {

        /**
         * Builds a {@link Font}.
         */
        public static final class Builder {
            private final@NonNull  String mPostScriptName;
            private final @NonNull FontStyle mStyle;
            private @NonNull List<FontVariationAxis> mAxes = Collections.emptyList();
            private @IntRange(from = 0) int mIndex = 0;

            /**
             * Construct a {@link Font.Builder}
             *
             * @param postScriptName The PostScript name of the font file to use. PostScript name is
             *                       in Name ID 6 field in 'name' table, as specified by OpenType
             *                       specification.
             * @param style          The style for this font.
             */
            public Builder(@NonNull String postScriptName, @NonNull FontStyle style) {
                Objects.requireNonNull(postScriptName);
                Preconditions.checkStringNotEmpty(postScriptName);
                Objects.requireNonNull(style);
                mPostScriptName = postScriptName;
                mStyle = style;
            }

            /**
             * A list of {@link FontVariationAxis} to specify axis tags and values for variable
             * fonts.
             */
            public @NonNull Builder setAxes(@NonNull List<FontVariationAxis> axes) {
                Objects.requireNonNull(axes);
                Preconditions.checkCollectionElementsNotNull(axes, "axes");
                mAxes = axes;
                return this;
            }

            /**
             * Sets font collection index for the Font.
             *
             * @see {@link android.R.attr#ttcIndex}.
             */
            public @NonNull Builder setIndex(@IntRange(from = 0) int index) {
                Preconditions.checkArgumentNonnegative(index);
                mIndex = index;
                return this;
            }

            /**
             * Build a {@link Font} instance.
             */
            public @NonNull Font build() {
                return new Font(mPostScriptName, mStyle, mIndex, mAxes);
            }
        }

        @NonNull
        private final String mPostScriptName;
        @NonNull
        private final FontStyle mStyle;
        @NonNull
        private final List<FontVariationAxis> mAxes;

        private final @IntRange(from = 0) int mIndex;

        /**
         * Constructs a FontStyleVariation.
         *
         * <p>A font has a PostScript name to identify the font file to use, a {@link FontStyle}
         * to specify the style, and a list of {@link FontVariationAxis} to specify axis tags and
         * values for variable fonts. If the font file identified by {@code postScriptName} is not a
         * variable font, {@code axes} must be empty.
         *
         * @param postScriptName The PostScript name of the font file to use. PostScript name is in
         *                       Name ID 6 field in 'name' table, as specified by OpenType
         *                       specification.
         * @param style          The style for this font.
         * @param index          The index of the font in the collection.
         * @param axes           A list of {@link FontVariationAxis} to specify axis tags and values
         *                       for variable fonts.
         */
        private Font(@NonNull String postScriptName, @NonNull FontStyle style,
                @IntRange(from = 0) int index, @NonNull List<FontVariationAxis> axes) {
            mPostScriptName = postScriptName;
            mStyle = style;
            mIndex = index;
            mAxes = axes;
        }

        /**
         * Returns PostScript name of the font file to use.
         */
        @NonNull
        public String getPostScriptName() {
            return mPostScriptName;
        }

        /**
         * Returns the style.
         */
        @NonNull
        public FontStyle getStyle() {
            return mStyle;
        }


        /**
         * Returns the list of {@link FontVariationAxis}.
         */
        @NonNull
        public List<FontVariationAxis> getAxes() {
            return mAxes;
        }

        /**
         * Returns the index of collection
         */
        public @IntRange(from = 0) int getIndex() {
            return mIndex;
        }
    }

    /**
     * Builds a {@link FontFamilyUpdateRequest}.
     */
    public static final class Builder {
        @NonNull
        private final List<FontFileUpdateRequest> mFontFileUpdateRequests = new ArrayList<>();
        @NonNull
        private final List<FontFamily> mFontFamilies = new ArrayList<>();

        /**
         * Constructs a FontFamilyUpdateRequest.Builder.
         */
        public Builder() {
        }

        /**
         * Adds a {@link FontFileUpdateRequest} to execute as a part of the constructed
         * {@link FontFamilyUpdateRequest}.
         *
         * @param request A font file update request.
         * @return This builder object.
         */
        @NonNull
        public Builder addFontFileUpdateRequest(@NonNull FontFileUpdateRequest request) {
            Objects.requireNonNull(request);
            mFontFileUpdateRequests.add(request);
            return this;
        }

        /**
         * Adds a font family to update an existing font family in the system font config or
         * add as a new font family to the system font config.
         *
         * @param fontFamily An font family definition to add or update.
         * @return This builder object.
         */
        @NonNull
        public Builder addFontFamily(@NonNull FontFamily fontFamily) {
            Objects.requireNonNull(fontFamily);
            mFontFamilies.add(fontFamily);
            return this;
        }

        /**
         * Builds a {@link FontFamilyUpdateRequest}.
         */
        @NonNull
        public FontFamilyUpdateRequest build() {
            return new FontFamilyUpdateRequest(mFontFileUpdateRequests, mFontFamilies);
        }
    }

    @NonNull
    private final List<FontFileUpdateRequest> mFontFiles;

    @NonNull
    private final List<FontFamily> mFontFamilies;

    private FontFamilyUpdateRequest(@NonNull List<FontFileUpdateRequest> fontFiles,
            @NonNull List<FontFamily> fontFamilies) {
        mFontFiles = fontFiles;
        mFontFamilies = fontFamilies;
    }

    /**
     * Returns the list of {@link FontFileUpdateRequest} that will be executed as a part of this
     * request.
     */
    @NonNull
    public List<FontFileUpdateRequest> getFontFileUpdateRequests() {
        return mFontFiles;
    }

    /**
     * Returns the list of {@link FontFamily} that will be updated in this request.
     */
    @NonNull
    public List<FontFamily> getFontFamilies() {
        return mFontFamilies;
    }
}
