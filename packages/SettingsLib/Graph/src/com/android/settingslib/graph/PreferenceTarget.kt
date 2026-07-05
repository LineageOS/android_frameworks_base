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

package com.android.settingslib.graph

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** Defines how widely a preference applies. */
@Parcelize
enum class PreferenceTarget : Parcelable {
    /**
     * The preference applies to the entire device, meaning it is a global setting that is not
     * user-specific.
     */
    DEVICE,

    /** The preference applies to a specific user and their profiles. */
    PROFILE_GROUP,

    /** The preference applies to a specific user. */
    USER
}
