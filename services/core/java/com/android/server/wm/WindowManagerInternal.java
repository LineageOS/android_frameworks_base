/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.server.wm;

import static java.lang.annotation.RetentionPolicy.SOURCE;

import android.annotation.CallbackExecutor;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.IAssistDataReceiver;
import android.content.ClipData;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.VirtualDisplayConfig;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Message;
import android.util.ArraySet;
import android.util.Pair;
import android.util.SparseArray;
import android.view.ContentRecordingSession;
import android.view.Display;
import android.view.IInputFilter;
import android.view.IRemoteAnimationFinishedCallback;
import android.view.IWindow;
import android.view.IWindowId;
import android.view.MagnificationSpec;
import android.view.RemoteAnimationTarget;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.WindowManager.DisplayImePolicy;
import android.view.inputmethod.ImeTracker;
import android.window.ScreenCaptureInternal;
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer;

import com.android.internal.os.IResultReceiver;
import com.android.internal.policy.KeyInterceptionInfo;
import com.android.server.wm.SensitiveContentPackages.PackageInfo;

import java.lang.annotation.Retention;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Window manager local system service interface.
 */
@Hide
public abstract class WindowManagerInternal {

    /**
     * Interface for accessibility features implemented by AccessibilityController inside
     * WindowManager.
     */
    public interface AccessibilityControllerInternal {
        /**
         * Start tracing for the given logging types.
         * @param loggingTypeFlags flags of the logging types enabled.
         */
        void startTrace(long loggingTypeFlags);

        /**
         * Disable accessibility tracing for all logging types.
         */
        void stopTrace();

        /**
         * Is tracing enabled for any logging type.
         */
        boolean isAccessibilityTracingEnabled();

        /**
         * Add an accessibility trace entry.
         *
         * @param where A string to identify this log entry, which can be used to filter/search
         *        through the tracing file.
         * @param loggingTypeFlags The flags for the logging types this log entry belongs to.
         * @param callingParams The parameters for the method to be logged.
         * @param a11yDump The proto byte array for a11y state when the entry is generated
         * @param callingUid The calling uid.
         * @param stackTrace The stack trace, null if not needed.
         * @param ignoreStackEntries The stack entries can be removed
         */
        void logTrace(
                String where, long loggingTypeFlags, String callingParams, byte[] a11yDump,
                int callingUid, StackTraceElement[] stackTrace, Set<String> ignoreStackEntries);

        /**
         * Add an accessibility trace entry.
         *
         * @param where A string to identify this log entry, which can be used to filter/search
         *        through the tracing file.
         * @param loggingTypeFlags The flags for the logging types this log entry belongs to.
         * @param callingParams The parameters for the method to be logged.
         * @param a11yDump The proto byte array for a11y state when the entry is generated.
         * @param callingUid The calling uid.
         * @param callStack The call stack of the method to be logged.
         * @param timeStamp The time when the method to be logged is called.
         * @param processId The calling process Id.
         * @param threadId The calling thread Id.
         * @param ignoreStackEntries The stack entries can be removed
         */
        void logTrace(String where, long loggingTypeFlags, String callingParams,
                byte[] a11yDump, int callingUid, StackTraceElement[] callStack, long timeStamp,
                int processId, long threadId, Set<String> ignoreStackEntries);

        /**
         * Set by the accessibility related modules which want to listen the event dispatched from
         * window manager. Accessibility modules can use these callbacks to handle some display
         * manipulations.
         * @param callbacks The callbacks to invoke.
         */
        void setUiChangesForAccessibilityCallbacks(UiChangesForAccessibilityCallbacks callbacks);

        /**
         * Sets the window token that is authorized to begin an accessibility drag.
         */
        void setAccessibilityDragWindowToken(IBinder windowToken);

        /**
         * Sets the window token that is authorized to perform an accessibility drop.
         */
        void setAccessibilityDropWindowToken(IBinder windowToken);

        /**
         * This interface is used by window manager to dispatch some ui change events which may
         * affect the screen accessibility features.
         */
        interface UiChangesForAccessibilityCallbacks {
            /**
             * Called when an application requests a rectangle focus on the screen.
             *
             * @param displayId The logical display id
             * @param left The rectangle left.
             * @param top The rectangle top.
             * @param right The rectangle right.
             * @param bottom The rectangle bottom.
             */
            void onRectangleOnScreenRequested(int displayId, int left, int top, int right,
                    int bottom, int source);
        }
    }

    /** Interface for clients to receive callbacks related to window change. */
    public interface WindowFocusChangeListener {
        /**
         * Notify on focus changed.
         *
         * @param focusedWindowToken the token of the newly focused window.
         */
        void focusChanged(@NonNull IBinder focusedWindowToken);
    }

    /**
     * Registers a listener to be notified about window focus changes.
     *
     * @param listener the {@link WindowFocusChangeListener} to register.
     */
    public abstract void registerWindowFocusChangeListener(WindowFocusChangeListener listener);

    /**
     * Unregisters a listener that was registered via {@link #registerWindowFocusChangeListener}.
     *
     * @param listener the {@link WindowFocusChangeListener} to unregister.
     */
    public abstract void unregisterWindowFocusChangeListener(WindowFocusChangeListener listener);

    /**
     * Interface to receive a callback when the windows reported for
     * accessibility changed.
     */
    public interface WindowsForAccessibilityCallback {
        /**
         * Called when the windows for accessibility changed.
         *
         * @param forceSend Send the windows for accessibility even if they haven't changed.
         * @param topFocusedDisplayId The display Id which has the top focused window.
         * @param topFocusedWindowToken The window token of top focused window.
         * @param screenSize The size of the display that the change happened.
         * @param windows The windows for accessibility.
         */
        void onAccessibilityWindowsChanged(boolean forceSend, int topFocusedDisplayId,
                @NonNull IBinder topFocusedWindowToken, @NonNull Point screenSize,
                @NonNull List<AccessibilityWindowsPopulator.AccessibilityWindow> windows);
    }

    /**
     * Callbacks for contextual changes that affect the screen magnification
     * feature.
     */
    public interface MagnificationCallbacks {

        /**
         * Called when the region where magnification operates changes. Note that this isn't the
         * entire screen. For example, IMEs are not always magnified.
         *
         * @param magnificationRegion the current magnification region
         */
        void onMagnificationRegionChanged(Region magnificationRegion);

        /**
         * Called when the region used by TYPE_INPUT_METHOD windows changes.
         *
         * @param imeRegion the current region taken by TYPE_INPUT_METHOD window(s).
         */
        void onImeRegionChanged(Region imeRegion);

        /**
         * Called when the region used by TYPE_NAVIGATION_BAR_PANEL windows changes.
         *
         * @param region the current region taken by TYPE_NAVIGATION_BAR_PANEL window(s).
         */
        void onNavigationBarPanelRegionChanged(Region region);

        /**
         * Called when an application requests a rectangle on the screen to allow
         * the client to apply the appropriate pan and scale.
         *
         * @param left The rectangle left.
         * @param top The rectangle top.
         * @param right The rectangle right.
         * @param bottom The rectangle bottom.
         */
        void onRectangleOnScreenRequested(int left, int top, int right, int bottom);

        /**
         * Notifies that the display size is changed when rotation or the
         * logical display is changed.
         *
         */
        void onDisplaySizeChanged();

        /**
         * Notifies that the context of the user changed. For example, an application
         * was started.
         */
        void onUserContextChanged();

        /**
         * Notifies that the IME window visibility changed.
         * @param shown {@code true} means the IME window shows on the screen. Otherwise it's
         *                           hidden.
         */
        void onImeWindowVisibilityChanged(boolean shown);
    }

    /**
     * Abstract class to be notified about {@link com.android.server.wm.AppTransition} events. Held
     * as an abstract class so a listener only needs to implement the methods of its interest.
     */
    public static abstract class AppTransitionListener {

        /**
         * The display this listener is interested in. If it is INVALID_DISPLAY, then which display
         * should be notified depends on the dispatcher.
         */
        public final int mTargetDisplayId;

        /** Let transition controller decide which display should receive the callbacks. */
        public AppTransitionListener() {
            this(Display.INVALID_DISPLAY);
        }

        /** It will listen the transition on the given display. */
        public AppTransitionListener(int displayId) {
            mTargetDisplayId = displayId;
        }

        /**
         * Called when an app transition is being setup and about to be executed.
         */
        public void onAppTransitionPendingLocked() {}

        /**
         * Called when a pending app transition gets cancelled.
         */
        public void onAppTransitionCancelledLocked() {}

        /**
         * Called when an app transition is timed out.
         */
        public void onAppTransitionTimeoutLocked() {}

        /**
         * Called when an app transition gets started
         *
         * @param statusBarAnimationStartTime the desired start time for all visual animations in
         *        the status bar caused by this app transition in uptime millis
         * @param statusBarAnimationDuration the duration for all visual animations in the status
         *        bar caused by this app transition in millis
         */
        public void onAppTransitionStartingLocked(long statusBarAnimationStartTime,
                long statusBarAnimationDuration) {}

        /**
         * Called when an app transition is finished running.
         *
         * @param token the token for app whose transition has finished
         */
        public void onAppTransitionFinishedLocked(IBinder token) {}
    }

    /**
     * An interface to be notified when the system bars for a task change.
     */
    public interface TaskSystemBarsListener {

        /**
         * Called when the visibility of the system bars of a task change.
         *
         * @param taskId the identifier of the task.
         * @param visible if the transient system bars are visible.
         * @param wereRevealedFromSwipeOnSystemBar if the transient bars were revealed due to a
         *                                         swipe gesture on a system bar.
         */
        void onTransientSystemBarsVisibilityChanged(
                int taskId,
                boolean visible,
                boolean wereRevealedFromSwipeOnSystemBar);
    }

    /**
     * An interface to be notified on window removal.
     */
    public interface OnWindowRemovedListener {
        /**
         * Called when a window is removed.
         *
         * @param token the client token
         */
        void onWindowRemoved(IBinder token);
    }

    /**
     * An interface to be notified when keyguard exit animation should start.
     */
    public interface KeyguardExitAnimationStartListener {
        /**
         * Called when keyguard exit animation should start.
         * @param apps The list of apps to animate.
         * @param wallpapers The list of wallpapers to animate.
         * @param finishedCallback The callback to invoke when the animation is finished.
         */
        void onAnimationStart(RemoteAnimationTarget[] apps,
                RemoteAnimationTarget[] wallpapers,
                IRemoteAnimationFinishedCallback finishedCallback);
    }

    /**
      * An interface to be notified about hardware keyboard status.
      */
    public interface OnHardKeyboardStatusChangeListener {
        public void onHardKeyboardStatusChange(boolean available);
    }

    /**
      * An interface to be notified about requested changes in the IME visibility.
      */
    public interface OnImeRequestedChangedListener {
        /**
         * Called when the requested IME visibility is changed.
         *
         * @param windowToken The window token
         * @param imeVisible {@code true} if the IME should be shown, {@code false} to hide
         * @param statsToken the token tracking the current IME request.
         */
        void onImeRequestedChanged(IBinder windowToken, boolean imeVisible,
                @NonNull ImeTracker.Token statsToken);
    }

    /**
     * An interface to customize drag and drop behaviors.
     */
    public interface IDragDropCallback {
        /**
         * Called when drag operation is starting.
         */
        default boolean prePerformDrag(IWindow window, IBinder dragToken,
                int touchSource, float touchX, float touchY, float thumbCenterX, float thumbCenterY,
                ClipData data) {
            return true;
        }

        /**
         * Called when drag operation is started.
         */
        default void postPerformDrag() {}

        /**
         * Called when drop result is being reported.
         */
        default void preReportDropResult(IWindow window, boolean consumed) {}

        /**
         * Called when drop result was reported.
         */
        default void postReportDropResult() {}

        /**
         * Called when drag operation is being cancelled.
         */
        default void preCancelDragAndDrop(IBinder dragToken) {}

        /**
         * Called when drag operation was cancelled.
         */
        default void postCancelDragAndDrop() {}

        /**
         * Called when it has entered a View that is willing to accept the drop.
         */
        default void dragRecipientEntered(IWindow window) {}

        /**
         * Called when it has exited a View that is willing to accept the drop.
         */
        default void dragRecipientExited(IWindow window) {}
    }

    /**
     * Request the interface to access features implemented by AccessibilityController.
     */
    public abstract AccessibilityControllerInternal getAccessibilityController();

    /**
     * Request that the window manager call
     * {@link DisplayManagerInternal#performTraversalInTransactionFromWindowManager}
     * within a surface transaction at a later time.
     */
    public abstract void requestTraversalFromDisplayManager();

    /**
     * Called just before display manager has applied the device state to the displays
     * @param deviceState device state as defined by
     *        {@link android.hardware.devicestate.DeviceStateManager}
     */
    public abstract void onDisplayManagerReceivedDeviceState(int deviceState);

    /**
     * Set by the accessibility layer to observe changes in the magnified region,
     * rotation, and other window transformations related to display magnification
     * as the window manager is responsible for doing the actual magnification
     * and has access to the raw window data while the accessibility layer serves
     * as a controller.
     *
     * @param displayId The logical display id.
     * @param callbacks The callbacks to invoke.
     * @return {@code false} if display id is not valid or an embedded display.
     */
    public abstract boolean setMagnificationCallbacks(int displayId,
            @Nullable MagnificationCallbacks callbacks);

    /**
     * Set by the accessibility layer to specify the magnification and panning to
     * be applied to all windows that should be magnified.
     *
     * @param displayId The logical display id.
     * @param spec The MagnficationSpec to set.
     *
     * @see #setMagnificationCallbacks(int, MagnificationCallbacks)
     */
    public abstract void setMagnificationSpec(int displayId, MagnificationSpec spec);

    /**
     * Set by the accessibility framework to indicate whether fullscreen magnification is activated.
     *
     * @param displayId The logical display id.
     * @param activated The activation of fullscreen magnification
     */
    public abstract void setFullscreenMagnificationActivated(int displayId, boolean activated);

    /**
     * Obtains the magnification regions.
     *
     * @param displayId The logical display id.
     * @param magnificationRegion the current magnification region
     */
    public abstract void getMagnificationRegion(int displayId, @NonNull Region magnificationRegion);

    /**
     * Sets a callback for observing which windows are touchable for the purposes
     * of accessibility on specified display.
     *
     * @param displayId The logical display id.
     * @param callback The callback.
     */
    public abstract void setWindowsForAccessibilityCallback(int displayId,
            WindowsForAccessibilityCallback callback);

    /**
     * Sets a filter for manipulating the input event stream.
     *
     * @param filter The filter implementation.
     */
    public abstract void setInputFilter(IInputFilter filter);

    /**
     * Gets the token of the window that has input focus.
     *
     * @return The token.
     */
    public abstract IBinder getFocusedWindowToken();

    /**
     * Gets the token of the window that has input focus on the specified display.
     *
     * @param displayId The display Id.
     * @return The token.
     */
    public abstract IBinder getFocusedWindowToken(int displayId);

    /**
     * Gets the token of the window that has input focus. It is from the focused
     * {@link WindowState}.
     *
     * @return The token.
     */
    public abstract IBinder getFocusedWindowTokenFromWindowStates();

    /**
     * Gets the token of the window that has input focus on the specified display. It is from the
     * focused {@link WindowState} on that display.
     *
     * @param displayId The display Id.
     * @return The token.
     */
    public abstract IBinder getFocusedWindowTokenFromWindowStates(int displayId);

    /**
     * Moves the given display to the top.
     */
    public abstract void moveDisplayToTopIfAllowed(int displayId);

    /**
     * Request to move window input focus to the window with the provided window token.
     *
     * <p>
     * It is necessary to move window input focus before certain actions on views in a window can
     * be performed, such as opening an IME. Input normally requests to move focus on window touch
     * so this method should not be necessary in most cases; only features that bypass normal touch
     * behavior (like Accessibility actions) require this method.
     * </p>
     * @param windowToken The window token.
     */
    public abstract void requestWindowFocus(IBinder windowToken);

    /**
     * @return Whether the keyguard is engaged.
     */
    public abstract boolean isKeyguardLocked();

    /**
     * @return Whether the keyguard is showing, reported by WindowManager policy. This value matches
     * the initial value reported by {@link android.app.KeyguardManager#isKeyguardLocked()}, for
     * system_server internal use only.
     */
    public abstract boolean isKeyguardShowing();

    /**
    * @return Whether the keyguard is showing and not occluded.
    */
    public abstract boolean isKeyguardShowingAndNotOccluded();

    /**
     * Return whether the keyguard is secured by a PIN, pattern or password or a SIM card is
     * currently locked.
     *
     * @param userId User ID to be queried about.
     * @return {@code true} if a PIN, pattern or password is set or a SIM card is locked.
     */
    public abstract boolean isKeyguardSecure(@UserIdInt int userId);

    /**
     * Gets the frame of a window given its token.
     *
     * @param token The token.
     * @param outBounds The frame to populate.
     */
    public abstract void getWindowFrame(IBinder token, Rect outBounds);

    /**
     * Get the transformation matrix and MagnificationSpec given its token.
     *
     * @param token The token.
     * @return The pair of the transformation matrix and magnification spec.
     */
    // TODO (b/231663133): Long term solution for tracking window when the
    //                     FLAG_RETRIEVE_INTERACTIVE_WINDOWS is unset.
    public abstract Pair<Matrix, MagnificationSpec>
            getWindowTransformationMatrixAndMagnificationSpec(IBinder token);

    /**
     * Opens the global actions dialog.
     */
    public abstract void showGlobalActions();

    /**
     * Invalidate all visible windows on a given display, and report back on the callback when all
     * windows have redrawn.
     *
     * @param message The message will be sent when all windows have redrawn. Note that the message
     *                must be obtained from handler, otherwise it will throw NPE.
     * @param timeout calls the callback anyway after the timeout.
     * @param displayId waits for the windows on the given display, INVALID_DISPLAY to wait for all
     *                  windows on all displays.
     */
    public abstract void waitForAllWindowsDrawn(Message message, long timeout, int displayId);

    /**
     * Overrides the display size.
     *
     * @param displayId The display to override the display size.
     * @param width The width to override.
     * @param height The height to override.
     */
    public abstract void setForcedDisplaySize(int displayId, int width, int height);

    /**
     * Recover the display size to real display size.
     *
     * @param displayId The display to recover the display size.
     */
    public abstract void clearForcedDisplaySize(int displayId);

    /**
     * Adds a window token for a given window type.
     *
     * @param token The token to add.
     * @param type The window type.
     * @param displayId The display to add the token to.
     * @param options A bundle used to pass window-related options.
     */
    public abstract void addWindowToken(@NonNull android.os.IBinder token, int type, int displayId,
            @Nullable Bundle options);

    /**
     * Adds an IME window token for a given display. This differs from
     * {@link #addWindowToken(IBinder, int, int, Bundle)} with the addition of {@code targetUserId}.
     *
     * @param token The token to add.
     * @param displayId The display to add the token to.
     * @param targetUserId The user whose windows can be added to this token.
     * @param options A bundle used to pass window-related options.
     */
    public abstract void addImeWindowToken(@NonNull android.os.IBinder token, int displayId,
            @UserIdInt int targetUserId, @Nullable Bundle options);

    /**
     * Removes a window token.
     *
     * @param token The toke to remove.
     * @param removeWindows Whether to also remove the windows associated with the token.
     * @param displayId The display to remove the token from.
     */
    public final void removeWindowToken(android.os.IBinder token, boolean removeWindows,
            int displayId) {
        removeWindowToken(token, removeWindows, true /* animateExit */, displayId);
    }

    /**
     * Removes a window token.
     *
     * @param token The toke to remove.
     * @param removeWindows Whether to also remove the windows associated with the token.
     * @param animateExit Whether to play the windows exit animation after the token removal.
     * @param displayId The display to remove the token from.
     */
    public abstract void removeWindowToken(android.os.IBinder token, boolean removeWindows,
            boolean animateExit, int displayId);

    /**
     * Sets the given window token as the current IME window token on the given display.
     *
     * @param token     The token to set.
     * @param displayId The display to set the token on.
     */
    public abstract void setImeWindowToken(@Nullable android.os.IBinder token, int displayId);

    /**
     * Registers a listener to be notified about app transition events.
     *
     * @param listener The listener to register.
     */
    public abstract void registerAppTransitionListener(AppTransitionListener listener);

    /**
     * Registers a listener to be notified to when the system bars of a task changes.
     *
     * @param listener The listener to register.
     */
    public abstract void registerTaskSystemBarsListener(TaskSystemBarsListener listener);

    /**
     * Registers a listener to be notified to when the system bars of a task changes.
     *
     * @param listener The listener to unregister.
     */
    public abstract void unregisterTaskSystemBarsListener(TaskSystemBarsListener listener);

    /**
     * Reports that the password for the given user has changed.
     */
    public abstract void reportPasswordChanged(int userId);

    /**
     * Notifies WindowManagerService that the expected back-button behavior might have changed.
     *
     * <p>Only {@link com.android.server.inputmethod.InputMethodManagerService} is the expected and
     * tested caller of this method.</p>
     *
     * @param dismissImeOnBackKeyPressed {@code true} if the software keyboard is shown and the back
     *                                   key is expected to dismiss the software keyboard.
     */
    public abstract void setDismissImeOnBackKeyPressed(boolean dismissImeOnBackKeyPressed);

    /**
     * Notifies WindowManagerService that the current IME target window has changed. This will get
     * set as the new {@link DisplayContent#mImeInputTarget}.
     *
     * <p>Only {@link com.android.server.inputmethod.InputMethodManagerService} is the expected and
     * tested caller of this method.</p>
     *
     * @param windowToken the token to identify the IME target window.
     */
    public abstract void updateImeTargetWindow(@NonNull IBinder windowToken);

    /**
     * Shows the IME screenshot and attaches it to the given IME target window.
     *
     * @param imeTarget the token of the IME target window.
     * @param displayId the ID of the display to show the screenshot on.
     * @return {@code true} if successful, {@code false} otherwise.
     */
    public abstract boolean showImeScreenshot(@NonNull IBinder imeTarget, int displayId);

    /**
     * Removes the IME screenshot from the given display.
     *
     * @param displayId The target display of showing IME screenshot.
     * @return {@code true} if successful, {@code false} otherwise.
     */
    public abstract boolean removeImeScreenshot(int displayId);

    /**
     * Enables/disables window and transition animations for the given display. Animations are
     * enabled by default on any display.
     */
    public abstract void setAnimationsDisabledForDisplay(int displayId, boolean disabled);

    /**
      * Returns true when the hardware keyboard is available.
      */
    public abstract boolean isHardKeyboardAvailable();

    /**
      * Sets the callback listener for hardware keyboard status changes.
      *
      * @param listener The listener to set.
      */
    public abstract void setOnHardKeyboardStatusChangeListener(
        OnHardKeyboardStatusChangeListener listener);


    /**
     * Sets the callback listener for requested IME visibility changes in ImeInsetsSourceProvider
     *
     * @param listener The listener to set
     */
    public abstract void setOnImeRequestedChangedListener(OnImeRequestedChangedListener listener);

    /**
     * Requests the window manager to resend the windows for accessibility on specified display.
     *
     * @param displayId Display ID to be computed its windows for accessibility
     */
    public abstract void computeWindowsForAccessibility(int displayId);

    /**
     * Called after virtual display Id is updated by
     * {@link com.android.server.vr.Vr2dDisplay} with a specific
     * {@code vr2dDisplayId}.
     */
    public abstract void setVr2dDisplayId(int vr2dDisplayId);

    /**
     * Sets callback to DragDropController.
     */
    public abstract void registerDragDropControllerCallback(IDragDropCallback callback);

    /**
     * @see android.view.IWindowManager#lockNow
     */
    public abstract void lockNow();

    /**
     * Return the user that owns the given window, {@link android.os.UserHandle#USER_NULL} if
     * the window token is not found.
     */
    public abstract int getWindowOwnerUserId(IBinder windowToken);

    /**
     * Control visilibility of a {@link WallpaperWindowToken} {@code} binder on the lock screen.
     *
     * <p>This will also affect its Z-ordering as {@code showWhenLocked} wallpaper tokens are
     * arranged underneath non-{@code showWhenLocked} wallpaper tokens.
     *
     * @param windowToken wallpaper token previously added via {@link #addWindowToken}
     * @param showWhenLocked whether {@code token} can continue to be shown on the lock screen.
     */
    public abstract void setWallpaperShowWhenLocked(IBinder windowToken, boolean showWhenLocked);

    /**
     * Sets the crop hints of a {@link WallpaperWindowToken}. Only effective for image wallpapers.
     *
     * @param windowToken wallpaper token previously added via {@link #addWindowToken}
     * @param cropHints a map that represents which part of the wallpaper should be shown, for
     *                       each type of {@link android.app.WallpaperManager.ScreenOrientation}.
     */
    public abstract void setWallpaperCropHints(IBinder windowToken, SparseArray<Rect> cropHints);

    /**
     * Returns {@code true} if a Window owned by {@code uid} has focus.
     */
    public abstract boolean isUidFocused(int uid);

    /**
     * Checks whether the specified IME client has IME focus or not.
     *
     * @param windowToken The token of the IME client window
     * @param uid UID of the process to be queried
     * @param pid PID of the process to be queried
     * @param displayId Display ID reported from the client. Note that this method also verifies
     *                  whether the specified process is allowed to access to this display or not
     * @return {@code true} if the IME client specified with {@code uid}, {@code pid}, and
     *         {@code displayId} has IME focus
     */
    @ImeClientFocusResult
    public abstract int hasInputMethodClientFocus(IBinder windowToken, int uid, int pid,
            int displayId);

    @Retention(SOURCE)
    @IntDef({
            ImeClientFocusResult.HAS_IME_FOCUS,
            ImeClientFocusResult.NOT_IME_TARGET_WINDOW,
            ImeClientFocusResult.DISPLAY_ID_MISMATCH,
            ImeClientFocusResult.INVALID_DISPLAY_ID
    })
    public @interface ImeClientFocusResult {
        int HAS_IME_FOCUS = 0;
        int NOT_IME_TARGET_WINDOW = -1;
        int DISPLAY_ID_MISMATCH = -2;
        int INVALID_DISPLAY_ID = -3;
    }

    /**
     * Checks whether the given {@code uid} is allowed to use the given {@code displayId} or not.
     *
     * @param displayId Display ID to be checked
     * @param uid UID to be checked.
     * @return {@code true} if the given {@code uid} is allowed to use the given {@code displayId}
     */
    public abstract boolean isUidAllowedOnDisplay(int displayId, int uid);

    /**
     * Return the display Id for given window.
     */
    public abstract int getDisplayIdForWindow(IBinder windowToken);

    /**
     * Return the display Id for the given input token.
     */
    public abstract int getDisplayIdForInputToken(IBinder inputToken);

    /**
     * @return The top focused display ID.
     */
    public abstract int getTopFocusedDisplayId();

    /**
     * @return The UI context of top focused display.
     */
    public abstract Context getTopFocusedDisplayUiContext();

    /**
     * @return The UI context of the display.
     *
     * @param displayId The id of the display
     */
    public abstract Context getDisplayUiContext(int displayId);

    /**
     * Returns the display policy for a given display.
     *
     * @param displayId The display id.
     * @return The display policy, or null if display not found.
     */
    @Nullable
    public abstract DisplayPolicy getDisplayPolicy(int displayId);

    /**
     * Sets the rotation of a non-default display.
     *
     * @param displayId The id of the display
     * @param rotation The new rotation value.
     * @param caller The requester of the rotation change, used for bookkeeping.
     */
    public abstract void setNonDefaultDisplayRotation(int displayId, @Surface.Rotation int rotation,
            @NonNull String caller);

    /**
     * Sets whether the relevant display content can host the relevant home activity and wallpaper.
     *
     * @param displayUniqueId The unique ID of the display. Note that the display may not yet be
     *   created, but whenever it is, this property will be applied.
     * @param displayType The type of the display, e.g. {@link Display#TYPE_VIRTUAL}.
     * @param supported Whether home and wallpaper are supported on this display.
     */
    public abstract void setHomeSupportedOnDisplay(
            @NonNull String displayUniqueId, int displayType, boolean supported);

    /**
     * Sets the lowest window layer in Z-order excluded from recording on this display.
     *
     * All windows at or above the specified window in the z-order will be excluded from the
     * mirrored output. Windows below the specified window (even if they share the same window type
     * or layer) will still be captured.
     */
    public abstract void setCaptureLayersBelow(
            @NonNull String displayUniqueId, int displayType,
            @Nullable IWindowId lowestExcludedLayer);

    /**
     * Checks if this display is configured and allowed to show home activity and wallpaper.
     *
     * <p>This is implied for displays that have {@link Display#FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS}
     * and can also be set via {@link VirtualDisplayConfig.Builder#setHomeSupported}.</p>
     */
    public abstract boolean isHomeSupportedOnDisplay(int displayId);

    /**
     * Sets whether the relevant display content ignores fixed orientation, aspect ratio
     * and resizability of apps.
     *
     * @param displayUniqueId The unique ID of the display. Note that the display may not yet be
     *   created, but whenever it is, this property will be applied.
     * @param displayType The type of the display, e.g. {@link Display#TYPE_VIRTUAL}.
     * @param enabled Whether app is universal resizable on this display.
     */
    public abstract void setIgnoreActivitySizeRestrictionsOnDisplay(
            @NonNull String displayUniqueId, int displayType, boolean enabled);

    /**
     * Removes any settings relevant to the given display.
     *
     * <p>This may be used when a property is set for a display unique ID before the display
     * creation but the actual display creation failed for some reason.</p>
     */
    public abstract void clearDisplaySettings(@NonNull String displayUniqueId, int displayType);

    /**
     * Indicates the policy for how the display should show IME.
     *
     * @param displayId The id of the display.
     * @return The policy for how the display should show IME.
     */
    public abstract @DisplayImePolicy int getDisplayImePolicy(int displayId);

    /**
     * Get the fallback display to use for the IME when
     * DISPLAY_IME_POLICY_FALLBACK_DISPLAY is used on the target display.
     */
    public abstract int getImeFallbackDisplayId(int displayId);

    /**
     * Set the fallback display to use for the IME when
     * DISPLAY_IME_POLICY_FALLBACK_DISPLAY is used on the target display.
     */
    public abstract void setFallbackDisplayForImeOnDisplay(int displayId,
            int imeFallbackDisplayId);

    /**
     * Called by UiModeManager when the UI mode for the given display has changed.
     *
     * @param displayId The id of the display
     */
    public abstract void onDisplayUiModeChanged(int displayId);

    /**
     * Tell window manager about a package that should be running with a restricted range of
     * refresh rate setting until removeRefreshRateRangeForPackage is called for the same package.
     *
     * This must not be called again for the same package.
     */
    public abstract void addRefreshRateRangeForPackage(@NonNull String packageName,
            float minRefreshRate, float maxRefreshRate);

    /**
     * Tell window manager to stop constraining refresh rate for the given package.
     */
    public abstract void removeRefreshRateRangeForPackage(@NonNull String packageName);

    /**
     * Checks if the device supports touch or faketouch.
     */
    public abstract boolean isTouchOrFaketouchDevice();

    /**
     * Returns the info associated with the input token used to determine if a key should be
     * intercepted. This info can be accessed without holding the global wm lock.
     */
    public abstract @Nullable KeyInterceptionInfo
            getKeyInterceptionInfoFromToken(IBinder inputToken);

    /**
     * Clears the snapshot cache of running activities so they show the splash-screen
     * the next time the activities are opened.
     */
    public abstract void clearSnapshotCache();

    /**
     * Assigns accessibility ID a window surface as a layer metadata.
     */
    public abstract void setAccessibilityIdToSurfaceMetadata(
            IBinder windowToken, int accessibilityWindowId);

    /**
     *
     * Returns the window name associated to the given binder.
     *
     * @param binder The {@link IBinder} object
     * @return The corresponding {@link WindowState#getName()}
     */
    public abstract String getWindowName(@NonNull IBinder binder);

    /**
     * The callback after the request of show/hide input method is sent.
     *
     * @param show Whether to show or hide input method.
     * @param focusedToken The token of focused window.
     * @param requestToken The token of window who requests the change.
     * @param displayId The ID of the display which input method is currently focused.
     * @return The information of the input method target.
     */
    public abstract ImeTargetInfo onToggleImeRequested(boolean show,
            @NonNull IBinder focusedToken, @NonNull IBinder requestToken, int displayId);

    /**
     * Returns the token to identify the target window that the IME is associated with.
     */
    public abstract @Nullable IBinder getTargetWindowTokenFromInputToken(IBinder inputToken);

    /** The information of input method target when IME is requested to show or hide. */
    public static class ImeTargetInfo {

        /** The name of the focused window. */
        @NonNull
        public final String mFocusedWindowName;

        /** The name of the window that requested the IME visibility change. */
        @NonNull
        public final String mRequestWindowName;

        /** The name of the {@link DisplayContent#mImeLayeringTarget}. */
        @NonNull
        public final String mImeLayeringTargetName;

        /** The name of the {@link DisplayContent#mImeInputTarget}. */
        @NonNull
        public final String mImeInputTargetName;

        /** The name of the {@link DisplayContent#mImeControlTarget}. */
        @NonNull
        public final String mImeControlTargetName;

        /** The name of the {@link DisplayContent#mImeParent}. */
        @NonNull
        public final String mImeParentName;

        public ImeTargetInfo(@NonNull String focusedWindowName, @NonNull String requestWindowName,
                @NonNull String imeLayeringTargetName, @NonNull String imeInputTargetName,
                @NonNull String imeControlTargetName, @NonNull String imeParentName) {
            mFocusedWindowName = focusedWindowName;
            mRequestWindowName = requestWindowName;
            mImeLayeringTargetName = imeLayeringTargetName;
            mImeInputTargetName = imeInputTargetName;
            mImeControlTargetName = imeControlTargetName;
            mImeParentName = imeParentName;
        }
    }

    /**
     * Moves the {@link WindowToken} {@code binder} to the display specified by {@code displayId}.
     */
    public abstract void moveWindowTokenToDisplay(IBinder binder, int displayId);

    /**
     * Checks whether the given window should restore the last IME visibility.
     *
     * @param imeTargetWindowToken The token of the (IME target) window
     * @return {@code true} when the system allows to restore the IME visibility,
     *         {@code false} otherwise.
     */
    public abstract boolean shouldRestoreImeVisibility(IBinder imeTargetWindowToken);

    /**
     * Check whether the current ime input target window is stale in WM or not before updating it
     * to the given {@code windowToken}.
     *
     * <p>The existing target is considered as stale only when the window that is different from the
     * given {@code windowToken} is set but is being or already removed.
     *
     * <p>TODO(b/429304155): Come back  to this and properly address the underlying issue.
     *
     * @param windowToken The token of the window of the next ime input target
     * @return {@code true} if the IME input target window in the given window's display is stale,
     *         {@code false} otherwise.
     */
    public abstract boolean isImeInputTargetStaleForUpdate(@NonNull IBinder windowToken);

    /**
     * Internal methods for other parts of SystemServer to manage
     * SurfacePackage based overlays on tasks.
     *
     * Since these overlays will overlay application content, they exist
     * in a container with setTrustedOverlay(true). This means its imperative
     * that this overlay feature only be used with UI completely under the control
     * of the system, without 3rd party content.
     *
     * Callers prepare a view hierarchy with SurfaceControlViewHost
     * and send the package to WM here. The remote view hierarchy will receive
     * configuration change, lifecycle events, etc, forwarded over the
     * ISurfaceControlViewHost interface inside the SurfacePackage. Embedded
     * hierarchies will receive inset changes, including transient inset changes
     * (to avoid the status bar in immersive mode).
     *
     * The embedded hierarchy exists in a coordinate space relative to the task
     * bounds.
     */
    public abstract void addTrustedTaskOverlay(int taskId,
            SurfaceControlViewHost.SurfacePackage overlay);
    public abstract void removeTrustedTaskOverlay(int taskId,
            SurfaceControlViewHost.SurfacePackage overlay);

    /**
     * Get a SurfaceControl that is the container layer that should be used to receive input to
     * support handwriting (Scribe) by the IME.
     */
    public abstract SurfaceControl getHandwritingSurfaceForDisplay(int displayId);

    /**
     * Returns {@code true} if the given point is within the window bounds of the given window.
     *
     * @param windowToken the window whose bounds should be used for the hit test.
     * @param displayX the x coordinate of the test point in the display's coordinate space.
     * @param displayY the y coordinate of the test point in the display's coordinate space.
     */
    public abstract boolean isPointInsideWindow(
            @NonNull IBinder windowToken, int displayId, float displayX, float displayY);

    /**
     * Updates the content recording session. If a different session is already in progress, then
     * the pre-existing session is stopped, and the new incoming session takes over.
     *
     * The DisplayContent for the new session will begin recording when
     * {@link RootWindowContainer#onDisplayChanged} is invoked for the new {@link VirtualDisplay}.
     * Must be invoked for a valid MediaProjection session.
     *
     * @param incomingSession the nullable incoming content recording session; requires
     *                        {@code recordingOwnerUid} to be set for app-targeting policy checks.
     * @return {@code true} if successfully set the session, or {@code false} if the session
     * could not be prepared and the session needs to be torn down.
     */
    public abstract boolean setContentRecordingSession(ContentRecordingSession incomingSession);

    /** Returns the SurfaceControl accessibility services should use for accessibility overlays. */
    public abstract SurfaceControl getA11yOverlayLayer(int displayId);

    /**
     * Captures the entire display specified by the displayId using the args provided. If the args
     * are null or if the sourceCrop is invalid or null, the entire display bounds will be captured.
     */
    public abstract void captureDisplay(
            int displayId,
            @Nullable ScreenCaptureInternal.CaptureArgs captureArgs,
            ScreenCaptureInternal.ScreenCaptureListener listener);

    /**
     * Device has a software navigation bar (separate from the status bar) on specific display.
     *
     * @param displayId the id of display to check if there is a software navigation bar.
     */
    public abstract boolean hasNavigationBar(int displayId);

    /**
     * Controls whether the app-requested screen orientation is always respected.
     *
     * @param respected If {@code true}, the app requested orientation is always respected.
     *                  Otherwise, the system might ignore the request due to
     *                  {@link com.android.server.wm.DisplayArea#getIgnoreOrientationRequest}.
     * @param fromOrientations The orientations we want to map to the correspondent orientations
     *                         in toOrientation.
     * @param toOrientations The orientations we map to the ones in fromOrientations at the same
     *                       index
     */
    public abstract void setOrientationRequestPolicy(boolean respected,
            int[] fromOrientations, int[] toOrientations);

    /**
     * Set current screen capture session id that will be used during sensitive content protections.
     *
     * @param sessionId Session id for this screen capture protection
     */
    public abstract void setBlockScreenCaptureForAppsSessionId(long sessionId);

    /**
     * Set whether screen capture should be disabled for all windows of a specific app windows based
     * on sensitive content protections.
     *
     * @param packageInfos set of {@link PackageInfo} whose windows should be blocked from capture
     */
    public abstract void addBlockScreenCaptureForApps(@NonNull ArraySet<PackageInfo> packageInfos);

    /**
     * Clears apps added to collection of apps in which screen capture should be disabled.
     *
     * @param packageInfos set of {@link PackageInfo} whose windows should be unblocked
     *                     from capture.
     */
    public abstract void removeBlockScreenCaptureForApps(
            @NonNull ArraySet<PackageInfo> packageInfos);

    /**
     * Clears all apps added to collection of apps in which screen capture should be disabled.
     *
     * <p> This clears and resets any existing set or added applications from
     * * {@link #addBlockScreenCaptureForApps(ArraySet)}
     */
    public abstract void clearBlockedApps();

    /**
     * Register a listener to receive a callback on window removal.
     *
     * @param listener the listener to be registered.
     */
    public abstract void registerOnWindowRemovedListener(OnWindowRemovedListener listener);

    /**
     * Removes the listener.
     *
     * @param listener the listener to be removed.
     */
    public abstract void unregisterOnWindowRemovedListener(OnWindowRemovedListener listener);

    /**
     * Moves the current focus to the adjacent activity if it has the latest created window.
     */
    public abstract boolean moveFocusToAdjacentEmbeddedActivityIfNeeded();

    /**
     * Returns an instance of {@link ScreenshotHardwareBuffer} containing the current
     * screenshot.
     */
    public abstract ScreenshotHardwareBuffer takeAssistScreenshot();

    /**
     * Returns an instance of {@link ScreenshotHardwareBuffer} containing the current
     * screenshot, excluding layers that are not appropriate to pass to contextual search
     * services - such as the cursor or any current contextual search window.
     *
     * @param uid the UID of the contextual search application. System alert windows belonging
     *            to this UID will be excluded from the screenshot.
     * @param displayId the display ID of the display to capture the screenshot of
     */
    public abstract ScreenshotHardwareBuffer takeContextualSearchScreenshot(int uid, int displayId);

    /**
     * Used only for assist -- request a screenshot of the current application on the display of
     * the given activity token.
     */
    public abstract void requestAssistScreenshot(IAssistDataReceiver receiver,
            IBinder activityToken);

    /**
     * Creates a backup payload of overridden display window settings for a specific user.
     * <p>
     * This method reads the user-specific display settings file, filters out any device-specific
     * values, and returns the result as a byte array suitable for backup.
     *
     * @param userId The user for whom to back up the settings.
     * @return A byte array representing the filtered settings data, or {@code null} if no settings
     *         file exists for the user or an error occurs during reading.
     */
    public abstract byte[] backupDisplayWindowSettings(int userId);

    /**
     * Restores overridden display window settings from a backup payload for a specific user.
     * <p>
     * This method writes the provided payload to the user's display settings file and then
     * triggers a reload of these settings to apply the changes immediately.
     *
     * @param userId The user for whom to restore the settings.
     * @param payload The settings data to restore, typically obtained from
     *                {@link #backupDisplayWindowSettings(int)}.
     * @throws RuntimeException if the payload cannot be written to the settings file.
     */
    public abstract void restoreDisplayWindowSettings(int userId, byte[] payload);

    /**
     * An abstraction of a SurfaceControl that mirrors a display. The mirror surface will
     * successfully mirror the display's content until the display is removed or the mirror is
     * {@link #close()}-ed.
     */
    public interface DisplayMirror extends AutoCloseable {
        /**
         * Get the mirror surface. The same SurfaceControl reference is returned throughout the
         * lifecycle of this mirror. This SurfaceControl will be released automatically on
         * {@link #close()}. The SurfaceControl is initially hidden.
         */
        SurfaceControl getMirrorSurfaceControl();
    }

    /**
     * Creates a mirror of the given display.
     *
     * @param displayId The display which should be mirrored.
     * @return The display mirror, or null if mirroring was not successful.
     */
    @Nullable
    public abstract DisplayMirror createMirrorForDisplayContent(int displayId);

    /**
     * Request all window clients on the given display to disable their HardwareRenderer
     * drawing output.
     *
     * <p>HardwareRenderer output is enabled by default on all displays. This API can be used to
     * toggle client rendering on or off at will to attempt to control the output frames produced
     * by client windows for screenshot-only based rendering. Note that this API does not fully
     * prohibit clients from submitting frames to the composer, as frames may still be produced when
     * hardware rendering is not being used or if the client is not using the standard rendering
     * pipeline.
     *
     * <p>This API is designed to be controlled by a single source and callers should not use this
     * unless they are the designated owner.
     *
     * @return true if the request was successfully propagated, false otherwise.
     * @see #requestHardwareRendererOutputEnabled(int, long, Consumer, Executor)
     */
    public abstract boolean requestHardwareRendererOutputDisabled(int displayId);

    /**
     * Requests all window clients on the given display to re-enable their HardwareRenderer
     * drawing output.
     *
     * <p>This method reverses the effects of {@link #requestHardwareRendererOutputDisabled(int)}.
     * It signals to client windows that they should resume submitting frames via the
     * HardwareRenderer, and has the side-effect of causing all affected windows to be redrawn.
     *
     * <p>This operation is synchronized. It will wait for the visible windows to produce a new
     * frame before invoking the callback. This ensures that when the callback is received with
     * {@code true}, the windows have resumed drawing and their new state is committed.
     *
     * <p>This API is designed to be controlled by a single source and callers should not use this
     * unless they are the designated owner.
     *
     * @param displayId The ID of the display to enable output on.
     * @param timeoutMs The maximum time to wait in milliseconds before the callback is invoked.
     * @param callback  The callback to execute, with a {@code true} parameter when all windows
     * have successfully committed a new frame, {@code false} when the timeout occurs.
     * @param executor  The executor on which to run the callback.
     * @return {@code true} if the request was successfully propagated and synchronization started,
     * {@code false} otherwise.
     * @see #requestHardwareRendererOutputDisabled(int)
     */
    public abstract boolean requestHardwareRendererOutputEnabled(int displayId,
            long timeoutMs, Consumer<Boolean> callback, @CallbackExecutor Executor executor);

    /**
     * Optimizes the display for power instead of the default policy of optimizing for performance.
     */
    public abstract void enablePowerOptimizations(int displayId, boolean enable);

    /**
     * Attempts to limit the rendering of client windows by turning down the frame rate and
     * animations on the display.
     */
    public abstract void enableClientRenderingLimitationsOnDisplay(int displayId, boolean enable);

    /**
     * Allows for applying the behavior of {@link Display#FLAG_STEAL_TOP_FOCUS_DISABLED} dynamically
     * when the flag is not set on a display.
     *
     * @param displayId The display to override.
     * @param canStealTopFocus The override value, or {@code null} to clear the override.
     */
    public abstract void setCanStealTopFocusForDisplay(int displayId, boolean canStealTopFocus);

    /**
     * Set the receiver for the {@link android.view.accessibility.IAccessibilityEmbeddedConnection}
     * of the focused window on the given display. The receiver is updated as the focused window
     * changes.
     *
     * <p>This API is designed to be controlled by a single source and callers should not use this
     * unless they are the designated owner.
     *
     * @param displayId The display on which to track the connection.
     * @param receiver  The receiver to receive the connection status, using
     *                  {@link android.view.WindowManager#PARCEL_KEY_A11Y_EMBEDDED_CONNECTION}.
     */
    // TODO: b/493338658 - In the long term, explore setting up A11y embedding connections through
    //  SurfaceControl via WindowInfosListener.
    public abstract void setFocusedA11yEmbeddedConnectionReceiverOnDisplay(int displayId,
            @Nullable IResultReceiver receiver);

    /**
     * Sets whether the system theme is ready.
     *
     * <p>When false, the screen is blocked from turning on during boot. When true, WindowManager
     * will attempt to turn on the screen if all other conditions (like wallpaper and lockscreen
     * being drawn) are met.
     *
     * @param ready True if the theme is ready, false otherwise.
     */
    public abstract void setThemeReady(boolean ready);

    /**
     * Checks if the primary home should be placed on that display.
     */
    public abstract boolean shouldPlacePrimaryHomeOnDisplay(int displayId);

    /**
     * Returns {@code true} if the display is currently recording a task.
     */
    public abstract boolean isRecordingContentTask(int displayId);

    /**
     * Sets whether sensitive content protection is enabled for a display.
     *
     * @param displayUniqueId The unique ID of the display.
     * @param displayType The type of the display, e.g. {@link Display#TYPE_VIRTUAL}.
     * @param enabled Whether sensitive content protection is enabled.
     */
    public abstract void setSensitiveContentProtectionEnabled(@NonNull String displayUniqueId,
            int displayType, boolean enabled);

    /**
     * Checks if sensitive content protection is enabled for a display.
     *
     * @param displayId The ID of the display.
     * @return {@code true} if sensitive content protection is enabled.
     */
    public abstract boolean isSensitiveContentProtectionEnabled(int displayId);
}
