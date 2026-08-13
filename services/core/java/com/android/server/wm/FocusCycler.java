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

package com.android.server.wm;

import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_CAPTION_BAR;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.hardware.input.InputManager;
import android.hardware.input.KeyGestureEvent;
import android.os.IBinder;
import android.view.WindowManager;

import com.android.server.AccessibilityManagerInternal;
import com.android.server.LocalServices;
import com.android.server.wm.EmbeddedWindowController.EmbeddedWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Handles global focus cycling gestures.
 */
public class FocusCycler implements WindowManagerInternal.WindowFocusChangeListener {
    private static final String TAG = "FocusCycler";

    private final Context mContext;
    private final WindowManagerService mWmService;
    private InputManager mInputManager;
    private WindowState mLastFocusedAppWindow;
    private InputTarget mCurrentFocusedInputTarget;

    public FocusCycler(Context context, WindowManagerService wmService) {
        mContext = context;
        mWmService = wmService;
    }

    /**
     * Called when the system is ready.
     */
    public void systemReady() {
        mInputManager = mContext.getSystemService(InputManager.class);
        if (mInputManager == null) {
            throw new IllegalStateException("Failed to get InputManager");
        }

        final var supportedGestures = List.of(
                KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS,
                KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS_REVERSE);

        mInputManager.registerKeyGestureEventHandler(supportedGestures,
                this::handleKeyGestureEvent);

        mWmService.addWindowFocusChangeListener(this);
    }

    @Override
    public void focusChanged(@NonNull IBinder focusedWindowToken) {
        synchronized (mWmService.mGlobalLock) {
            WindowState w = mWmService.mWindowMap.get(focusedWindowToken);
            if (w != null && ((w.mAttrs.type >= WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
                    && w.mAttrs.type <= WindowManager.LayoutParams.LAST_APPLICATION_WINDOW)
                    || w.mAttrs.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)) {
                mLastFocusedAppWindow = w;
            } else {
                EmbeddedWindowController.EmbeddedWindow ew =
                        mWmService.mEmbeddedWindowController.getByWindowToken(focusedWindowToken);
                if (ew == null) {
                    ew = mWmService.mEmbeddedWindowController.get(focusedWindowToken);
                }

                if (ew != null) {
                    WindowState host = ew.mHostWindowState;
                    if (host != null) {
                        final int type = host.mAttrs.type;
                        if ((type >= WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
                                && type <= WindowManager.LayoutParams.LAST_APPLICATION_WINDOW)
                                || type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
                            // TODO: We are not tracking the embedded window focus correctly.
                            mLastFocusedAppWindow = host;
                        }
                    }
                }
            }
        }
    }

    void onFocusedInputTargetChanged(@Nullable InputTarget newTarget) {
        mCurrentFocusedInputTarget = newTarget;
    }

    private void handleKeyGestureEvent(KeyGestureEvent event, IBinder focusedToken) {
        if (event.getAction() != KeyGestureEvent.ACTION_GESTURE_COMPLETE
                || event.isCancelled()) {
            return;
        }

        cycleGlobalFocus(
                event.getKeyGestureType() == KeyGestureEvent.KEY_GESTURE_TYPE_CYCLE_GLOBAL_FOCUS);
    }

    void cycleGlobalFocus(boolean forward) {
        synchronized (mWmService.mGlobalLock) {
            final DisplayContent dc = mWmService.mRoot.getTopFocusedDisplayContent();
            if (dc == null) {
                return;
            }

            final WindowState[] taskBar = new WindowState[1];
            final WindowState[] statusBar = new WindowState[1];
            final WindowState[] navBarPanel = new WindowState[1];
            final WindowState[] notificationShade = new WindowState[1];
            final WindowState[] statusBarSubPanel = new WindowState[1];
            final InputTarget[] pipTarget = new InputTarget[1];
            final Task[] pinnedTask = new Task[1];
            final WindowState[] topApp = new WindowState[1];
            final boolean[] lastFocusedAppFound = {false};
            dc.forAllWindows(w -> {
                boolean isPinned = w.getWindowingMode() == WINDOWING_MODE_PINNED;
                if (!w.isVisible() || (!w.canReceiveKeys() && !isPinned)) {
                    return;
                }
                if (w.mAttrs.type == WindowManager.LayoutParams.TYPE_NAVIGATION_BAR
                        && taskBar[0] == null) {
                    taskBar[0] = w;
                } else if (w.mAttrs.type == WindowManager.LayoutParams.TYPE_STATUS_BAR
                        && statusBar[0] == null) {
                    statusBar[0] = w;
                } else if (w.mAttrs.type == WindowManager.LayoutParams.TYPE_NOTIFICATION_SHADE
                        && notificationShade[0] == null) {
                    notificationShade[0] = w;
                } else if (w.mAttrs.type == WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL
                        && statusBarSubPanel[0] == null) {
                    statusBarSubPanel[0] = w;
                } else if ((w.mAttrs.type >= WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
                        && w.mAttrs.type <= WindowManager.LayoutParams.LAST_APPLICATION_WINDOW)
                        || w.mAttrs.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
                    if (isPinned) {
                        if (pipTarget[0] == null) {
                            List<EmbeddedWindow> attachedWindows = mWmService
                                    .mEmbeddedWindowController.getAttachedWindows(w.getTask());
                            if (!attachedWindows.isEmpty()) {
                                pipTarget[0] = attachedWindows.get(0);
                                pinnedTask[0] = w.getTask();
                            }
                        }
                    } else {
                        if (topApp[0] == null) {
                            topApp[0] = w;
                        }
                        if (w == mLastFocusedAppWindow) {
                            lastFocusedAppFound[0] = true;
                        }
                    }
                } else if (w.mAttrs.type == WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL
                        && navBarPanel[0] == null) {
                    navBarPanel[0] = w;
                }
            }, true /* traverseTopToBottom */);

            if (statusBarSubPanel[0] != null) {
                // Do not cycle focus if a status bar sub-panel (dialog) is shown.
                return;
            }

            final List<InputTarget> targets = new ArrayList<>();
            EmbeddedWindowController.EmbeddedWindow captionBar = null;

            if (navBarPanel[0] != null) targets.add(navBarPanel[0]);
            if (pipTarget[0] != null) {
                targets.add(pipTarget[0]);
            }
            // TODO(b/502239156): Move this to StatusBarWindowControllerImpl and
            // TaskBarActivityContext. Add/Remove the flag_not_focusable on status bar/task bar
            // by checking the state of keyguard.
            if (taskBar[0] != null) {
                boolean taskBarObscured = notificationShade[0] != null
                        && notificationShade[0].getBounds().contains(taskBar[0].getBounds())
                        && dc.isKeyguardLocked();
                if (!taskBarObscured) {
                    targets.add(taskBar[0]);
                }
            }

            if (statusBar[0] != null) {
                boolean isBouncerShowing = notificationShade[0] != null
                        && (notificationShade[0].mAttrs.flags
                                & WindowManager.LayoutParams.FLAG_SECURE) != 0;
                boolean statusBarObscured = notificationShade[0] != null
                        && notificationShade[0].getBounds().contains(statusBar[0].getBounds())
                        && (!dc.isKeyguardLocked() || isBouncerShowing);
                if (!statusBarObscured) {
                    targets.add(statusBar[0]);
                }
            }

            if (notificationShade[0] != null) targets.add(notificationShade[0]);

            WindowState appTarget = lastFocusedAppFound[0] ? mLastFocusedAppWindow : topApp[0];
            if (appTarget != null) {
                targets.add(appTarget);
                Task task = appTarget.getTask();
                if (task != null) {
                    List<EmbeddedWindowController.EmbeddedWindow> attachedWindows =
                            mWmService.mEmbeddedWindowController.getAttachedWindows(task);
                    for (int i = 0; i < attachedWindows.size(); i++) {
                        EmbeddedWindowController.EmbeddedWindow ew = attachedWindows.get(i);
                        if (ew.mWindowType == TYPE_APPLICATION_CAPTION_BAR) {
                            captionBar = ew;
                            targets.add(captionBar);
                            break;
                        }
                    }
                }
            }

            if (targets.isEmpty()) {
                return;
            }

            InputTarget currentFocus = mCurrentFocusedInputTarget;
            int currentIndex = -1;
            for (int i = 0; i < targets.size(); i++) {
                if (targets.get(i) == currentFocus) {
                    currentIndex = i;
                    break;
                }
            }

            final int nextIndex;
            if (currentIndex == -1) {
                nextIndex = forward ? 0 : targets.size() - 1;
            } else {
                if (forward) {
                    nextIndex = (currentIndex + 1) % targets.size();
                } else {
                    nextIndex = (currentIndex - 1 + targets.size()) % targets.size();
                }
            }

            final InputTarget nextTarget = targets.get(nextIndex);

            if (captionBar != null && currentFocus == captionBar) {
                currentFocus.grantFocus(false);
            }

            if (nextTarget == pipTarget[0]) {
                // If the next focus target is the pinned window, the real focus input
                // target should be the associated embedded pip menu, perform system
                // action to show the pip menu to grant focus on the pip menu.
                final AccessibilityManagerInternal ami = LocalServices.getService(
                        AccessibilityManagerInternal.class);
                boolean success = false;
                if (ami != null) {
                    success = ami.performSystemAction(WindowManager.SYSTEM_ACTION_PIP);
                }
                if (!success) {
                    // If system action failed, fallback to the next target.
                    final int fallbackIndex = (nextIndex + 1) % targets.size();
                    final InputTarget fallbackTarget = targets.get(fallbackIndex);
                    if (fallbackTarget != null) {
                        fallbackTarget.grantFocus(true);
                    }
                }
            } else {
                nextTarget.grantFocus(true);
            }
        }
    }
}