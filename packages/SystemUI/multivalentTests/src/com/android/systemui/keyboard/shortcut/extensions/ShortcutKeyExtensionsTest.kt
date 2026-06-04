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

package com.android.systemui.keyboard.shortcut.extensions

import android.content.Context
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyboard.shortcut.shared.model.ShortcutKey
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class ShortcutKeyExtensionsTest(private val params: TestParams) : SysuiTestCase() {

    data class TestParams(
        val shortcutKey: ShortcutKey,
        val expectedDescriptionFetcher: (Context) -> String,
    ) {
        override fun toString(): String {
            // Ensure a stable test name using the shortcut key, avoiding instability from synthetic
            // data class signatures.
            return "shortcutKey=$shortcutKey"
        }
    }

    @Test
    fun toContentDescription_returnsExpectedDescription() {
        val actual = params.shortcutKey.toContentDescription(context)
        val expected = params.expectedDescriptionFetcher(context)

        assertThat(actual).isEqualTo(expected)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun data() =
            listOf(
                // Special Punctuation Cases
                TestParams(
                    ShortcutKey.Text("/"),
                    { it.getString(R.string.shortcut_helper_key_combinations_forward_slash) },
                ),
                TestParams(
                    ShortcutKey.Text("["),
                    { it.getString(R.string.shortcut_helper_key_combinations_left_square_bracket) },
                ),
                TestParams(
                    ShortcutKey.Text("]"),
                    { it.getString(R.string.shortcut_helper_key_combinations_right_square_bracket) },
                ),
                TestParams(
                    ShortcutKey.Text("."),
                    { it.getString(R.string.shortcut_helper_key_combinations_period) },
                ),
                TestParams(
                    ShortcutKey.Text("-"),
                    { it.getString(R.string.shortcut_helper_key_combinations_minus) },
                ),

                // Default Punctuation Cases
                TestParams(ShortcutKey.Text(";"), { ";" }),
                TestParams(ShortcutKey.Text(","), { "," }),

                // Default Alphanumeric Cases
                TestParams(ShortcutKey.Text("A"), { "A" }),
                TestParams(ShortcutKey.Text("B"), { "B" }),
                TestParams(ShortcutKey.Text("3"), { "3" }),
            )
    }
}
