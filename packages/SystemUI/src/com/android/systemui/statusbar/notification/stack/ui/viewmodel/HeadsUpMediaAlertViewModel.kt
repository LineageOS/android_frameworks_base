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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import androidx.compose.ui.geometry.Rect
import com.android.internal.logging.InstanceId
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpMediaAlertInteractor

class HeadsUpMediaAlertViewModel(
    val mediaViewModelFactory: MediaViewModel.Factory,
    private val interactor: HeadsUpMediaAlertInteractor,
) {
    /** Unique id for this media session. */
    val sessionId: InstanceId
        get() = interactor.sessionId

    /** Called when the user touches down on the media HUN. */
    fun onTouchDown() {
        interactor.onTouchDown()
    }

    /** Called when the user lifts finger after touching the media HUN. */
    fun onTouchUp() {
        interactor.onTouchUp()
    }

    fun setBounds(bounds: Rect?) {
        interactor.setBounds(bounds)
    }

    /**
     * Handles the completion of swipe-up gesture on media HUN.
     *
     * Unlike standard HUNs which are snoozed on swipe up, media HUNs are immediately removed from
     * heads-up tracking upon dismissal.
     */
    fun onSwipedUp() {
        interactor.onSwipeUp()
    }

    /** Handles horizontal swipe-to-dismiss gesture completion on media HUN. */
    fun onSwipeDismissed() {
        interactor.onSwipeDismiss()
    }
}
