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
import android.content.pm.UserInfo
import android.platform.test.annotations.EnableFlags
import androidx.annotation.StringRes
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.OverlayKey
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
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
    @param:StringRes private val tooltipText: Int,
) : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val Kosmos.underTest: DualShadeEducationalTooltipsViewModel by Kosmos.Fixture {
        dualShadeEducationalTooltipsViewModelFactory.create(ignoreTestHarness = true)
    }

    @Before
    fun setUp() =
        with(kosmos) {
            enableDualShade()
            fakeUserRepository.setUserInfos(USER_INFOS)

            underTest.activateIn(testScope)
            runCurrent()
        }

    @Test
    fun visibleTooltip_initiallyNull() = kosmos.runTest {
        assertThat(underTest.visibleTooltip).isNull()
    }

    @Test
    fun visibleTooltip_happyPath() = kosmos.runTest {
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
        assertThat(intentCaptor.lastValue.action).isEqualTo("com.android.settings.SHADE_SETTINGS")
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
    fun visibleTooltip_otherOverlayHiddenBeforeDelay_noTooltip() = kosmos.runTest {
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
    fun visibleTooltip_notDualShadeMode_noTooltip() = kosmos.runTest {
        disableDualShade()
        showOverlay(otherOverlay(forOverlay))
        advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
        assertNoTooltip()
    }

    @Test
    fun visibleTooltip_reshowsTooltip_afterUserChanged() = kosmos.runTest {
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
    fun isImportantForAccessibility_initiallyFalse() = kosmos.runTest {
        assertThat(underTest.isImportantForAccessibility).isFalse()
    }

    @Test
    fun isImportantForAccessibility_true_whenTooltipVisible() = kosmos.runTest {
        showOverlay(otherOverlay(forOverlay))
        advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
        assertVisibleTooltip(tooltipText)

        assertThat(underTest.isImportantForAccessibility).isTrue()
    }

    @Test
    fun isImportantForAccessibility_false_whenBouncerShowing() = kosmos.runTest {
        showOverlay(otherOverlay(forOverlay))
        advanceTimeBy(DualShadeEducationInteractor.TOOLTIP_APPEARANCE_DELAY_MS)
        assertVisibleTooltip(tooltipText)
        assertThat(underTest.isImportantForAccessibility).isTrue()

        showOverlay(Overlays.Bouncer)
        assertThat(underTest.isImportantForAccessibility).isFalse()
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
        assertThat(sceneInteractor.currentOverlaysAsState).contains(overlay)
    }

    private fun Kosmos.hideOverlay(overlay: OverlayKey) {
        sceneInteractor.hideOverlay(overlay, "")
        assertThat(sceneInteractor.currentOverlaysAsState).doesNotContain(overlay)
    }

    private fun Kosmos.assertVisibleTooltip(
        @StringRes messageId: Int
    ): DualShadeEducationalTooltipViewModel {
        runCurrent()
        assertThat(underTest.visibleTooltip).isNotNull()
        assertThat(underTest.visibleTooltip?.message).isEqualTo(messageId)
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
        private val USER_INFOS =
            listOf(UserInfo(10, "Initial user", 0), UserInfo(11, "Other user", 0))

        @JvmStatic
        @Parameters(name = "{0}, {1}")
        fun testParameters(): List<Array<Any>> {
            return listOf(
                arrayOf(
                    Overlays.NotificationsShade,
                    R.string.dual_shade_educational_tooltip_notifs,
                ),
                arrayOf(Overlays.QuickSettingsShade, R.string.dual_shade_educational_tooltip_qs),
            )
        }
    }
}
