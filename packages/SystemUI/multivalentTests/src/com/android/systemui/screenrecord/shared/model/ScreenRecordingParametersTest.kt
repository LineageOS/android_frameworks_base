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

package com.android.systemui.screenrecord.shared.model

import android.os.Parcel
import androidx.core.os.use
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.screenrecord.RecordingServiceStrings
import com.android.systemui.screenrecord.ScreenRecordingAudioSource
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenRecordingParametersTest : SysuiTestCase() {

    @Test
    fun parcelAndUnparcel_defaultParameters_isEqual() {
        val original =
            ScreenRecordingParameters(
                captureTarget = null,
                audioSource = ScreenRecordingAudioSource.NONE,
                displayId = 0,
                shouldShowTaps = false,
            )
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
    }

    @Test
    fun parcelAndUnparcel_allParameters_isEqual() {
        val original =
            ScreenRecordingParameters(
                captureTarget = null,
                audioSource = ScreenRecordingAudioSource.MIC,
                displayId = 1,
                shouldShowTaps = true,
                shouldShowSeconds = true,
                notificationId = 123,
                recordingStrings = RecordingServiceStrings(),
            )
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
    }

    private fun writeAndReadParcel(original: ScreenRecordingParameters): ScreenRecordingParameters {
        return Parcel.obtain().use {
            original.writeToParcel(it, 0)
            it.setDataPosition(0)
            ScreenRecordingParameters.createFromParcel(it)
        }
    }
}
