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

package com.android.systemui.statusbar.window;

import static android.view.WindowInsets.Type.systemBars;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.util.AttributeSet;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.systemui.Flags;
import com.android.systemui.compose.ComposeInitializer;
import com.android.systemui.statusbar.data.repository.StatusBarConfigurationController;

import java.util.function.Consumer;

/**
 * Status bar view
 * We now extend WindowRootView so that we can host Compose views
 */
public class StatusBarWindowView extends FrameLayout {

    public static final String TAG = "PhoneStatusBarWindowView";
    public static final boolean DEBUG = false;

    private int mLeftInset = 0;
    private int mRightInset = 0;
    private int mTopInset = 0;

    @Nullable private StatusBarConfigurationController mConfigurationController;

    private Consumer<Boolean> mOnHoverChangeListener;

    public StatusBarWindowView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(false);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();

        ComposeInitializer.INSTANCE.onAttachedToWindow(this);
    }

    @Override
    public void onDetachedFromWindow() {
        super.onDetachedFromWindow();

        ComposeInitializer.INSTANCE.onDetachedFromWindow(this);
    }

    /**
     * Sets the {@link StatusBarConfigurationController} that is associated with the display that
     * this view is attached to.
     */
    public void setStatusBarConfigurationController(
            @NonNull StatusBarConfigurationController configurationController) {
        mConfigurationController = configurationController;
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        StatusBarConfigurationController configurationController = mConfigurationController;
        if (configurationController != null) {
            configurationController.onConfigurationChanged(newConfig);
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets windowInsets) {
        final Insets insets = windowInsets.getInsetsIgnoringVisibility(systemBars());
        mLeftInset = insets.left;
        mRightInset = insets.right;
        mTopInset = 0;
        DisplayCutout displayCutout = getRootWindowInsets().getDisplayCutout();
        if (displayCutout != null) {
            mTopInset = displayCutout.getWaterfallInsets().top;
        }
        applyMargins();
        return windowInsets;
    }

    private void applyMargins() {
        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
                if (lp.rightMargin != mRightInset || lp.leftMargin != mLeftInset
                        || lp.topMargin != mTopInset) {
                    lp.rightMargin = mRightInset;
                    lp.leftMargin = mLeftInset;
                    lp.topMargin = mTopInset;
                    child.requestLayout();
                }
            }
        }
    }

    @Override
    public boolean restoreDefaultFocus() {
        if (Flags.disableStatusBarFocusRestoration() && !hasWindowFocus()) {
            // When leaving touch mode globally, focus is restored to the first focusable view
            // in this window (e.g. compose date/time chip), causing an unwanted focus outline
            // while typing in other windows (b/516390099).
            // We only block this if the status bar window does not have focus. If the window
            // does have focus (e.g. during focus cycling), we allow focus restoration so
            // keyboard navigation continues to work.
            return false;
        }

        return super.restoreDefaultFocus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) {
            boolean isDesktopModeSupported = getContext().getResources().getBoolean(
                    com.android.internal.R.bool.config_isDesktopModeSupported);
            if (!isDesktopModeSupported) {
                return;
            }

            // TODO(b/543945100): Fix focus restoration issues natively in Jetpack Compose
            // (e.g. AndroidComposeView) when window focus is gained, so we don't need this
            // workaround. Under the hood, Jetpack Compose suppresses focus highlights unless
            // InputMode is Keyboard and the window has finished recomposing with hasWindowFocus =
            // true. By waiting for the next Choreographer frame and posting, clearing focus to
            // avoid no-ops when returning to the window, and dispatching an inert KEYCODE_UNKNOWN,
            // we force Compose into Keyboard mode and immediately display the focus ring on the
            // first focused item.
            android.view.Choreographer.getInstance().postFrameCallback(frameTimeNanos -> {
                post(() -> {
                    if (isInTouchMode()) {
                        requestFocusFromTouch();
                    } else {
                        clearFocus();
                        restoreDefaultFocus();
                        View focused = findFocus();
                        if (focused != null) {
                            focused.dispatchKeyEvent(new android.view.KeyEvent(
                                    android.view.KeyEvent.ACTION_DOWN,
                                    android.view.KeyEvent.KEYCODE_UNKNOWN));
                            focused.dispatchKeyEvent(new android.view.KeyEvent(
                                    android.view.KeyEvent.ACTION_UP,
                                    android.view.KeyEvent.KEYCODE_UNKNOWN));
                        }
                    }
                });
            });
        }
    }
}
