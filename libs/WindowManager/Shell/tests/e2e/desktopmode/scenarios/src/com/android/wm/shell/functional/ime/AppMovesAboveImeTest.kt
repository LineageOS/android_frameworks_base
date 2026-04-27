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

package com.android.wm.shell.functional.ime

import android.content.res.Configuration
import android.platform.test.annotations.Postsubmit
import android.platform.test.rule.ScreenRecordRule
import android.tools.Rotation
import androidx.test.platform.app.InstrumentationRegistry
import com.android.wm.shell.scenarios.AppMovesAboveIme
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Functional test for [AppMovesAboveIme], running in multiple orientations. */
@RunWith(Parameterized::class)
@Postsubmit
@ScreenRecordRule.ScreenRecord
class AppMovesAboveImeTest(private val rotation: Rotation) : AppMovesAboveIme(rotation = rotation) {

    @Before
    fun skipIfKeyboardAttached() {
        assumeFalse(
            "Skipping test: Physical keyboard detected (IME may be hidden)",
            hasPhysicalKeyboard(),
        )
    }

    private fun hasPhysicalKeyboard(): Boolean {
        val config =
            InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration
        return config.keyboard == Configuration.KEYBOARD_QWERTY
    }

    companion object {
        @Parameterized.Parameters(name = "rotation={0}")
        @JvmStatic
        fun data(): Collection<Array<Any>> {
            return listOf(arrayOf(Rotation.ROTATION_0), arrayOf(Rotation.ROTATION_270))
        }
    }
}
