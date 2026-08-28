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

package android.text.internal;

/** @hide */
parcelable SystemFont {
    /** Variable type axes constants. */
    const int VAR_TYPE_AXES_NONE = 0;
    const int VAR_TYPE_AXES_WGHT = 1;
    const int VAR_TYPE_AXES_ITAL = 2;

    /** Path to the font file. */
    @utf8InCpp String filePath;

    /** Path to the original font file before being updated, or empty string. */
    @utf8InCpp String originalPath;

    /** The PostScript name of the font. */
    @utf8InCpp String postScriptName;

    /** The weight value of the font. */
    int weight;

    /** The slant value of the font. */
    int slant;

    /** The index value of the font in the TTC file. */
    int index;

    /** The font variation settings. */
    @utf8InCpp String fontVariationSettings;

    /** The font family name if this font is a fallback font, or empty string. */
    @utf8InCpp String fontFamilyName;

    /** The variable type axes. */
    int varTypeAxes;
}
