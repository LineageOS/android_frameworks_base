/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.scene.ui.viewmodel

import android.content.Intent
import android.content.applicationContext
import android.content.pm.UserInfo
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.SmallTest
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo
import com.android.compose.animation.scene.OverlayKey
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.fold.data.repository.foldPostureRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.currentValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.plugins.activityStarter
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.DualShadeEducationInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.shade.domain.interactor.disableDualShade
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.window.layout.FakeWindowInfoTracker
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@EnableSceneContainer
@EnableFlags(FLAG_DUAL_SHADE)
class DualShadeEducationalTooltipsViewModelTest(
    private val forOverlay: OverlayKey,
    private val tooltipText: String,
) : SysuiTestCase() {

    private val kosmos = testKosmos()

    private lateinit var underTest: DualShadeEducationalTooltipsViewModel

    @Before
    fun setUp() =
        with(kosmos) {
            enableDualShade()
            fakeUserRepository.setUserInfos(USER_INFOS)
            overrideResource(R.string.dual_shade_educational_tooltip_notifs, NOTIFS_TOOLTIP)
            overrideResource(R.string.dual_shade_educational_tooltip_qs, QS_TOOLTIP)

            underTest =
                dualShadeEducationalTooltipsViewModelFactory.create(
                    applicationContext,
                    ignoreTestHarness = true,
                )
            underTest.activateIn(testScope)
            runCurrent()
        }

    @Test
    fun visibleTooltip_initiallyNull() =
        kosmos.runTest { assertThat(underTest.visibleTooltip).isNull() }

    @Test
    fun visibleTooltip_happyPath() =
        kosmos.runTest {
            val otherOverlay = otherOverlay(forOverlay)

            showOverlay(otherOverlay)
            // No tooltip before the delay.
            assertNoTooltip()
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS - 1)
            // No tooltip because didn't wait quite long enough yet.
            assertNoTooltip()
            advanceTimeBy(1)
            // Expected tooltip after the full delay.
            val tooltip = assertVisibleTooltip(tooltipText)

            // UI reports impression, action click, and dismissal.
            tooltip.onShown()
            tooltip.onActionButtonClick()
            val intentCaptor = argumentCaptor<Intent>()
            verify(activityStarter).startActivity(intentCaptor.capture(), eq(true))
            assertThat(intentCaptor.lastValue.action)
                .isEqualTo("com.android.settings.SHADE_SETTINGS")
            tooltip.onDismissed()
            assertNoTooltip()

            // Hide and reshow overlay to try and trigger it again it shouldn't show again because
            // it was already shown once.
            hideOverlay(otherOverlay)
            assertNoTooltip()
            showOverlay(otherOverlay)
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            // The tooltip should still be gone as it was already shown to the user.
            assertNoTooltip()
        }

    @Test
    fun visibleTooltip_otherOverlayHiddenBeforeDelay_noTooltip() =
        kosmos.runTest {
            val otherOverlay = otherOverlay(forOverlay)
            showOverlay(otherOverlay)
            // No tooltip before the delay.
            assertNoTooltip()

            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS - 1)
            // No tooltip because didn't wait quite long enough yet.
            assertNoTooltip()

            // Overlay hidden before the delay elapses.
            hideOverlay(otherOverlay)
            assertNoTooltip()

            advanceTimeBy(1)
            // Waited the entire delay, but the overlay was already hidden.
            assertNoTooltip()
        }

    @Test
    fun visibleTooltip_notDualShadeMode_noTooltip() =
        kosmos.runTest {
            disableDualShade()
            showOverlay(otherOverlay(forOverlay))
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            assertNoTooltip()
        }

    @Test
    fun visibleTooltip_reshowsTooltip_afterUserChanged() =
        kosmos.runTest {
            val otherOverlay = otherOverlay(forOverlay)
            showOverlay(otherOverlay)
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            val tooltip = assertVisibleTooltip(tooltipText)
            tooltip.onShown()
            tooltip.onDismissed()
            assertNoTooltip()
            hideOverlay(otherOverlay)

            selectUser(USER_INFOS[1])

            showOverlay(otherOverlay)
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            // New user, tooltip shown again.
            assertVisibleTooltip(tooltipText)
        }

    @Test
    fun isImportantForAccessibility_initiallyFalse() =
        kosmos.runTest { assertThat(underTest.isImportantForAccessibility).isFalse() }

    @Test
    fun isImportantForAccessibility_true_whenTooltipVisible() =
        kosmos.runTest {
            showOverlay(otherOverlay(forOverlay))
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            assertVisibleTooltip(tooltipText)

            assertThat(underTest.isImportantForAccessibility).isTrue()
        }

    @Test
    fun isImportantForAccessibility_false_whenBouncerShowing() =
        kosmos.runTest {
            showOverlay(otherOverlay(forOverlay))
            advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
            assertVisibleTooltip(tooltipText)
            assertThat(underTest.isImportantForAccessibility).isTrue()

            showOverlay(Overlays.Bouncer)
            assertThat(underTest.isImportantForAccessibility).isFalse()
        }

    @Test
    fun isFoldableDevice_true() =
        kosmos.runTest {
            foldPostureRepository.layoutInfo =
                FakeWindowInfoTracker.createWindowLayoutInfo(
                    state = FoldingFeature.State.HALF_OPENED
                )

            assertThat(underTest.isFoldableDevice).isTrue()
        }

    @Test
    fun isFoldableDevice_false() =
        kosmos.runTest {
            foldPostureRepository.layoutInfo = WindowLayoutInfo(emptyList())

            assertThat(underTest.isFoldableDevice).isFalse()
        }

    /**
     * Returns the complementary overlay for [forOverlay]; the one that, when shown, the tooltip
     * will show for [forOverlay].
     */
    private fun otherOverlay(forOverlay: OverlayKey): OverlayKey {
        return when (forOverlay) {
            Overlays.NotificationsShade -> Overlays.QuickSettingsShade
            Overlays.QuickSettingsShade -> Overlays.NotificationsShade
            else -> error("Test isn't expecting forOverlay of ${forOverlay.debugName}")
        }
    }

    private fun Kosmos.showOverlay(overlay: OverlayKey) {
        sceneInteractor.showOverlay(overlay, "")
        assertThat(currentValue(sceneInteractor.currentOverlays)).contains(overlay)
    }

    private fun Kosmos.hideOverlay(overlay: OverlayKey) {
        sceneInteractor.hideOverlay(overlay, "")
        assertThat(currentValue(sceneInteractor.currentOverlays)).doesNotContain(overlay)
    }

    private fun Kosmos.assertVisibleTooltip(text: String): DualShadeEducationalTooltipViewModel {
        runCurrent()
        assertThat(underTest.visibleTooltip).isNotNull()
        assertThat(underTest.visibleTooltip?.text).isEqualTo(text)
        return underTest.visibleTooltip!!
    }

    private fun Kosmos.assertNoTooltip() {
        runCurrent()
        assertThat(underTest.visibleTooltip).isNull()
    }

    private suspend fun Kosmos.selectUser(userInfo: UserInfo) {
        fakeUserRepository.setSelectedUserInfo(userInfo)
        assertThat(selectedUserInteractor.getSelectedUserId()).isEqualTo(userInfo.id)
    }

    companion object {
        private const val NOTIFS_TOOLTIP = "notifs_tooltip"
        private const val QS_TOOLTIP = "qs_tooltip"

        private val USER_INFOS =
            listOf(UserInfo(10, "Initial user", 0), UserInfo(11, "Other user", 0))

        @JvmStatic
        @Parameters(name = "{0}, {1}")
        fun testParameters(): List<Array<Any>> {
            return listOf(
                arrayOf(Overlays.NotificationsShade, NOTIFS_TOOLTIP),
                arrayOf(Overlays.QuickSettingsShade, QS_TOOLTIP),
            )
        }
    }
}
