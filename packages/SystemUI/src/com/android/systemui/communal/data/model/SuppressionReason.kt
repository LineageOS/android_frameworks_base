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

package com.android.systemui.communal.data.model

sealed interface SuppressionReason {
    val isSuppressed: Boolean

    /** Suppress hub automatically opening due to Android Auto projection */
    data object ReasonCarProjection : SuppressionReason {
        override val isSuppressed: Boolean = false
    }

    /** Suppress hub due to device policy */
    data object ReasonDevicePolicy : SuppressionReason {
        override val isSuppressed: Boolean = true
    }

    /** Suppress hub due to the user disabling the setting */
    data object ReasonSettingDisabled : SuppressionReason {
        override val isSuppressed: Boolean = true
    }

    /** Suppress hub due to the user being locked */
    data object ReasonUserLocked : SuppressionReason {
        override val isSuppressed: Boolean = true
    }

    /** Suppress hub due the a secondary user being active */
    data object ReasonSecondaryUser : SuppressionReason {
        override val isSuppressed: Boolean = true
    }

    /** Suppress hub due to the flag being disabled */
    data object ReasonFlagDisabled : SuppressionReason {
        override val isSuppressed: Boolean = true
    }

    /** Suppress hub due to an unknown reason, used as initial state and in tests */
    data object ReasonUnknown : SuppressionReason {
        override val isSuppressed: Boolean = true
    }
}
