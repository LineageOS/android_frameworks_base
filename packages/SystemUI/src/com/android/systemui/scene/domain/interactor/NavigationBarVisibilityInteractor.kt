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

package com.android.systemui.scene.domain.interactor

import com.android.compose.animation.scene.SceneKey
import com.android.systemui.Flags.hideNavigationBarsOnLockscreenIfBouncerHasBackButton
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.supervision.domain.interactor.SupervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.user.data.repository.UserRepository
import javax.inject.Inject

/** Determines whether navigationBars should be visible. */
class NavigationBarVisibilityInteractor
@Inject
constructor(
    private val userRepository: UserRepository,
    private val largeScreenSpecificBehaviorInteractor: LargeScreenSpecificBehaviorInteractor,
    private val supervisionInteractor: SupervisionInteractor,
) {

    /** Determines if navigationsBars should be visible. */
    fun shouldBeVisible(
        hasBackAction: Boolean,
        sceneKey: SceneKey,
        aodOrDozing: Boolean,
        hasAnyEnabledBackHandler: Boolean,
        isGestureNavigation: Boolean,
    ): Boolean {
        if (suppressNavigationBarDueToBouncerBackButton(sceneKey)) {
            return false
        }

        // Always show gesture nav bar on lockscreen (but not aodOrDozing) to indicate
        // to the user they can swipe up to the bouncer. We only do this for gesture
        // navigation and not 3-button navigation.
        val showGestureNavBarForLockscreen =
            isGestureNavigation && sceneKey == Scenes.Lockscreen && !aodOrDozing

        // Show gesture nav bar on supervision screen when lock mode is soft lock.
        val showGestureNavBarForSupervision =
            isGestureNavigation &&
                sceneKey == Scenes.Supervision &&
                supervisionInteractor.lockMode == LockMode.SOFT_LOCK &&
                !aodOrDozing

        return hasBackAction ||
            hasAnyEnabledBackHandler ||
            sceneKey == Scenes.Gone ||
            sceneKey == Scenes.Communal ||
            showGestureNavBarForLockscreen ||
            showGestureNavBarForSupervision
    }

    /**
     * If this returns true, navigationBars should be suppressed because Bouncer will display its
     * own "Back" button. In this case, displaying navigationBars on the Lockscreen and the "Login
     * screen" (Gone scene on headless system user) is unnecessary and would just lead to insets.
     */
    fun suppressNavigationBarDueToBouncerBackButton(sceneKey: SceneKey): Boolean {
        if (!hideNavigationBarsOnLockscreenIfBouncerHasBackButton()) {
            return false
        }

        if (!largeScreenSpecificBehaviorInteractor.isBackButtonOnBouncerEnabled) {
            return false
        }

        if (sceneKey == Scenes.Lockscreen) {
            // Bouncer is showing its own Back button (see above), so there's no need for
            // navigation bars on the lockscreen.
            return true
        }

        if (sceneKey == Scenes.Gone && userRepository.isCurrentUserHeadlessSystemUser.value) {
            // The "Gone" scene on a headless system user represents a "login screen".
            // After selecting a user pod on the login screen, the system will switch to another
            // user and enter Lockscreen (and Bouncer) there.
            //
            // Even though the "login screen" has no component currently that provides
            // navigationBars, hide navigationBars on the "login screen" already to prevent UI
            // glitches when
            // switching to Lockscreen and hiding them there (due to the condition above).
            return true
        }

        return false
    }
}
