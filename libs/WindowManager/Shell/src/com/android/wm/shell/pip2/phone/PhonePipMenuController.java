/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.wm.shell.pip2.phone;

import static android.view.WindowManager.SHELL_ROOT_LAYER_PIP;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.util.Size;
import android.util.SparseArray;
import android.view.InsetsState;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewRootImpl;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.R;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayInsetsController;
import com.android.wm.shell.common.ImeListener;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.SystemWindows;
import com.android.wm.shell.common.pip.PipBoundsState;
import com.android.wm.shell.common.pip.PipDisplayLayoutState;
import com.android.wm.shell.common.pip.PipMediaController;
import com.android.wm.shell.common.pip.PipMediaController.ActionListener;
import com.android.wm.shell.common.pip.PipMediaController.MetadataListener;
import com.android.wm.shell.common.pip.PipMediaController.PlaybackStateListener;
import com.android.wm.shell.common.pip.PipMenuController;
import com.android.wm.shell.common.pip.PipUiEventLogger;
import com.android.wm.shell.protolog.ShellProtoLogGroup;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages the PiP menu view which can show menu options or a scrim.
 *
 * The current media session provides actions whenever there are no valid actions provided by the
 * current PiP activity. Otherwise, those actions always take precedence.
 */
public class PhonePipMenuController implements PipMenuController,
        PipTransitionState.PipTransitionStateChangedListener {

    private static final String TAG = "PhonePipMenuController";
    private static final boolean DEBUG = false;

    public static final int MENU_STATE_NONE = 0;
    public static final int MENU_STATE_FULL = 1;

    /**
     * A listener interface to receive notification on changes in PIP.
     */
    public interface Listener {
        /**
         * Called when the PIP menu visibility change has started.
         *
         * @param menuState the new, about-to-change state of the menu
         * @param resize whether or not to resize the PiP with the state change
         */
        void onPipMenuStateChangeStart(int menuState, boolean resize, Runnable callback);

        /**
         * Called when the PIP menu state has finished changing/animating.
         *
         * @param menuState the new state of the menu.
         */
        void onPipMenuStateChangeFinish(int menuState);

        /**
         * Called when the PIP requested to be expanded.
         */
        void onPipExpand();

        /**
         * Called when the PIP requested to be dismissed.
         */
        void onPipDismiss();

        /**
         * Called when the PIP requested to show the menu.
         */
        void onPipShowMenu();

        /**
         * Called when overlay actions change.
         */
        default void onOverlayActionsChanged(boolean hasOverlayActions) {}
    }

    private final Context mContext;
    private final PipBoundsState mPipBoundsState;
    private final PipMediaController mMediaController;
    private final ShellExecutor mMainExecutor;
    private final Handler mMainHandler;

    private final ArrayList<Listener> mListeners = new ArrayList<>();
    private final SystemWindows mSystemWindows;
    private final PipUiEventLogger mPipUiEventLogger;

    private List<RemoteAction> mAppActions;
    private RemoteAction mCloseAction;
    private RemoteAction mPrimaryAction;
    private List<RemoteAction> mMediaActions;

    private PipMenuView mPipMenuView;
    @Nullable private PipOverlayMenuView mPipOverlayMenuView;

    private final MetadataListener mMediaMetadataListener =
            metadata -> {
                if (mPipMenuView != null) {
                    mPipMenuView.onMediaMetadataChanged(metadata);
                }
            };

    private final PlaybackStateListener mMediaPlaybackStateListener =
            state -> {
                if (mPipMenuView != null) {
                    mPipMenuView.onPlaybackStateChanged(state);
                }
            };

    private int mMenuState;

    private final PipTaskListener mPipTaskListener;

    @NonNull
    private final PipTransitionState mPipTransitionState;

    @NonNull
    private final PipDisplayLayoutState mPipDisplayLayoutState;

    @NonNull
    private final DisplayController mDisplayController;

    @VisibleForTesting
    final SparseArray<ImeListener> mImeListenersPerDisplay = new SparseArray<>();

    private SurfaceControl mLeash;

    private boolean mIsImeVisible;

    private static final String INTENT_ACTION_SHOW_PIP_MENU =
            "com.android.wm.shell.pip.SHOW_PIP_MENU";

    private final BroadcastReceiver mSystemActionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (INTENT_ACTION_SHOW_PIP_MENU.equals(intent.getAction())) {
                mMainExecutor.execute(() -> showMenu(MENU_STATE_FULL,
                        mPipBoundsState.getBounds(), false /* allowMenuTimeout */,
                        false /* willResizeMenu */));
            }
        }
    };

    private ActionListener mMediaActionListener = new ActionListener() {
        @Override
        public void onMediaActionsChanged(List<RemoteAction> mediaActions) {
            mMediaActions = new ArrayList<>(mediaActions);
            updateMenuActions();
        }
    };

    public PhonePipMenuController(Context context, PipBoundsState pipBoundsState,
            PipMediaController mediaController, SystemWindows systemWindows,
            PipUiEventLogger pipUiEventLogger, PipTaskListener pipTaskListener,
            @NonNull PipTransitionState pipTransitionState,
            @NonNull DisplayController displayController,
            @NonNull DisplayInsetsController displayInsetsController,
            @NonNull PipDisplayLayoutState pipDisplayLayoutState, ShellExecutor mainExecutor,
            Handler mainHandler) {
        mContext = context;
        mPipBoundsState = pipBoundsState;
        mMediaController = mediaController;
        mSystemWindows = systemWindows;
        mPipTaskListener = pipTaskListener;
        mPipTransitionState = pipTransitionState;
        mPipDisplayLayoutState = pipDisplayLayoutState;
        mDisplayController = displayController;
        mMainExecutor = mainExecutor;
        mMainHandler = mainHandler;
        mPipUiEventLogger = pipUiEventLogger;

        mPipTransitionState.addPipTransitionStateChangedListener(this);
        // Clear actions after exit PiP. Otherwise, next PiP could accidentally inherit the
        // actions provided by the previous app in PiP mode.
        mPipBoundsState.addOnPipComponentChangedListener(((oldPipComponent, newPipComponent) -> {
            if (mAppActions != null) mAppActions.clear();
            mCloseAction = null;
            mPrimaryAction = null;
            if (android.app.Flags.enablePipOverlayActions()) {
                setOverlayActions(null, null);
            }
        }));
        mPipTaskListener.addParamsChangedListener(new PipTaskListener.PipParamsChangedCallback() {
            @Override
            public void onActionsChanged(List<RemoteAction> actions, RemoteAction closeAction,
                    RemoteAction primaryAction) {
                setAppActions(actions, closeAction, primaryAction);
            }

            @Override
            public void onOverlayActionsChanged(List<RemoteAction> overlayActions,
                    RemoteAction primaryOverlayAction) {
                if (android.app.Flags.enablePipOverlayActions()) {
                    setOverlayActions(overlayActions, primaryOverlayAction);
                }
            }
        });
        displayInsetsController.addGlobalInsetsChangedListener(
                new DisplayInsetsController.OnInsetsChangedListener() {
                    @Override
                    public void insetsChanged(int displayId, InsetsState insetsState) {
                        // ImeListener has to be registered per-display, so we keep track of the
                        // listeners and dispatch insetsChanged to the appropriate IME listener
                        if (mImeListenersPerDisplay.contains(displayId)) {
                            mImeListenersPerDisplay.get(displayId).insetsChanged(insetsState);
                        } else {
                            final ImeListener listener = new ImeListener(mDisplayController,
                                    displayId) {
                                @Override
                                protected void onImeVisibilityChanged(boolean imeVisible,
                                        int imeHeight) {
                                    if (displayId == mPipDisplayLayoutState.getDisplayId()) {
                                        mIsImeVisible = imeVisible;
                                    }
                                }
                            };
                            mImeListenersPerDisplay.put(displayId, listener);
                            listener.insetsChanged(insetsState);
                        }
                    }
                }
        );
        mDisplayController.addDisplayWindowListener(
                new DisplayController.OnDisplaysChangedListener() {
                    @Override
                    public void onDisplayRemoved(int displayId) {
                        mImeListenersPerDisplay.remove(displayId);
                    }
                });
    }

    public boolean isMenuVisible() {
        return mPipMenuView != null && mMenuState != MENU_STATE_NONE;
    }

    /**
     * Attach the menu when the PiP task first appears.
     */
    @Override
    public void attach(SurfaceControl leash) {
        mLeash = leash;
        attachPipMenuView();
        registerShowPipMenuAction();
    }

    /**
     * Detach the menu when the PiP task is gone.
     */
    @Override
    public void detach() {
        hideMenu();
        detachPipMenuView();
        mLeash = null;
        unregisterShowPipMenuAction();
    }

    void attachPipMenuView() {
        // In case detach was not called (e.g. PIP unexpectedly closed)
        if (mPipMenuView != null) {
            detachPipMenuView();
        }
        final Context uiContext = mPipDisplayLayoutState.getCurrentUiContext();
        if (android.app.Flags.enablePipUmoExperience() && mPrimaryAction != null) {
            mPipMenuView = new PipUmoMenuView(uiContext, this, mMainExecutor, mMainHandler,
                    mPipUiEventLogger);
        } else {
            mPipMenuView = new StandardPipMenuView(uiContext, this, mMainExecutor, mMainHandler,
                    mPipUiEventLogger);
        }
        mPipMenuView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.getViewRootImpl().addSurfaceChangedCallback(
                        new ViewRootImpl.SurfaceChangedCallback() {
                            @Override
                            public void surfaceCreated(SurfaceControl.Transaction t) {
                                final SurfaceControl sc = getSurfaceControl();
                                if (sc != null && mLeash.isValid()) {
                                    t.reparent(sc, mLeash);
                                    // make menu on top of the surface
                                    t.setLayer(sc, Integer.MAX_VALUE);
                                }
                            }

                            @Override
                            public void surfaceReplaced(SurfaceControl.Transaction t) {
                            }

                            @Override
                            public void surfaceDestroyed() {
                            }
                        });
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
            }
        });

        mSystemWindows.addView(mPipMenuView,
                getPipMenuLayoutParams(uiContext, MENU_WINDOW_TITLE, 0 /* width */, 0 /* height */),
                mPipDisplayLayoutState.getDisplayId(), SHELL_ROOT_LAYER_PIP,
                android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()
                        ? mPipTransitionState.getPipTaskToken() : null);
        setShellRootAccessibilityWindow();

        if (android.app.Flags.enablePipOverlayActions()) {
            mPipOverlayMenuView = mPipMenuView.findViewById(R.id.pip_overlay_menu);
            if (mPipOverlayMenuView != null) {
                android.app.PictureInPictureParams params =
                        mPipTaskListener.getPictureInPictureParams();
                if (params != null) {
                    setOverlayActions(params.getOverlayActions(), params.getPrimaryOverlayAction());
                }
            }
        }

        // Make sure the initial actions are set
        updateMenuActions();
    }

    private void detachPipMenuView() {
        if (mPipMenuView == null) {
            return;
        }

        mSystemWindows.removeView(mPipMenuView);
        mPipMenuView = null;
        mPipOverlayMenuView = null;
    }

    /**
     * Updates the layout parameters of the menu.
     * @param destinationBounds New Menu bounds.
     */
    @Override
    public void updateMenuBounds(Rect destinationBounds) {
        if (mPipMenuView == null || destinationBounds == null) return;
        // Avoid unnecessary updateViewLayout call if bounds stays the same.
        ViewGroup.LayoutParams lp = mPipMenuView.getLayoutParams();
        if (lp != null
                && lp.width == destinationBounds.width()
                && lp.height == destinationBounds.height()) {
            return;
        }
        mSystemWindows.updateViewLayout(mPipMenuView,
                getPipMenuLayoutParams(mContext, MENU_WINDOW_TITLE, destinationBounds.width(),
                        destinationBounds.height()));
    }

    /**
     * Tries to grab a surface control from {@link PipMenuView}. If this isn't available for some
     * reason (ie. the window isn't ready yet, thus {@link ViewRootImpl} is
     * {@code null}), it will get the leash that the WindowlessWM has assigned to it.
     */
    public SurfaceControl getSurfaceControl() {
        return mSystemWindows.getViewSurface(mPipMenuView);
    }

    /**
     * Adds a new menu activity listener.
     */
    public void addListener(Listener listener) {
        if (!mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    @Nullable
    Size getEstimatedMinMenuSize() {
        return mPipMenuView == null ? null : mPipMenuView.getEstimatedMinMenuSize();
    }

    /**
     * @return the {@link PipMediaController} associated with this controller.
     */
    public PipMediaController getMediaController() {
        return mMediaController;
    }

    /**
     * When other components requests the menu controller directly to show the menu, we must
     * first fire off the request to the other listeners who will then propagate the call
     * back to the controller with the right parameters.
     */
    @Override
    public void showMenu() {
        mListeners.forEach(Listener::onPipShowMenu);
    }

    /**
     * Similar to {@link #showMenu(int, Rect, boolean, boolean)} but only show the menu
     * upon PiP window transition is finished.
     */
    public void showMenuWithPossibleDelay(int menuState, Rect bounds, boolean allowMenuTimeout,
            boolean willResizeMenu) {
        if (willResizeMenu) {
            // hide all visible controls including close button and etc. first, this is to ensure
            // menu is totally invisible during the transition to eliminate unpleasant artifacts
            fadeOutMenu();
        }
        showMenuInternal(menuState, bounds, allowMenuTimeout, willResizeMenu,
                willResizeMenu /* withDelay=willResizeMenu here */);
    }

    /**
     * Shows the menu activity immediately.
     */
    public void showMenu(int menuState, Rect bounds, boolean allowMenuTimeout,
            boolean willResizeMenu) {
        showMenuInternal(menuState, bounds, allowMenuTimeout, willResizeMenu,
                false /* withDelay */);
    }

    private void showMenuInternal(int menuState, Rect bounds, boolean allowMenuTimeout,
            boolean willResizeMenu, boolean withDelay) {
        if (DEBUG) {
            ProtoLog.d(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: showMenu() state=%d"
                            + " isMenuVisible=%b"
                            + " allowMenuTimeout=%b"
                            + " willResizeMenu=%b"
                            + " withDelay=%b"
                            + " callers=\n%s", TAG, menuState, isMenuVisible(), allowMenuTimeout,
                    willResizeMenu, withDelay, Debug.getCallers(5, "    "));
        }

        if (!checkPipMenuState()) {
            return;
        }

        // Sync the menu bounds before showing it in case it is out of sync.
        movePipMenu(null /* pipLeash */, null /* transaction */, bounds,
                PipMenuController.ALPHA_NO_CHANGE);
        updateMenuBounds(bounds);

        mPipMenuView.showMenu(menuState, bounds, allowMenuTimeout, willResizeMenu, withDelay);
    }

    /**
     * Move the PiP menu, which does a translation and possibly a scale transformation.
     */
    @Override
    public void movePipMenu(@Nullable SurfaceControl pipLeash,
            @Nullable SurfaceControl.Transaction t,
            Rect destinationBounds, float alpha) {
        if (destinationBounds.isEmpty()) {
            return;
        }

        if (!checkPipMenuState()) {
            return;
        }

        // TODO(b/286307861) transaction should be applied outside of PiP menu controller
        if (pipLeash != null && t != null) {
            t.apply();
        }
    }

    /**
     * Does an immediate window crop of the PiP menu.
     */
    @Override
    public void resizePipMenu(@Nullable SurfaceControl pipLeash,
            @Nullable SurfaceControl.Transaction t,
            Rect destinationBounds) {
        if (destinationBounds.isEmpty()) {
            return;
        }

        if (!checkPipMenuState()) {
            return;
        }

        // TODO(b/286307861) transaction should be applied outside of PiP menu controller
        if (pipLeash != null && t != null) {
            t.apply();
        }
    }

    private boolean checkPipMenuState() {
        if (mPipMenuView == null || mPipMenuView.getViewRootImpl() == null) {
            ProtoLog.v(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: Not going to move PiP, either menu or its parent is not created.", TAG);
            return false;
        }

        return true;
    }

    /**
     * Pokes the menu, indicating that the user is interacting with it.
     */
    public void pokeMenu() {
        final boolean isMenuVisible = isMenuVisible();
        if (DEBUG) {
            ProtoLog.d(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: pokeMenu() isMenuVisible=%b", TAG, isMenuVisible);
        }
        if (isMenuVisible) {
            mPipMenuView.pokeMenu();
        }
    }

    private void fadeOutMenu() {
        final boolean isMenuVisible = isMenuVisible();
        if (DEBUG) {
            ProtoLog.d(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: fadeOutMenu() isMenuVisible=%b", TAG, isMenuVisible);
        }
        if (isMenuVisible) {
            mPipMenuView.fadeOutMenu();
        }
    }

    /**
     * Hides the menu view.
     */
    public void hideMenu() {
        final boolean isMenuVisible = isMenuVisible();
        if (isMenuVisible) {
            mPipMenuView.hideMenu();
        }
    }

    /**
     * Hides the menu view.
     *
     * @param animationType the animation type to use upon hiding the menu
     * @param resize whether or not to resize the PiP with the state change
     */
    public void hideMenu(@PipMenuView.AnimationType int animationType, boolean resize) {
        final boolean isMenuVisible = isMenuVisible();
        if (DEBUG) {
            ProtoLog.d(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: hideMenu() state=%d"
                            + " isMenuVisible=%b"
                            + " animationType=%d"
                            + " resize=%b"
                            + " callers=\n%s", TAG, mMenuState, isMenuVisible,
                    animationType, resize,
                    Debug.getCallers(5, "    "));
        }
        if (isMenuVisible) {
            mPipMenuView.hideMenu(null, true, resize, animationType);
        }
    }

    /**
     * Hides the menu activity.
     */
    public void hideMenu(Runnable onStartCallback, Runnable onEndCallback) {
        if (isMenuVisible()) {
            // If the menu is visible in either the closed or full state, then hide the menu and
            // trigger the animation trigger afterwards
            if (onStartCallback != null) {
                onStartCallback.run();
            }
            mPipMenuView.hideMenu(onEndCallback);
        }
    }

    /**
     * Sets the menu actions to the actions provided by the current PiP menu.
     */
    public void setAppActions(List<RemoteAction> appActions, RemoteAction closeAction) {
        setAppActions(appActions, closeAction, null);
    }

    /**
     * Sets the menu actions to the actions provided by the current PiP menu.
     */
    @Override
    public void setAppActions(List<RemoteAction> appActions, RemoteAction closeAction,
            RemoteAction primaryAction) {
        mAppActions = appActions;
        mCloseAction = closeAction;
        mPrimaryAction = primaryAction;
        updateMenuActions();
    }

    /**
     * Sets the overlay actions on the overlay menu view.
     */
    public void setOverlayActions(@Nullable List<RemoteAction> overlayActions,
            @Nullable RemoteAction primaryOverlayAction) {
        if (!android.app.Flags.enablePipOverlayActions()) {
            return;
        }
        if (mPipOverlayMenuView != null) {
            mPipOverlayMenuView.setOverlayActions(overlayActions, primaryOverlayAction);
        }
        if (mPipMenuView != null) {
            final boolean hasOverlayActions = hasOverlayActions();
            mPipMenuView.onOverlayActionsChanged(hasOverlayActions);
            setShellRootAccessibilityWindow();
            if (hasOverlayActions) {
                updateMenuBounds(mPipBoundsState.getBounds());
            }
            View settingsButton = mPipMenuView.findViewById(R.id.settings);
            if (settingsButton != null) {
                if (hasOverlayActions) {
                    settingsButton.setVisibility(View.GONE);
                } else {
                    settingsButton.setVisibility(View.VISIBLE);
                }
            }
            mListeners.forEach(l -> l.onOverlayActionsChanged(hasOverlayActions));
        }
    }

    /**
     * @return whether the overlay actions are present and active.
     */
    boolean hasOverlayActions() {
        return android.app.Flags.enablePipOverlayActions()
                && mPipOverlayMenuView != null
                && mPipOverlayMenuView.hasOverlayActions();
    }

    /** Hides the overlay menu instantly. */
    void hideOverlayMenu() {
        if (hasOverlayActions() && mPipOverlayMenuView != null) {
            mPipOverlayMenuView.setVisibility(View.GONE);
        }
    }

    void onPipExpand() {
        mListeners.forEach(Listener::onPipExpand);
    }

    void onPipDismiss() {
        mListeners.forEach(Listener::onPipDismiss);
    }

    /**
     * @return the best set of actions to show in the PiP menu.
     */
    private List<RemoteAction> resolveMenuActions() {
        if (isValidActions(mAppActions)) {
            return mAppActions;
        }
        return mMediaActions;
    }

    /**
     * Updates the PiP menu with the best set of actions provided.
     */
    private void updateMenuActions() {
        if (mPipMenuView != null) {
            boolean useUmo = android.app.Flags.enablePipUmoExperience()
                    && mPrimaryAction != null;
            if (useUmo != (mPipMenuView instanceof PipUmoMenuView)) {
                // attachPipMenuView will handle detaching the current view and creating the
                // new one.
                attachPipMenuView();
                return;
            }
            mPipMenuView.setActions(mPipBoundsState.getBounds(),
                    resolveMenuActions(), mCloseAction, mPrimaryAction);
        }
    }

    /**
     * Returns whether the set of actions are valid.
     */
    private static boolean isValidActions(List<?> actions) {
        return actions != null && !actions.isEmpty();
    }

    /**
     * Handles changes in menu visibility.
     */
    void onMenuStateChangeStart(int menuState, boolean resize, Runnable callback) {
        if (DEBUG) {
            ProtoLog.d(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: onMenuStateChangeStart() mMenuState=%d"
                            + " menuState=%d resize=%b"
                            + " callers=\n%s", TAG, mMenuState, menuState, resize,
                    Debug.getCallers(5, "    "));
        }

        if (menuState != mMenuState) {
            mListeners.forEach(l -> l.onPipMenuStateChangeStart(menuState, resize, callback));
            if (menuState == MENU_STATE_FULL) {
                // Once visible, start listening for media action changes. This call will trigger
                // the menu actions to be updated again.
                mMediaController.addActionListener(mMediaActionListener);
                mMediaController.addMetadataListener(mMediaMetadataListener);
                mMediaController.addPlaybackStateListener(mMediaPlaybackStateListener);
            } else {
                // Once hidden, stop listening for media action changes. This call will trigger
                // the menu actions to be updated again.
                mMediaController.removeActionListener(mMediaActionListener);
                mMediaController.removeMetadataListener(mMediaMetadataListener);
                mMediaController.removePlaybackStateListener(mMediaPlaybackStateListener);
            }

            // Do not grant focus if IME is visible, which can cause the focus being granted
            // back and forth in between the IME and PiP menu, and causes flicker.
            final boolean grantFocus = !mIsImeVisible && (menuState != MENU_STATE_NONE);
            if (mIsImeVisible) return;
            if (!mSystemWindows.requestInputFocus(mPipMenuView, grantFocus)) {
                ProtoLog.e(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                        "%s: Unable to update focus as menu appears/disappears", TAG);
            }
        }
    }

    void onMenuStateChangeFinish(int menuState) {
        if (menuState != mMenuState) {
            mListeners.forEach(l -> l.onPipMenuStateChangeFinish(menuState));
        }
        mMenuState = menuState;
        setShellRootAccessibilityWindow();
    }

    private void setShellRootAccessibilityWindow() {
        if (hasOverlayActions()) {
            mSystemWindows.setShellRootAccessibilityWindow(0, SHELL_ROOT_LAYER_PIP,
                    mPipMenuView);
            return;
        }
        switch (mMenuState) {
            case MENU_STATE_NONE:
                mSystemWindows.setShellRootAccessibilityWindow(0, SHELL_ROOT_LAYER_PIP, null);
                break;
            default:
                mSystemWindows.setShellRootAccessibilityWindow(0, SHELL_ROOT_LAYER_PIP,
                        mPipMenuView);
                break;
        }
    }

    /**
     * Handles a pointer event sent from pip input consumer.
     */
    boolean handlePointerEvent(MotionEvent ev) {
        if (mPipMenuView == null) {
            return false;
        }

        if (ev.isTouchEvent()) {
            return mPipMenuView.dispatchTouchEvent(ev);
        } else {
            return mPipMenuView.dispatchGenericMotionEvent(ev);
        }
    }

    @Override
    public void onPipTransitionStateChanged(@PipTransitionState.TransitionState int oldState,
            @PipTransitionState.TransitionState int newState, Bundle extra) {
        switch (newState) {
            case PipTransitionState.ENTERED_PIP:
                attach(mPipTransitionState.getPinnedTaskLeash());
                break;
            case PipTransitionState.EXITING_PIP:
                if (hasOverlayActions()) {
                    mPipOverlayMenuView.setVisibility(View.GONE);
                }
                break;
            case PipTransitionState.EXITED_PIP:
                detach();
                break;
            case PipTransitionState.CHANGED_PIP_BOUNDS:
                hideMenu();
                if (hasOverlayActions()) {
                    updateMenuBounds(mPipBoundsState.getBounds());
                    if (mPipOverlayMenuView != null
                            && mPipOverlayMenuView.getVisibility() != View.VISIBLE) {
                        mPipOverlayMenuView.setAlpha(0f);
                        mPipOverlayMenuView.setVisibility(View.VISIBLE);
                        mPipOverlayMenuView.animate().alpha(1f).setDuration(250).start();
                    }
                }
                break;
            case PipTransitionState.CHANGING_PIP_BOUNDS:
                hideMenu();
                if (mPipOverlayMenuView != null
                        && hasOverlayActions()
                        && isResizeTransition(extra)) {
                    mPipOverlayMenuView.setVisibility(View.GONE);
                }
                break;
            case PipTransitionState.SCHEDULED_BOUNDS_CHANGE:
                hideMenu();
                if (mPipOverlayMenuView != null
                        && hasOverlayActions()
                        && isResizeTransition(extra)) {
                    mPipOverlayMenuView.setVisibility(View.GONE);
                }
                break;
        }
    }

    private boolean isResizeTransition(@Nullable Bundle extra) {
        if (extra == null) {
            return false;
        }
        if (extra.getBoolean(PipTransition.PIP_IS_DISPLAY_CHANGE, false)) {
            return true;
        }
        Rect destinationBounds = extra.getParcelable(
                PipTransition.PIP_DESTINATION_BOUNDS, Rect.class);
        if (destinationBounds == null) {
            return false;
        }
        Rect currentBounds = mPipBoundsState.getBounds();
        return destinationBounds.width() != currentBounds.width()
                || destinationBounds.height() != currentBounds.height();
    }

    void dump(PrintWriter pw, String prefix) {
        final String innerPrefix = prefix + "  ";
        pw.println(prefix + TAG);
        pw.println(innerPrefix + "mMenuState=" + mMenuState);
        pw.println(innerPrefix + "mPipMenuView=" + mPipMenuView);
        pw.println(innerPrefix + "mListeners=" + mListeners.size());
    }

    private void registerShowPipMenuAction() {
        if (!android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            return;
        }
        mContext.registerReceiver(mSystemActionReceiver,
                new IntentFilter(INTENT_ACTION_SHOW_PIP_MENU),
                Context.RECEIVER_NOT_EXPORTED);

        final Intent intent = new Intent(INTENT_ACTION_SHOW_PIP_MENU)
                .setPackage(mContext.getPackageName());
        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                mContext, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        final CharSequence label = mContext.getString(R.string.pip_menu_accessibility_title);
        final RemoteAction showPipMenuAction = new RemoteAction(
                Icon.createWithResource(mContext,
                        com.android.internal.R.drawable.ic_info),
                label,
                label,
                pendingIntent
        );

        final AccessibilityManager a11yManager = mContext.getSystemService(
                AccessibilityManager.class);
        if (a11yManager != null) {
            a11yManager.registerSystemAction(showPipMenuAction, WindowManager.SYSTEM_ACTION_PIP);
        }
    }

    private void unregisterShowPipMenuAction() {
        if (!android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            return;
        }
        try {
            mContext.unregisterReceiver(mSystemActionReceiver);
        } catch (IllegalArgumentException e) {
            // Receiver not registered, ignore
        }

        final AccessibilityManager a11yManager = mContext.getSystemService(
                AccessibilityManager.class);
        if (a11yManager != null) {
            a11yManager.unregisterSystemAction(WindowManager.SYSTEM_ACTION_PIP);
        }
    }
}
