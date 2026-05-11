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

package com.android.systemui.brightness.dialog.domain.interactor

import android.content.Intent
import android.view.WindowManagerPolicyConstants.EXTRA_FROM_BRIGHTNESS_KEY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.brightness.dialog.data.repository.brightnessDialogVisibilityRepositoryImpl
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.broadcast.FakeBroadcastDispatcher
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.testKosmosNew
import com.android.systemui.volume.dialog.data.repository.volumeDialogVisibilityRepository
import com.android.systemui.volume.dialog.shared.model.VolumeDialogVisibilityModel
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@OptIn(ExperimentalCoroutinesApi::class)
class BrightnessDialogVisibilityInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest =
        kosmos.brightnessDialogVisibilityInteractorImpl.apply { activateIn(kosmos.testScope) }

    @Before
    fun setUp() {
        kosmos.fakeAccessibilityRepository.setRecommendedTimeout(3.seconds)
        kosmos.shadeTestUtil.setQsExpansion(0f)
    }

    @Test
    fun initialState_isInvisible() =
        kosmos.runTest {
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun show_updatesRepository() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = true, triggerWindowToken = null)
            assertThat(kosmos.brightnessDialogVisibilityRepositoryImpl.visibility)
                .isEqualTo(
                    BrightnessDialogVisibilityModel.Visible(
                        triggeredByBrightnessKey = true,
                        triggerWindowToken = null,
                    )
                )
        }

    @Test
    fun hide_updatesRepository() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = true, triggerWindowToken = null)
            underTest.hide()
            assertThat(kosmos.brightnessDialogVisibilityRepositoryImpl.visibility)
                .isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun externalRequest_showsDialog() =
        kosmos.runTest {
            val fakeBroadcastDispatcher = kosmos.broadcastDispatcher as FakeBroadcastDispatcher
            fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG).apply {
                    putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
                },
            )

            assertThat(underTest.state)
                .isEqualTo(
                    BrightnessDialogVisibilityModel.Visible(
                        triggeredByBrightnessKey = true,
                        triggerWindowToken = null,
                    )
                )
        }

    @Test
    fun externalRequest_ignoredIfShadeExpanded() =
        kosmos.runTest {
            kosmos.shadeTestUtil.setShadeAndQsExpansion(0f, 1f)

            val fakeBroadcastDispatcher = kosmos.broadcastDispatcher as FakeBroadcastDispatcher
            fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(
                context,
                Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG).apply {
                    putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
                },
            )
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun timeout_hidesDialog_ifTriggeredByKey() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = true, triggerWindowToken = null)

            testScope.testScheduler.advanceTimeBy(3001)
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun timeout_doesNotHide_ifNotTriggeredByKey() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = false, triggerWindowToken = null)

            testScope.testScheduler.advanceTimeBy(3001)
            assertThat(underTest.state)
                .isInstanceOf(BrightnessDialogVisibilityModel.Visible::class.java)
        }

    @Test
    fun onUserInteraction_resetsTimeout() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = true, triggerWindowToken = null)

            testScope.testScheduler.advanceTimeBy(2000)
            underTest.onUserInteraction(isPressed = true)

            testScope.testScheduler.advanceTimeBy(2000)
            assertThat(underTest.state)
                .isInstanceOf(BrightnessDialogVisibilityModel.Visible::class.java)

            underTest.onUserInteraction(isPressed = false)
            testScope.testScheduler.advanceTimeBy(3001)
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun shadeExpansion_hidesDialog() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = false, triggerWindowToken = null)

            kosmos.shadeTestUtil.setQsExpansion(1f)
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }

    @Test
    fun volumeDialogShowing_hidesDialog() =
        kosmos.runTest {
            underTest.show(triggeredByBrightnessKey = false, triggerWindowToken = null)

            kosmos.volumeDialogVisibilityRepository.updateVisibility {
                VolumeDialogVisibilityModel.Visible(1, true, 1)
            }
            assertThat(underTest.state).isEqualTo(BrightnessDialogVisibilityModel.Invisible)
        }
}
