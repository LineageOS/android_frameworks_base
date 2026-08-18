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

package com.android.systemui.screencapture.record.domain.interactor

import android.content.ComponentName
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureLabelRepository
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.shared.model.recordingUiParameters
import com.android.systemui.screencapture.common.shared.model.screenCaptureUiParameters
import com.android.systemui.screencapture.record.control.shared.model.CallerParameters
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class WarningMessageInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest: WarningMessageInteractor by lazy { kosmos.warningMessageInteractor }

    @Test
    fun getMessage_noCallerApp_returnsGenericWarningMessages() = kosmos.runTest {
        kosmos.screenCaptureUiParameters =
            ScreenCaptureUiParameters.Record(
                recordingUiParameters = recordingUiParameters(caller = null)
            )

        assertThat(underTest.getMessage(isEntireScreen = true))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_entire_screen)
            )

        assertThat(underTest.getMessage(isEntireScreen = false))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_single_app)
            )
    }

    @Test
    fun getMessage_withCallerAppButLabelLoadFails_returnsGenericWarningMessages() = kosmos.runTest {
        val component = ComponentName("pkg.test", "cls.test")
        kosmos.screenCaptureUiParameters =
            ScreenCaptureUiParameters.Record(
                recordingUiParameters =
                    recordingUiParameters(caller = CallerParameters(component, 0))
            )
        fakeScreenCaptureLabelRepository.fakeLabel = Result.failure(Exception())

        assertThat(underTest.getMessage(isEntireScreen = true))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_entire_screen)
            )

        assertThat(underTest.getMessage(isEntireScreen = false))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_single_app)
            )
    }

    @Test
    fun getMessage_withCallerApp_returnsWarningMessagesWithAppLabel() = kosmos.runTest {
        val component = ComponentName("pkg.test", "cls.test")
        val appLabel = "My Test App"
        fakeScreenCaptureLabelRepository.fakeLabel = Result.success(appLabel)

        kosmos.screenCaptureUiParameters =
            ScreenCaptureUiParameters.Record(
                recordingUiParameters =
                    recordingUiParameters(caller = CallerParameters(component, 0))
            )

        assertThat(underTest.getMessage(isEntireScreen = true))
            .isEqualTo(
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_entire_screen_with_app,
                    appLabel,
                )
            )

        assertThat(underTest.getMessage(isEntireScreen = false))
            .isEqualTo(
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app,
                    appLabel,
                )
            )
    }

    @Test
    fun getMessage_withCallerAppAndUri_returnsWarningMessagesWithAppLabelAndUri() = kosmos.runTest {
        val component = ComponentName("pkg.test", "cls.test")
        val appLabel = "My Test App"
        val outputUri = mock<android.net.Uri>()
        fakeScreenCaptureLabelRepository.fakeLabel = Result.success(appLabel)

        kosmos.screenCaptureUiParameters =
            ScreenCaptureUiParameters.Record(
                recordingUiParameters =
                    recordingUiParameters(
                        caller = CallerParameters(component, 0),
                        outputUri = outputUri,
                    )
            )

        assertThat(underTest.getMessage(isEntireScreen = true))
            .isEqualTo(
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_entire_screen_with_app_and_uri,
                    appLabel,
                    appLabel,
                )
            )

        assertThat(underTest.getMessage(isEntireScreen = false))
            .isEqualTo(
                context.getString(
                    R.string.screenrecord_permission_dialog_warning_single_app_with_app_and_uri,
                    appLabel,
                    appLabel,
                )
            )
    }

    @Test
    fun getMessage_withUriWithoutCallerApp_returnsGenericWarningMessages() = kosmos.runTest {
        val outputUri = mock<android.net.Uri>()
        kosmos.screenCaptureUiParameters =
            ScreenCaptureUiParameters.Record(
                recordingUiParameters = recordingUiParameters(caller = null, outputUri = outputUri)
            )

        assertThat(underTest.getMessage(isEntireScreen = true))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_entire_screen)
            )

        assertThat(underTest.getMessage(isEntireScreen = false))
            .isEqualTo(
                context.getString(R.string.screenrecord_permission_dialog_warning_single_app)
            )
    }
}
