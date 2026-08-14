/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.headsup;

import android.annotation.NonNull;

import com.android.systemui.notifications.visualalerts.shared.PinnedStatus;

/**
 * A listener to heads up changes
 */
public interface OnHeadsUpChangedListener {
    /**
     * The heads up pinned status changed.
     *
     * @param pinnedStatus the current heads up pinned status
     */
    default void onHeadsUpPinnedModeChanged(PinnedStatus pinnedStatus) {}

    /**
     * An alert was just pinned to the top.
     */
    default void onHeadsUpPinned(AlertModel alert) {}

    /**
     * An alert was just unpinned from the top.
     */
    default void onHeadsUpUnPinned(AlertModel alert) {}

    /**
     * An alert just became heads-up or turned back to its normal state.
     *
     * @param alert   the changed alert
     * @param isHeadsUp whether the alert is now heads-up
     */
    default void onHeadsUpStateChanged(@NonNull AlertModel alert, boolean isHeadsUp) {}

    /**
     * Called when a heads-up notification starts or stops animating away.
     *
     * @param alert the alert whose animating-away state changed
     */
    default void onHeadsUpAnimatingAwayChanged(@NonNull AlertModel alert) {}

    /**
     * Called on HUN disappearing animation ends
     */
    default void onHeadsUpAnimatingAwayEnded(@NonNull AlertModel alert) {}
}
