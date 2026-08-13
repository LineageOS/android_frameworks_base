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

package com.android.settingslib.metadata.preferencesapi.types

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegexStringTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun convertInternalToExternal_matchesRegex_returnsValue() {
        val regexString = RegexString("^[a-z]+$")
        assertThat(regexString.convertInternalToExternal("hello")).isEqualTo("hello")
    }

    @Test
    fun convertInternalToExternal_notMatchesRegex_throwsException() {
        val regexString = RegexString("^[a-z]+$")
        assertThrows(IllegalArgumentException::class.java) {
            regexString.convertInternalToExternal("HELLO123")
        }
    }

    @Test
    fun convertExternalToInternal_matchesRegex_returnsValue() {
        val regexString = RegexString("^[a-z]+$")
        assertThat(regexString.convertExternalToInternal("hello")).isEqualTo("hello")
    }

    @Test
    fun convertExternalToInternal_notMatchesRegex_throwsException() {
        val regexString = RegexString("^[a-z]+$")
        assertThrows(IllegalArgumentException::class.java) {
            regexString.convertExternalToInternal("HELLO123")
        }
    }

    @Test
    fun getDescription_returnsRegexDescription() {
        val regexString = RegexString("^[0-9]+$")
        assertThat(regexString.getDescription(context))
            .isEqualTo("A string matching the regular expression: ^[0-9]+$")
    }

    @Test
    fun getKey_returnsRegexKey() {
        val regexString = RegexString("^[a-z]+$")
        assertThat(regexString.getKey()).isEqualTo("RegexString:^[a-z]+$")
    }
}
