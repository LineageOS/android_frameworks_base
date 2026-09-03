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

package com.android.wm.shell.pip2.phone;

import static android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS;
import static android.view.accessibility.AccessibilityManager.FLAG_CONTENT_ICONS;
import static android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK;

import static com.android.wm.shell.pip2.phone.PhonePipMenuController.MENU_STATE_FULL;
import static com.android.wm.shell.pip2.phone.PhonePipMenuController.MENU_STATE_NONE;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.RemoteAction;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.util.Pair;
import android.util.Size;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.R;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.pip.PipUiEventLogger;
import com.android.wm.shell.common.pip.PipUtils;
import com.android.wm.shell.protolog.ShellProtoLogGroup;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

/**
 * Abstract base class for PiP menu views.
 */
public abstract class PipMenuView extends FrameLayout {
    private static final String TAG = "PipMenuView";

    /** No animation performed during menu hide. */
    public static final int ANIM_TYPE_NONE = 0;
    /** Fade out the menu until it's invisible. Used when the PIP window remains visible.  */
    public static final int ANIM_TYPE_HIDE = 1;
    /** Fade out the menu in sync with the PIP window. */
    public static final int ANIM_TYPE_DISMISS = 2;

    @IntDef(prefix = { "ANIM_TYPE_" }, value = {
            ANIM_TYPE_NONE,
            ANIM_TYPE_HIDE,
            ANIM_TYPE_DISMISS
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface AnimationType {}

    protected static final int INITIAL_DISMISS_DELAY = 3500;
    protected static final int POST_INTERACTION_DISMISS_DELAY = 2000;
    protected static final long MENU_SHOW_ON_EXPAND_START_DELAY = 30;

    // For Trace purpose
    protected static final String TRACE_SECTION_NAME_SHOW_MENU = "PipMenuView::showMenu";
    protected static final int TRACE_COOKIE_SHOW_MENU = 1;

    protected int mMenuState;
    protected boolean mAllowMenuTimeout = true;
    protected boolean mAllowTouches = true;

    protected final PhonePipMenuController mController;
    protected final PipUiEventLogger mPipUiEventLogger;
    protected final ShellExecutor mMainExecutor;
    protected final Handler mMainHandler;

    protected final AccessibilityManager mAccessibilityManager;
    protected final int mPipForceCloseDelay;
    protected Context mContextForUser;

    protected final Runnable mHideMenuRunnable = this::hideMenu;

    public PipMenuView(Context context, PhonePipMenuController controller,
            ShellExecutor mainExecutor, Handler mainHandler, PipUiEventLogger pipUiEventLogger) {
        super(context, null, 0);
        mController = controller;
        mMainExecutor = mainExecutor;
        mMainHandler = mainHandler;
        mPipUiEventLogger = pipUiEventLogger;

        mAccessibilityManager = context.getSystemService(AccessibilityManager.class);
        mPipForceCloseDelay = context.getResources().getInteger(
                R.integer.config_pipForceCloseDelay);

        initAccessibility();
        setContextForUser();
    }

    private void initAccessibility() {
        this.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(
                    @NonNull View host,
                    @NonNull AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (hasOverlayActions() && mMenuState == MENU_STATE_NONE) {
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                    info.setFocusable(true);
                    info.setClickable(true);
                } else {
                    String label = getResources().getString(R.string.pip_menu_title);
                    info.addAction(
                            new AccessibilityNodeInfo.AccessibilityAction(ACTION_CLICK, label));
                }
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action == ACTION_CLICK && mMenuState != MENU_STATE_FULL) {
                    mController.showMenu();
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            hideMenu();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            if (!hasWindowFocus) {
                hideMenu();
            }
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!mAllowTouches) {
            return false;
        }

        if (mAllowMenuTimeout) {
            repostDelayedHide(POST_INTERACTION_DISMISS_DELAY);
        }

        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (mAllowMenuTimeout) {
            repostDelayedHide(POST_INTERACTION_DISMISS_DELAY);
        }

        return super.dispatchGenericMotionEvent(event);
    }

    /**
     * Shows the menu.
     */
    public abstract void showMenu(int menuState, Rect bounds, boolean allowMenuTimeout,
            boolean resizeMenuOnShow, boolean withDelay);

    /**
     * Hides the menu.
     */
    public void hideMenu() {
        hideMenu(null);
    }

    /**
     * Hides the menu.
     */
    public void hideMenu(Runnable animationEndCallback) {
        hideMenu(animationEndCallback, true /* notifyMenuVisibility */, false /* resize */,
                ANIM_TYPE_HIDE);
    }

    /**
     * Hides the menu.
     */
    public abstract void hideMenu(Runnable animationFinishedRunnable, boolean notifyMenuVisibility,
            boolean resize, @AnimationType int animationType);

    /**
     * Fades out the menu.
     */
    public abstract void fadeOutMenu();

    /**
     * Pokes the menu.
     */
    public void pokeMenu() {
        cancelDelayedHide();
    }

    /**
     * Sets the actions.
     */
    public abstract void setActions(@Nullable Rect bounds, @Nullable List<RemoteAction> actions,
            @Nullable RemoteAction closeAction, @Nullable RemoteAction primaryAction);

    /**
     * Called when the media metadata changed.
     */
    public void onMediaMetadataChanged(@Nullable MediaMetadata metadata) {}

    /**
     * Called when the media playback state changed.
     */
    public void onPlaybackStateChanged(@Nullable PlaybackState state) {}

    /**
     * Gets the estimated minimum menu size.
     */
    public abstract Size getEstimatedMinMenuSize();

    protected void cancelDelayedHide() {
        mMainExecutor.removeCallbacks(mHideMenuRunnable);
    }

    protected void repostDelayedHide(int delay) {
        int recommendedTimeout = mAccessibilityManager.getRecommendedTimeoutMillis(delay,
                FLAG_CONTENT_ICONS | FLAG_CONTENT_CONTROLS);
        mMainExecutor.removeCallbacks(mHideMenuRunnable);
        mMainExecutor.executeDelayed(mHideMenuRunnable, recommendedTimeout);
    }

    protected void showSettings() {
        final Pair<ComponentName, Integer> topPipActivityInfo =
                PipUtils.getTopPipActivity(mContext);
        if (topPipActivityInfo.first != null) {
            final String actionPipSettings = "android.settings.PICTURE_IN_PICTURE_SETTINGS";
            final Intent settingsIntent = new Intent(actionPipSettings,
                    Uri.fromParts("package", topPipActivityInfo.first.getPackageName(), null));
            settingsIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            mContext.startActivityAsUser(settingsIntent, UserHandle.of(topPipActivityInfo.second));
            mPipUiEventLogger.log(
                    PipUiEventLogger.PipUiEventEnum.PICTURE_IN_PICTURE_SHOW_SETTINGS);
        }
    }

    protected void dismissPip() {
        if (mMenuState != MENU_STATE_NONE) {
            mController.onPipDismiss();
            mPipUiEventLogger.log(PipUiEventLogger.PipUiEventEnum.PICTURE_IN_PICTURE_TAP_TO_REMOVE);
        }
    }

    protected void expandPip() {
        hideMenu(() -> mController.onPipExpand(), false /* notifyMenuVisibility */,
                true /* resize */, ANIM_TYPE_HIDE);
        mPipUiEventLogger.log(
                PipUiEventLogger.PipUiEventEnum.PICTURE_IN_PICTURE_EXPAND_TO_FULLSCREEN);
    }

    protected void setContextForUser() {
        int userId = ActivityManager.getCurrentUser();

        if (mContext.getUserId() != userId) {
            try {
                mContextForUser = mContext.createPackageContextAsUser(mContext.getPackageName(),
                        Context.CONTEXT_RESTRICTED, new UserHandle(userId));
            } catch (PackageManager.NameNotFoundException e) {
                ProtoLog.w(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                        "%s: Failed to get context for user. Sysui userid=%d,"
                                + " current userid=%d, error=%s",
                        TAG,
                        mContext.getUserId(),
                        userId,
                        e);
                mContextForUser = mContext;
            }
        } else {
            mContextForUser = mContext;
        }
    }

    protected void notifyMenuStateChangeStart(int menuState, boolean resize, Runnable callback) {
        mController.onMenuStateChangeStart(menuState, resize, callback);
    }

    protected void notifyMenuStateChangeFinish(int menuState) {
        mMenuState = menuState;
        mController.onMenuStateChangeFinish(menuState);
    }

    protected boolean hasOverlayActions() {
        if (!android.app.Flags.enablePipOverlayActions()) {
            return false;
        }
        PipOverlayMenuView overlayView = findViewById(R.id.pip_overlay_menu);
        return overlayView != null && overlayView.hasOverlayActions();
    }

    /**
     * Called when the presence or state of overlay actions changes.
     * @param hasOverlayActions whether active overlay actions are currently present.
     */
    public void onOverlayActionsChanged(boolean hasOverlayActions) {
        if (!android.app.Flags.enablePipOverlayActions()) {
            return;
        }
        if (hasOverlayActions) {
            setVisibility(View.VISIBLE);
            if (mMenuState == MENU_STATE_NONE) {
                fadeOutMenu();
            }
            setActions(null, null, null, null);
        } else {
            if (mMenuState == MENU_STATE_NONE) {
                // Post the GONE visibility to the next frame loop. This allows the layout pass
                // to draw and submit a clean, empty frame to the GPU, updating the cached
                // window buffer to be completely empty before it is hidden.
                post(() -> {
                    if (mMenuState == MENU_STATE_NONE) {
                        setVisibility(View.GONE);
                    }
                });
            }
        }
    }
}
