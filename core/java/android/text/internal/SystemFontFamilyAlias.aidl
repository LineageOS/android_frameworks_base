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
parcelable SystemFontFamilyAlias {
    /** The name of the alias. */
    @utf8InCpp String name;

    /** The original font family name that this alias points to. */
    @utf8InCpp String toName;

    /** The font weight of the original font family. */
    int weight;
}
