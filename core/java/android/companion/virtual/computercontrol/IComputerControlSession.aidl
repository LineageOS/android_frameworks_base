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

package android.companion.virtual.computercontrol;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Bundle;
import android.companion.virtual.computercontrol.IComputerControlLifecycleCallback;
import android.companion.virtual.computercontrol.ITargetPackagesAdditionCallback;
import android.companion.virtual.computercontrol.IInteractiveMirror;
import android.os.ICancellationSignal;
import android.view.Surface;
import android.view.SurfaceControl;
import com.android.internal.os.IResultReceiver;
import android.companion.virtual.computercontrol.IStabilityListener;
import android.companion.virtual.computercontrol.ComputerControlUiSnapshot;

/**
 * Interface for computer control session management.
 *
 * @hide
 */
interface IComputerControlSession {

    /**
     * Initializes the computer control session by setting the callback to be notified about
     * computer control lifecycle changes, and configuring the Surface for the session.
     */
    void initialize(in IComputerControlLifecycleCallback listener, in Surface surface);

    /** Launches an application on the trusted virtual display. */
    void launchApplication(in String packageName, in String className);

    /** Starts an activity on the trusted virtual display. */
    @nullable
    ICancellationSignal startActivity(in Intent intent, in Bundle options,
            in IInteractionResultReceiver receiver);

    /** Starts a shortcut on the trusted virtual display. */
    @nullable
    ICancellationSignal startShortcut(in String packageName, in String shortcutId,
            in Bundle options, in IInteractionResultReceiver receiver);

    /** Hand over full control of the automation session to the user. */
    @nullable
    ICancellationSignal handOverApplications(in IInteractionResultReceiver receiver);

    /* Injects a tap event into the trusted virtual display. */
    @nullable
    ICancellationSignal tap(int x, int y, in IInteractionResultReceiver receiver);

    /* Injects a swipe event into the trusted virtual display. */
    @nullable
    ICancellationSignal swipe(int fromX, int fromY, int toX, int toY,
            in IInteractionResultReceiver receiver);

    /** Injects a long press event into the trusted virtual display. */
    @nullable
    ICancellationSignal longPress(int x, int y, in IInteractionResultReceiver receiver);

    /** Creates an interactive mirror of the session's virtual display. */
    @nullable
    IInteractiveMirror createInteractiveMirror(in IResultReceiver a11yEmbeddedConnectionReceiver,
            out SurfaceControl mirrorSurface);

    /**
     * Inserts text into the current active input connection. If there is no active input
     * connection, this method is no-op.
     *
     * @param text to be inserted
     * @param replaceExisting whether the existing text in the input field should be replaced. If
     *                        {@code false}, we will insert the text the current cursor position.
     * @param commit whether the text should be submitted after insertion
     */
    @nullable
    ICancellationSignal insertText(in String text, boolean replaceExisting, boolean commit,
            in IInteractionResultReceiver receiver);

    /** Performs computer control action on the computer control display. */
    @nullable
    ICancellationSignal performAction(int actionCode, in IInteractionResultReceiver receiver);

    /** Attaches a notification to the session, to make it non-dismissable. */
    // TODO(b/483645569): Remove when agents start passing a notification as part of the
    // ComputerControlSessionParams.
    void attachNotificationInfo(int notificationId, in String notificationTag);

    /**
     * Sets the intent launched when the user wants to preview the automation, or null if none.
     *
     * <p>This overrides the intent set in {@link
     * ComputerControlSessionParams.Builder#setPreviewIntent}.
     */
    void setPreviewIntent(in @nullable PendingIntent previewIntent);

    /**
     * Request a screenshot to be taken of the virtual display, which forces a new frame to be
     * drawn during a backgrounded session. Screenshot requests should be serialized, and the client
     * should wait for the frame to be produced in the ImageReader following a successful request
     * before requesting another one.
     */
    void requestScreenshot(in IInteractionResultReceiver receiver);

    /**
     * Notifies the system that a previous screenshot result has been resolved.
     */
    void notifyScreenshotResult();

    /**
     * Notifies the system that the caller is blocked and unable to perform any further
     * interactions in the session.
     */
    void notifyBlocked();

    /**
     * Notifies the system that the caller has completed the task successfully and is waiting for
     * additional commands from the user, so the caller is suspending the session.
     */
    void notifySuspend();

    /**
     * Attempts to resume the session when it is blocked or suspended. This should
     * be called when the user explicitly chooses to end their control of the session.
     */
    boolean requestResume();

    /**
     * Adds the provided package names to the list of target packages that can be automated
     * in the current session.
     *
     * @param packageNames list of package names to be added as target packages.
     * @param callback callback to be notified about the result of the operation.
     */
    void addPackagesForAutomation(in List<String> packageNames,
            in ITargetPackagesAdditionCallback callback);

    /** Closes this session. */
    void close();

    /**
     * Registers a stability listener to be notified when the session becomes stable or unstable.
     *
     * @param timeoutMillis the timeout in milliseconds after which the listener is notified
     *                      if the session remains unstable.
     * @param listener the stability listener callback interface.
     */
    void addStabilityListener(long timeoutMillis, in IStabilityListener listener);

    /**
     * Unregisters a previously registered stability listener.
     *
     * @param listener the stability listener callback interface to unregister.
     */
    void removeStabilityListener(in IStabilityListener listener);

    /**
     * Requests a snapshot of the visible UI elements on the virtual display.
     *
     * @param receiver the callback interface to receive the UI snapshot result.
     */
    void requestUiSnapshot(in IUiSnapshotResultReceiver receiver);

    /**
     * Notifies the system that the first frame has been rendered on the client side.
     */
    void notifyFirstFrameReceived();

    /** Callback for receiving the UI snapshot result. */
    oneway interface IUiSnapshotResultReceiver {
        void onUiSnapshotResult(in @nullable ComputerControlUiSnapshot snapshot,
                IInteractionResultReceiver.Result result);
    }

    /** Callback for receiving a result of an interaction. */
    oneway interface IInteractionResultReceiver {

        @Backing(type="int")
        enum Result {
          SUCCESS,
          CANCELLED,
          FAILED,
          NOT_PERMITTED,
        }

        void onInteractionResult(Result result);
    }
}
