/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static android.view.WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_BACK_PREVIEW;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_EMBEDDED_WINDOWS;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Slog;
import android.view.InputApplicationHandle;
import android.view.InputChannel;
import android.view.WindowInsets;
import android.view.WindowInsets.Type.InsetsType;
import android.window.InputTransferToken;
import android.window.OnBackInvokedCallbackInfo;
import android.window.WindowContainerToken;

import com.android.internal.protolog.ProtoLog;
import com.android.server.input.InputManagerService;
import com.android.window.flags.Flags;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Keeps track of embedded windows.
 *
 * If the embedded window does not receive input then Window Manager does not keep track of it.
 * But if they do receive input, we keep track of the calling PID to blame the right app and
 * the host window to send pointerDownOutsideFocus.
 */
class EmbeddedWindowController {
    private static final String TAG = TAG_WITH_CLASS_NAME ? "EmbeddedWindowController" : TAG_WM;
    /* maps input token to an embedded window */
    private ArrayMap<IBinder /*input token */, EmbeddedWindow> mWindows = new ArrayMap<>();
    private ArrayMap<InputTransferToken /*input transfer token */, EmbeddedWindow>
            mWindowsByInputTransferToken = new ArrayMap<>();
    private ArrayMap<IBinder /*window token*/, EmbeddedWindow> mWindowsByWindowToken =
        new ArrayMap<>();
    private final Object mGlobalLock;
    private final ActivityTaskManagerService mAtmService;

    private final InputManagerService mInputManagerService;

    EmbeddedWindowController(ActivityTaskManagerService atmService,
            InputManagerService inputManagerService) {
        mAtmService = atmService;
        mGlobalLock = atmService.getGlobalLock();
        mInputManagerService = inputManagerService;
    }

    /**
     * Adds a new embedded window.
     *
     * @param inputToken input channel token passed in by the embedding process when it requests
     *                   the server to add an input channel to the embedded surface.
     * @param window An {@link EmbeddedWindow} object to add to this controller.
     */
    void add(IBinder inputToken, EmbeddedWindow window) {
        try {
            mWindows.put(inputToken, window);
            final InputTransferToken inputTransferToken = window.getInputTransferToken();
            mWindowsByInputTransferToken.put(inputTransferToken, window);
            final IBinder windowToken = window.getWindowToken();
            mWindowsByWindowToken.put(windowToken, window);
            updateProcessController(window);
            window.mClient.linkToDeath(()-> {
                synchronized (mGlobalLock) {
                    mWindows.remove(inputToken);
                    mWindowsByInputTransferToken.remove(inputTransferToken);
                    mWindowsByWindowToken.remove(windowToken);
                }
            }, 0);

            // If a new embedded window is added, notify drag and drop so that we can report the
            // right drag-lifecycle events if necessary
            final DragDropController dragDropController =
                    mAtmService.mWindowManager.mDragDropController;
            if (dragDropController.dragDropActiveLocked()) {
                dragDropController.sendDragStartedIfNeededLocked(window.getWindowToken());
            }
        } catch (RemoteException e) {
            // The caller has died, remove from the map
            mWindows.remove(inputToken);
        }
    }

    /**
     * Track the host activity in the embedding process so we can determine if the
     * process is currently showing any UI to the user.
     */
    private void updateProcessController(EmbeddedWindow window) {
        if (window.mHostActivityRecord == null) {
            return;
        }
        final WindowProcessController processController =
                mAtmService.getProcessController(window.mOwnerPid, window.mOwnerUid);
        if (processController == null) {
            Slog.w(TAG, "Could not find the embedding process.");
        } else {
            processController.addHostActivity(window.mHostActivityRecord);
        }
    }

    void remove(IBinder client) {
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.mClient == client) {
                mWindows.removeAt(i).onRemoved();
                mWindowsByInputTransferToken.remove(ew.getInputTransferToken());
                mWindowsByWindowToken.remove(ew.getWindowToken());
                return;
            }
        }
    }

    void onWindowRemoved(WindowState host) {
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.mHostWindowState == host) {
                mWindows.removeAt(i).onRemoved();
                mWindowsByInputTransferToken.remove(ew.getInputTransferToken());
                mWindowsByWindowToken.remove(ew.getWindowToken());
            }
        }
    }

    /**
     * Cleans up the association between any embedded windows and containers that are removed.
     */
    void onWindowContainerRemoved(WindowContainer container) {
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            final EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.getAttachedToWindowContainer() == container) {
                ew.setAttachedToWindowContainer(null);
            }
        }
    }

    /**
     * Runs the given callback for every embedded window.
     */
    void forAllEmbeddedWindows(Consumer<EmbeddedWindow> callback) {
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            final EmbeddedWindow ew = mWindows.valueAt(i);
            callback.accept(ew);
        }
    }

    EmbeddedWindow get(IBinder inputToken) {
        return mWindows.get(inputToken);
    }

    EmbeddedWindow getByInputTransferToken(InputTransferToken inputTransferToken) {
        return mWindowsByInputTransferToken.get(inputTransferToken);
    }

    EmbeddedWindow getByWindowToken(IBinder windowToken) {
        return mWindowsByWindowToken.get(windowToken);
    }

    @Nullable
    EmbeddedWindow getTopFocusedStandaloneEmbeddedWindow(int displayId) {
        if (!Flags.delegateEmbeddedWindowFocusToHost()) {
            return null;
        }
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            final EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.mDisplayId == displayId && ew.isFocused() && ew.getWindowState() == null) {
                return ew;
            }
        }
        return null;
    }

    @Nullable ArrayList<EmbeddedWindow> getPotentialFocusHostWindow(WindowState host) {
        ArrayList<EmbeddedWindow> potentialWindows = null;
        ArrayList<EmbeddedWindow> hostWindows = null;
        for (int i = mWindows.size() - 1; i >= 0; i--) {
            final EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.mPotentialHostWhileFocused == host) {
                if (potentialWindows == null) {
                    potentialWindows = new ArrayList<>();
                }
                potentialWindows.add(ew);
            }
            if (ew.mHostWindowState == host) {
                if (hostWindows == null) {
                    hostWindows = new ArrayList<>();
                }
                hostWindows.add(ew);
            }
        }
        if (potentialWindows != null) {
            return potentialWindows;
        }
        return hostWindows;
    }

    private boolean isValidTouchGestureParams(WindowState hostWindowState,
            EmbeddedWindow embeddedWindow) {
        if (embeddedWindow == null) {
            ProtoLog.w(WM_DEBUG_EMBEDDED_WINDOWS,
                    "Attempt to transfer touch gesture with non-existent embedded window");
            return false;
        }
        final WindowState wsAssociatedWithEmbedded = embeddedWindow.getWindowState();
        if (wsAssociatedWithEmbedded == null) {
            ProtoLog.w(WM_DEBUG_EMBEDDED_WINDOWS,
                    "Attempt to transfer touch gesture using embedded window with no associated "
                            + "host");
            return false;
        }
        if (wsAssociatedWithEmbedded.mClient.asBinder() != hostWindowState.mClient.asBinder()) {
            ProtoLog.w(WM_DEBUG_EMBEDDED_WINDOWS,
                    "Attempt to transfer touch gesture with host window not associated with "
                            + "embedded window");
            return false;
        }

        if (embeddedWindow.getInputChannelToken() == null) {
            ProtoLog.w(WM_DEBUG_EMBEDDED_WINDOWS,
                    "Attempt to transfer touch gesture using embedded window that has no input "
                            + "channel");
            return false;
        }
        if (hostWindowState.mInputChannelToken == null) {
            ProtoLog.w(WM_DEBUG_EMBEDDED_WINDOWS,
                    "Attempt to transfer touch gesture using a host window with no input channel");
            return false;
        }
        return true;
    }

    boolean transferToHost(int callingUid, @NonNull InputTransferToken embeddedWindowToken,
            @NonNull WindowState transferToHostWindowState) {
        EmbeddedWindow ew = getByInputTransferToken(embeddedWindowToken);
        if (!isValidTouchGestureParams(transferToHostWindowState, ew)) {
            return false;
        }
        if (callingUid != ew.mOwnerUid) {
            throw new SecurityException(
                    "Transfer request must originate from owner of transferFromToken");
        }
        final boolean didTransfer = mInputManagerService.transferTouchGesture(
                ew.getInputChannelToken(), transferToHostWindowState.mInputChannelToken,
                /* transferEntireGesture */ true);
        if (didTransfer) {
            ew.mGestureToEmbedded = false;
        }
        return didTransfer;
    }

    boolean transferToEmbedded(int callingUid, WindowState hostWindowState,
            @NonNull InputTransferToken transferToToken) {
        final EmbeddedWindowController.EmbeddedWindow ew = getByInputTransferToken(transferToToken);
        if (!isValidTouchGestureParams(hostWindowState, ew)) {
            return false;
        }
        if (callingUid != hostWindowState.getUid()) {
            throw new SecurityException(
                    "Transfer request must originate from owner of transferFromToken");
        }
        final boolean didTransfer = mInputManagerService.transferTouchGesture(
                hostWindowState.mInputChannelToken,
                ew.getInputChannelToken(), /* transferEntireGesture */ true);
        if (didTransfer) {
            ew.mGestureToEmbedded = true;
            mAtmService.mBackNavigationController.onEmbeddedWindowGestureTransferred(
                    hostWindowState);
        }
        return didTransfer;
    }

    List<EmbeddedWindow> getAttachedWindows(Task task) {
        final List<EmbeddedWindow> attachedWindows = new ArrayList<>();
        for (int i = 0; i < mWindows.size(); i++) {
            final EmbeddedWindow ew = mWindows.valueAt(i);
            if (ew.getAttachedToTask() == task) {
                attachedWindows.add(ew);
            }
        }
        return attachedWindows;
    }

    void dump(PrintWriter pw, String prefix) {
        if (mWindows.isEmpty()) {
            return;
        }

        pw.println(prefix + "Embedded Windows:");
        for (int i = 0; i < mWindows.size(); i++) {
            mWindows.valueAt(i).dump(pw, prefix + "  ");
        }
    }

    static class EmbeddedWindow implements InputTarget {
        final IBinder mClient;
        @Nullable WindowState mHostWindowState;
        // The system needs to track a host when an embedded window gains focus because an SCVH,
        // unlike a normal host window, can request input focus without being directly connected to
        // a visible window hierarchy. Therefore, the system assumes the currently focused host
        // window is the potential host window for the SCVH to handle input-related events like
        // onBackInvoked.
        @Nullable WindowState mPotentialHostWhileFocused;
        @Nullable ActivityRecord mHostActivityRecord;
        String mName;
        final String mInputHandleName;
        final int mOwnerUid;
        final int mOwnerPid;
        final String mOwnerPackage;
        final WindowManagerService mWmService;
        final int mDisplayId;
        public Session mSession;
        IBinder mInputChannelToken;
        final int mWindowType;

        /**
         * A unique token associated with the embedded window that can be used by the host window
         * to request focus transfer and gesture transfer to the embedded. This is not the input
         * token since we don't want to give clients access to each others input token.
         */
        private final InputTransferToken mInputTransferToken;

        private boolean mIsFocusable;
        private int mInputFeatures;

        // The EmbeddedWindow can only request the IME. All other insets types are requested by
        // the host window.
        private @InsetsType int mRequestedVisibleTypes = 0;

        /** Whether the gesture is transferred to embedded window. */
        boolean mGestureToEmbedded = false;
        /**
         * @see #setOnBackInvokedCallbackInfo(OnBackInvokedCallbackInfo)
         */
        private OnBackInvokedCallbackInfo mOnBackInvokedCallbackInfo;

        /** The associated window container for this host-less embedded window. */
        private WindowContainer mAttachedToWindowContainer;

        /**
         * @param session  calling session to check ownership of the window
         * @param clientToken client token used to clean up the map if the embedding process dies
         * @param hostWindowState input channel token belonging to the host window. This is needed
         *                        to handle input callbacks to wm. It's used when raising ANR and
         *                        when the user taps out side of the focused region on screen. This
         *                        can be null if there is no host window.
         * @param ownerUid  calling uid
         * @param ownerPid  calling pid used for anr blaming
         * @param windowType to forward to input
         * @param displayId used for focus requests
         */
        EmbeddedWindow(Session session, WindowManagerService service, IBinder clientToken,
                       @Nullable WindowState hostWindowState, int ownerUid, int ownerPid,
                       String ownerPackage, int windowType, int displayId,
                       InputTransferToken inputTransferToken, String inputHandleName,
                       boolean isFocusable) {
            mSession = session;
            mWmService = service;
            mClient = clientToken;
            mOwnerUid = ownerUid;
            mOwnerPid = ownerPid;
            mOwnerPackage = ownerPackage;
            mWindowType = windowType;
            mDisplayId = displayId;
            mInputTransferToken = inputTransferToken;
            mIsFocusable = isFocusable;
            mInputHandleName = inputHandleName;
            updateHost(hostWindowState);
        }

        @Override
        public String toString() {
            return mName;
        }

        InputApplicationHandle getApplicationHandle() {
            if (mHostWindowState == null
                    || mHostWindowState.mInputWindowHandle.getInputApplicationHandle() == null) {
                return null;
            }
            return new InputApplicationHandle(
                    mHostWindowState.mInputWindowHandle.getInputApplicationHandle());
        }

        InputChannel openInputChannel() {
            final String name = toString();
            InputChannel channel = mWmService.mInputManager.createInputChannel(name);
            mInputChannelToken = channel.getToken();
            return channel;
        }

        void onRemoved() {
            if (mInputChannelToken != null) {
                mWmService.mInputManager.removeInputChannel(mInputChannelToken);
                mInputChannelToken = null;
            }
            if (mHostActivityRecord != null) {
                final WindowProcessController wpc =
                        mWmService.mAtmService.getProcessController(mOwnerPid, mOwnerUid);
                if (wpc != null) {
                    wpc.removeHostActivity(mHostActivityRecord);
                }
            }
            if (Flags.delegateEmbeddedWindowFocusToHost()) {
                setIsFocused(false);
            }
            updatePotentialHostWhileFocus(null);
        }

        @Override
        public WindowState getWindowState() {
            return mHostWindowState;
        }

        @Override
        public void grantFocus(boolean focus) {
            if (mHostWindowState != null) {
                mWmService.grantEmbeddedWindowFocus(
                        null, mHostWindowState.mClient, mInputTransferToken, focus);
            } else {
                mWmService.grantEmbeddedWindowFocus(mSession, mInputTransferToken, focus);
            }
        }

        @Override
        public int getDisplayId() {
            return mDisplayId;
        }

        @Override
        public DisplayContent getDisplayContent() {
            return mWmService.mRoot.getDisplayContent(getDisplayId());
        }

        public IBinder getWindowToken() {
            return mClient;
        }

        @Override
        public boolean isRequestedVisible(@InsetsType int types) {
            return (mRequestedVisibleTypes & types) != 0;
        }

        @Override
        public @InsetsType int getRequestedVisibleTypes() {
            return mRequestedVisibleTypes;
        }

        /**
         * Only the IME can be requested from the EmbeddedWindow.
         * @param requestedVisibleTypes other types than {@link WindowInsets.Type#ime()} are
         *                              not sent to system server via WindowlessWindowManager.
         * @return an integer as the changed requested visible insets types.
         */
        @InsetsType int setRequestedVisibleTypes(@InsetsType int requestedVisibleTypes) {
            if (mRequestedVisibleTypes != requestedVisibleTypes) {
                final int changedTypes = mRequestedVisibleTypes ^ requestedVisibleTypes;
                mRequestedVisibleTypes = requestedVisibleTypes;
                return changedTypes;
            }
            return 0;
        }

        /**
         * Sets the window container this embedded window is attached to.
         */
        public void setAttachedToWindowContainer(@Nullable WindowContainerToken token) {
            mAttachedToWindowContainer = token != null
                    ? WindowContainer.fromBinder(token.asBinder())
                    : null;
        }

        /**
         * Returns the window container this embedded window is attached to, if one exists, or null
         * otherwise.
         */
        @Nullable
        private WindowContainer getAttachedToWindowContainer() {
            return mAttachedToWindowContainer;
        }

        /**
         * Returns the task this embedded window is attached to, if one exists, or null otherwise.
         */
        @Nullable
        public Task getAttachedToTask() {
            return mAttachedToWindowContainer != null ? mAttachedToWindowContainer.asTask() : null;
        }

        @Override
        public int getPid() {
            return mOwnerPid;
        }

        @Override
        public int getUid() {
            return mOwnerUid;
        }

        @NonNull
        public String getPackage() {
            return mOwnerPackage;
        }

        InputTransferToken getInputTransferToken() {
            return mInputTransferToken;
        }

        IBinder getInputChannelToken() {
            return mInputChannelToken;
        }

        void setIsFocusable(boolean isFocusable) {
            mIsFocusable = isFocusable;
        }

        void setInputFeatures(int inputFeatures) {
            mInputFeatures = inputFeatures;
        }

        /**
         * When an embedded window is touched when it's not currently focus, we need to switch
         * focus to that embedded window unless the embedded window was marked as not focusable.
         */
        @Override
        public boolean receiveFocusFromTapOutside() {
            if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
                if ((mInputFeatures & INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH) != 0) {
                    return false;
                }
            }
            return mIsFocusable;
        }

        private void handleTap(boolean grantFocus) {
            if (mInputChannelToken != null) {
                if (mHostWindowState != null) {
                    // Use null session since this is being granted by system server and doesn't
                    // require the host session to be passed in
                    mWmService.grantEmbeddedWindowFocus(null, mHostWindowState.mClient,
                            mInputTransferToken, grantFocus);
                    if (grantFocus) {
                        // If granting focus to the embedded when tapped, we need to ensure the host
                        // gains focus as well or the transfer won't take effect since it requires
                        // the host to transfer the focus to the embedded.
                        mHostWindowState.handleTapOutsideFocusInsideSelf();
                    }
                } else {
                    mWmService.grantEmbeddedWindowFocus(mSession, mInputTransferToken, grantFocus);
                }
            }
        }

        @Override
        public void handleTapOutsideFocusOutsideSelf() {
            handleTap(false);
        }

        @Override
        public void handleTapOutsideFocusInsideSelf() {
            handleTap(true);
        }

        boolean isPotentialDragTarget() {
            boolean hostVisible = (mHostWindowState == null) || mHostWindowState.isVisibleNow();
            return hostVisible && mInputChannelToken != null;
        }

        @Override
        public boolean shouldControlIme() {
            // EmbeddedWindow should never be able to control the IME directly, but only the
            // RemoteInsetsControlTarget.
            return false;
        }

        @Override
        public boolean canScreenshotIme() {
            return true;
        }

        @Override
        public InsetsControlTarget getImeControlTarget() {
            if (mHostWindowState != null) {
                return mHostWindowState.getImeControlTarget();
            }
            return mWmService.getDefaultDisplayContentLocked().mRemoteInsetsControlTarget;
        }

        @Override
        public boolean isInputMethodClientFocus(int uid, int pid) {
            return uid == mOwnerUid && pid == mOwnerPid;
        }

        @Override
        public ActivityRecord getActivityRecord() {
            return mHostActivityRecord;
        }

        public void updateHost(WindowState hostWindowState) {
            if (mHostWindowState == hostWindowState && mName != null) {
                return;
            }

            ProtoLog.d(WM_DEBUG_EMBEDDED_WINDOWS, "[%s] Updated host window from %s to %s",
                    this, mHostWindowState, hostWindowState);
            mHostWindowState = hostWindowState;
            mHostActivityRecord = (mHostWindowState != null) ? mHostWindowState.mActivityRecord
                    : null;
            final String hostWindowName =
                    (mHostWindowState != null) ? "-" + mHostWindowState.getWindowTag().toString()
                            : "";
            mName = "Embedded{" + mInputHandleName + hostWindowName + "}";
        }

        void updatePotentialHostWhileFocus(WindowState hostWindowState) {
            if (mPotentialHostWhileFocused == hostWindowState) {
                return;
            }

            ProtoLog.d(WM_DEBUG_EMBEDDED_WINDOWS, "[%s] Updated potential host window "
                            + "from %s to %s", this, mPotentialHostWhileFocused, hostWindowState);
            mPotentialHostWhileFocused = hostWindowState;
        }

        /**
         * Used by {@link android.window.WindowOnBackInvokedDispatcher} to set the callback to be
         * called when a back navigation action is initiated.
         * @see BackNavigationController
         */
        void setOnBackInvokedCallbackInfo(
                @Nullable OnBackInvokedCallbackInfo callbackInfo) {
            ProtoLog.d(WM_DEBUG_BACK_PREVIEW, "%s: Setting back callback %s",
                    this, callbackInfo);
            mOnBackInvokedCallbackInfo = callbackInfo;
        }

        private boolean mIsFocused = false;

        void setIsFocused(boolean focused) {
            mIsFocused = focused;
        }

        boolean isFocused() {
            return mIsFocused;
        }

        void dump(PrintWriter pw, String prefix) {
            final Task task = getAttachedToTask();
            pw.println(prefix
                    + "uid=" + mOwnerUid
                    + " inputName=" + mInputHandleName
                    + " display=" + mDisplayId
                    + " type=" + mWindowType
                    + " hostWindow=" + mHostWindowState
                    + " focused=" + mIsFocused
                    + (task != null ? " task=" + task.mTaskId : "")
            );
        }

        @Nullable
        OnBackInvokedCallbackInfo getOnBackInvokedCallbackInfo() {
            return mOnBackInvokedCallbackInfo;
        }
    }
}
