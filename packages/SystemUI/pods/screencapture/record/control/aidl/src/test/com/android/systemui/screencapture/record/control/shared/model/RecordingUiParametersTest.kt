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

import android.content.ComponentName
import android.os.Parcel
import android.os.UserHandle
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

private val testCaller =
    CallerParameters(ComponentName("pkg.test", "cls.test"), UserHandle.USER_CURRENT)

@SmallTest
@RunWith(AndroidJUnit4::class)
class RecordingUiParametersTest : SysuiTestCase() {

    @Test
    fun parcelAndUnparcel_defaultRecordingUiParameters_isEqual() {
        val original = RecordingUiParameters()
        val parcel = Parcel.obtain()
        val parceled =
            try {
                original.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                RecordingUiParameters.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
        assertThat(parceled).isEqualTo(original)
    }

    @Test
    fun parcelAndUnparcel_recordingUiParameters_isEqual() {
        val original =
            RecordingUiParameters(
                /* selfie= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
                /* markup= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ false),
                /*touches= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
                /*  micAudio= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
                /* deviceAudio= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
                /* lowQuality= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
                /* longerDuration= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
                /* hevc= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
                /* isScreenshotAllowed= */ false,
                /* shouldShowPostRecording= */ false,
                /* recordingTargets= */ setOf(
                    RecordingTarget.SINGLE_APP,
                    RecordingTarget.SCREEN_REGION,
                ),
                /*defaultRecordingTarget= */ RecordingTarget.SINGLE_APP,
                /*caller= */ testCaller,
                /* outputUri= */ "content://media/external/video/media/123".toUri(),
            )
        val parcel = Parcel.obtain()
        val parceled =
            try {
                original.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                RecordingUiParameters.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
        assertThat(parceled).isEqualTo(original)
    }

    @Test(expected = IllegalArgumentException::class)
    fun init_defaultTargetNotInRecordingTargets_throwsException() {
        RecordingUiParameters(
            /* selfie= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
            /* markup= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ false),
            /* touches= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* micAudio= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
            /* deviceAudio= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* lowQuality= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* longerDuration= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* hevc= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* isScreenshotAllowed= */ false,
            /* shouldShowPostRecording= */ false,
            /* recordingTargets= */ setOf(RecordingTarget.ENTIRE_SCREEN),
            /* defaultRecordingTarget= */ RecordingTarget.SINGLE_APP,
            /* caller = */ testCaller,
            /* outputUri= */ "content://media/external/video/media/123".toUri(),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun init_emptyRecordingTargets_throwsException() {
        RecordingUiParameters(
            /* selfie= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
            /* markup= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ false),
            /* touches= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* micAudio= */ BooleanSetting(/* isAllowed= */ false, /* isEnabled= */ false),
            /* deviceAudio= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* lowQuality= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* longerDuration= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* hevc= */ BooleanSetting(/* isAllowed= */ true, /* isEnabled= */ true),
            /* isScreenshotAllowed= */ false,
            /* shouldShowPostRecording= */ false,
            /* recordingTargets= */ setOf(),
            /* defaultRecordingTarget= */ RecordingTarget.SINGLE_APP,
            /* caller = */ testCaller,
            /* outputUri= */ "content://media/external/video/media/123".toUri(),
        )
    }
}
