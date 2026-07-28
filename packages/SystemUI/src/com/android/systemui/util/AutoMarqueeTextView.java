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

package com.android.systemui.util;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Display;

/**
 * TextView that changes its ellipsize value with its visibility and its display state.
 *
 * The View responds to changes in user-visibility (and display state) to change its ellipsize from
 * MARQUEE to END and back. Useful for TextView that need to marquee forever.
 */
public class AutoMarqueeTextView extends SafeMarqueeTextView {

    private final DisplayManager mDisplayManager =
            getContext().getSystemService(DisplayManager.class);
    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}

                @Override
                public void onDisplayChanged(int displayId) {
                    Display display = getDisplay();
                    if (display != null && display.getDisplayId() == displayId) {
                        updateEllipsize();
                    }
                }
            };
    private boolean mAggregatedVisible = false;

    public AutoMarqueeTextView(Context context) {
        super(context);
    }

    public AutoMarqueeTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AutoMarqueeTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public AutoMarqueeTextView(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    protected void onFinishInflate() {
        onVisibilityAggregated(isVisibleToUser());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mDisplayManager != null) {
            mDisplayManager.registerDisplayListener(mDisplayListener, getHandler());
        }
        setSelected(true);
        updateEllipsize();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mDisplayManager != null) {
            mDisplayManager.unregisterDisplayListener(mDisplayListener);
        }
        setSelected(false);
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible == mAggregatedVisible) return;

        mAggregatedVisible = isVisible;
        updateEllipsize();
    }

    private void updateEllipsize() {
        // The marquee effect animation should only play if visible _and_ the display is on.
        //
        // It's possible to be visible while the display isn't on because the View toolkit could be
        // used inside a Compose AndroidView inside a scene or overlay in the scene framework that
        // has alwaysCompose=true. In this case, the View toolkit cannot differentiate between
        // composed + visible vs. compose + not visible; it just thinks it's visible.
        //
        // Letting the marquee effect animation continue to animate when the display is off will
        // consume a lot more battery when the display is in Always On Display mode (AOD mode).
        Display display = getDisplay();
        boolean isDisplayOn = display != null && (display.getState() == Display.STATE_ON
                || display.getCommittedState() == Display.STATE_ON);
        if (mAggregatedVisible && isDisplayOn) {
            setEllipsize(TextUtils.TruncateAt.MARQUEE);
        } else {
            setEllipsize(TextUtils.TruncateAt.END);
        }
    }
}
