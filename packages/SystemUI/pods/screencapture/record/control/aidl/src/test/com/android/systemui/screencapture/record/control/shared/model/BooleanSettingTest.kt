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

package com.android.systemui.screencapture.record.control.shared.model

import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class BooleanSettingTest : SysuiTestCase() {

    @Test
    fun parcelAndUnparcel_booleanSetting_isEqual() {
        val original = BooleanSetting(isAllowed = true, isEnabled = true)
        val parcel = Parcel.obtain()
        val parceled =
            try {
                original.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                BooleanSetting.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
        assertThat(parceled).isEqualTo(original)
    }

    @Test(expected = IllegalArgumentException::class)
    fun init_notAllowedButEnabled_throwsException() {
        BooleanSetting(isAllowed = false, isEnabled = true)
    }
}
