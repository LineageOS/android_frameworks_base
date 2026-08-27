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

import android.text.internal.SystemFontFamily;
import android.text.internal.SystemFontFamilyAlias;
import android.text.internal.SystemNamedFamilyList;
import android.text.internal.SystemFontFamilyLocaleFallback;

/** @hide */
parcelable SystemFontConfig {
    /** The ordered list of font families available in the system. */
    List<SystemFontFamily> families;

    /** The list of aliases. */
    List<SystemFontFamilyAlias> aliases;

    /** The list of named font families. */
    List<SystemNamedFamilyList> namedFamilyLists;

    /** The list of locale fallback customizations. */
    List<SystemFontFamilyLocaleFallback> localeFallbackCustomizations;

    /** The last modified time in milliseconds. */
    long lastModifiedTimeMillis;

    /** The configuration version. */
    int configVersion;
}
