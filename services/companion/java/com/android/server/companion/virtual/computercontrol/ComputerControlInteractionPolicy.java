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

package com.android.server.companion.virtual.computercontrol;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.virtual.computercontrol.ComputerControlUiSnapshot;
import android.companion.virtual.computercontrol.IComputerControlSession.IInteractionResultReceiver;
import android.content.Intent;
import android.os.Bundle;
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer;

/**
 * Policy interface for validating computer control session interactions asynchronously before
 * execution.
 */
public interface ComputerControlInteractionPolicy {

    /** Callback interface to deliver the policy decision asynchronously. */
    interface Callback {
        /**
         * Called when the policy evaluation completes.
         *
         * @param result {@link IInteractionResultReceiver.Result#SUCCESS} if permitted,
         *               or an error result (e.g.
         *               {@link IInteractionResultReceiver.Result#NOT_PERMITTED}) if denied.
         */
        void onResult(@IInteractionResultReceiver.Result int result);
    }

    /**
     * Default policy check fallback applied to all interactions unless overridden by a specific
     * method.
     * Fails by default until a policy implementation provides validation logic.
     *
     * @param interactionName Name of the interaction being checked (for logging/debugging).
     * @param callback        Callback to receive the policy decision.
     */
    default void checkInteractionFallback(@NonNull String interactionName,
            @NonNull Callback callback) {
        callback.onResult(IInteractionResultReceiver.Result.FAILED);
    }

    /**
     * Checks if launching an activity is allowed by policy.
     */
    default void checkStartActivity(@NonNull Intent intent, @Nullable Bundle options,
            @NonNull Callback callback) {
        checkInteractionFallback("startActivity", callback);
    }

    /**
     * Checks if starting a shortcut is allowed by policy.
     */
    default void checkStartShortcut(@NonNull String packageName, @NonNull String shortcutId,
            @Nullable Bundle options, @NonNull Callback callback) {
        checkInteractionFallback("startShortcut", callback);
    }

    /**
     * Checks if injecting a tap event is allowed by policy.
     */
    default void checkTap(int x, int y, @NonNull Callback callback) {
        checkInteractionFallback("tap", callback);
    }

    /**
     * Checks if injecting a swipe event is allowed by policy.
     */
    default void checkSwipe(int fromX, int fromY, int toX, int toY, @NonNull Callback callback) {
        checkInteractionFallback("swipe", callback);
    }

    /**
     * Checks if injecting a long press event is allowed by policy.
     */
    default void checkLongPress(int x, int y, @NonNull Callback callback) {
        checkInteractionFallback("longPress", callback);
    }

    /**
     * Checks if performing an action is allowed by policy.
     */
    default void checkPerformAction(int actionCode, @NonNull Callback callback) {
        checkInteractionFallback("performAction", callback);
    }

    /**
     * Checks if inserting text into the active input connection is allowed by policy.
     */
    default void checkInsertText(@NonNull String text, boolean replaceExisting, boolean commit,
            @NonNull Callback callback) {
        checkInteractionFallback("insertText", callback);
    }

    /**
     * Checks if taking a screenshot is allowed by policy.
     *
     * @param screenshot The screenshot buffer captured after window draw, or {@code null} if
     *                   capture failed or during initial fail-fast checks.
     * @param callback   Callback to receive the policy decision.
     */
    default void checkScreenshot(@Nullable ScreenshotHardwareBuffer screenshot,
            @NonNull Callback callback) {
        checkInteractionFallback("screenshot", callback);
    }

    /**
     * Checks if capturing a UI snapshot is allowed by policy.
     *
     * @param snapshot The UI snapshot of the current windows, or {@code null} if unavailable
     *                 or during initial fail-fast checks.
     * @param callback Callback to receive the policy decision.
     */
    default void checkUiSnapshot(@Nullable ComputerControlUiSnapshot snapshot,
            @NonNull Callback callback) {
        checkInteractionFallback("uiSnapshot", callback);
    }
}
