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

@file:Suppress("NOTHING_TO_INLINE", "KotlinConstantConditions")

package com.android.compose.animation.scene.util

import com.android.compose.animation.scene.Flags
import com.android.systemui.util.Compile
import kotlin.reflect.KFunction0

internal object StlFlags {
    val redesignElementState = Flag(Flags::redesignElementState)
    val cacheElementState = Flag(Flags::cacheElementState)
}

internal class Flag(private val isEnabledBlock: KFunction0<Boolean>) {

    /** The name of the flag. */
    val name: String = isEnabledBlock.name

    /** Whether the flag is enabled. */
    inline val isEnabled: Boolean
        get() = isEnabledBlock.invoke()

    /** Mimic the original aconfig Flags object `.myFlagName()` flag access */
    inline operator fun invoke(): Boolean = isEnabled

    inline fun assertInNewMode() {
        if (Compile.IS_DEBUG) {
            check(isEnabled) { "New code path not supported when $name is disabled." }
        }
    }

    inline fun assertInLegacyMode() {
        if (Compile.IS_DEBUG) {
            check(!isEnabled) { "Legacy code path not supported when $name is enabled." }
        }
    }
}
