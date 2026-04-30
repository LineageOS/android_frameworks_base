/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the \"License\");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an \"AS IS\" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.brightness.dialog.data.repository

import android.content.Intent
import android.content.Intent.EXTRA_BRIGHTNESS_DIALOG_WINDOW_TOKEN
import android.os.Binder
import android.os.Bundle
import android.os.UserHandle
import android.view.WindowManagerPolicyConstants.EXTRA_FROM_BRIGHTNESS_KEY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogShowRequest
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.broadcast.FakeBroadcastDispatcher
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.broadcast.mockBroadcastSender
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.settings.brightness.BrightnessDialog.ACTION_BRIGHTNESS_DIALOG_SHOWING
import com.android.systemui.settings.brightness.BrightnessDialog.PERMISSION_SELF
import com.android.systemui.testKosmosNew
import com.android.systemui.util.mockito.capture
import com.android.systemui.util.mockito.withArgCaptor
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.kotlin.eq

@SmallTest
@RunWith(AndroidJUnit4::class)
class BrightnessDialogVisibilityRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest = kosmos.brightnessDialogVisibilityRepositoryImpl

    @Test
    fun initialState_isInvisible() =
        kosmos.runTest {
            assertThat(underTest.visibility).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun showDialog_updatesState() =
        kosmos.runTest {
            underTest.showDialog(triggeredByBrightnessKey = true, triggerWindowToken = null)
            assertThat(underTest.visibility)
                .isEqualTo(
                    BrightnessDialogVisibilityModel.Visible(
                        triggeredByBrightnessKey = true,
                        triggerWindowToken = null,
                    )
                )

            val dummyToken = Binder()
            underTest.showDialog(triggeredByBrightnessKey = false, triggerWindowToken = dummyToken)
            assertThat(underTest.visibility)
                .isEqualTo(
                    BrightnessDialogVisibilityModel.Visible(
                        triggeredByBrightnessKey = false,
                        triggerWindowToken = dummyToken,
                    )
                )
        }

    @Test
    fun showDialog_sendsBroadcast() =
        kosmos.runTest {
            underTest.showDialog(triggeredByBrightnessKey = true, triggerWindowToken = null)

            val intent =
                withArgCaptor<Intent> {
                    verify(kosmos.mockBroadcastSender)
                        .sendBroadcastAsUser(capture(), eq(UserHandle.SYSTEM), eq(PERMISSION_SELF))
                }
            assertThat(intent.action).isEqualTo(ACTION_BRIGHTNESS_DIALOG_SHOWING)
        }

    @Test
    fun hideDialog_updatesState() =
        kosmos.runTest {
            underTest.showDialog(triggeredByBrightnessKey = true, triggerWindowToken = null)
            underTest.hideDialog()

            assertThat(underTest.visibility).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun showDialogExternalRequests_emitsOnBroadcast() =
        kosmos.runTest {
            val requests by testScope.collectLastValue(underTest.showDialogExternalRequests)
            val fakeBroadcastDispatcher = kosmos.broadcastDispatcher as FakeBroadcastDispatcher

            // Verify that the flow is active and registered a receiver
            assertThat(fakeBroadcastDispatcher.numReceiversRegistered).isEqualTo(1)

            // Simulate broadcast with EXTRA_FROM_BRIGHTNESS_KEY = true
            fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG).apply {
                    putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
                },
            )
            assertThat(requests)
                .isEqualTo(
                    BrightnessDialogShowRequest(
                        triggeredByKeyPress = true,
                        triggerWindowToken = null,
                    )
                )

            // Simulate broadcast with EXTRA_FROM_BRIGHTNESS_KEY = false
            fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG).apply {
                    putExtra(EXTRA_FROM_BRIGHTNESS_KEY, false)
                },
            )
            assertThat(requests)
                .isEqualTo(
                    BrightnessDialogShowRequest(
                        triggeredByKeyPress = false,
                        triggerWindowToken = null,
                    )
                )
        }

    @Test
    fun showDialogExternalRequests_emitsOnBroadcast_withWindowToken() =
        kosmos.runTest {
            val requests by testScope.collectLastValue(underTest.showDialogExternalRequests)
            val fakeBroadcastDispatcher = kosmos.broadcastDispatcher as FakeBroadcastDispatcher

            // Verify that the flow is active and registered a receiver
            assertThat(fakeBroadcastDispatcher.numReceiversRegistered).isEqualTo(1)

            // Simulate broadcast with EXTRA_BRIGHTNESS_DIALOG_WINDOW_TOKEN
            val testToken = Binder()
            fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG).apply {
                    putExtras(
                        Bundle().apply {
                            putBinder(EXTRA_BRIGHTNESS_DIALOG_WINDOW_TOKEN, testToken)
                        }
                    )
                },
            )
            assertThat(requests)
                .isEqualTo(
                    BrightnessDialogShowRequest(
                        triggeredByKeyPress = false,
                        triggerWindowToken = testToken,
                    )
                )
        }
}
