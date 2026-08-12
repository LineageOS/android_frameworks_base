/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.wm.shell.windowdecor;

import android.content.Context;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewRootImpl;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import com.android.wm.shell.R;

/**
 * A {@link LinearLayout} that takes an additional task focused drawable state. The new state is
 * used to select the correct background color for views in the window decoration.
 */
public class WindowDecorLinearLayout extends LinearLayout implements TaskFocusStateConsumer {
    private static final int[] TASK_FOCUSED_STATE = { R.attr.state_task_focused };

    private boolean mIsTaskFocused;
    private GestureInterceptor mGestureInterceptor;
    @Nullable private HoverChangeListener mHoverChangeListener;
    @Nullable private PointerIcon mMousePointerIconOverride;

    @Override
    public PointerIcon onResolvePointerIcon(MotionEvent event, int pointerIndex) {
        if (mMousePointerIconOverride != null && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            return mMousePointerIconOverride;
        }
        return super.onResolvePointerIcon(event, pointerIndex);
    }

    /**
     * Set the pointer icon override to be used for a mouse pointer in this View hierarchy.
     *
     * Passing {@code null} clears the override and falls back to normal pointer icon resolution.
     * When set, this icon takes priority over the icon requested via {@link View#setPointerIcon}.
     *
     * @param pointerIcon The {@link PointerIcon} instance to show when hovered, or {@code null} to
     * reset
     * @see #onResolvePointerIcon(MotionEvent, int)
     * @see View#setPointerIcon(PointerIcon)
     */
    void setPointerIconOverride(@Nullable PointerIcon pointerIcon) {
        mMousePointerIconOverride = pointerIcon;
        final ViewRootImpl viewRootImpl = getViewRootImpl();
        if (viewRootImpl == null) {
            return;
        }
        viewRootImpl.refreshPointerIcon();
    }

    public WindowDecorLinearLayout(Context context) {
        super(context);
    }

    public WindowDecorLinearLayout(Context context,
            @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public WindowDecorLinearLayout(Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public WindowDecorLinearLayout(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    public void setGestureInterceptor(GestureInterceptor gestureInterceptor) {
        mGestureInterceptor = gestureInterceptor;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (mGestureInterceptor == null) {
            return false;
        }
        return mGestureInterceptor.onInterceptTouchEvent(this, e);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mGestureInterceptor == null) {
            return false;
        }
        return mGestureInterceptor.onTouch(this, e);
    }

    @Override
    public boolean dispatchHoverEvent(MotionEvent event) {
        boolean result = super.dispatchHoverEvent(event);
        if (mHoverChangeListener != null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_HOVER_ENTER
                    || action == MotionEvent.ACTION_HOVER_EXIT) {
                mHoverChangeListener.onHoverChanged();
            }
        }
        return result;
    }

    /**
     * Sets a listener to be notified when the aggregate hover state of this view or its children
     * changes.
     */
    public void setHoverChangeListener(@Nullable HoverChangeListener listener) {
        mHoverChangeListener = listener;
    }

    @Override
    public void setTaskFocusState(boolean focused) {
        mIsTaskFocused = focused;

        refreshDrawableState();
    }

    @Override
    protected int[] onCreateDrawableState(int extraSpace) {
        if (!mIsTaskFocused) {
            return super.onCreateDrawableState(extraSpace);
        }

        final int[] states = super.onCreateDrawableState(extraSpace + 1);
        mergeDrawableStates(states, TASK_FOCUSED_STATE);
        return states;
    }

    /**
     * A pair of listeners to work with {@link ViewGroup#onInterceptTouchEvent(MotionEvent)} and
     * {@link View#onTouchEvent(MotionEvent)}.
     */
    public interface GestureInterceptor extends View.OnTouchListener {
        /**
         * Called when {@link WindowDecorLinearLayout#onInterceptTouchEvent(MotionEvent)} is called.
         *
         * @param v the {@link WindowDecorLinearLayout}
         * @param e the {@link MotionEvent}
         * @return {@code true} if this gesture should be intercepted; {@code false} otherwise
         */
        boolean onInterceptTouchEvent(ViewGroup v, MotionEvent e);
    }

    /**
     * Listener for hover change events.
     */
    public interface HoverChangeListener {
        /**
         * Called when the hover state of the view changes.
         */
        void onHoverChanged();
    }
}
