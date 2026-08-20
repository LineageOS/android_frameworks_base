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

import static com.android.internal.policy.TaskResizingAlgorithm.CTRL_BOTTOM;
import static com.android.internal.policy.TaskResizingAlgorithm.CTRL_LEFT;
import static com.android.internal.policy.TaskResizingAlgorithm.CTRL_RIGHT;
import static com.android.internal.policy.TaskResizingAlgorithm.CTRL_TOP;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.SystemClock;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.test.filters.SmallTest;

import com.android.window.flags.Flags;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.pip.PipBoundsAlgorithm;
import com.android.wm.shell.common.pip.PipBoundsState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit tests for {@link PipDragToResizeHandler}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:PipDragToResizeHandlerTest
 */
@SmallTest
@TestableLooper.RunWithLooper
@RequiresFlagsEnabled(com.android.wm.shell.Flags.FLAG_ENABLE_PIP2)
@RunWith(AndroidTestingRunner.class)
public class PipDragToResizeHandlerTest extends ShellTestCase {

    private PipDragToResizeHandler mPipDragToResizeHandler;

    @Mock
    private PipResizeGestureHandler mPipResizeGestureHandler;
    @Mock
    private PipBoundsState mPipBoundsState;
    @Mock
    private PhonePipMenuController mPhonePipMenuController;
    @Mock
    private PipBoundsAlgorithm mPipBoundsAlgorithm;
    @Mock
    private PipScheduler mPipScheduler;

    private PointF mDownPoint;
    private Rect mDownBounds;
    private Rect mLastResizeBounds;
    private Point mMinSize;
    private Point mMaxSize;
    private float mTouchSlop;

    private static final Rect INITIAL_BOUNDS = new Rect(100, 100, 300, 300); // 200x200

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mPipDragToResizeHandler = new PipDragToResizeHandler(
                mContext,
                mPipResizeGestureHandler,
                mPipBoundsState,
                mPhonePipMenuController,
                mPipBoundsAlgorithm,
                mPipScheduler,
                bounds -> bounds);
        mPipDragToResizeHandler.reloadResources(mContext);

        mDownPoint = new PointF();
        mDownBounds = new Rect();
        mLastResizeBounds = new Rect();
        mTouchSlop = ViewConfiguration.get(mContext).getScaledTouchSlop();
        mMinSize = new Point(100, 100);
        mMaxSize = new Point(400, 400);

        when(mPipBoundsState.getBounds()).thenReturn(new Rect(INITIAL_BOUNDS));
    }

    private MotionEvent obtainMotionEvent(int action, float x, float y) {
        final MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[1];
        properties[0] = new MotionEvent.PointerProperties();
        properties[0].id = 0;

        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;

        return MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
                action, 1, properties, coords, 0, 0, 1f, 1f, 0, 0, 0, 0);
    }

    @Test
    public void checkSizeConstraintViolation_bottomRight_expandingBeyondMaxSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 600, 600);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        PointF downPoint = new PointF(300, 300);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(100, 100, 500, 500); // Clamped to 400x400

        // User drags to (550, 550) -> deltaX=250, deltaY=250 -> rawWidth=450 > 400,
        // rawHeight=450 > 400
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 550f, 550f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_bottomRight_shrinkingBeyondMinSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 150, 150);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        PointF downPoint = new PointF(300, 300);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(100, 100, 200, 200); // Clamped to 100x100

        // User drags inward to (150, 150) -> deltaX=-150, deltaY=-150 -> rawWidth=50 < 100,
        // rawHeight=50 < 100
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 150f, 150f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_withinBounds_reportsNotViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 350, 350);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        PointF downPoint = new PointF(300, 300);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(100, 100, 350, 350); // 250x250

        // User drags to (350, 350) -> deltaX=50, deltaY=50 -> rawWidth=250,
        // rawHeight=250 (100 < 250 < 400)
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 350f, 350f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(false, ev);
    }

    @Test
    public void checkSizeConstraintViolation_topLeft_expandingBeyondMaxSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, -100, -100);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_LEFT | CTRL_TOP);

        PointF downPoint = new PointF(100, 100);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(0, 0, 400, 400); // Clamped to 400x400

        // User drags top-left outward to (-150, -150) -> deltaX=-250, deltaY=-250
        // rawWidth = 200 - (-250) = 450 > 400, rawHeight = 200 - (-250) = 450 > 400
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, -150f, -150f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_topLeft_shrinkingBeyondMinSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 250, 250);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_LEFT | CTRL_TOP);

        PointF downPoint = new PointF(100, 100);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(200, 200, 300, 300); // Clamped to 100x100

        // User drags top-left inward to (250, 250) -> deltaX=150, deltaY=150
        // rawWidth = 200 - 150 = 50 < 100, rawHeight = 200 - 150 = 50 < 100
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 250f, 250f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_topRight_expandingBeyondMaxSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 550, -150);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_TOP);

        PointF downPoint = new PointF(300, 100);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(100, 0, 500, 400); // Clamped to 400x400

        // User drags top-right outward to (550, -150) -> deltaX=250, deltaY=-250
        // rawWidth = 200 + 250 = 450 > 400, rawHeight = 200 - (-250) = 450 > 400
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 550f, -150f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_bottomLeft_expandingBeyondMaxSize_reportsViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, -150, 550);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_LEFT | CTRL_BOTTOM);

        PointF downPoint = new PointF(100, 300);
        Rect downBounds = new Rect(100, 100, 300, 300); // 200x200
        Rect resizeBounds = new Rect(0, 100, 400, 500); // Clamped to 400x400

        // User drags bottom-left outward to (-150, 550) -> deltaX=-250, deltaY=250
        // rawWidth = 200 - (-250) = 450 > 400, rawHeight = 200 + 250 = 450 > 400
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, -150f, 550f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(true, ev);
    }

    @Test
    public void checkSizeConstraintViolation_atMaxSize_movingInward_reportsNotViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 480, 480);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        PointF downPoint = new PointF(500, 500);
        Rect downBounds = new Rect(100, 100, 500, 500); // 400x400 (already at max size)
        Rect resizeBounds = new Rect(100, 100, 500, 500); // 400x400

        // Moving inward from max size -> rawWidth=380, rawHeight=380 (isExpanding is false)
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 480f, 480f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(false, ev);
    }

    @Test
    public void checkSizeConstraintViolation_atMinSize_movingOutward_reportsNotViolating() {
        MotionEvent ev = obtainMotionEvent(MotionEvent.ACTION_MOVE, 220, 220);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        PointF downPoint = new PointF(200, 200);
        Rect downBounds = new Rect(100, 100, 200, 200); // 100x100 (already at min size)
        Rect resizeBounds = new Rect(100, 100, 200, 200); // 100x100

        // Moving outward from min size -> rawWidth=120, rawHeight=120 (isShrinking is false)
        mPipDragToResizeHandler.checkSizeConstraintViolation(ev, 220f, 220f,
                downPoint, downBounds, resizeBounds, mMinSize, mMaxSize);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(false, ev);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PIP_NO_RESIZE_CURSOR)
    public void onDragCornerResize_flagEnabled_checksConstraintViolation() {
        when(mPipResizeGestureHandler.getAllowGesture()).thenReturn(true);
        when(mPipResizeGestureHandler.getThresholdCrossed()).thenReturn(true);
        when(mPipResizeGestureHandler.getCtrlType()).thenReturn(CTRL_RIGHT | CTRL_BOTTOM);

        MotionEvent evMove = obtainMotionEvent(MotionEvent.ACTION_MOVE, 600, 600);
        mDownPoint.set(300, 300);
        mDownBounds.set(INITIAL_BOUNDS);

        mPipDragToResizeHandler.onDragCornerResize(evMove, mLastResizeBounds, mDownPoint,
                mDownBounds, mMinSize, mMaxSize, mTouchSlop);

        verify(mPipResizeGestureHandler).onSizeConstraintViolationChanged(eq(true), eq(evMove));
    }
}
