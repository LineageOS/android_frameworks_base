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

package com.android.server.dreams;

import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

import android.app.ActivityManager;
import android.app.DreamManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Integration tests for DreamService
 */
@RunWith(AndroidJUnit4.class)
public class DreamServiceIntegrationTest {
    private static final String DREAM_SERVICE_COMPONENT =
            "com.android.frameworks.dreamservicetests/"
                    + "com.android.server.dreams.TestDreamService";
    private static final String DREAM_ACTIVITY_CLASS = "android.service.dreams.DreamActivity";

    private Context mContext;
    private DreamManager mDreamManager;
    private ActivityManager mActivityManager;
    private boolean mDefaultDreamServiceEnabled;
    private ComponentName mDefaultDreamComponent;
    private boolean mSetupComplete = false;

    @Before
    public void setUp() throws Exception {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mDreamManager = mContext.getSystemService(DreamManager.class);
        mActivityManager = mContext.getSystemService(ActivityManager.class);

        assumeTrue("Dreams are not supported on this device", mDreamManager.areDreamsSupported());

        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);

        mDefaultDreamServiceEnabled = mDreamManager.isScreensaverEnabled();
        String setting = Settings.Secure.getString(mContext.getContentResolver(),
                Settings.Secure.SCREENSAVER_COMPONENTS);
        mDefaultDreamComponent = (setting != null && !setting.isEmpty())
                ? ComponentName.unflattenFromString(setting.split(",")[0]) : null;

        if (!mDefaultDreamServiceEnabled) {
            mDreamManager.setScreensaverEnabled(true);
        }

        mDreamManager.stopDream();
        waitForDreamStopped(5000);
        mSetupComplete = true;
        clearInputState();
    }

    @After
    public void tearDown() {
        if (mSetupComplete) {
            TestDreamService.setInteractiveStatic(false);
            mDreamManager.stopDream();
            waitForDreamStopped(5000);

            mDreamManager.setActiveDream(mDefaultDreamComponent);
            mDreamManager.setScreensaverEnabled(mDefaultDreamServiceEnabled);
        }
    }

    @Test
    public void testDreamStarts() {
        assumeFalse(mContext.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_AUTOMOTIVE));

        startDreamAndWaitForResumed();

        assertTrue("Dream should be dreaming", mDreamManager.isDreaming());
    }

    @Test
    public void testMouseMovement_whenFeatureEnabled_dismissesInteractiveDream() throws Exception {
        assumeDismissInteractiveDreamOnMouseMove();
        TestDreamService.setInteractiveStatic(true);
        startDreamAndWaitForResumed();

        // Inject mouse events to dismiss the interactive dream.
        DisplayMetrics displayMetrics = mContext.getResources().getDisplayMetrics();
        float cx = displayMetrics.widthPixels / 2f;
        float cy = displayMetrics.heightPixels / 2f;
        injectMouseGesture(cx, cy, MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE,
                MotionEvent.ACTION_HOVER_EXIT, "HOVER");

        // Verify that the dream stopped.
        boolean stopped = waitForDreamStopped(5000);
        assertTrue("Dream should have stopped on mouse movement", stopped);
    }

    @Test
    public void testMouseDrag_whenFeatureEnabled_dismissesInteractiveDream() throws Exception {
        assumeDismissInteractiveDreamOnMouseMove();
        TestDreamService.setInteractiveStatic(true);
        startDreamAndWaitForResumed();

        // Inject mouse drag events to dismiss the interactive dream.
        DisplayMetrics displayMetrics = mContext.getResources().getDisplayMetrics();
        float cx = displayMetrics.widthPixels / 2f;
        float cy = displayMetrics.heightPixels / 2f;
        injectMouseGesture(cx, cy, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP, "ACTION");

        boolean stopped = waitForDreamStopped(5000);
        assertTrue("Dream should have stopped on mouse drag", stopped);
    }

    @Test
    public void testKeyPress_whenFeatureEnabled_dismissesInteractiveDream() throws Exception {
        assumeDismissInteractiveDreamOnKey();
        TestDreamService.setInteractiveStatic(true);
        startDreamAndWaitForResumed();

        injectKeyPress(KeyEvent.KEYCODE_A);

        boolean stopped = waitForDreamStopped(5000);
        assertTrue("Dream should have stopped on key press", stopped);
    }

    private boolean waitForActivityResumed(ComponentName targetActivity, long timeoutMs) {
        long startTime = SystemClock.elapsedRealtime();
        while (SystemClock.elapsedRealtime() - startTime < timeoutMs) {
            List<ActivityManager.RunningTaskInfo> tasks = mActivityManager.getRunningTasks(1);
            if (!tasks.isEmpty()) {
                ComponentName topActivity = tasks.get(0).topActivity;
                if (targetActivity.equals(topActivity)) {
                    return true;
                }
            }
            SystemClock.sleep(500);
        }
        return false;
    }

    private void waitActiveDream(ComponentName expectedDream, long timeoutMs) {
        long startTime = SystemClock.elapsedRealtime();
        while (SystemClock.elapsedRealtime() - startTime < timeoutMs) {
            String setting = Settings.Secure.getString(mContext.getContentResolver(),
                    Settings.Secure.SCREENSAVER_COMPONENTS);
            if (setting != null) {
                String[] components = setting.split(",");
                if (components.length > 0) {
                    ComponentName activeDream = ComponentName.unflattenFromString(components[0]);
                    if (expectedDream.equals(activeDream)) {
                        return;
                    }
                }
            }
            SystemClock.sleep(200);
        }
        throw new AssertionError(
                "Timed out waiting for active dream to propagate: " + expectedDream);
    }

    private void startDreamAndWaitForResumed() {
        final ComponentName dreamService =
                ComponentName.unflattenFromString(DREAM_SERVICE_COMPONENT);
        mDreamManager.setActiveDream(dreamService);
        waitActiveDream(dreamService, 5000);

        mDreamManager.startDream();

        final ComponentName dreamActivity = new ComponentName(
                dreamService.getPackageName(), DREAM_ACTIVITY_CLASS);
        boolean activityResumed = waitForActivityResumed(dreamActivity, 15000);
        assertTrue("Dream activity should be resumed", activityResumed);

        // Wait for the dream to be idle and sync input transactions.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        InstrumentationRegistry.getInstrumentation().getUiAutomation().syncInputTransactions();
    }

    private boolean waitForDreamStopped(long timeoutMs) {
        long startTime = SystemClock.elapsedRealtime();
        while (SystemClock.elapsedRealtime() - startTime < timeoutMs) {
            if (!mDreamManager.isDreaming()) {
                return true;
            }
            SystemClock.sleep(200);
        }
        return false;
    }

    private void assumeDismissInteractiveDreamOnMouseMove() {
        final int resId = mContext.getResources().getIdentifier(
                "config_dismissInteractiveDreamOnMouseMove", "bool", "android");
        assumeTrue("Feature config_dismissInteractiveDreamOnMouseMove not enabled",
                resId > 0 && mContext.getResources().getBoolean(resId));
    }

    private void assumeDismissInteractiveDreamOnKey() {
        final int resId = mContext.getResources().getIdentifier(
                "config_dismissInteractiveDreamOnKey", "bool", "android");
        assumeTrue("Feature config_dismissInteractiveDreamOnKey not enabled",
                resId > 0 && mContext.getResources().getBoolean(resId));
    }

    private void clearInputState() {
        final long time = SystemClock.uptimeMillis();

        // Clear mouse hover
        final MotionEvent eventHoverExit = MotionEvent.obtain(time, time,
                MotionEvent.ACTION_HOVER_EXIT, 0, 0, 0);
        eventHoverExit.setSource(InputDevice.SOURCE_MOUSE);
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .injectInputEvent(eventHoverExit, true);

        // Clear mouse click/drag if stuck
        final MotionEvent eventMouseUp = MotionEvent.obtain(time, time,
                MotionEvent.ACTION_UP, 0, 0, 0);
        eventMouseUp.setSource(InputDevice.SOURCE_MOUSE);
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .injectInputEvent(eventMouseUp, true);

        // Clear finger touch if stuck
        final MotionEvent eventTouchUp = MotionEvent.obtain(time, time,
                MotionEvent.ACTION_UP, 0, 0, 0);
        eventTouchUp.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .injectInputEvent(eventTouchUp, true);

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        InstrumentationRegistry.getInstrumentation().getUiAutomation().syncInputTransactions();
    }

    private void injectMouseGesture(float cx, float cy, int startAction, int moveAction,
            int endAction, String actionPrefix) {
        long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;

        assertTrue("Failed to inject " + actionPrefix + "_START",
                InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                        obtainMouseEvent(startAction, cx, cy, downTime, eventTime), true));

        for (int i = 0; i < 5; i++) {
            eventTime += 20;
            assertTrue("Failed to inject " + actionPrefix + "_MOVE " + i,
                    InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                            obtainMouseEvent(moveAction, cx + 5 * (i + 1), cy + 5 * (i + 1),
                                    downTime, eventTime), true));
        }

        eventTime += 20;
        assertTrue("Failed to inject " + actionPrefix + "_END",
                InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                        obtainMouseEvent(endAction, cx + 25, cy + 25, downTime, eventTime), true));
    }

    private void injectKeyPress(int keyCode) {
        long downTime = SystemClock.uptimeMillis();
        long eventTime = downTime;

        KeyEvent downEvent = new KeyEvent(downTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0);
        assertTrue("Failed to inject KEY_DOWN",
                InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                        downEvent, true));

        eventTime += 20;
        KeyEvent upEvent = new KeyEvent(downTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0);
        assertTrue("Failed to inject KEY_UP",
                InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                        upEvent, true));
    }

    private static MotionEvent obtainMouseEvent(int action, float x, float y, long downTime,
            long eventTime) {
        MotionEvent.PointerCoords[] pointerCoords = new MotionEvent.PointerCoords[1];
        pointerCoords[0] = new MotionEvent.PointerCoords();
        pointerCoords[0].x = x;
        pointerCoords[0].y = y;
        MotionEvent.PointerProperties[] pp = new MotionEvent.PointerProperties[1];
        pp[0] = new MotionEvent.PointerProperties();
        pp[0].id = 0;
        pp[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        int buttonState = 0;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            buttonState = MotionEvent.BUTTON_PRIMARY;
        }
        return MotionEvent.obtain(downTime, eventTime, action, 1, pp,
                pointerCoords, 0, buttonState, 0, 0, 0, 0, InputDevice.SOURCE_MOUSE, 0);
    }
}
