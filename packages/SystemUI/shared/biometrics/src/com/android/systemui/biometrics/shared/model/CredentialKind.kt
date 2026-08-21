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

package com.android.systemui.biometrics.shared.model

import com.android.internal.widget.LockPatternUtils

/** Type of device credential (PIN, Pattern, Password) configured for a user. */
enum class CredentialKind {
    None,
    Pin,
    Pattern,
    Password;

    companion object {
        fun fromLockPatternUtilsType(type: Int): CredentialKind =
            when (type) {
                LockPatternUtils.CREDENTIAL_TYPE_PATTERN -> Pattern
                LockPatternUtils.CREDENTIAL_TYPE_PIN -> Pin
                LockPatternUtils.CREDENTIAL_TYPE_PASSWORD -> Password
                LockPatternUtils.CREDENTIAL_TYPE_NONE -> None
                else -> None
            }
    }
}
