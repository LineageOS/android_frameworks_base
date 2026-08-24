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

package com.android.server.autofill

import android.content.Intent
import android.service.autofill.AutofillUiService
import android.service.autofill.IAutofillUiService

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest

import com.google.common.truth.Truth.assertThat

import org.junit.Test
import org.junit.runner.RunWith

/** Unit tests for [AutofillUiService]. */
@SmallTest
@RunWith(AndroidJUnit4::class)
class AutofillUiServiceTest {

    private class TestAutofillUiService : AutofillUiService()

    private val service: AutofillUiService = TestAutofillUiService()

    @Test
    fun serviceAction_hasExpectedValue() {
        assertThat(AutofillUiService.SERVICE_ACTION)
            .isEqualTo("android.service.autofill.AutofillUiService")
    }

    @Test
    fun uiTypeConstants_haveExpectedValues() {
        assertThat(AutofillUiService.UI_TYPE_NONE).isEqualTo(0)
        assertThat(AutofillUiService.UI_TYPE_DROPDOWN).isEqualTo(1)
        assertThat(AutofillUiService.UI_TYPE_FILL_DIALOG).isEqualTo(2)
        assertThat(AutofillUiService.UI_TYPE_SAVE_DIALOG).isEqualTo(3)
        assertThat(AutofillUiService.UI_TYPE_MESSAGE).isEqualTo(4)
    }

    @Test
    fun uiTypeToString_returnsNamesForKnownValues() {
        assertThat(AutofillUiService.uiTypeToString(AutofillUiService.UI_TYPE_NONE))
            .isEqualTo("UI_TYPE_NONE")
        assertThat(AutofillUiService.uiTypeToString(AutofillUiService.UI_TYPE_DROPDOWN))
            .isEqualTo("UI_TYPE_DROPDOWN")
        assertThat(AutofillUiService.uiTypeToString(AutofillUiService.UI_TYPE_FILL_DIALOG))
            .isEqualTo("UI_TYPE_FILL_DIALOG")
        assertThat(AutofillUiService.uiTypeToString(AutofillUiService.UI_TYPE_SAVE_DIALOG))
            .isEqualTo("UI_TYPE_SAVE_DIALOG")
        assertThat(AutofillUiService.uiTypeToString(AutofillUiService.UI_TYPE_MESSAGE))
            .isEqualTo("UI_TYPE_MESSAGE")
    }

    @Test
    fun uiTypeToString_returnsHexForUnknownValue() {
        assertThat(AutofillUiService.uiTypeToString(999)).isEqualTo(Integer.toHexString(999))
    }

    @Test
    fun onBind_withServiceActionIntent_returnsUiServiceBinder() {
        val binder = service.onBind(Intent(AutofillUiService.SERVICE_ACTION))

        assertThat(binder).isNotNull()
        assertThat(IAutofillUiService.Stub.asInterface(binder)).isNotNull()
    }

    @Test
    fun onBind_withNullAction_returnsNull() {
        assertThat(service.onBind(Intent())).isNull()
    }

    @Test
    fun onBind_withDifferentAction_returnsNull() {
        assertThat(service.onBind(Intent("android.service.autofill.AutofillService"))).isNull()
    }
}
