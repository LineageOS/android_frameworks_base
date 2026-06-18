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

package com.android.systemui.screencapture.record.camera.domain.interactor

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.domain.interactor.sharedPreferencesInteractor
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectValues
import com.android.systemui.kosmos.runTest
import com.android.systemui.screencapture.record.camera.domain.model.CameraTooltip
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.runner.RunWith

private const val FILE_NAME = "screen_capture_prefs"
private const val TOOLTIP_ADJUST_SHOWN = "tooltip_adjust_shown"
private const val TOOLTIP_CHANGE_SHAPE_SHOWN = "tooltip_change_shape_shown"

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureCameraTooltipsInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val underTest by lazy { kosmos.screenCaptureCameraTooltipsInteractor }

    @Test
    fun initialState_isInvisible() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Invisible)
        }

    @Test
    fun showTooltip_notShownYet_showsIt_andMarksAsShown() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.Adjust)
            assertThat(tooltips).contains(CameraTooltip.Adjust)

            assertThat(getBooleanFromPrefs(TOOLTIP_ADJUST_SHOWN, false)).isTrue()
        }

    @Test
    fun showTooltip_alreadyShown_doesNotShowIt() =
        kosmos.runTest {
            // Mark as shown in SharedPreferences first
            val prefs =
                kosmos.sharedPreferencesInteractor
                    .sharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                    .first()
            prefs.edit().putBoolean(TOOLTIP_ADJUST_SHOWN, true).commit()
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.Adjust)

            assertThat(tooltips).doesNotContain(CameraTooltip.Adjust)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Invisible)
        }

    @Test
    fun showTooltip_changeShape_notShownYet_showsIt_andMarksAsShown() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.ChangeShape)
            assertThat(tooltips).contains(CameraTooltip.ChangeShape)
            assertThat(getBooleanFromPrefs(TOOLTIP_CHANGE_SHAPE_SHOWN, false)).isTrue()
        }

    @Test
    fun showTooltip_thenDismiss_andTryToShowAgain_doesNotShow() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.Adjust)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Adjust)

            underTest.setTooltip(CameraTooltip.Invisible)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Invisible)

            underTest.setTooltip(CameraTooltip.Adjust)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Invisible)
        }

    @Test
    fun hideTooltip_hidesCorrespondingTooltip() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.Adjust)
            underTest.hideTooltip(CameraTooltip.Adjust)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Invisible)
        }

    @Test
    fun hideTooltip_notHidesAnotherTooltip() =
        kosmos.runTest {
            val tooltips by collectValues(underTest.tooltip)

            underTest.setTooltip(CameraTooltip.Adjust)
            underTest.hideTooltip(CameraTooltip.ChangeShape)
            assertThat(tooltips.last()).isEqualTo(CameraTooltip.Adjust)
        }

    private suspend fun Kosmos.getBooleanFromPrefs(key: String, default: Boolean): Boolean {
        return sharedPreferencesInteractor
            .sharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .first()
            .getBoolean(key, default)
    }
}
