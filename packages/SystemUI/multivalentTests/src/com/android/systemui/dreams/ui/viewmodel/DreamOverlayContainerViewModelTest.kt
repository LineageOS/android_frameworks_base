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

package com.android.systemui.dreams.ui.viewmodel

import android.content.ComponentName
import android.content.DialogInterface
import android.content.Intent
import android.os.PowerManager
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.keyguard.KeyguardSecurityModel
import com.android.keyguard.keyguardSecurityModel
import com.android.systemui.DejankUtils
import com.android.systemui.Flags.FLAG_DREAM_OCCLUSION_REFACTOR
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.accessibility.domain.interactor.accessibilityInteractor
import com.android.systemui.bouncer.data.repository.fakeKeyguardBouncerRepository
import com.android.systemui.bouncer.domain.interactor.primaryBouncerInteractor
import com.android.systemui.bouncer.domain.interactor.primaryBouncerView
import com.android.systemui.dreams.data.repository.dreamRepository
import com.android.systemui.dreams.data.repository.fake
import com.android.systemui.dreams.domain.interactor.dreamOcclusionInteractor
import com.android.systemui.dreams.domain.interactor.dreamOverlayInteractor
import com.android.systemui.dreams.dreamOverlayStateController
import com.android.systemui.dreams.shared.DreamOcclusionRefactor
import com.android.systemui.dreams.shared.model.DreamAppModel
import com.android.systemui.dreams.shared.model.DreamItemModel
import com.android.systemui.dreams.shared.model.DreamPlaylistModel
import com.android.systemui.dreams.shared.model.OcclusionReason
import com.android.systemui.dreams.ui.DreamSwitcherDialogDelegate
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.advanceTimeBy
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.settings.userTracker
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.systemUIDialogDismissReceiverFactory
import com.android.systemui.testKosmosNew
import com.android.systemui.util.Assert
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class DreamOverlayContainerViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private lateinit var activatableJob: Job

    private val Kosmos.dialog: SystemUIDialog by Kosmos.Fixture {
        var dismissListener: DialogInterface.OnDismissListener? = null
        var showListener: DialogInterface.OnShowListener? = null

        mock {
            on { setOnDismissListener(any()) } doAnswer
                { invocation ->
                    dismissListener = invocation.getArgument(0)
                }

            on { dismiss() } doAnswer
                { invocation ->
                    dismissListener?.onDismiss(invocation.mock as DialogInterface)
                    Unit
                }

            on { setOnShowListener(any()) } doAnswer
                { invocation ->
                    showListener = invocation.getArgument(0)
                }

            on { show() } doAnswer
                { invocation ->
                    showListener?.onShow(invocation.mock as DialogInterface)
                    Unit
                }
        }
    }

    private val Kosmos.dialogDelegate: DreamSwitcherDialogDelegate by Kosmos.Fixture {
        val d = dialog
        mock { on { createDialog() } doReturn d }
    }

    private val Kosmos.dialogDelegateFactory: DreamSwitcherDialogDelegate.Factory by Kosmos
        .Fixture { DreamSwitcherDialogDelegate.Factory { dialogDelegate } }

    private val Kosmos.underTest: DreamOverlayContainerViewModel by Kosmos.Fixture {
        DreamOverlayContainerViewModel(
            dreamOcclusionInteractor,
            dialogDelegateFactory,
            dreamEdgeSwipeViewModelFactory,
            powerInteractor,
            accessibilityInteractor,
            systemUIDialogDismissReceiverFactory,
            dreamOverlayInteractor,
            primaryBouncerInteractor,
        )
    }

    @Before
    fun setUp() {
        kosmos.fakeAccessibilityRepository.setRecommendedTimeout(15.seconds)

        activatableJob = with(kosmos) { underTest.activateIn(testScope) }
        onTeardown { activatableJob.cancel() }

        // Default dreaming to true for occlusion tests
        kosmos.keyguardRepository.setDreaming(true)
    }

    @After
    fun tearDown() {
        DejankUtils.setImmediate(false)
    }

    @Test
    fun showDialog_succeedsIfSingleDream() = kosmos.runTest {
        setDreamPlaylist(TEST_DREAM_2, activeIndex = 0)

        assertThat(underTest.showDialog()).isTrue()
        assertThat(dreamOcclusionInteractor.dreamSwitcherDialogShowing.value).isTrue()
    }

    @Test
    fun showDialog_succeedsIfMultipleDreams() = kosmos.runTest {
        setDreamPlaylist(TEST_DREAM_1, TEST_DREAM_2, activeIndex = 0)

        assertThat(underTest.showDialog()).isTrue()
        assertDreamSwitcherDialogShowing(true)
    }

    @Test
    fun dismissDialog_resetsState() = kosmos.runTest {
        setDreamPlaylist(TEST_DREAM_1, TEST_DREAM_2, activeIndex = 0)

        assertThat(underTest.showDialog()).isTrue()
        assertDreamSwitcherDialogShowing(true)

        underTest.dismissDialog()

        assertDreamSwitcherDialogShowing(false)
    }

    @Test
    fun accessibilityAction_nonNullIfSingleDream() = kosmos.runTest {
        setDreamPlaylist(TEST_DREAM_2, activeIndex = 0)

        assertThat(underTest.dreamSwitcherAction).isNotNull()
        assertDreamSwitcherDialogShowing(false)

        underTest.dreamSwitcherAction?.action?.invoke()
        assertDreamSwitcherDialogShowing(true)
    }

    @Test
    fun accessibilityAction_nonNullIfMultipleDreams() = kosmos.runTest {
        setDreamPlaylist(TEST_DREAM_1, TEST_DREAM_2, activeIndex = 0)

        assertThat(underTest.dreamSwitcherAction).isNotNull()
        assertDreamSwitcherDialogShowing(false)

        underTest.dreamSwitcherAction?.action?.invoke()
        assertDreamSwitcherDialogShowing(true)
    }

    @Test
    fun isOccluded_dialogShowing_true() = kosmos.runTest {
        underTest.showDialog()
        assertDreamSwitcherDialogShowing(true)
    }

    @Test
    @EnableFlags(FLAG_DREAM_OCCLUSION_REFACTOR)
    fun occlusionTimeout_usesAccessibilityTimeout() = kosmos.runTest {
        enableSingleShade()
        // First, ensure the dream is not occluded so we can trigger a fresh occlusion
        setSceneTransition(Idle(Scenes.Dream))

        // Set custom accessibility timeout
        val customTimeout = 60.seconds
        fakeAccessibilityRepository.setRecommendedTimeout(customTimeout)

        // Make dream occluded by switching to Shade scene. This will evaluate the new custom
        // timeout.
        setSceneTransition(Idle(Scenes.Shade))
        Assert.runWithCurrentThreadAsMainThread { advanceTimeBy(16.seconds) }

        // Verify unocclude was NOT called yet because the timeout is longer
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Shade)
        Assert.runWithCurrentThreadAsMainThread { advanceTimeBy(45.seconds) }

        // Verify unocclude was called after custom timeout
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Dream)
    }

    @Test
    @EnableFlags(FLAG_DREAM_OCCLUSION_REFACTOR)
    fun occlusionTimeout_triggersUnocclude() = kosmos.runTest {
        enableSingleShade()
        // Make dream occluded by switching to Shade scene
        setSceneTransition(Idle(Scenes.Shade))

        Assert.runWithCurrentThreadAsMainThread { advanceTimeBy(16.seconds) }

        // Verify unocclude was called by checking if scene changed back to Dream
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Dream)
    }

    @Test
    @EnableFlags(FLAG_DREAM_OCCLUSION_REFACTOR)
    fun occlusionTimeout_cancelledWhenUnoccluded() = kosmos.runTest {
        enableSingleShade()
        setSceneTransition(Idle(Scenes.Shade))

        advanceTimeBy(5.seconds)

        // Unocclude by switching back to Dream scene
        setSceneTransition(Idle(Scenes.Dream))

        advanceTimeBy(11.seconds)

        // Should still be on Dream scene
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Dream)
    }

    @Test
    @EnableFlags(FLAG_DREAM_OCCLUSION_REFACTOR)
    fun occlusionTimeout_resetOnUserTouch() = kosmos.runTest {
        enableSingleShade()
        setSceneTransition(Idle(Scenes.Shade))

        advanceTimeBy(5.seconds)
        fakePowerRepository.userTouch()

        advanceTimeBy(14.seconds)

        // Should still be on Shade scene (not timed out yet)
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Shade)

        Assert.runWithCurrentThreadAsMainThread { advanceTimeBy(2.seconds) }

        // Now it should have timed out and switched to Dream scene
        assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Dream)
    }

    private fun Kosmos.setDreamPlaylist(
        vararg dreams: DreamItemModel,
        activeIndex: Int = 0,
    ): DreamPlaylistModel {
        val playlist = DreamPlaylistModel(dreams.toList(), activeIndex)
        dreamRepository.fake.setDreamState(userTracker.userHandle, playlist)
        return playlist
    }

    private fun Kosmos.assertDreamSwitcherDialogShowing(showing: Boolean) {
        if (DreamOcclusionRefactor.isEnabled) {
            val occlusionReasons = dreamOcclusionInteractor.occlusionReasons.value
            if (showing) {
                assertThat(occlusionReasons).contains(OcclusionReason.DREAM_SWITCHER_DIALOG)
            } else {
                assertThat(occlusionReasons).doesNotContain(OcclusionReason.DREAM_SWITCHER_DIALOG)
            }
        } else {
            assertThat(dreamOcclusionInteractor.dreamSwitcherDialogShowing.value).isEqualTo(showing)
        }
    }

    @Test
    fun uiState_mappedCorrectly() = kosmos.runTest {
        val uiState by collectLastValue(underTest.uiState)

        // Mutate the underlying state
        kosmos.fakeKeyguardBouncerRepository.setPrimaryShow(true)
        kosmos.fakeKeyguardBouncerRepository.setPanelExpansion(0.97f)

        // Mutate the state controller to have complications enabled, but low light active
        kosmos.dreamOverlayStateController.isLowLightActive = true
        kosmos.dreamOverlayStateController.shouldShowComplications = true

        assertThat(uiState?.isAnyBouncerShowing).isTrue()
        assertThat(uiState?.bouncerShowAmount).isWithin(0.001f).of(0.03f)
        assertThat(uiState?.isBouncerAnimating).isTrue()

        // Verify state controller mapping (shouldShowComplications is false because of low light)
        assertThat(uiState?.shouldShowComplications).isFalse()

        // Verify overlayAlpha is calculated (LINEAR_OUT_SLOW_IN interpolation for 0.97 expansion)
        assertThat(uiState?.overlayAlpha).isGreaterThan(0f)
        assertThat(uiState?.overlayAlpha).isLessThan(1f)
    }

    @Test
    @DisableSceneContainer
    fun onBouncerSwipe_showsBouncer() = kosmos.runTest {
        // Start from a hidden bouncer
        kosmos.fakeKeyguardBouncerRepository.setPrimaryShow(false)

        // Mock the bouncer view delegate so that show() doesn't abort early
        val delegate = mock<com.android.systemui.bouncer.ui.BouncerViewDelegate>()
        whenever(kosmos.primaryBouncerView.delegate).thenReturn(delegate)
        whenever(kosmos.keyguardSecurityModel.getSecurityMode(any()))
            .thenReturn(KeyguardSecurityModel.SecurityMode.PIN)
        DejankUtils.setImmediate(true)

        // Trigger the action
        underTest.onBouncerSwipe()
        TestableLooper.get(this@DreamOverlayContainerViewModelTest).processAllMessages()

        // Verify the underlying state changed
        val isShowing by collectLastValue(kosmos.primaryBouncerInteractor.isShowing)
        assertThat(isShowing).isTrue()
    }

    @Test
    fun onComeToFront_delegatesToInteractor() = kosmos.runTest {
        // Assume dream is occluded
        underTest.showDialog()

        underTest.onComeToFront()
        // Simulate the effect of the ACTION_CLOSE_SYSTEM_DIALOGS broadcast on the mocked dialog
        underTest.dismissDialog()

        // Verifies the occlusion was removed
        val occlusionReasons = dreamOcclusionInteractor.occlusionReasons.value
        assertThat(occlusionReasons).isEmpty()
    }

    @Test
    fun onPickupDetected_wakesUpDevice() = kosmos.runTest {
        // Ensure device is dreaming
        kosmos.statusBarStateController.setIsDreaming(true)

        underTest.onPickupDetected()

        // Verify that it requested a wake up for a lift gesture
        assertThat(kosmos.fakePowerRepository.lastWakeWhy).isEqualTo("pickupGesture")
        assertThat(kosmos.fakePowerRepository.lastWakeReason)
            .isEqualTo(PowerManager.WAKE_REASON_LIFT)
    }

    private companion object {
        val TEST_DREAM_1_SETTINGS_ACTIVITY = ComponentName("pkg", "settings")
        val TEST_DREAM_1 =
            DreamItemModel(
                componentName = ComponentName("pkg", "cls"),
                settingsActivity = TEST_DREAM_1_SETTINGS_ACTIVITY,
                title = "title1",
                description = "desc1",
            )

        val TEST_DREAM_2_LAUNCH_INTENT =
            Intent().apply { component = ComponentName("pkg", "dummyapp") }
        val TEST_DREAM_2 =
            DreamItemModel(
                componentName = ComponentName("pkg", "cls2"),
                appInfo = DreamAppModel("appName", TEST_DREAM_2_LAUNCH_INTENT),
                title = "title2",
            )
    }
}
