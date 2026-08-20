/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.content.state.TransitionState.Idle
import com.android.compose.animation.scene.testing.VisibleForTestingStlApi
import com.android.systemui.Flags.FLAG_CHECK_DESKTOP_MODE_FOR_SPACIAL_MODEL_APP_PUSHBACK
import com.android.systemui.Flags.FLAG_DEPTH_CONTROLLER_CLEANUP
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.desktop.fakeDesktopModeRepository
import com.android.systemui.deviceentry.data.repository.fakeDeviceEntryRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.shared.model.DeviceUnlockSource
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.ui.transitions.blurConfig
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.scene.changeSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.fakeBlurChoreographer
import com.android.systemui.scene.overlayToSceneTransition
import com.android.systemui.scene.sceneToOverlayTransition
import com.android.systemui.scene.sceneTransitionBlurViewModel
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.data.repository.fakeFocusedDisplayRepository
import com.android.systemui.shade.data.repository.fakeShadeDisplaysRepository
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.testKosmos
import com.android.systemui.wallpapers.domain.interactor.fakeWallpaperRepository
import com.android.systemui.window.data.repository.fakeWindowRootViewBlurRepository
import com.android.systemui.window.shared.model.BlurEffect
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@OptIn(VisibleForTestingStlApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SceneTransitionBlurViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val underTest: SceneTransitionBlurViewModel
        get() = kosmos.sceneTransitionBlurViewModel

    private val activationJob: Job = Job()

    @Before
    fun setUp() {
        kosmos.fakeWindowRootViewBlurRepository.isBlurSupported.value = true
        underTest.activateIn(kosmos.testScope, activationJob)
    }

    @Test
    fun idleOnLockscreen_mapsToMinBlur() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Lockscreen))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun idleOnLockscreen_withAodAndAmbientModeDisabled_mapsToMinBlur() = kosmos.runTest {
        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.LOCKSCREEN,
            to = KeyguardState.AOD,
            testScope = testScope,
        )
        runCurrent()
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Lockscreen))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun idleOnLockscreenAod_withAodAndAmbientModeEnabled_mapsToCorrectBlurValue() = kosmos.runTest {
        fakeWallpaperRepository.setWallpaperSupportsAmbientMode(true)
        runCurrent()
        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.LOCKSCREEN,
            to = KeyguardState.AOD,
            testScope = testScope,
        )
        runCurrent()
        assertThat(keyguardTransitionInteractor.currentKeyguardState.value)
            .isEqualTo(KeyguardState.AOD)
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Lockscreen))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx / 2, 1f))
    }

    @Test
    fun idleOnBouncerOnCommunal_mapsToCorrectBlurValue() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Communal, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    fun idleOnBouncerOnLockscreen_correctBlurValue() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    fun idleOnBouncerOnOccluded_mapsToCorrectBlurValue() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Occluded, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 1f))
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnBouncerOnQuickSettings_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.QuickSettings, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnBouncerOnShade_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Shade, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnQuickSettingsOnGone_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Gone, currentOverlays = setOf(Overlays.QuickSettingsShade))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnNotificationShadeOnGone_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.Gone, currentOverlays = setOf(Overlays.NotificationsShade))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    fun idleOnCommunal_mapsToMaxBlur() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Communal))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnQuickSettingsScene_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            Idle(Scenes.QuickSettings, currentOverlays = setOf(Overlays.Bouncer))
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnNotificationShadeScene_isIgnored() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Shade))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect).isNull()
    }

    @Test
    fun idleOnDreamScene_mapsToMinBlur() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Dream))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun idleOnOccludedScene_mapsToMinBlur() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Occluded))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun idleOnGoneScene_mapsToMinBlur() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(Idle(Scenes.Gone))

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun earlyWakeupReset_whenBlurIsNotSupported() = kosmos.runTest {
        fakeWindowRootViewBlurRepository.isBlurSupported.value = false

        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()
    }

    @Test
    fun earlyWakeupNotSet_whenDeviceIsNotEntered() = kosmos.runTest {
        fakeWindowRootViewBlurRepository.isBlurSupported.value = true
        sceneInteractor.snapToScene(Scenes.Lockscreen, loggingReason = "for test")
        runCurrent()
        assertThat(deviceEntryInteractor.isDeviceEntered.value).isFalse()
        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()
    }

    @Test
    fun earlyWakeupNotSet_whenDeviceIsEnteredAndShadeIsBeingDragged() = kosmos.runTest {
        fakeWindowRootViewBlurRepository.isBlurSupported.value = true
        fakeDeviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(true, deviceUnlockSource = DeviceUnlockSource.Fingerprint(0))
        sceneInteractor.snapToScene(Scenes.Gone, loggingReason = "for test")
        runCurrent()
        assertThat(deviceEntryInteractor.isDeviceEntered.value).isTrue()
        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()

        val shadeExpansionProgress = MutableStateFlow(0.0f)
        val userInputOngoing = MutableStateFlow(true)

        sceneInteractor.setTransitionState(
            flowOf(
                ObservableTransitionState.Transition.ChangeScene(
                    fromScene = Scenes.Gone,
                    toScene = Scenes.Shade,
                    progress = shadeExpansionProgress,
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = userInputOngoing,
                    currentOverlays = emptySet(),
                    currentScene = flowOf(Scenes.Gone),
                    previewProgress = flowOf(0f),
                    isInPreviewStage = flowOf(false),
                )
            )
        )
        runCurrent()

        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()

        shadeExpansionProgress.value = 0.1f
        userInputOngoing.value = false
        runCurrent()

        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()

        shadeExpansionProgress.value = 0f
        userInputOngoing.value = true
        runCurrent()

        assertThat(fakeBlurChoreographer.persistentEarlyWakeup).isFalse()
    }

    @Test
    fun lockscreen_bouncerOpen_correctBlurScale() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            sceneToOverlayTransition(
                fromScene = Scenes.Lockscreen,
                overlay = Overlays.Bouncer,
                progress = 1f,
            )
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    fun lockscreen_bouncerClosed_startHasCorrectBlurScale() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            overlayToSceneTransition(
                toScene = Scenes.Lockscreen,
                overlay = Overlays.Bouncer,
                progress = 0f,
            )
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    fun lockscreen_bouncerClosed_endHasCorrectBlurScale() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            overlayToSceneTransition(
                toScene = Scenes.Lockscreen,
                overlay = Overlays.Bouncer,
                progress = 1f,
            )
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    fun bouncerClosed_unlocked_startHasCorrectBlurScale() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            overlayToSceneTransition(
                toScene = Scenes.Gone,
                overlay = Overlays.Bouncer,
                progress = 0f,
            )
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.95f))
    }

    @Test
    fun bouncerClosed_unlocked_endHasCorrectBlurScale() = kosmos.runTest {
        underTest.requestWindowBackgroundBlur(
            overlayToSceneTransition(
                toScene = Scenes.Gone,
                overlay = Overlays.Bouncer,
                progress = 1f,
            )
        )

        assertThat(fakeBlurChoreographer.lastAppliedBlurEffect)
            .isEqualTo(BlurEffect(blurConfig.minBlurRadiusPx, 1f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnNotificationShadeScene_flagEnabled_mapsToMaxBlur() = kosmos.runTest {
        val result = underTest.calculateBackgroundBlur(Idle(Scenes.Shade), aodBlurRadius = 0f)
        assertThat(result).isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.975f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnQuickSettingsScene_flagEnabled_mapsToMaxBlur() = kosmos.runTest {
        val result =
            underTest.calculateBackgroundBlur(Idle(Scenes.QuickSettings), aodBlurRadius = 0f)
        assertThat(result).isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.975f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnNotificationShadeOverlay_flagEnabled_mapsToMaxBlur() = kosmos.runTest {
        val result =
            underTest.calculateBackgroundBlur(
                Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.NotificationsShade)),
                aodBlurRadius = 0f,
            )
        assertThat(result).isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.975f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun idleOnQuickSettingsShadeOverlay_flagEnabled_mapsToMaxBlur() = kosmos.runTest {
        enableSingleShade()
        val result =
            underTest.calculateBackgroundBlur(
                Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.QuickSettingsShade)),
                aodBlurRadius = 0f,
            )
        assertThat(result).isEqualTo(BlurEffect(blurConfig.maxBlurRadiusPx, 0.975f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_shadeExpansion_homeFocused_mapsToLauncherScale() = kosmos.runTest {
        enableSingleShade()
        val homeTask =
            mock<android.app.ActivityManager.RunningTaskInfo> {
                on { activityType } doReturn android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
            }
        fakeFocusedDisplayRepository.setGlobalTask(homeTask)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.95f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_shadeExpansion_homeNotFocused_mapsToAppScale() = kosmos.runTest {
        enableSingleShade()

        val appTask =
            mock<android.app.ActivityManager.RunningTaskInfo> {
                on { activityType } doReturn android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
            }
        fakeFocusedDisplayRepository.setGlobalTask(appTask)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.975f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_shadeExpansion_midTransition_mapsToInterpolatedScale() = kosmos.runTest {
        enableSingleShade()
        val homeTask =
            mock<android.app.ActivityManager.RunningTaskInfo> {
                on { activityType } doReturn android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
            }
        fakeFocusedDisplayRepository.setGlobalTask(homeTask)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 0.5f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.975f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP, FLAG_DUAL_SHADE)
    fun scale_dualShadeExpansion_homeFocused_mapsToLauncherScale() = kosmos.runTest {
        enableDualShade()
        val homeTask =
            mock<android.app.ActivityManager.RunningTaskInfo> {
                on { activityType } doReturn android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
            }
        fakeFocusedDisplayRepository.setGlobalTask(homeTask)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                sceneToOverlayTransition(
                    fromScene = Scenes.Lockscreen,
                    overlay = Overlays.NotificationsShade,
                    progress = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.95f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP, FLAG_DUAL_SHADE)
    fun scale_dualShadeExpansion_midTransition_mapsToInterpolatedScale() = kosmos.runTest {
        enableDualShade()
        val homeTask =
            mock<android.app.ActivityManager.RunningTaskInfo> {
                on { activityType } doReturn android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
            }
        fakeFocusedDisplayRepository.setGlobalTask(homeTask)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                sceneToOverlayTransition(
                    fromScene = Scenes.Lockscreen,
                    overlay = Overlays.NotificationsShade,
                    progress = 0.5f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.975f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    @DisableFlags(FLAG_DUAL_SHADE)
    fun scale_shadeExpansion_splitShadeEnabled_mapsToZeroZoom() = kosmos.runTest {
        enableSplitShade()
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(
        FLAG_DEPTH_CONTROLLER_CLEANUP,
        FLAG_CHECK_DESKTOP_MODE_FOR_SPACIAL_MODEL_APP_PUSHBACK,
    )
    fun scale_shadeExpansion_desktopModeEnabled_mapsToZeroZoom() = kosmos.runTest {
        enableSingleShade()
        fakeDesktopModeRepository.setDesktopMode(0, true)
        fakeShadeDisplaysRepository.setDisplayId(0)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_shadeExpansion_nonDefaultDisplay_mapsToZeroZoom() = kosmos.runTest {
        enableSingleShade()
        fakeShadeDisplaysRepository.setDisplayId(123)
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                changeSceneTransition(
                    fromScene = Scenes.Lockscreen,
                    toScene = Scenes.Shade,
                    progressValue = 1f,
                ),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_configEnabled_mapsToRegularZoom() = kosmos.runTest {
        fakeWallpaperRepository.isWallpaperZoomEnabled = true
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.Bouncer)),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(0.95f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun scale_configDisabled_mapsToZeroZoom() = kosmos.runTest {
        fakeWallpaperRepository.isWallpaperZoomEnabled = false
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.Bouncer)),
                aodBlurRadius = 0f,
            )
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_batterySaverEnabled_mapsToZeroBlurAndScale() = kosmos.runTest {
        enableSingleShade()
        fakeWindowRootViewBlurRepository.isBlurSupported.value = false
        runCurrent()

        val result = underTest.calculateBackgroundBlur(Idle(Scenes.Shade), aodBlurRadius = 0f)
        assertThat(result).isEqualTo(BlurEffect(0f, 1f))
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_aodDozeAmount_mapsToAodBlur() = kosmos.runTest {
        enableSingleShade()
        fakeWallpaperRepository.setWallpaperSupportsAmbientMode(true)
        runCurrent()

        val aodBlur = blurConfig.maxBlurRadiusPx / 4
        val result =
            underTest.calculateBackgroundBlur(Idle(Scenes.Lockscreen), aodBlurRadius = aodBlur)
        assertThat(result?.radius).isEqualTo(aodBlur)
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_finishedOnAmbientAod_scaleRemainsOne() = kosmos.runTest {
        enableSingleShade()
        fakeWallpaperRepository.setWallpaperSupportsAmbientMode(true)
        runCurrent()

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.LOCKSCREEN,
            to = KeyguardState.AOD,
            testScope = testScope,
        )
        runCurrent()

        val result =
            underTest.calculateBackgroundBlur(
                Idle(Scenes.Lockscreen),
                aodBlurRadius = blurConfig.maxBlurRadiusPx / 2,
            )
        assertThat(result?.radius).isEqualTo(blurConfig.maxBlurRadiusPx / 2)
        assertThat(result?.scale).isEqualTo(1f)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_lockscreenIdleAwake_mapsToZeroAodBlur() = kosmos.runTest {
        enableSingleShade()
        fakeWallpaperRepository.setWallpaperSupportsAmbientMode(true)
        runCurrent()

        val result = underTest.calculateBackgroundBlur(Idle(Scenes.Lockscreen), aodBlurRadius = 0f)
        assertThat(result?.radius).isEqualTo(blurConfig.minBlurRadiusPx)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_transitionFromAodToLockscreen_withAmbientModeEnabled_mapsToMinBlur() =
        kosmos.runTest {
            enableSingleShade()
            fakeWallpaperRepository.setWallpaperSupportsAmbientMode(true)
            runCurrent()

            fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.LOCKSCREEN,
                to = KeyguardState.AOD,
                testScope = testScope,
            )
            runCurrent()

            fakeKeyguardTransitionRepository.sendTransitionStepsThroughRunning(
                from = KeyguardState.AOD,
                to = KeyguardState.LOCKSCREEN,
                testScope = testScope,
                throughValue = 0.5f,
            )
            runCurrent()

            val result =
                underTest.calculateBackgroundBlur(Idle(Scenes.Lockscreen), aodBlurRadius = 0f)
            assertThat(result?.radius).isEqualTo(blurConfig.minBlurRadiusPx)
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_blurredWallpaperOnShadeSupported_shadeIdle_mapsToMaxBlur() = kosmos.runTest {
        enableSingleShade()
        context.orCreateTestableResources.addOverride(
            com.android.systemui.res.R.bool.config_supportBlurredWallpaper,
            true,
        )
        runCurrent()

        val result = underTest.calculateBackgroundBlur(Idle(Scenes.Shade), aodBlurRadius = 0f)
        assertThat(result?.radius).isEqualTo(blurConfig.maxBlurRadiusPx)
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_blurredWallpaperOnShadeNotSupported_shadeIdle_mapsToZeroBlur() =
        kosmos.runTest {
            enableSingleShade()
            context.orCreateTestableResources.addOverride(
                com.android.systemui.res.R.bool.config_supportBlurredWallpaper,
                false,
            )
            runCurrent()

            val result = underTest.calculateBackgroundBlur(Idle(Scenes.Shade), aodBlurRadius = 0f)
            assertThat(result?.radius).isEqualTo(0f)
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun calculateBlur_blurredWallpaperOnShadeNotSupported_bouncerIdle_mapsToMaxBlur() =
        kosmos.runTest {
            enableSingleShade()
            context.orCreateTestableResources.addOverride(
                com.android.systemui.res.R.bool.config_supportBlurredWallpaper,
                false,
            )
            runCurrent()

            val result =
                underTest.calculateBackgroundBlur(
                    Idle(Scenes.Lockscreen, currentOverlays = setOf(Overlays.Bouncer)),
                    aodBlurRadius = 0f,
                )
            assertThat(result?.radius).isEqualTo(blurConfig.maxBlurRadiusPx)
        }
}
