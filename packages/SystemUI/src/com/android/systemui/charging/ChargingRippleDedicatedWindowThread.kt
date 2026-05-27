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

package com.android.systemui.charging

import com.android.systemui.Flags
import com.android.systemui.flags.FlagToken
import com.android.systemui.flags.RefactorFlagUtils

/** Helper for reading the charging_ripple_dedicated_window_thread flag state. */
@Suppress("NOTHING_TO_INLINE")
object ChargingRippleDedicatedWindowThread {
    const val FLAG_NAME = Flags.FLAG_CHARGING_RIPPLE_DEDICATED_WINDOW_THREAD

    /** A token used for dependency declaration. */
    val token: FlagToken
        get() = FlagToken(FLAG_NAME, isEnabled)

    /** Whether the flag is enabled. */
    @JvmStatic
    inline val isEnabled
        get() = Flags.chargingRippleDedicatedWindowThread()

    @JvmStatic
    inline fun isUnexpectedlyInLegacyMode() =
        RefactorFlagUtils.isUnexpectedlyInLegacyMode(isEnabled, FLAG_NAME)

    @JvmStatic
    inline fun assertInLegacyMode() = RefactorFlagUtils.assertInLegacyMode(isEnabled, FLAG_NAME)
}
