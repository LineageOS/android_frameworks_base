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

import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_INTERCEPT_GLOBAL_DRAG_AND_DROP;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Build;
import android.os.IBinder;
import android.view.Display;
import android.view.IWindow;

import com.android.server.wm.EmbeddedWindowController.EmbeddedWindow;

/**
 * An abstraction over both window state and embedded windows, for usages which are supported in
 * both.
 */
public class DragWindow {

    // The window token associated with this drag window. We resolve this adhoc because windows
    // can be removed during the lifecycle of a drag.
    @NonNull
    private final IBinder mWindow;
    @NonNull
    private final WindowManagerService mService;
    @NonNull
    private final EmbeddedWindowController mEmbeddedWindowController;

    /**
     * Creates a new DragWindow instance.
     *
     * @param wms The WindowManagerService instance.
     * @param windowToken The window token associated with this drag window.
     */
    public DragWindow(@NonNull WindowManagerService wms, @NonNull IBinder windowToken) {
        mService = wms;
        mEmbeddedWindowController = wms.mEmbeddedWindowController;
        mWindow = windowToken;
    }

    /**
     * Creates a DragWindow from an input channel token.
     *
     * @param wms The WindowManagerService instance.
     * @param inputChannelToken The input channel token to resolve.
     * @return A new DragWindow instance, or null if the token could not be resolved.
     */
    @Nullable
    public static DragWindow createFromInputChannelToken(@NonNull WindowManagerService wms,
            @NonNull IBinder inputChannelToken) {
        final WindowState windowState = wms.mInputToWindowMap.get(inputChannelToken);
        if (windowState != null) {
            return new DragWindow(wms, windowState.mClient.asBinder());
        }
        final EmbeddedWindow win = wms.mEmbeddedWindowController.get(inputChannelToken);
        if (win != null) {
            return new DragWindow(wms, win.getWindowToken());
        }
        return null;
    }

    /**
     * @return The window token for this window.
     */
    public IBinder getToken() {
        return mWindow;
    }

    /**
     * @return The IWindow for this drag window.
     */
    public IWindow getIWindow() {
        return IWindow.Stub.asInterface(mWindow);
    }

    /**
     * @return The input channel token, or null if not found.
     */
    @Nullable
    public IBinder getInputChannelToken() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.mInputChannelToken;
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getInputChannelToken();
        }
        return null;
    }

    /**
     * @return True if this window and the other window are the same.
     */
    public boolean isSameWindow(@Nullable DragWindow other) {
        if (other == null) {
            return false;
        }
        return isSameWindow(other.mWindow);
    }

    /**
     * @return True if this window and the other window are the same.
     */
    public boolean isSameWindow(@Nullable IBinder windowToken) {
        if (windowToken == null) {
            return false;
        }
        return mWindow == windowToken;
    }

    /**
     * @return True if the window exists in the hierarchy or is a valid embedded window.
     */
    public boolean isValidWindow() {
        return mService.windowForClient(mWindow) != null
                || mEmbeddedWindowController.getByWindowToken(mWindow) != null;
    }

    /**
     * @return True if this window can receive touches.
     */
    boolean canReceiveTouch() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.canReceiveTouchInput();
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        return win != null && win.getInputChannelToken() != null;
    }

    /**
     * @return True if this window can intercept global drags.
     */
    public boolean canInterceptGlobalDrag() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return (callingWin.mAttrs.privateFlags & PRIVATE_FLAG_INTERCEPT_GLOBAL_DRAG_AND_DROP)
                    != 0;
        }
        // Embedded windows can not currently intercept global drags
        return false;
    }

    /**
     * @return True if this window supports global drag.
     */
    public boolean supportsGlobalDrag() {
        final WindowState targetWin = mService.windowForClient(mWindow);
        if (targetWin != null) {
            // Global drags are limited to system windows, and windows for apps that are targeting N
            // and above.
            return targetWin.mActivityRecord == null
                    || targetWin.mActivityRecord.mTargetSdk >= Build.VERSION_CODES.N;
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        return win != null;
    }

    /**
     * @return True if this window is secure.
     */
    public boolean isSecure() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.isSecureLocked();
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            final WindowState hostWin = win.getWindowState();
            return hostWin != null && hostWin.isSecureLocked();
        }
        return false;
    }

    /**
     * @return True if the window is a potential drop target.
     */
    public boolean isPotentialDropTarget(boolean targetInterceptsGlobalDrag) {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.isPotentialDragTarget(targetInterceptsGlobalDrag);
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.isPotentialDragTarget();
        }
        return false;
    }

    /**
     * @return The task associated with this window, or null otherwise.
     */
    @Nullable
    Task getTask() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getTask();
        }
        // No tasks associated with embedded windows
        return null;
    }

    /**
     * @return The display ID for the display that this window is on.
     */
    public int getDisplayId() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getDisplayId();
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getDisplayId();
        }
        return Display.DEFAULT_DISPLAY;
    }

    /**
     * @return The display content for the display this window is on, or null if not found.
     */
    @Nullable
    public DisplayContent getDisplayContent() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getDisplayContent();
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getDisplayContent();
        }
        return null;
    }

    /**
     * @return The display coordinates of this window.
     */
    @NonNull
    public Point getWindowOffset() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            final Rect bounds = callingWin.getBounds();
            return new Point(bounds.left, bounds.top);
        }
        // Embedded windows do not have known window positions
        return new Point(0, 0);
    }

    /**
     * @return A set of display coordinates that are not in this window's bounds.
     */
    @NonNull
    public PointF getOutsideOfWindowCoordinates() {
        final PointF winTopLeft = new PointF(getWindowOffset());
        winTopLeft.offset(-1, -1);
        return winTopLeft;
    }

    /**
     * @return The translated display coordinates relative to the window.
     */
    @NonNull
    public PointF getWindowCoordinates(float displayX, float displayY) {
        final WindowState win = mService.windowForClient(mWindow);
        if (win != null) {
            return new PointF(win.translateToWindowX(displayX), win.translateToWindowY(displayY));
        }
        // Embedded windows do not have known window positions
        return new PointF(0, 0);
    }

    /**
     * @return The window's name.
     */
    @NonNull
    public String getName() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getName();
        }
        final EmbeddedWindow win = mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.mName;
        }
        return mWindow.toString();
    }

    /**
     * @return The PID of the creator of this window.
     */
    public int getPid() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.mSession.mPid;
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getPid();
        }
        return -1;
    }

    /**
     * @return This UID of the creator of this window.
     */
    public int getUid() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getUid();
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getUid();
        }
        return -1;
    }

    /**
     * @return This owning UID of the creator of this window.
     */
    public int getOwningUid() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getOwningUid();
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getUid();
        }
        return -1;
    }

    /**
     * @return The package name for the creator of this window, or null if not found.
     */
    public String getPackage() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.getOwningPackage();
        }
        final EmbeddedWindow win = mService.mEmbeddedWindowController.getByWindowToken(mWindow);
        if (win != null) {
            return win.getPackage();
        }
        return null;
    }

    /**
     * @return The animation scale for this window.
     */
    public float getAnimationScale() {
        final WindowState callingWin = mService.windowForClient(mWindow);
        if (callingWin != null) {
            return callingWin.mGlobalScale;
        }
        return 1f;
    }
}
