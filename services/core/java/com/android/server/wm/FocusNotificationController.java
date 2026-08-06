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

import android.annotation.NonNull;
import android.os.Binder;
import android.os.Handler;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.view.IFocusListener;

import com.android.hardware.input.Flags;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.os.BackgroundThread;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Controller that manages focus notification listeners and dispatches focus change events.
 */
class FocusNotificationController {
    private static final String TAG = "FocusNotificationController";
    private static final boolean DEBUG = false;

    private final WindowManagerService mService;
    private final RemoteCallbackList<IFocusListener> mListeners = new RemoteCallbackList<>();
    private final Handler mBgHandler;

    // Cache of the last reported focus target per display.
    @GuardedBy("mService.mGlobalLock")
    private final SparseArray<FocusTarget> mDisplayFocusTargets = new SparseArray<>();
    @GuardedBy("mService.mGlobalLock")
    private int mGloballyFocusedDisplayId = Display.DEFAULT_DISPLAY;

    private static class FocusTarget {
        final int mDisplayId;
        final int mUid;
        final int mPid;

        FocusTarget(int displayId, int uid, int pid) {
            mDisplayId = displayId;
            mUid = uid;
            mPid = pid;
        }
    }

    FocusNotificationController(WindowManagerService service) {
        mService = service;
        mBgHandler = BackgroundThread.getHandler();
    }

    void registerFocusListener(@NonNull IFocusListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!Flags.enableHidApiInputReports()) {
            return;
        }

        final long ident = Binder.clearCallingIdentity();
        try {
            synchronized (mService.mGlobalLock) {
                if (!mListeners.register(listener)) {
                    return;
                }
                final int globalDisplayId = mGloballyFocusedDisplayId;
                final FocusTarget[] targets = new FocusTarget[mDisplayFocusTargets.size()];
                for (int i = 0; i < mDisplayFocusTargets.size(); i++) {
                    targets[i] = mDisplayFocusTargets.valueAt(i);
                }

                mBgHandler.post(() -> {
                    try {
                        listener.onFocusedDisplayChanged(globalDisplayId);
                        for (FocusTarget target : targets) {
                            listener.onFocusChanged(
                                    target.mDisplayId, target.mUid, target.mPid);
                        }
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Failed to push initial focus state to listener", e);
                    }
                });
            }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    void unregisterFocusListener(@NonNull IFocusListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!Flags.enableHidApiInputReports()) {
            return;
        }
        mListeners.unregister(listener);
    }

    /**
     * Called when the focused input target changes.
     */
    void onFocusChanged(InputTarget lastTarget, InputTarget newTarget) {
        if (!Flags.enableHidApiInputReports()) {
            return;
        }
        if (lastTarget != null && (newTarget == null
                || newTarget.getDisplayId() != lastTarget.getDisplayId())) {
            reportFocusChanged(lastTarget.getDisplayId(), -1, -1);
        }
        if (newTarget != null) {
            reportFocusChanged(newTarget.getDisplayId(), newTarget.getUid(), newTarget.getPid());
        }
    }

    /**
     * Reports that the focus has changed on a display.
     */
    void reportFocusChanged(int displayId, int uid, int pid) {
        if (!Flags.enableHidApiInputReports()) {
            return;
        }
        if (DEBUG) {
            Slog.d(TAG, "reportFocusChanged: displayId=" + displayId
                    + ", uid=" + uid + ", pid=" + pid);
        }
        synchronized (mService.mGlobalLock) {
            if (uid == -1) {
                mDisplayFocusTargets.remove(displayId);
            } else {
                mDisplayFocusTargets.put(displayId, new FocusTarget(displayId, uid, pid));
            }
            broadcastToListeners(listener -> {
                try {
                    listener.onFocusChanged(displayId, uid, pid);
                } catch (RemoteException ignored) {
                }
            });
        }
    }

    /**
     * Clears the focus target cache for a display when it is removed.
     */
    void onDisplayRemoved(int displayId) {
        if (!Flags.enableHidApiInputReports()) {
            return;
        }
        synchronized (mService.mGlobalLock) {
            mDisplayFocusTargets.remove(displayId);
            broadcastToListeners(listener -> {
                try {
                    listener.onFocusChanged(displayId, -1, -1);
                } catch (RemoteException ignored) {
                }
            });
        }
    }

    /**
     * Sets the globally focused display.
     */
    void setFocusedDisplay(int displayId) {
        if (!Flags.enableHidApiInputReports()) {
            return;
        }
        if (DEBUG) {
            Slog.d(TAG, "setFocusedDisplay: displayId=" + displayId);
        }
        synchronized (mService.mGlobalLock) {
            if (mGloballyFocusedDisplayId == displayId) {
                return;
            }
            mGloballyFocusedDisplayId = displayId;
            broadcastToListeners(listener -> {
                try {
                    listener.onFocusedDisplayChanged(displayId);
                } catch (RemoteException ignored) {
                }
            });
        }
    }

    private void broadcastToListeners(Consumer<IFocusListener> consumer) {
        if (mListeners.getRegisteredCallbackCount() == 0) {
            return;
        }
        mBgHandler.post(() -> {
            int i = mListeners.beginBroadcast();
            try {
                while (i > 0) {
                    i--;
                    consumer.accept(mListeners.getBroadcastItem(i));
                }
            } finally {
                mListeners.finishBroadcast();
            }
        });
    }
}
