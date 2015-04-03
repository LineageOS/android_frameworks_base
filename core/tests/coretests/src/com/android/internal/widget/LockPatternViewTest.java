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

package com.android.internal.widget;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.InstrumentationRegistry;
import androidx.test.annotation.UiThreadTest;
import androidx.test.filters.SmallTest;
import androidx.test.rule.UiThreadTestRule;

import com.google.android.collect.Lists;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(Parameterized.class)
@SmallTest
public class LockPatternViewTest {

    @Rule
    public UiThreadTestRule uiThreadTestRule = new UiThreadTestRule();

    private final int mViewSize;
    private final float mDefaultError;
    private final float mDot1x;
    private final float mDot1y;
    private final float mDot2x;
    private final float mDot2y;
    private final float mDot3x;
    private final float mDot3y;
    private final float mDot5x;
    private final float mDot5y;
    private final float mDot7x;
    private final float mDot7y;
    private final float mDot9x;
    private final float mDot9y;

    private Context mContext;
    private LockPatternView mLockPatternView;
    @Mock
    private LockPatternView.OnPatternListener mPatternListener;
    @Captor
    private ArgumentCaptor<List<LockPatternView.Cell>> mCellsArgumentCaptor;

    public LockPatternViewTest(int viewSize) {
        mViewSize = viewSize;
        float cellSize = viewSize / 3f;
        mDefaultError = cellSize * 0.2f;
        mDot1x = cellSize / 2f;
        mDot1y = cellSize / 2f;
        mDot2x = cellSize + mDot1x;
        mDot2y = mDot1y;
        mDot3x = cellSize + mDot2x;
        mDot3y = mDot1y;
        // dot4 is skipped as redundant
        mDot5x = cellSize + mDot1x;
        mDot5y = cellSize + mDot1y;
        // dot6 is skipped as redundant
        mDot7x = mDot1x;
        mDot7y = cellSize * 2 + mDot1y;
        // dot8 is skipped as redundant
        mDot9x = cellSize * 2 + mDot7x;
        mDot9y = mDot7y;
    }

    @Parameterized.Parameters
    public static Collection primeNumbers() {
        return Arrays.asList(192, 512, 768, 1024);
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mContext = InstrumentationRegistry.getContext();
        mLockPatternView = new LockPatternView(mContext, null);
        int heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(mViewSize,
                View.MeasureSpec.EXACTLY);
        int widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(mViewSize,
                View.MeasureSpec.EXACTLY);
        mLockPatternView.measure(widthMeasureSpec, heightMeasureSpec);
        mLockPatternView.layout(0, 0, mLockPatternView.getMeasuredWidth(),
                mLockPatternView.getMeasuredHeight());
    }

    @UiThreadTest
    @Test
    public void downStartsPattern() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, mDot1x, mDot1y, 1));
        verify(mPatternListener).onPatternStart(any());
    }

    @UiThreadTest
    @Test
    public void up_completesPattern() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, mDot1x, mDot1y, 1));
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, mDot1x, mDot1y, 1));
        verify(mPatternListener).onPatternDetected(any(), any(),
                LockPatternUtils.PATTERN_SIZE_DEFAULT);
    }

    @UiThreadTest
    @Test
    public void moveToDot_hitsDot() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, mDot1x, mDot1y, 1));
        verify(mPatternListener).onPatternStart(any());
    }

    @UiThreadTest
    @Test
    public void moveOutside_doesNotHitsDot() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, 2f, 2f, 1));
        verify(mPatternListener, never()).onPatternStart(any());
    }

    @UiThreadTest
    @Test
    public void moveAlongTwoDots_hitsTwo() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        makeMove(mDot1x, mDot1y, mDot2x, mDot2y, 6);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 3, MotionEvent.ACTION_UP, mDot2x, mDot2y, 1));

        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(), any(),
                LockPatternUtils.PATTERN_SIZE_DEFAULT);
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        assertThat(patternCells, hasSize(2));
        assertThat(patternCells,
                contains(LockPatternView.Cell.of(0, 0), LockPatternView.Cell.of(0, 1)));
    }

    @UiThreadTest
    @Test
    public void moveAlongTwoDotsDiagonally_hitsTwo() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        makeMove(mDot1x, mDot1y, mDot5x, mDot5y, 6);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 3, MotionEvent.ACTION_UP, mDot5x, mDot5y, 1));

        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(), any(),
                LockPatternUtils.PATTERN_SIZE_DEFAULT);
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        assertThat(patternCells, hasSize(2));
        assertThat(patternCells,
                contains(LockPatternView.Cell.of(0, 0), LockPatternView.Cell.of(1, 1)));
    }

    @UiThreadTest
    @Test
    public void moveAlongZPattern_hitsDots() {
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        makeMove(mDot1x, mDot1y, mDot3x + mDefaultError, mDot3y, 10);
        makeMove(mDot3x - mDefaultError, mDot3y, mDot7x, mDot7y, 10);
        makeMove(mDot7x, mDot7y - mDefaultError, mDot9x, mDot9y - mDefaultError, 10);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, mViewSize - mDefaultError,
                        mViewSize - mDefaultError, 1));

        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(), any(),
                LockPatternUtils.PATTERN_SIZE_DEFAULT);
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        assertThat(patternCells, hasSize(7));
        assertThat(patternCells,
                contains(LockPatternView.Cell.of(0, 0),
                        LockPatternView.Cell.of(0, 1),
                        LockPatternView.Cell.of(0, 2),
                        LockPatternView.Cell.of(1, 1),
                        LockPatternView.Cell.of(2, 0),
                        LockPatternView.Cell.of(2, 1),
                        LockPatternView.Cell.of(2, 2)));
    }

    private void makeMove(float xFrom, float yFrom, float xTo, float yTo, int numberOfSteps) {
        for (int i = 0; i < numberOfSteps; i++) {
            float progress = i / (numberOfSteps - 1f);
            float rest = 1f - progress;
            mLockPatternView.onTouchEvent(
                    MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE,
                            /* x= */ xFrom * rest + xTo * progress,
                            /* y= */ yFrom * rest + yTo * progress,
                            1));
        }
    }

    @UiThreadTest
    @Test
    public void switchToClickModeAndClear() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);
        assertThat(mLockPatternView.getInputMode(), is(LockPatternView.InputMode.Swipe));
        mouseClick(mLockPatternView, mDot1x, mDot1y);
        assertThat(mLockPatternView.getInputMode(), is(LockPatternView.InputMode.Click));
        verify(mPatternListener).onPatternCleared();
    }

    @UiThreadTest
    @Test
    public void switchToSwipeModeAndClear() {
        mLockPatternView.setClickInputSupported(true);
        mouseClick(mLockPatternView, mDot1x, mDot1y);
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        assertThat(mLockPatternView.getInputMode(), is(LockPatternView.InputMode.Swipe));
        // One call from switchInputMode, another from handleActionDown
        verify(mPatternListener, times(2)).onPatternCleared();
    }

    @UiThreadTest
    @Test
    public void dontSwitchToSwipeModeForValidPattern() {
        mLockPatternView.setClickInputSupported(true);
        mouseClick(mLockPatternView, mDot1x, mDot1y);
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.setPattern(LockPatternView.DisplayMode.Correct,
                    Collections.unmodifiableList(Lists.newArrayList(
                LockPatternView.Cell.of(0, 0),
                LockPatternView.Cell.of(0, 1),
                LockPatternView.Cell.of(1, 1),
                LockPatternView.Cell.of(2, 1)
        )));
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        assertThat(mLockPatternView.getInputMode(), is(LockPatternView.InputMode.Click));
        verify(mPatternListener, never()).onPatternCleared();
    }

    @UiThreadTest
    @Test
    public void clickFromCornerToCornerIncludesCenterOfEdgeAndNotifies() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);
        mouseClick(mLockPatternView, mDot1x, mDot1y);
        mouseClick(mLockPatternView, mDot3x, mDot3y);
        verify(mPatternListener, times(2)).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        assertThat(patternCells, hasSize(3));
        assertThat(patternCells, contains(
                LockPatternView.Cell.of(0, 0),
                LockPatternView.Cell.of(0, 1),
                LockPatternView.Cell.of(0, 2)));
        verify(mPatternListener, times(3)).onPatternCellAdded(any(),
                eq(LockPatternView.InputMode.Click));
    }

    @UiThreadTest
    @Test
    public void swipeOverInvalidClickPattern() {
        mLockPatternView.setClickInputSupported(true);
        mouseClick(mLockPatternView, mDot1x, mDot1y);
        mouseClick(mLockPatternView, mDot3x, mDot3y);
        mouseClick(mLockPatternView, mDot7x, mDot7y);
        mouseClick(mLockPatternView, mDot9x, mDot9y);
        mLockPatternView.setDisplayMode(LockPatternView.DisplayMode.Wrong);
        mLockPatternView.onTouchEvent(
                MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 1f, 1f, 1));
        assertThat(mLockPatternView.getInputMode(), is(LockPatternView.InputMode.Swipe));
    }

    @UiThreadTest
    @Test
    public void keyboardNavigation_movesFocusAndSelectsFocusedCell() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.requestFocus();

        // 1. Initially focus should be on (0,0) index 0.
        // Press TAB once to show focus if it was hidden, or move to next.
        // The first tab usually just makes the focus visible at the current (first) position.
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_TAB, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_TAB));

        // 2. Press TAB again to move from (0,0) to (0,1) index 1.
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_TAB, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_TAB));

        // 3. Press ENTER to select the currently focused cell (should be (0,1)).
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_ENTER));

        verify(mPatternListener).onPatternStart(eq(LockPatternView.InputMode.Click));
        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        assertThat(mCellsArgumentCaptor.getValue(), contains(LockPatternView.Cell.of(0, 1)));
    }

    @UiThreadTest
    @Test
    public void numericKeys_selectsCells() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);

        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_1, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_1));
        verify(mPatternListener).onPatternStart(eq(LockPatternView.InputMode.Click));
        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        assertThat(mCellsArgumentCaptor.getValue(), contains(LockPatternView.Cell.of(0, 0)));

        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_5, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_5));
        verify(mPatternListener, times(2)).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        assertThat(mCellsArgumentCaptor.getValue(),
                contains(LockPatternView.Cell.of(0, 0), LockPatternView.Cell.of(1, 1)));
    }

    @UiThreadTest
    @Test
    public void clickMode_clickAlreadySelectedCell_isIgnored() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);

        mouseClick(mLockPatternView, mDot1x, mDot1y); // (0,0)
        mouseClick(mLockPatternView, mDot2x, mDot2y); // (0,1)
        mouseClick(mLockPatternView, mDot1x, mDot1y); // (0,0) again

        verify(mPatternListener, times(2)).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        assertThat(patternCells, contains(
                LockPatternView.Cell.of(0, 0),
                LockPatternView.Cell.of(0, 1)));
    }

    @UiThreadTest
    @Test
    public void accessibility_virtualView_clickAction() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);

        android.view.accessibility.AccessibilityNodeProvider provider =
                mLockPatternView.getAccessibilityNodeProvider();
        assertThat(provider, is(org.hamcrest.Matchers.notNullValue()));

        int cell00Id = 1;
        provider.performAction(cell00Id,
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null);

        verify(mPatternListener).onPatternStart(eq(LockPatternView.InputMode.Click));
    }

    @UiThreadTest
    @Test
    public void accessibility_virtualView_announcements() {
        mLockPatternView.setClickInputSupported(true);
        android.view.accessibility.AccessibilityNodeProvider provider =
                mLockPatternView.getAccessibilityNodeProvider();

        int cell00Id = 1;

        // 1. Unselected cell announcement
        android.view.accessibility.AccessibilityNodeInfo nodeUnselected =
                provider.createAccessibilityNodeInfo(cell00Id);
        int unselectedResId = mContext.getResources().getIdentifier(
                "lockscreen_access_pattern_cell_verbose", "string", "android");
        String expectedUnselectedText = mContext.getResources().getString(
                unselectedResId, String.valueOf(cell00Id));
        assertThat(nodeUnselected.getText().toString().trim(), is(expectedUnselectedText.trim()));

        // 2. Selected cell announcement
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_1, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_1)); // Select (0,0)

        android.view.accessibility.AccessibilityNodeInfo nodeSelected =
                provider.createAccessibilityNodeInfo(cell00Id);
        int selectedResId = mContext.getResources().getIdentifier(
                "lockscreen_access_pattern_cell_added_verbose", "string", "android");
        String expectedSelectedText = mContext.getResources().getString(
                selectedResId, String.valueOf(cell00Id));
        assertThat(nodeSelected.getText().toString().trim(), is(expectedSelectedText.trim()));
    }

    @UiThreadTest
    @Test
    public void dpadNavigation_movesFocus() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.requestFocus();

        // 1. Show focus (initially at (0,0) index 0)
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT));

        // 2. Move right to (0,1) index 1
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT));

        // 3. Move down to (1,1) index 4
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_DOWN));

        mLockPatternView.setOnPatternListener(mPatternListener);
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_ENTER));
        verify(mPatternListener).onPatternStart(eq(LockPatternView.InputMode.Click));
        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        assertThat(mCellsArgumentCaptor.getValue(), contains(LockPatternView.Cell.of(1, 1)));
    }

    @UiThreadTest
    @Test
    public void dpadNavigation_skipsSelectedCells() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);

        // Select (0,1) index 1
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_2, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_2));

        mLockPatternView.requestFocus();
        // Show focus at (0,0) index 0
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT));

        // Move right from (0,0). Since (0,1) is selected, it should skip to (0,2) index 2.
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT));

        // Select current focused cell (should be (0,2))
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_ENTER));

        verify(mPatternListener, times(2)).onPatternDetected(mCellsArgumentCaptor.capture(),
                any());
        List<LockPatternView.Cell> patternCells = mCellsArgumentCaptor.getValue();
        // Pattern should be (0,1) then (0,2)
        assertThat(patternCells, contains(
                LockPatternView.Cell.of(0, 1),
                LockPatternView.Cell.of(0, 2)));
    }

    @UiThreadTest
    @Test
    public void focusBackward_focusesLastCell() {
        mLockPatternView.setClickInputSupported(true);
        mLockPatternView.setOnPatternListener(mPatternListener);

        // Simulate focusing backward (e.g. Shift+Tab from a view after this one)
        mLockPatternView.requestFocus(View.FOCUS_BACKWARD);

        // Press ENTER to select focused cell
        mLockPatternView.onKeyDown(KeyEvent.KEYCODE_ENTER, new KeyEvent(KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_ENTER));

        verify(mPatternListener).onPatternStart(eq(LockPatternView.InputMode.Click));
        verify(mPatternListener).onPatternDetected(mCellsArgumentCaptor.capture(),
                eq(LockPatternView.InputMode.Click));
        assertThat(mCellsArgumentCaptor.getValue(), contains(LockPatternView.Cell.of(2, 2)));
    }

    private void mouseClick(View view, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 1);
        event.setSource(InputDevice.SOURCE_MOUSE);
        view.onTouchEvent(event);
        event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, y, 1);
        event.setSource(InputDevice.SOURCE_MOUSE);
        view.onTouchEvent(event);
    }
}
