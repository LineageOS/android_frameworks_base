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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.graphics.RectF
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.systemui.Flags.FLAG_SCENE_CONTAINER
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.data.repository.fakeShadeDisplaysRepository
import com.android.systemui.statusbar.core.StatusBarForDesktop
import com.android.systemui.statusbar.pipeline.shared.domain.HomeStatusBarHelper.transitionKeyguardToGone
import com.android.systemui.statusbar.policy.data.repository.fakeDeviceProvisioningRepository
import com.android.systemui.statusbar.quickactions.calendar.ui.viewmodel.calendarPopupViewModelFactory
import com.android.systemui.statusbar.quickactions.data.repository.quickActionChipsRepository
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class LargeScreenStatusBarViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val sceneInteractor = kosmos.sceneInteractor

    private lateinit var underTest: LargeScreenStatusBarViewModel

    @Before
    fun setUp() {
        underTest = kosmos.largeScreenStatusBarViewModel.also { it.activateIn(testScope) }
    }

    @Test
    fun isVisible_goneAndPrimaryDisplay_isTrue() =
        testScope.runTest {
            kosmos.transitionKeyguardToGone()
            assertThat(underTest.isVisible).isTrue()
        }

    @Test
    fun isVisible_goneAndSecondaryDisplay_isTrue() =
        testScope.runTest {
            val underTestForExternalDisplay =
                kosmos.largeScreenStatusBarViewModelFactory.create(EXTERNAL_DISPLAY)
            underTestForExternalDisplay.activateIn(testScope)

            kosmos.transitionKeyguardToGone()
            assertThat(underTestForExternalDisplay.isVisible).isTrue()
        }

    @Test
    fun isVisible_lockscreenAndPrimaryDisplay_isTrue() =
        testScope.runTest {
            sceneInteractor.changeScene(Scenes.Lockscreen, "testing")
            assertThat(underTest.isVisible).isTrue()
        }

    @Test
    fun isVisible_lockscreenAndSecondaryDisplay_isFalse() =
        testScope.runTest {
            val underTestForExternalDisplay =
                kosmos.largeScreenStatusBarViewModelFactory.create(EXTERNAL_DISPLAY)
            underTestForExternalDisplay.activateIn(testScope)

            sceneInteractor.changeScene(Scenes.Lockscreen, "testing")
            assertThat(underTestForExternalDisplay.isVisible).isFalse()
        }

    @Test
    fun isVisible_bouncerAndPrimaryDisplay_isFalse() =
        testScope.runTest {
            sceneInteractor.showOverlay(Overlays.Bouncer, "testing")
            assertThat(underTest.isVisible).isFalse()
        }

    @Test
    fun isVisible_bouncerAndSecondaryDisplay_isFalse() =
        testScope.runTest {
            val underTestForExternalDisplay =
                kosmos.largeScreenStatusBarViewModelFactory.create(EXTERNAL_DISPLAY)
            underTestForExternalDisplay.activateIn(testScope)

            sceneInteractor.showOverlay(Overlays.Bouncer, "testing")
            assertThat(underTestForExternalDisplay.isVisible).isFalse()
        }

    @Test
    @EnableFlags(FLAG_SCENE_CONTAINER, StatusBarForDesktop.FLAG_NAME)
    fun isDateTimeChipHighlighted_calendarPanelActiveOnThisDisplay_true() =
        kosmos.runTest {
            fakeShadeDisplaysRepository.setPendingDisplayId(DEFAULT_DISPLAY)
            showOverlay(Overlays.QuickActions)

            val fakeRepo = kosmos.quickActionChipsRepository
            fakeRepo.setActivePanel(
                QuickActionPanelModel(
                    chipId = QuickActionChipId.Calendar,
                    anchorBounds = RectF(),
                    panelContentViewModelFactory = kosmos.calendarPopupViewModelFactory,
                )
            )

            assertThat(underTest.isDateTimeChipHighlighted).isTrue()
        }

    @Test
    @EnableFlags(FLAG_SCENE_CONTAINER, StatusBarForDesktop.FLAG_NAME)
    fun isDateTimeChipHighlighted_calendarPanelActiveOnOtherDisplay_false() =
        kosmos.runTest {
            fakeShadeDisplaysRepository.setPendingDisplayId(EXTERNAL_DISPLAY)
            showOverlay(Overlays.QuickActions)

            val fakeRepo = kosmos.quickActionChipsRepository
            fakeRepo.setActivePanel(
                QuickActionPanelModel(
                    chipId = QuickActionChipId.Calendar,
                    anchorBounds = RectF(),
                    panelContentViewModelFactory = kosmos.calendarPopupViewModelFactory,
                )
            )

            assertThat(underTest.isDateTimeChipHighlighted).isFalse()
        }

    @Test
    @EnableFlags(FLAG_SCENE_CONTAINER, StatusBarForDesktop.FLAG_NAME)
    fun isDateTimeChipHighlighted_otherPanelActive_false() =
        kosmos.runTest {
            fakeShadeDisplaysRepository.setPendingDisplayId(DEFAULT_DISPLAY)
            showOverlay(Overlays.QuickActions)

            val fakeRepo = kosmos.quickActionChipsRepository
            fakeRepo.setActivePanel(
                QuickActionPanelModel(
                    chipId = QuickActionChipId.AvControlsIndicator,
                    anchorBounds = RectF(),
                    panelContentViewModelFactory = kosmos.calendarPopupViewModelFactory,
                )
            )

            assertThat(underTest.isDateTimeChipHighlighted).isFalse()
        }

    @Test
    @EnableFlags(StatusBarForDesktop.FLAG_NAME)
    fun onDateTimeChipClicked_togglesCalendarPanel() =
        kosmos.runTest {
            val bounds = RectF(10f, 20f, 30f, 40f)

            underTest.onDateTimeChipClicked(bounds)

            val fakeRepo = kosmos.quickActionChipsRepository
            val activePanel = fakeRepo.activePanel.value
            assertThat(activePanel).isNotNull()
            assertThat(activePanel!!.chipId).isEqualTo(QuickActionChipId.Calendar)
            assertThat(activePanel.anchorBounds).isEqualTo(bounds)
            assertThat(activePanel.panelContentViewModelFactory)
                .isEqualTo(kosmos.calendarPopupViewModelFactory)
        }

    @Test
    fun isCalendarChipClickable_deviceProvisioned_true() =
        testScope.runTest {
            kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(true)
            runCurrent()

            assertThat(underTest.isCalendarChipClickable).isTrue()
        }

    @Test
    fun isCalendarChipClickable_deviceNotProvisioned_false() =
        testScope.runTest {
            kosmos.fakeDeviceProvisioningRepository.setDeviceProvisioned(false)
            runCurrent()

            assertThat(underTest.isCalendarChipClickable).isFalse()
        }

    private fun Kosmos.showOverlay(overlay: OverlayKey) {
        val currentScene = sceneInteractor.currentSceneAsState
        val currentOverlays = sceneInteractor.currentOverlaysAsState

        sceneInteractor.showOverlay(overlay, "reason")
        setSceneTransition(
            ObservableTransitionState.Idle(currentScene, currentOverlays),
            skipChangeScene = true,
        )
    }

    companion object {
        const val EXTERNAL_DISPLAY = 1
    }
}
