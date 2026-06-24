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

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneNumberTest {

    @Test
    fun convertInternalToExternal_validNumber_returnsValue() {
        assertThat(PhoneNumber.convertInternalToExternal("+1234567890")).isEqualTo("+1234567890")
        assertThat(PhoneNumber.convertInternalToExternal("1234567890")).isEqualTo("1234567890")
        assertThat(PhoneNumber.convertInternalToExternal("")).isEqualTo("")
    }

    @Test
    fun convertInternalToExternal_invalidNumber_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            PhoneNumber.convertInternalToExternal("invalid_phone")
        }
    }

    @Test
    fun convertExternalToInternal_validNumber_returnsValue() {
        assertThat(PhoneNumber.convertExternalToInternal("+1234567890")).isEqualTo("+1234567890")
        assertThat(PhoneNumber.convertExternalToInternal("1234567890")).isEqualTo("1234567890")
        assertThat(PhoneNumber.convertExternalToInternal("")).isEqualTo("")
    }

    @Test
    fun convertExternalToInternal_invalidNumber_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            PhoneNumber.convertExternalToInternal("invalid_phone")
        }
    }

    @Test
    fun getKey_returnsPhoneNumber() {
        assertThat(PhoneNumber.getKey()).isEqualTo("PhoneNumber")
    }
}
