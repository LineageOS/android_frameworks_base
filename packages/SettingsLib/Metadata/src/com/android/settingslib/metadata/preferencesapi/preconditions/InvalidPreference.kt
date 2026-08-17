/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.settingslib.metadata.preferencesapi.preconditions

import androidx.annotation.StringRes
import com.android.settingslib.metadata.KeyParameters
import com.android.settingslib.metadata.preferencesapi.Stability

/**
 * The getter is unavailable due to the value or state of another preference. The
 * otherPreferenceScreenKey/otherPreferenceKey/otherPreferenceParams should identify the problematic
 * preference (params being required only if the other preference is parameterised). The reason
 * should explain what is wrong.
 */
class InvalidPreference : Disallowed {
    constructor(
        // TODO: b/469055799 - Make these vals on primary constructor (or otherwise store them).
        otherPreferenceScreenKey: String,
        otherPreferenceKey: String,
        otherPreferenceParams: KeyParameters?,
        @StringRes reason: Int,
        stability: Stability = Stability.UNSTABLE,
    ) : super(reason, stability = stability)

    constructor(
        otherPreferenceScreenKey: String,
        otherPreferenceKey: String,
        otherPreferenceParams: KeyParameters?,
        reason: String,
        stability: Stability = Stability.UNSTABLE,
    ) : super(reason, stability = stability)

    constructor(
        otherPreferenceScreenKey: String,
        otherPreferenceKey: String,
        @StringRes reason: Int,
        stability: Stability = Stability.UNSTABLE,
    ) : this(
        otherPreferenceScreenKey,
        otherPreferenceKey,
        null,
        reason,
        stability,
    )

    constructor(
        otherPreferenceScreenKey: String,
        otherPreferenceKey: String,
        reason: String,
        stability: Stability = Stability.UNSTABLE,
    ) : this(
        otherPreferenceScreenKey,
        otherPreferenceKey,
        null,
        reason,
        stability,
    )
}
