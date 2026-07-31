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

package com.android.server.accessibility;

import android.accessibilityservice.AccessibilityGestureEvent;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Point;
import android.graphics.Region;
import android.util.Pair;
import android.view.KeyEvent;
import android.view.MagnificationSpec;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.IAccessibilityInteractionConnectionCallback;
import android.window.ScreenCaptureInternal;

import com.android.server.accessibility.magnification.MagnificationProcessor;

import java.util.Set;

/**
 * Interface for system support provided to various accessibility components to interact
 * with the accessibility manager service and the rest of system_server.
 */
public interface AccessibilitySystemSupport {
    /**
     * @return The current dispatcher for key events
     */
    @NonNull KeyEventDispatcher getKeyEventDispatcher();

    /**
     * @param displayId The display id.
     * @return The current injector of motion events used on the display, if one exists.
     */
    @Nullable MotionEventInjector getMotionEventInjectorForDisplayLocked(int displayId);

    /**
     * @return The current dispatcher for fingerprint gestures, if one exists
     */
    @Nullable FingerprintGestureDispatcher getFingerprintGestureDispatcher();

    /**
     * @return The magnification processor
     */
    @NonNull
    MagnificationProcessor getMagnificationProcessor();

    /**
     * @return The accessibility trace manager.
     */
    AccessibilityTraceManager getTraceManager();

    /**
     * Called back to notify system that the client has changed
     *
     * @param serviceInfoChanged True if the client's AccessibilityServiceInfo changed.
     * @param userId The user id associated with the client.
     */
    void onClientChangeLocked(boolean serviceInfoChanged, @UserIdInt int userId);

    /**
     * Called back to notify the system the proxy client for a device has changed.
     *
     * Changes include if the proxy is unregistered, if its service info list has changed, or if
     * its focus appearance has changed.
     */
    void onProxyChanged(int deviceId);

    /**
     * @return The current user id
     */
    int getCurrentUserIdLocked();

    /**
     * @param windowId The window id
     * @return The window transformation matrix and magnification spec
     */
    Pair<float[], MagnificationSpec> getWindowTransformationMatrixAndMagnificationSpec(
            int windowId);

    /**
     * @return True if the accessibility button is shown
     */
    boolean isAccessibilityButtonShown();

    /**
     * Persists the component names in the specified setting in a
     * colon separated fashion.
     *
     * @param settingName The setting name.
     * @param componentNames The component names.
     * @param userId The user id to persist the setting for.
     */
    void persistComponentNamesToSettingLocked(String settingName,
            Set<ComponentName> componentNames, int userId);

    /**
     * This is exactly PendingIntent.getActivity, separated out for testability.
     *
     * @param context The context
     * @param requestCode The request code
     * @param intent The intent
     * @param flags The flags
     * @return The pending intent
     */
    PendingIntent getPendingIntentActivity(Context context, int requestCode, Intent intent,
            int flags);

    /**
     * @param displayId The display id
     * @param region The region
     */
    void setGestureDetectionPassthroughRegion(int displayId, Region region);

    /**
     * @param displayId The display id
     * @param region The region
     */
    void setTouchExplorationPassthroughRegion(int displayId, Region region);

    /**
     * @param displayId The display id
     * @param mode The mode
     */
    void setServiceDetectsGesturesEnabled(int displayId, boolean mode);

    /**
     * @param displayId The display id
     */
    void requestTouchExploration(int displayId);

    /**
     * @param displayId The display id
     * @param pointerId The pointer id
     */
    void requestDragging(int displayId, int pointerId);

    /**
     * @param displayId The display id
     */
    void requestDelegating(int displayId);

    /**
     * @param displayId The display id
     */
    void onDoubleTap(int displayId);

    /**
     * @param displayId The display id
     */
    void onDoubleTapAndHold(int displayId);

    /**
     * @param connection The connection
     */
    void requestImeLocked(AbstractAccessibilityServiceConnection connection);

    /**
     * @param connection The connection
     */
    void unbindImeLocked(AbstractAccessibilityServiceConnection connection);

    /** Used to attach accessibility overlays from the system itself i.e. magnification. */
    void attachAccessibilityOverlayToDisplay(
            int interactionId,
            int displayId,
            SurfaceControl sc,
            IAccessibilityInteractionConnectionCallback callback);

    /**
     * @param captureArgs The capture args
     * @param captureListener The capture listener
     * @return The screen capture status
     */
    int performScreenCapture(
            ScreenCaptureInternal.LayerCaptureArgs captureArgs,
            ScreenCaptureInternal.ScreenCaptureListener captureListener);

    /**
     * Gets the user assigned to the given display.
     */
    int getUserAssignedToDisplay(int displayId);

    /**
     * Gets the active window ID for the given user.
     */
    int getActiveWindowId(@UserIdInt int userId);

    /**
     * Returns true if accessibility focus is confined to the active window for a specific user.
     * @param userId The user id.
     * @return {@code true} if focus is confined to active window.
     */
    boolean accessibilityFocusOnlyInActiveWindow(@UserIdInt int userId);

    /**
     * @param outPoint The out point
     * @param userId The user id
     * @return True if the click point was found
     */
    boolean getAccessibilityFocusClickPointInScreen(Point outPoint, @UserIdInt int userId);

    /**
     * Triggers when touch interaction starts on a specific display.
     * @param displayId The display id.
     */
    void onTouchInteractionStart(int displayId);

    /**
     * Triggers when touch interaction ends on a specific display.
     * @param displayId The display id.
     */
    void onTouchInteractionEnd(int displayId);

    /** Send a motion event to the services. */
    boolean sendMotionEventToListeningServices(MotionEvent event);

    /**
     * Perform an accessibility action on the view that currently has accessibility focus.
     * Has no effect if no item has accessibility focus, if the item with accessibility
     * focus does not expose the specified action, or if the action fails.
     *
     * @param action The action to perform.
     * @param userId The user id.
     * @return {@code true} if the action was performed. {@code false} if it was not.
     */
    boolean performActionOnAccessibilityFocusedItem(
            AccessibilityNodeInfo.AccessibilityAction action, @UserIdInt int userId);

    /**
     * Called when a gesture is detected on a display by the framework.
     *
     * @param gestureEvent the detail of the gesture.
     * @return true if the event is handled.
     */
    boolean onGesture(AccessibilityGestureEvent gestureEvent);

    /**
     * Notifies services that the touch state on a given display has changed.
     */
    boolean onTouchStateChanged(int displayId, int state);

    /**
     * @see AccessibilityManagerService#notifyKeyEvent(KeyEvent, int)
     */
    boolean notifyKeyEvent(KeyEvent event, int policyFlags);

    /**
     * @see AccessibilityManagerService#moveNonProxyTopFocusedDisplayToTopIfNeeded()
     */
    // TODO(b/276459590): Remove when this is resolved at the virtual device/input level.
    void moveNonProxyTopFocusedDisplayToTopIfNeeded();
}
