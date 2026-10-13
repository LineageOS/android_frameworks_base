/*
 * Copyright 2023 The Android Open Source Project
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

import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.UiAutomation;
import android.compat.Compatibility.ChangeConfig;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteCallback;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.window.TaskFragmentCreationParams;
import android.window.TaskFragmentOrganizer;
import android.window.WindowContainerTransaction;
import android.window.WindowInfosListenerForTest;
import android.window.WindowInfosListenerForTest.DisplayInfo;
import android.window.WindowInfosListenerForTest.WindowInfo;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.FlakyTest;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.compat.CompatibilityChangeConfig;
import com.android.internal.compat.IPlatformCompat;
import com.android.window.flags.Flags;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.junit.runners.model.Statement;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Internal variant of {@link android.server.wm.window.ActivityRecordInputSinkTests}.
 */
@MediumTest
@RunWith(AndroidJUnit4.class)
public class ActivityRecordInputSinkTests {
    private static final String OVERLAY_APP_PKG = "com.android.server.wm.overlay_app";
    private static final String OVERLAY_ACTIVITY = OVERLAY_APP_PKG + "/.OverlayApp";
    private static final String KEY_DISABLE_INPUT_SINK = "disableInputSink";
    private static final String KEY_TOKEN_RECEIVER = "tokenReceiver";
    private static final String KEY_ACTIVITY_TOKEN = "activityToken";

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    // PlatformCompatChangeRule only applies @EnableCompatChanges / @DisableCompatChanges to the
    // instrumentation target package (com.android.frameworks.wmtests). Override it to also apply
    // the compat config to OVERLAY_APP_PKG, since ActivityRecordInputSink checks
    // ENABLE_OVERLAY_TOUCH_PASS_THROUGH_OPT_IN_ENFORCEMENT against OverlayApp's UID when
    // OverlayApp is the sourceRecord below the TaskFragment.
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule() {
        @Override
        protected Statement createStatementForConfig(Statement statement, ChangeConfig config) {
            return super.createStatementForConfig(new Statement() {
                @Override
                public void evaluate() throws Throwable {
                    IPlatformCompat platformCompat = IPlatformCompat.Stub.asInterface(
                            ServiceManager.getService(Context.PLATFORM_COMPAT_SERVICE));
                    platformCompat.setOverridesForTest(
                            new CompatibilityChangeConfig(config), OVERLAY_APP_PKG);
                    try {
                        statement.evaluate();
                    } finally {
                        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                                .adoptShellPermissionIdentity();
                        platformCompat.clearOverridesForTest(OVERLAY_APP_PKG);
                    }
                }
            }, config);
        }
    };

    @Rule
    public final ActivityScenarioRule<TestActivity> mActivityRule =
            new ActivityScenarioRule<>(TestActivity.class);

    private UiAutomation mUiAutomation;

    @Before
    public void setUp() {
        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    }

    @After
    public void tearDown() {
        ActivityManager am =
                InstrumentationRegistry.getInstrumentation().getContext().getSystemService(
                        ActivityManager.class);
        mUiAutomation.adoptShellPermissionIdentity();
        try {
            am.forceStopPackage(OVERLAY_APP_PKG);
        } finally {
            mUiAutomation.dropShellPermissionIdentity();
        }
    }

    @Test
    public void testSimpleButtonPress() {
        injectTapOnButton();

        mActivityRule.getScenario().onActivity(a -> {
            assertEquals(1, a.mNumClicked);
        });
    }

    @Test
    public void testSimpleButtonPress_withOverlay() throws InterruptedException {
        startOverlayApp(false);
        waitForOverlayApp();

        injectTapOnButton();

        mActivityRule.getScenario().onActivity(a -> {
            assertEquals(0, a.mNumClicked);
        });
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ALLOW_DISABLE_ACTIVITY_RECORD_INPUT_SINK)
    @FlakyTest(bugId = 419786630)
    public void testSimpleButtonPress_withOverlayDisableInputSink() throws InterruptedException {
        startOverlayApp(true);
        waitForOverlayApp();

        injectTapOnButton();

        mActivityRule.getScenario().onActivity(a -> {
            assertEquals(1, a.mNumClicked);
        });
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ALLOW_DISABLE_ACTIVITY_RECORD_INPUT_SINK)
    public void testSimpleButtonPress_withOverlayDisableInputSink_flagDisabled()
            throws InterruptedException {
        startOverlayApp(true);
        waitForOverlayApp();

        injectTapOnButton();

        mActivityRule.getScenario().onActivity(a -> {
            assertEquals(0, a.mNumClicked);
        });
    }

    @Test
    @EnableCompatChanges(
            {ActivityRecordInputSink.ENABLE_OVERLAY_TOUCH_PASS_THROUGH_OPT_IN_ENFORCEMENT})
    public void testTouchPassthrough_TaskFragmentSameUid() throws InterruptedException {
        // Same UID: No InputSink created, touch should pass through (1 click)
        runTaskFragmentTouchTest(/* differentUid= */ false, /* expectedClicks= */ 1);
    }

    @Test
    @EnableCompatChanges(
            {ActivityRecordInputSink.ENABLE_OVERLAY_TOUCH_PASS_THROUGH_OPT_IN_ENFORCEMENT})
    public void testTouchPassthrough_TaskFragmentDifferentUid_enableCompatChanges()
            throws InterruptedException {
        // Different UID: InputSink created, touch should be blocked (0 clicks)
        runTaskFragmentTouchTest(/* differentUid= */ true, /* expectedClicks= */ 0);
    }

    @Test
    @DisableCompatChanges(
            {ActivityRecordInputSink.ENABLE_OVERLAY_TOUCH_PASS_THROUGH_OPT_IN_ENFORCEMENT})
    public void testTouchPassthrough_TaskFragmentDifferentUid_disableCompatChanges()
            throws InterruptedException {
        // Different UID, but compat change disabled: No InputSink created, touch should pass
        // through (1 click)
        runTaskFragmentTouchTest(/* differentUid= */ true, /* expectedClicks= */ 1);
    }

    private void runTaskFragmentTouchTest(boolean differentUid, int expectedClicks)
            throws InterruptedException {
        TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        mUiAutomation.adoptShellPermissionIdentity();

        try {
            organizer.registerOrganizer();

            // For the different-UID case, launch OverlayApp (UID_B) in the same Task above the
            // root TestActivity (UID_A) with touch pass-through opted in, so it sits as a
            // non-embedded activity below the TaskFragment (UID_A).
            final IBinder overlayToken =
                    differentUid ? startOverlayAppInSameTaskWithPassThrough() : null;

            mActivityRule.getScenario().onActivity(activity -> {
                IBinder fragmentToken = new Binder();
                WindowContainerTransaction wct = new WindowContainerTransaction();

                Rect buttonBounds = new Rect();
                activity.mButton.getBoundsOnScreen(buttonBounds);

                // Create a multi-window TaskFragment that covers the left half of the button area
                wct.createTaskFragment(new TaskFragmentCreationParams.Builder(
                        organizer.getOrganizerToken(),
                        fragmentToken,
                        activity.getActivityToken())
                        .setInitialRelativeBounds(new Rect(0, 0,
                                buttonBounds.centerX(),
                                buttonBounds.bottom))
                        .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                        .build());

                // Start an embedded TestActivity inside the TaskFragment. When OverlayApp is
                // present, use its token as the caller so OverlayApp is checked as the sourceRecord
                // for ENABLE_OVERLAY_TOUCH_PASS_THROUGH_OPT_IN_ENFORCEMENT.
                Intent tfIntent = new Intent(
                        InstrumentationRegistry.getInstrumentation().getContext(),
                        TestActivity.class);
                IBinder callerToken =
                        overlayToken != null ? overlayToken : activity.getActivityToken();
                wct.startActivityInTaskFragment(fragmentToken, callerToken,
                        tfIntent, /* activityOptions= */ null);

                organizer.applyTransaction(
                        wct, TaskFragmentOrganizer.TASK_FRAGMENT_TRANSIT_OPEN, false);
            });

            // When touches should be blocked (expectedClicks == 0), wait for OverlayApp's
            // ActivityRecordInputSink to become touchable after the transition finishes;
            // otherwise wait for the embedded TestActivity in the TaskFragment to become visible.
            waitForInputSinkReady(/* waitForTouchableOverlaySink= */ expectedClicks == 0);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            // Tap on the area that is not covered by the TaskFragment
            injectTapOnButtonAtPosition(0.75f, 0.5f);

            mActivityRule.getScenario().onActivity(a -> {
                assertEquals("Click count mismatch for UID test", expectedClicks, a.mNumClicked);
            });

        } finally {
            organizer.unregisterOrganizer();
            mUiAutomation.dropShellPermissionIdentity();
        }
    }

    /**
     * Launches {@code OverlayApp} from the root {@link TestActivity} so it is placed in the same
     * {@code Task} above {@link TestActivity}, and returns {@code OverlayApp}'s activity token.
     */
    private IBinder startOverlayAppInSameTaskWithPassThrough() throws InterruptedException {
        final CountDownLatch tokenLatch = new CountDownLatch(1);
        final IBinder[] tokenHolder = new IBinder[1];
        // Use a RemoteCallback to receive OverlayApp's activity token across processes.
        RemoteCallback receiver = new RemoteCallback(result -> {
            tokenHolder[0] = result.getBinder(KEY_ACTIVITY_TOKEN);
            tokenLatch.countDown();
        });
        mActivityRule.getScenario().onActivity(activity -> {
            Intent overlayIntent = new Intent();
            overlayIntent.setComponent(ComponentName.unflattenFromString(OVERLAY_ACTIVITY));
            overlayIntent.putExtra(KEY_TOKEN_RECEIVER, receiver);
            // Opt in to touch pass-through so OverlayApp's bottom input sink allows touches to
            // pass through to the root TestActivity below it.
            ActivityOptions options = ActivityOptions.makeBasic();
            options.setAllowPassThroughOnTouchOutside(true);
            // Start from the root TestActivity (without FLAG_ACTIVITY_NEW_TASK) so OverlayApp
            // launches into the same Task.
            activity.startActivity(overlayIntent, options.toBundle());
        });
        assertTrue("Timed out waiting for OverlayApp activity token",
                tokenLatch.await(5, TimeUnit.SECONDS));
        waitForOverlayApp();
        return tokenHolder[0];
    }

    private void startOverlayApp(boolean disableInputSink) {
        String launchCommand = "am start -n " + OVERLAY_ACTIVITY;
        if (disableInputSink) {
            launchCommand += " --ez " + KEY_DISABLE_INPUT_SINK + " true";
        }

        mUiAutomation.adoptShellPermissionIdentity();
        try {
            mUiAutomation.executeShellCommand(launchCommand);
        } finally {
            mUiAutomation.dropShellPermissionIdentity();
        }
    }

    private void waitForOverlayApp() throws InterruptedException {
        final var listenerHost = new WindowInfosListenerForTest();
        final var latch = new CountDownLatch(1);
        final BiConsumer<List<WindowInfo>, List<DisplayInfo>> listener =
            (windowInfos, displayInfos) -> {
                final boolean inputSinkReady = windowInfos.stream().anyMatch(
                    info -> info.isVisible
                        && info.name.contains("ActivityRecordInputSink " + OVERLAY_ACTIVITY));
                if (inputSinkReady) {
                    latch.countDown();
                }
            };

        listenerHost.addWindowInfosListener(listener);
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } finally {
            listenerHost.removeWindowInfosListener(listener);
        }
    }

    private void waitForInputSinkReady(boolean waitForTouchableOverlaySink)
            throws InterruptedException {
        final var listenerHost = new WindowInfosListenerForTest();
        final var latch = new CountDownLatch(1);
        final BiConsumer<List<WindowInfo>, List<DisplayInfo>> listener =
                (windowInfos, displayInfos) -> {
                    final boolean ready;
                    if (waitForTouchableOverlaySink) {
                        ready = windowInfos.stream().anyMatch(
                                info -> info.isVisible && info.isTouchable
                                        && info.name.contains(
                                        "ActivityRecordInputSink " + OVERLAY_ACTIVITY));
                    } else {
                        ready = windowInfos.stream().filter(
                                info -> info.isVisible
                                        && info.name.contains("ActivityRecordInputSink")
                                        && info.name.contains(
                                        TestActivity.class.getSimpleName())).count() >= 2;
                    }
                    if (ready) {
                        latch.countDown();
                    }
                };

        listenerHost.addWindowInfosListener(listener);
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } finally {
            listenerHost.removeWindowInfosListener(listener);
        }
    }

    private void injectTapOnButton() {
        injectTapOnButtonAtPosition(0.5f, 0.5f);
    }

    /**
     * Injects a tap event on the button at a specific relative position.
     *
     * The tap coordinates are calculated as a fraction of the button's dimensions
     * relative to its top-left corner. For example:
     * - (0.0f, 0.0f) taps the top-left corner.
     * - (0.5f, 0.5f) taps the exact center.
     * - (1.0f, 1.0f) taps the bottom-right corner.
     *
     * @param xOffsetRatio The fractional X coordinate along the button's width
     *                     (0.0 is the left edge, 1.0 is the right edge).
     * @param yOffsetRatio The fractional Y coordinate along the button's height
     *                     (0.0 is the top edge, 1.0 is the bottom edge).
     */
    private void injectTapOnButtonAtPosition(float xOffsetRatio, float yOffsetRatio) {
        Rect buttonBounds = new Rect();
        mActivityRule.getScenario().onActivity(a -> {
            a.mButton.getBoundsOnScreen(buttonBounds);
        });

        final int x = (int) (buttonBounds.left + buttonBounds.width() * xOffsetRatio);
        final int y = (int) (buttonBounds.top + buttonBounds.height() * yOffsetRatio);

        MotionEvent down = MotionEvent.obtain(SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, x, y, 0);
        mUiAutomation.injectInputEvent(down, true);

        SystemClock.sleep(10);

        MotionEvent up = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP, x, y, 0);
        mUiAutomation.injectInputEvent(up, true);

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    public static class TestActivity extends Activity {
        int mNumClicked = 0;
        Button mButton;

        @Override
        public void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            mButton = new Button(this);
            mButton.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            setContentView(mButton);
            mButton.setOnClickListener(v -> mNumClicked++);
        }
    }
}
