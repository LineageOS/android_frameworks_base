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

import android.text.internal.SystemFont;

/** @hide */
parcelable SystemFontFamily {
    /** Variant constants. */
    const int VARIANT_DEFAULT = 0;
    const int VARIANT_COMPACT = 1;
    const int VARIANT_ELEGANT = 2;

    /** Preload strategy constants. */
    const int PRELOAD_STRATEGY_LOCALE = 0;
    const int PRELOAD_STRATEGY_ALWAYS = 1;
    const int PRELOAD_STRATEGY_NONE = 2;

    /** The list of fonts in this family. */
    List<SystemFont> fonts;

    /** The locale list as comma-separated BCP 47 language tags. */
    @utf8InCpp String localeList;

    /** The font variant. */
    int variant;

    /** The preload strategy. */
    int preloadStrategy;
}
