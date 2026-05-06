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

package com.android.systemui.statusbar.notification.stack.domain.interactor

import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.compose.animation.scene.ObservableTransitionState.Transition
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shared.notifications.domain.interactor.NotificationSettingsInteractor
import com.android.systemui.statusbar.SysuiStatusBarStateController
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Data class representing a configuration for displaying Notifications on the Lockscreen.
 *
 * @param isOnLockscreen is the user on the lockscreen
 * @param maxNotifications Limit for the max number of top-level Notifications to be displayed. A
 *   value of -1 indicates no limit.
 */
data class LockscreenDisplayConfig(val isOnLockscreen: Boolean, val maxNotifications: Int)

@SysUISingleton
class LockscreenNotificationsInteractor
@Inject
constructor(
    private val sceneInteractor: LegacySceneInteractor,
    notificationSettingsInteractor: NotificationSettingsInteractor,
    deviceUnlockedInteractor: DeviceUnlockedInteractor,
    private val sharedNotificationContainerInteractor: SharedNotificationContainerInteractor,
    private val notificationStackAppearanceInteractor: NotificationStackAppearanceInteractor,
    private val statusBarStateController: SysuiStatusBarStateController,
    private val activityStarter: ActivityStarter,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val isStackConstrained: Flow<Boolean> =
        sceneInteractor.transitionStateFlow.flatMapLatest { transitionState ->
            when (transitionState) {
                is Idle ->
                    flowOf(
                        transitionState.currentScene in keyguardScenes &&
                            Overlays.NotificationsShade !in transitionState.currentOverlays
                    )

                is Transition.ChangeScene -> {
                    val fromKeyguard = transitionState.fromScene in keyguardScenes
                    val toKeyguard = transitionState.toScene in keyguardScenes
                    val isShadeInvolved =
                        transitionState.fromScene == Scenes.Shade ||
                            transitionState.toScene == Scenes.Shade

                    if (fromKeyguard && transitionState.toScene == Scenes.Shade) {
                        combine(transitionState.isUserInputOngoing, transitionState.progress) {
                            userInput,
                            progress ->
                            userInput || progress < EXPANSION_FOR_DELAYED_STACK_FADE_IN
                        }
                    } else {
                        // true throughout Keyguard transitions where the shade is NOT involved
                        flowOf((fromKeyguard || toKeyguard) && !isShadeInvolved)
                    }
                }
                is Transition.OverlayTransition ->
                    flowOf(
                        transitionState.currentScene in keyguardScenes &&
                            transitionState.fromContent != Overlays.NotificationsShade
                    )
            }
        }

    /**
     * If true, this means that if there were notifications, the notifications would be hidden by
     * the "Show notifications on lockscreen" setting. This does not imply that there are currently
     * notifications being hidden, only that the conditions are such that any notifications present
     * would be suppressed.
     */
    val notifsHiddenByShowNotificationsOnLockscreenSetting: Flow<Boolean> =
        notificationSettingsInteractor.isShowNotificationsOnLockScreenEnabled().flatMapLatest {
            showNotificationsOnLockScreenEnabled ->
            if (showNotificationsOnLockScreenEnabled) {
                flowOf(false)
            } else {
                // notifications are only suppressed when device isn't unlocked
                deviceUnlockedInteractor.deviceUnlockStatus.map { !it.isUnlocked }
            }
        }

    /**
     * When on keyguard, there is limited space to display notifications so calculate how many could
     * be shown. Otherwise, there is no limit since the vertical space will be scrollable.
     *
     * When expanding or when the user is interacting with the shade, keep the count stable; do not
     * emit a value.
     */
    fun getLockscreenDisplayConfig(
        calculateMaxNotifications: (Int, Boolean) -> Int
    ): Flow<LockscreenDisplayConfig> {
        @Suppress("UNCHECKED_CAST")
        return combine(
                isStackConstrained,
                notificationStackAppearanceInteractor.constrainedAvailableSpace,
                sharedNotificationContainerInteractor.useExtraShelfSpace,
                sharedNotificationContainerInteractor.notificationStackChanged,
            ) { showLimited, availableHeight, useExtraShelfSpace, _ ->
                if (showLimited) {
                    LockscreenDisplayConfig(
                        isOnLockscreen = true,
                        maxNotifications =
                            calculateMaxNotifications(availableHeight, useExtraShelfSpace),
                    )
                } else {
                    LockscreenDisplayConfig(isOnLockscreen = false, maxNotifications = -1)
                }
            }
            .distinctUntilChanged()
    }

    /**
     * Requests a device entry attempt that, on successful authentication, will show the
     * notifications shade.
     *
     * @param onCancelScene the scene to navigate to if the device entry CUJ gets cancelled. For
     *   example, the user navigates "back" from the bouncer.
     */
    fun requestAuthToShowShade(onCancelScene: SceneKey) {
        // If there's already a pending runnable to open the shade, don't re-request auth
        if (statusBarStateController.leaveOpenOnKeyguardHide()) {
            return
        }
        statusBarStateController.setLeaveOpenOnKeyguardHide(true)
        activityStarter.executeRunnableDismissingKeyguard(
            /* runnable */ { statusBarStateController.setLeaveOpenOnKeyguardHide(false) },
            /* cancelAction */
            {
                statusBarStateController.setLeaveOpenOnKeyguardHide(false)
                sceneInteractor.changeScene(
                    toScene = onCancelScene,
                    loggingReason = "Auth to show shade cancelled",
                )
            },
            /* dismissShade */ false,
            /* afterKeyguardGone */ true,
            /* deferred */ true,
        )
    }

    companion object {
        /** Scenes where only full height notifications are allowed to be shown. */
        val keyguardScenes: Set<SceneKey> = setOf(Scenes.Lockscreen, Scenes.Communal, Scenes.Dream)

        /**
         * The expansion progress threshold at which the delayed fade-in of the notification stack
         * begins.
         */
        const val EXPANSION_FOR_DELAYED_STACK_FADE_IN = 0.5f
    }
}
