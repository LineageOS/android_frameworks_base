/*
 * Copyright 2018 The Android Open Source Project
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

package android.app.activity;

import static android.content.Context.DEVICE_ID_INVALID;
import static android.content.Intent.ACTION_EDIT;
import static android.content.Intent.ACTION_VIEW;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.ActivityThread;
import android.app.ActivityThread.ActivityClientRecord;
import android.app.ActivityThread.ReceiverData;
import android.app.Application;
import android.app.ContentProviderHolder;
import android.app.Flags;
import android.app.IActivityManager;
import android.app.IApplicationThread;
import android.app.PictureInPictureParams;
import android.app.PictureInPictureUiState;
import android.app.ResourcesManager;
import android.app.servertransaction.ActivityConfigurationChangeItem;
import android.app.servertransaction.ActivityRelaunchItem;
import android.app.servertransaction.ClientTransaction;
import android.app.servertransaction.ClientTransactionItem;
import android.app.servertransaction.ClientTransactionListenerController;
import android.app.servertransaction.ConfigurationChangeItem;
import android.app.servertransaction.NewIntentItem;
import android.app.servertransaction.ResumeActivityItem;
import android.app.servertransaction.StopActivityItem;
import android.content.Context;
import android.content.IContentProvider;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.content.res.CameraCompatibilityInfo;
import android.content.res.CompatibilityInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.sqlite.SQLiteDebug;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Bundle;
import android.os.Debug;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteCallback;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.MergedConfiguration;
import android.util.PollingCheck;
import android.util.Singleton;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillManager;
import android.view.autofill.AutofillValue;
import android.widget.EditText;
import android.window.ActivityWindowInfo;
import android.window.WindowContextInfo;
import android.window.WindowTokenClientController;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import com.android.internal.content.ReferrerIntent;
import com.android.server.am.MemInfoDumpProto;

import libcore.util.NativeAllocationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Test for verifying {@link android.app.ActivityThread} class.
 * Build/Install/Run:
 *  atest FrameworksCoreTests:ActivityThreadTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@MediumTest
@Presubmit
public class ActivityThreadTest {

    private static final String TAG = "ActivityThreadTest";

    private static final int TIMEOUT_SEC = 10;

    // The first sequence number to try with. Use a large number to avoid conflicts with the first a
    // few sequence numbers the framework used to launch the test activity.
    private static final int BASE_SEQ = 10000000;

    @Rule
    public final MockitoRule mocks = MockitoJUnit.rule();

    @Rule(order = 0)
    public final ActivityTestRule<TestActivity> mActivityTestRule =
            new ActivityTestRule<>(TestActivity.class, true /* initialTouchMode */,
                    false /* launchActivity */);

    @Rule(order = 1)
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(DEVICE_DEFAULT);

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private ActivityWindowInfoListener mActivityWindowInfoListener;
    private WindowTokenClientController mOriginalWindowTokenClientController;
    private Configuration mOriginalAppConfig;

    private ArrayList<VirtualDisplay> mCreatedVirtualDisplays;

    @Before
    public void setup() {
        // Keep track of the original controller, so that it can be used to restore in tearDown()
        // when there is override in some test cases.
        mOriginalWindowTokenClientController = WindowTokenClientController.getInstance();
        mOriginalAppConfig = new Configuration(ActivityThread.currentActivityThread()
                .getConfiguration());
        mActivityWindowInfoListener = spy(new ActivityWindowInfoListener());
    }

    @After
    public void tearDown() {
        tearDownVirtualDisplays();
        WindowTokenClientController.overrideForTesting(mOriginalWindowTokenClientController);
        ClientTransactionListenerController.getInstance()
                .unregisterActivityWindowInfoChangedListener(mActivityWindowInfoListener);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(
                () -> restoreConfig(ActivityThread.currentActivityThread(), mOriginalAppConfig));
    }

    @Test
    public void testTemporaryDirectory() throws Exception {
        assertEquals(System.getProperty("java.io.tmpdir"), System.getenv("TMPDIR"));
    }

    @Test
    public void testGetProcessState() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        final IApplicationThread appThread = activityThread.getApplicationThread();

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final int testState = ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
            try {
                appThread.setProcessState(testState);
            } catch (Exception e) {
                fail("Failed to set process state: " + e.getMessage());
            }
            assertEquals(testState, activityThread.getProcessState());
        });
    }

    @Test
    public void testDoubleRelaunch() throws Exception {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final IApplicationThread appThread = activity.getActivityThread().getApplicationThread();

        appThread.scheduleTransaction(newRelaunchResumeTransaction(activity));
        appThread.scheduleTransaction(newRelaunchResumeTransaction(activity));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    @Test
    public void testPerformDirectAction_remoteAutofill() throws Exception {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final IApplicationThread appThread = activity.getActivityThread().getApplicationThread();

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        EditText editText = activity.mEditText;
        AutofillId autofillId = editText.getAutofillId();
        AutofillValue autofillValue = AutofillValue.forText("test");

        Bundle bundle = new Bundle();
        bundle.putParcelable(AutofillManager.EXTRA_REMOTE_AUTOFILL_ID, autofillId);
        bundle.putParcelable(AutofillManager.EXTRA_REMOTE_AUTOFILL_VALUE, autofillValue);
        final RemoteCallback remoteCallback = new RemoteCallback((unused) -> {});
        appThread.performDirectAction(
                activity.getActivityToken(),
                AutofillManager.DIRECT_ACTION_ID_REMOTE_AUTOFILL,
                bundle,
                null,
                remoteCallback);

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertEquals("test", editText.getText().toString());
        assertTrue("edit text should be focused", editText.isFocused());
    }

    @Test
    public void testResumeAfterRelaunch() throws Exception {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final IApplicationThread appThread = activity.getActivityThread().getApplicationThread();

        appThread.scheduleTransaction(newRelaunchResumeTransaction(activity));
        appThread.scheduleTransaction(newResumeTransaction(activity));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** Verify that repeated resume requests to activity will be ignored. */
    @Test
    public void testRepeatedResume() throws Exception {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.executeTransaction(newResumeTransaction(activity));
            final ActivityClientRecord r = getActivityClientRecord(activity);
            assertFalse(activityThread.performResumeActivity(r, true /* finalStateRequest */,
                    "test"));

            assertFalse(activityThread.performResumeActivity(r, false /* finalStateRequest */,
                    "test"));
        });
    }

    /** Verify that custom intent set via Activity#setIntent() is preserved on relaunch. */
    @Test
    public void testCustomIntentPreservedOnRelaunch() throws Exception {
        final Intent initIntent = new Intent();
        initIntent.setAction(ACTION_VIEW);
        final Activity activity = mActivityTestRule.launchActivity(initIntent);
        IBinder token = activity.getActivityToken();

        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Recreate and check that intent is still the same.
            activity.recreate();

            final Activity newActivity = activityThread.getActivity(token);
            assertTrue("Original intent must be preserved after recreate",
                    initIntent.filterEquals(newActivity.getIntent()));

            // Set custom intent, recreate and check if it is preserved.
            final Intent customIntent = new Intent();
            customIntent.setAction(ACTION_EDIT);
            newActivity.setIntent(customIntent);

            activity.recreate();

            final Activity lastActivity = activityThread.getActivity(token);
            assertTrue("Custom intent must be preserved after recreate",
                    customIntent.filterEquals(lastActivity.getIntent()));
        });
    }

    @Test
    public void testOverrideScale() throws Exception {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final Application app = activity.getApplication();
        final ActivityThread activityThread = activity.getActivityThread();
        final IApplicationThread appThread = activityThread.getApplicationThread();
        final DisplayMetrics originalAppMetrics = new DisplayMetrics();
        originalAppMetrics.setTo(app.getResources().getDisplayMetrics());
        final Configuration originalAppConfig =
                new Configuration(app.getResources().getConfiguration());
        final DisplayMetrics originalActivityMetrics = new DisplayMetrics();
        originalActivityMetrics.setTo(activity.getResources().getDisplayMetrics());
        final Configuration originalActivityConfig =
                new Configuration(activity.getResources().getConfiguration());

        final Configuration newConfig = new Configuration(originalAppConfig);
        newConfig.seq = BASE_SEQ + 1;
        newConfig.smallestScreenWidthDp++;

        final float originalScale = CompatibilityInfo.getOverrideInvertedScale();
        float scale = 0.5f;
        CompatibilityInfo.setOverrideInvertedScale(scale);
        try {
            // Send process level config change.
            ClientTransaction transaction = newTransaction(activityThread);
            transaction.addTransactionItem(
                    new ConfigurationChangeItem(newConfig, DEVICE_ID_INVALID));
            appThread.scheduleTransaction(transaction);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            assertScreenScale(scale, app, originalAppConfig, originalAppMetrics);
            // The activity's config doesn't change because ConfigurationChangeItem is process level
            // that won't affect activity's override config.
            assertEquals(originalActivityConfig.densityDpi,
                    activity.getResources().getConfiguration().densityDpi);

            scale = 0.8f;
            CompatibilityInfo.setOverrideInvertedScale(scale);
            // Send activity level config change.
            newConfig.seq++;
            newConfig.smallestScreenWidthDp++;
            transaction = newTransaction(activityThread);
            transaction.addTransactionItem(new ActivityConfigurationChangeItem(
                    activity.getActivityToken(), newConfig, new ActivityWindowInfo(),
                    DEFAULT_DISPLAY));
            appThread.scheduleTransaction(transaction);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            assertScreenScale(scale, activity, originalActivityConfig, originalActivityMetrics);

            // Execute a local relaunch item with current scaled config (e.g. simulate recreate),
            // the config should not be scaled again.
            InstrumentationRegistry.getInstrumentation().runOnMainSync(
                    () -> activityThread.executeTransaction(
                            newRelaunchResumeTransaction(activity)));

            assertScreenScale(scale, activity, originalActivityConfig, originalActivityMetrics);
        } finally {
            CompatibilityInfo.setOverrideInvertedScale(originalScale);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(
                    () -> restoreConfig(activityThread, originalAppConfig));
        }
        assertScreenScale(originalScale, app, originalAppConfig, originalAppMetrics);
    }

    @Test
    public void testOverrideDisplayRotation() throws Exception {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final Application app = activity.getApplication();
        final ActivityThread activityThread = activity.getActivityThread();
        final IApplicationThread appThread = activityThread.getApplicationThread();
        final Configuration originalAppConfig =
                new Configuration(app.getResources().getConfiguration());
        final int originalDisplayRotation = originalAppConfig.windowConfiguration
                .getDisplayRotation();

        final Configuration newConfig = new Configuration(originalAppConfig);
        newConfig.seq = BASE_SEQ + 1;

        CameraCompatibilityInfo cameraCompatInfo = new CameraCompatibilityInfo.Builder()
                .setDisplayRotationSandbox((originalDisplayRotation + 1) % 4).build();
        CompatibilityInfo.setCameraCompatibilityInfo(cameraCompatInfo);
        try {
            // Send process level config change.
            ClientTransaction transaction = newTransaction(activityThread);
            transaction.addTransactionItem(
                    new ConfigurationChangeItem(newConfig, DEVICE_ID_INVALID));
            appThread.scheduleTransaction(transaction);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            assertDisplayRotation(cameraCompatInfo.getDisplayRotationSandbox(), app);

            final CameraCompatibilityInfo newCameraCompatInfo = new CameraCompatibilityInfo
                    .Builder()
                    .setDisplayRotationSandbox(
                            (cameraCompatInfo.getDisplayRotationSandbox() + 1) % 4)
                    .build();
            CompatibilityInfo.setCameraCompatibilityInfo(newCameraCompatInfo);
            // Send activity level config change.
            newConfig.seq++;
            transaction = newTransaction(activityThread);
            transaction.addTransactionItem(new ActivityConfigurationChangeItem(
                    activity.getActivityToken(), newConfig, new ActivityWindowInfo(),
                    DEFAULT_DISPLAY));
            appThread.scheduleTransaction(transaction);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();

            assertDisplayRotation(newCameraCompatInfo.getDisplayRotationSandbox(), activity);

            // Execute a local relaunch item with current scaled config (e.g. simulate recreate),
            // the config should not change again.
            InstrumentationRegistry.getInstrumentation().runOnMainSync(
                    () -> activityThread.executeTransaction(
                            newRelaunchResumeTransaction(activity)));

            assertDisplayRotation(newCameraCompatInfo.getDisplayRotationSandbox(), activity);
        } finally {
            CompatibilityInfo.resetCameraCompatibilityInfo();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(
                    () -> restoreConfig(activityThread, originalAppConfig));
        }
        assertDisplayRotation(originalDisplayRotation, app);
    }

    private static void assertScreenScale(float scale, Context context,
            Configuration origConfig, DisplayMetrics origMetrics) {
        final int expectedDpi = (int) (origConfig.densityDpi * scale + .5f);
        final float expectedDensity = origMetrics.density * scale;
        final int expectedWidthPixels = (int) (origMetrics.widthPixels * scale + .5f);
        final int expectedHeightPixels = (int) (origMetrics.heightPixels * scale + .5f);
        final Configuration expectedConfig = new Configuration(origConfig);
        CompatibilityInfo.scaleConfiguration(scale, expectedConfig);
        final Rect expectedBounds = expectedConfig.windowConfiguration.getBounds();
        final Rect expectedAppBounds = expectedConfig.windowConfiguration.getAppBounds();
        final Rect expectedMaxBounds = expectedConfig.windowConfiguration.getMaxBounds();

        final Configuration currentConfig = context.getResources().getConfiguration();
        final DisplayMetrics currentMetrics = context.getResources().getDisplayMetrics();
        assertEquals(expectedDpi, currentConfig.densityDpi);
        assertEquals(expectedDpi, currentMetrics.densityDpi);
        assertEquals(expectedDensity, currentMetrics.density, 0.005f);
        assertEquals(expectedWidthPixels, currentMetrics.widthPixels);
        assertEquals(expectedHeightPixels, currentMetrics.heightPixels);
        assertEquals(expectedBounds, currentConfig.windowConfiguration.getBounds());
        assertEquals(expectedAppBounds, currentConfig.windowConfiguration.getAppBounds());
        assertEquals(expectedMaxBounds, currentConfig.windowConfiguration.getMaxBounds());
    }

    private static void assertDisplayRotation(@Surface.Rotation int expectedRotation,
            Context context) {
        final Configuration currentConfig = context.getResources().getConfiguration();
        assertEquals(expectedRotation, currentConfig.windowConfiguration.getDisplayRotation());
    }

    @Test
    public void testHandleActivityConfigurationChanged() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final int numOfConfig = activity.mNumOfConfigChanges;
            applyConfigurationChange(activity, BASE_SEQ);
            assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
        });
    }

    @Test
    public void testRecreateActivity() {
        relaunchActivityAndAssertPreserveWindow(Activity::recreate);
    }

    private void relaunchActivityAndAssertPreserveWindow(Consumer<Activity> relaunch) {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();

        final IBinder[] token = new IBinder[1];
        final View[] decorView = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            token[0] = activity.getActivityToken();
            decorView[0] = activity.getWindow().getDecorView();

            relaunch.accept(activity);
        });

        final View[] newDecorView = new View[1];
        final Activity[] newActivity = new Activity[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            newActivity[0] = activityThread.getActivity(token[0]);
            newDecorView[0] = newActivity[0].getWindow().getDecorView();
        });

        assertNotEquals("Activity must be relaunched", activity, newActivity[0]);
        assertEquals("Window must be preserved", decorView[0], newDecorView[0]);
    }

    @Test
    public void testHandleActivityConfigurationChanged_DropStaleConfigurations() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Set the sequence number to BASE_SEQ.
            applyConfigurationChange(activity, BASE_SEQ);

            final int orientation = activity.mConfig.orientation;
            final int numOfConfig = activity.mNumOfConfigChanges;

            // Try to apply an old configuration change.
            applyConfigurationChange(activity, BASE_SEQ - 1);
            assertEquals(numOfConfig, activity.mNumOfConfigChanges);
            assertEquals(orientation, activity.mConfig.orientation);
        });
    }

    @Test
    public void testHandleActivityConfigurationChanged_ApplyNewConfigurations() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Set the sequence number to BASE_SEQ and record the final sequence number it used.
            final int seq = applyConfigurationChange(activity, BASE_SEQ);

            final int orientation = activity.mConfig.orientation;
            final int numOfConfig = activity.mNumOfConfigChanges;

            // Try to apply an new configuration change.
            applyConfigurationChange(activity, seq + 1);
            assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
            assertNotEquals(orientation, activity.mConfig.orientation);
        });
    }

    @Test
    public void testHandleActivityConfigurationChanged_SkipWhenNewerConfigurationPending() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Set the sequence number to BASE_SEQ and record the final sequence number it used.
            final int seq = applyConfigurationChange(activity, BASE_SEQ);

            final int orientation = activity.mConfig.orientation;
            final int numOfConfig = activity.mNumOfConfigChanges;

            final ActivityThread activityThread = activity.getActivityThread();

            final Configuration newerConfig = new Configuration();
            newerConfig.orientation = orientation == ORIENTATION_LANDSCAPE
                    ? ORIENTATION_PORTRAIT : ORIENTATION_LANDSCAPE;
            newerConfig.seq = seq + 2;
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        newerConfig);
            } else {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        newerConfig, new ActivityWindowInfo(), INVALID_DISPLAY);
            }

            final Configuration olderConfig = new Configuration();
            olderConfig.orientation = orientation;
            olderConfig.seq = seq + 1;

            final ActivityClientRecord r = getActivityClientRecord(activity);
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.handleActivityConfigurationChanged(r, olderConfig, INVALID_DISPLAY,
                        new ActivityWindowInfo());
                assertEquals(numOfConfig, activity.mNumOfConfigChanges);
                assertEquals(olderConfig.orientation, activity.mConfig.orientation);

                activityThread.handleActivityConfigurationChanged(r, newerConfig, INVALID_DISPLAY,
                        new ActivityWindowInfo());
                assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
                assertEquals(newerConfig.orientation, activity.mConfig.orientation);
            } else {
                activityThread.handleActivityConfigurationChanged(r);
                assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
                assertEquals(newerConfig.orientation, activity.mConfig.orientation);

                activityThread.handleActivityConfigurationChanged(r);
                assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
                assertEquals(newerConfig.orientation, activity.mConfig.orientation);
            }
        });
    }

    @Test
    public void testHandleActivityConfigurationChanged_EnsureUpdatesProcessedInOrder()
            throws Exception {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final Configuration config = new Configuration();
            config.seq = BASE_SEQ;
            config.orientation = ORIENTATION_PORTRAIT;

            final ActivityClientRecord r = getActivityClientRecord(activity);
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.handleActivityConfigurationChanged(r,
                        config, INVALID_DISPLAY, new ActivityWindowInfo());
            } else {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        config, new ActivityWindowInfo(), INVALID_DISPLAY);
                activityThread.handleActivityConfigurationChanged(r);
            }
        });

        final IApplicationThread appThread = activityThread.getApplicationThread();
        final int numOfConfig = activity.mNumOfConfigChanges;

        final Configuration processConfigLandscape = new Configuration();
        processConfigLandscape.orientation = ORIENTATION_LANDSCAPE;
        processConfigLandscape.windowConfiguration.setBounds(new Rect(0, 0, 100, 60));
        processConfigLandscape.seq = BASE_SEQ + 1;

        final Configuration activityConfigLandscape = new Configuration();
        activityConfigLandscape.orientation = ORIENTATION_LANDSCAPE;
        activityConfigLandscape.windowConfiguration.setBounds(new Rect(0, 0, 100, 50));
        activityConfigLandscape.seq = BASE_SEQ + 2;

        final Configuration processConfigPortrait = new Configuration();
        processConfigPortrait.orientation = ORIENTATION_PORTRAIT;
        processConfigPortrait.windowConfiguration.setBounds(new Rect(0, 0, 60, 100));
        processConfigPortrait.seq = BASE_SEQ + 3;

        final Configuration activityConfigPortrait = new Configuration();
        activityConfigPortrait.orientation = ORIENTATION_PORTRAIT;
        activityConfigPortrait.windowConfiguration.setBounds(new Rect(0, 0, 50, 100));
        activityConfigPortrait.seq = BASE_SEQ + 4;

        activity.mConfigLatch = new CountDownLatch(1);
        activity.mTestLatch = new CountDownLatch(1);

        ClientTransaction transaction = newTransaction(activityThread);
        transaction.addTransactionItem(
                new ConfigurationChangeItem(processConfigLandscape, DEVICE_ID_INVALID));
        appThread.scheduleTransaction(transaction);

        transaction = newTransaction(activityThread);
        transaction.addTransactionItem(new ActivityConfigurationChangeItem(
                activity.getActivityToken(), activityConfigLandscape, new ActivityWindowInfo(),
                DEFAULT_DISPLAY));
        transaction.addTransactionItem(new ConfigurationChangeItem(
                processConfigPortrait, DEVICE_ID_INVALID));
        transaction.addTransactionItem(new ActivityConfigurationChangeItem(
                activity.getActivityToken(), activityConfigPortrait, new ActivityWindowInfo(),
                DEFAULT_DISPLAY));
        appThread.scheduleTransaction(transaction);

        activity.mTestLatch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
        activity.mConfigLatch.countDown();

        activity.mConfigLatch = null;
        activity.mTestLatch = null;

        // Check display metrics, bounds should match the portrait activity bounds.
        final Rect bounds = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
        assertEquals(activityConfigPortrait.windowConfiguration.getBounds(), bounds);

        // Ensure that Activity#onConfigurationChanged() not be called because the changes in
        // WindowConfiguration shouldn't be reported, and we only apply the latest Configuration
        // update in transaction.
        assertEquals(numOfConfig, activity.mNumOfConfigChanges);
    }

    @Test
    public void testHandleActivityConfigurationChanged_OnlyAppliesNewestConfiguration()
            throws Exception {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final Configuration config = new Configuration();
            config.seq = BASE_SEQ;
            config.orientation = ORIENTATION_PORTRAIT;

            final ActivityClientRecord r = getActivityClientRecord(activity);
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.handleActivityConfigurationChanged(r,
                        config, INVALID_DISPLAY, new ActivityWindowInfo());
            } else {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        config, new ActivityWindowInfo(), INVALID_DISPLAY);
                activityThread.handleActivityConfigurationChanged(r);
            }
        });

        final int numOfConfig = activity.mNumOfConfigChanges;
        final IApplicationThread appThread = activityThread.getApplicationThread();

        activity.mConfigLatch = new CountDownLatch(1);
        activity.mTestLatch = new CountDownLatch(1);

        Configuration config = new Configuration();
        config.seq = BASE_SEQ + 1;
        config.orientation = ORIENTATION_LANDSCAPE;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        // Wait until the main thread is performing the configuration change for the configuration
        // with sequence number BASE_SEQ + 1 before proceeding. This is to mimic the situation where
        // the activity takes very long time to process configuration changes.
        activity.mTestLatch.await(TIMEOUT_SEC, TimeUnit.SECONDS);

        config = new Configuration();
        config.seq = BASE_SEQ + 2;
        config.orientation = ORIENTATION_PORTRAIT;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        config = new Configuration();
        config.seq = BASE_SEQ + 3;
        config.orientation = ORIENTATION_LANDSCAPE;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        config = new Configuration();
        config.seq = BASE_SEQ + 4;
        config.orientation = ORIENTATION_PORTRAIT;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        activity.mConfigLatch.countDown();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        activity.mConfigLatch = null;
        activity.mTestLatch = null;

        // Only two more configuration changes: one with seq BASE_SEQ + 1; another with seq
        // BASE_SEQ + 4. Configurations scheduled in between should be dropped.
        assertEquals(numOfConfig + 2, activity.mNumOfConfigChanges);
        assertEquals(ORIENTATION_PORTRAIT, activity.mConfig.orientation);
    }

    @Test
    public void testHandleActivityConfigurationChanged_AppliesNewestConfigurationDirectly()
            throws Exception {
        assumeTrue(com.android.window.flags.Flags.improveFluidResizingPerformance());

        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final Configuration config = new Configuration();
            config.seq = BASE_SEQ;
            config.densityDpi = 1000;

            final ActivityClientRecord r = getActivityClientRecord(activity);
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.handleActivityConfigurationChanged(r,
                        config, INVALID_DISPLAY, new ActivityWindowInfo());
            } else {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        config, new ActivityWindowInfo(), INVALID_DISPLAY);
                activityThread.handleActivityConfigurationChanged(r);
            }
        });

        final CountDownLatch transactionsScheduled = new CountDownLatch(1);
        final CountDownLatch firstTransactionHandled = new CountDownLatch(1);
        final CountDownLatch secondTransactionReady = new CountDownLatch(1);

        // This blocks the handler thread until all the config transactions are scheduled. It is to
        // make sure the message of BASE_SEQ + 1 is not handled too early before it can access the
        // newest configuration (BASE_SEQ + 2).
        activityThread.getHandler().post(() -> {
            try {
                if (!transactionsScheduled.await(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                    fail("Transactions must be scheduled in time.");
                }
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });

        final IApplicationThread appThread = activityThread.getApplicationThread();
        final int numOfConfig = activity.mNumOfConfigChanges;

        // The first transaction.
        Configuration config = new Configuration();
        config.seq = BASE_SEQ + 1;
        config.densityDpi = 1100;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        // This blocks the message of BASE_SEQ + 2 because the test needs to make sure if the
        // message of BASE_SEQ + 1 is able to apply the newest configuration (BASE_SEQ + 2) alone.
        activityThread.getHandler().post(() -> {
            firstTransactionHandled.countDown();
            try {
                if (!secondTransactionReady.await(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                    fail("The tests of the first transaction must be done in time.");
                }
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });

        // The second transaction.
        config = new Configuration();
        config.seq = BASE_SEQ + 2;
        config.densityDpi = 1200;
        appThread.scheduleTransaction(newActivityConfigTransaction(activity, config));

        transactionsScheduled.countDown();

        try {
            if (!firstTransactionHandled.await(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                fail("The first transaction must be handled.");
            }
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }

        // Makes sure the first transaction applies the newest configuration.
        assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
        assertEquals(BASE_SEQ + 2, activity.mConfig.seq);
        assertEquals(1200, activity.mConfig.densityDpi);

        secondTransactionReady.countDown();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Makes sure the second transaction wouldn't trigger configuration change again.
        assertEquals(numOfConfig + 1, activity.mNumOfConfigChanges);
        assertEquals(BASE_SEQ + 2, activity.mConfig.seq);
        assertEquals(1200, activity.mConfig.densityDpi);
    }

    @Test
    public void testOrientationChanged_DoesntOverrideVirtualDisplayOrientation() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context appContext = activity.getApplication();
            Configuration originalAppConfig =
                    new Configuration(appContext.getResources().getConfiguration());

            int virtualDisplayWidth;
            int virtualDisplayHeight;
            if (originalAppConfig.orientation == ORIENTATION_PORTRAIT) {
                virtualDisplayWidth = 100;
                virtualDisplayHeight = 200;
            } else {
                virtualDisplayWidth = 200;
                virtualDisplayHeight = 100;
            }
            final Display virtualDisplay = createVirtualDisplay(appContext,
                    virtualDisplayWidth, virtualDisplayHeight);
            Context virtualDisplayContext = appContext.createDisplayContext(virtualDisplay);
            int originalVirtualDisplayOrientation = virtualDisplayContext.getResources()
                    .getConfiguration().orientation;


            // Perform global config change and verify there is no config change in derived display
            // context.
            Configuration newAppConfig = new Configuration(originalAppConfig);
            newAppConfig.seq++;
            newAppConfig.orientation = newAppConfig.orientation == ORIENTATION_PORTRAIT
                    ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;

            activityThread.updatePendingConfiguration(newAppConfig);
            activityThread.handleConfigurationChanged(newAppConfig, DEVICE_ID_INVALID);

            assertEquals("Virtual display orientation must not change when process"
                            + " configuration orientation changes.",
                    originalVirtualDisplayOrientation,
                    virtualDisplayContext.getResources().getConfiguration().orientation);
        });
    }

    private static void restoreConfig(ActivityThread thread, Configuration originalConfig) {
        thread.getConfiguration().seq = originalConfig.seq - 1;
        ResourcesManager.getInstance().getConfiguration().seq = originalConfig.seq - 1;
        thread.handleConfigurationChanged(originalConfig, DEVICE_ID_INVALID);
    }

    @Test
    public void testActivityOrientationChanged_DoesntOverrideVirtualDisplayOrientation() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Configuration originalActivityConfig =
                    new Configuration(activity.getResources().getConfiguration());

            int virtualDisplayWidth;
            int virtualDisplayHeight;
            if (originalActivityConfig.orientation == ORIENTATION_PORTRAIT) {
                virtualDisplayWidth = 100;
                virtualDisplayHeight = 200;
            } else {
                virtualDisplayWidth = 200;
                virtualDisplayHeight = 100;
            }
            final Display virtualDisplay = createVirtualDisplay(activity,
                    virtualDisplayWidth, virtualDisplayHeight);
            Context virtualDisplayContext = activity.createDisplayContext(virtualDisplay);
            int originalVirtualDisplayOrientation = virtualDisplayContext.getResources()
                    .getConfiguration().orientation;

            // Perform activity config change and verify there is no config change in derived
            // display context.
            Configuration newActivityConfig = new Configuration(originalActivityConfig);
            newActivityConfig.seq++;
            newActivityConfig.orientation = newActivityConfig.orientation == ORIENTATION_PORTRAIT
                    ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;

            final ActivityClientRecord r = getActivityClientRecord(activity);
            if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        newActivityConfig);
                activityThread.handleActivityConfigurationChanged(r, newActivityConfig,
                        INVALID_DISPLAY, new ActivityWindowInfo());
            } else {
                activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                        newActivityConfig, new ActivityWindowInfo(), INVALID_DISPLAY);
                activityThread.handleActivityConfigurationChanged(r);
            }

            assertEquals("Virtual display orientation must not change when activity"
                            + " configuration orientation changes.",
                    originalVirtualDisplayOrientation,
                    virtualDisplayContext.getResources().getConfiguration().orientation);
        });
    }

    @Test
    public void testHandleConfigurationChanged_DoesntOverrideActivityConfig() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            final Configuration oldActivityConfig =
                    new Configuration(activity.getResources().getConfiguration());
            final DisplayMetrics oldActivityMetrics = new DisplayMetrics();
            activity.getDisplay().getMetrics(oldActivityMetrics);
            final Resources oldAppResources = activity.getApplication().getResources();
            final Configuration oldAppConfig =
                    new Configuration(oldAppResources.getConfiguration());
            final DisplayMetrics oldApplicationMetrics = new DisplayMetrics();
            oldApplicationMetrics.setTo(oldAppResources.getDisplayMetrics());
            assertEquals("Process config must match the top activity config by default"
                    + ", activity=" + oldActivityConfig + ", app=" + oldAppConfig,
                    0, oldActivityConfig.diffPublicOnly(oldAppConfig));
            assertEquals("Process config must match the top activity config by default",
                    oldActivityMetrics, oldApplicationMetrics);

            // Update the application configuration separately from activity config
            final Configuration newAppConfig = new Configuration(oldAppConfig);
            newAppConfig.densityDpi += 100;
            newAppConfig.screenHeightDp += 100;
            final Rect newBounds = new Rect(newAppConfig.windowConfiguration.getAppBounds());
            newBounds.bottom += 100;
            newAppConfig.windowConfiguration.setAppBounds(newBounds);
            newAppConfig.windowConfiguration.setBounds(newBounds);
            newAppConfig.seq++;

            final ActivityThread activityThread = activity.getActivityThread();
            activityThread.handleConfigurationChanged(newAppConfig, DEVICE_ID_INVALID);

            // Verify that application config update was applied, but didn't change activity config.
            assertEquals("Activity config must not change if the process config changes",
                    oldActivityConfig, activity.getResources().getConfiguration());

            final DisplayMetrics newActivityMetrics = new DisplayMetrics();
            activity.getDisplay().getMetrics(newActivityMetrics);
            assertEquals("Activity display size must not change if the process config changes",
                    oldActivityMetrics, newActivityMetrics);
            final Resources newAppResources = activity.getApplication().getResources();
            assertEquals("Application config must be updated",
                    newAppConfig, newAppResources.getConfiguration());
            final DisplayMetrics newApplicationMetrics = new DisplayMetrics();
            newApplicationMetrics.setTo(newAppResources.getDisplayMetrics());
            assertNotEquals("Application display size must be updated after config update",
                    oldApplicationMetrics, newApplicationMetrics);
            assertNotEquals("Application display size must be updated after config update",
                    newActivityMetrics, newApplicationMetrics);
        });
    }

    @Test
    public void testResumeAfterNewIntent() {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        final ArrayList<ReferrerIntent> rIntents = new ArrayList<>();
        rIntents.add(new ReferrerIntent(new Intent(), "android.app.activity"));

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.executeTransaction(newNewIntentTransaction(activity, rIntents, true));
        });
        assertThat(activity.isResumed()).isTrue();

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.executeTransaction(newStopTransaction(activity));
            activityThread.executeTransaction(newNewIntentTransaction(activity, rIntents, false));
        });
        assertThat(activity.isResumed()).isFalse();
    }

    @Test
    public void testHandlePictureInPictureRequested_overriddenToEnter() {
        final Intent startIntent = new Intent();
        startIntent.putExtra(TestActivity.PIP_REQUESTED_OVERRIDE_ENTER, true);
        final TestActivity activity = mActivityTestRule.launchActivity(startIntent);
        final ActivityThread activityThread = activity.getActivityThread();
        final ActivityClientRecord r = getActivityClientRecord(activity);
        if (android.app.Flags.enablePipUiStateCallbackOnEntering()) {
            activity.mPipUiStateLatch = new CountDownLatch(1);
        }

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.handlePictureInPictureRequested(r);
        });

        assertTrue(activity.pipRequested());
        assertTrue(activity.enteredPip());
    }

    @Test
    public void testHandlePictureInPictureRequested_overriddenToSkip() {
        final Intent startIntent = new Intent();
        startIntent.putExtra(TestActivity.PIP_REQUESTED_OVERRIDE_SKIP, true);
        final TestActivity activity = mActivityTestRule.launchActivity(startIntent);
        final ActivityThread activityThread = activity.getActivityThread();
        final ActivityClientRecord r = getActivityClientRecord(activity);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.handlePictureInPictureRequested(r);
        });

        assertTrue(activity.pipRequested());
        assertTrue(activity.enterPipSkipped());
    }

    @Test
    public void testHandlePictureInPictureRequested_notOverridden() {
        final TestActivity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        final ActivityClientRecord r = getActivityClientRecord(activity);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            activityThread.handlePictureInPictureRequested(r);
        });

        assertTrue(activity.pipRequested());
        assertFalse(activity.enteredPip());
        assertFalse(activity.enterPipSkipped());
    }

    @Test
    public void testHandleWindowContextConfigurationChanged() {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        final WindowTokenClientController windowTokenClientController =
                mock(WindowTokenClientController.class);
        WindowTokenClientController.overrideForTesting(windowTokenClientController);
        final IBinder clientToken = mock(IBinder.class);
        final Configuration configuration = new Configuration();
        final WindowContextInfo info = new WindowContextInfo(configuration, DEFAULT_DISPLAY);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> activityThread
                .handleWindowContextInfoChanged(clientToken, info));

        verify(windowTokenClientController).onWindowContextInfoChanged(clientToken, info);
    }

    @Test
    public void testHandleWindowContextWindowRemoval() {
        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        final ActivityThread activityThread = activity.getActivityThread();
        final WindowTokenClientController windowTokenClientController =
                mock(WindowTokenClientController.class);
        WindowTokenClientController.overrideForTesting(windowTokenClientController);
        final IBinder clientToken = mock(IBinder.class);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> activityThread
                .handleWindowContextWindowRemoval(clientToken));

        verify(windowTokenClientController).onWindowContextWindowRemoved(clientToken);
    }

    @Test
    public void testActivityWindowInfoChanged_activityLaunch() {
        ClientTransactionListenerController.getInstance().registerActivityWindowInfoChangedListener(
                mActivityWindowInfoListener);

        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        mActivityWindowInfoListener.await();
        final ActivityClientRecord activityClientRecord = getActivityClientRecord(activity);

        // In case the system change the window after launch, there can be more than one callback.
        verify(mActivityWindowInfoListener, atLeastOnce()).accept(activityClientRecord.token,
                activityClientRecord.getActivityWindowInfo());
    }

    @Test
    public void testActivityWindowInfoChanged_activityRelaunch() {
        ClientTransactionListenerController.getInstance().registerActivityWindowInfoChangedListener(
                mActivityWindowInfoListener);

        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        mActivityWindowInfoListener.await();
        final ActivityClientRecord activityClientRecord = getActivityClientRecord(activity);

        // Run on main thread to avoid racing from updating from window relayout.
        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Try relaunch with the same ActivityWindowInfo
            clearInvocations(mActivityWindowInfoListener);
            activityThread.executeTransaction(newRelaunchResumeTransaction(activity));

            // The same ActivityWindowInfo won't trigger duplicated callback.
            verify(mActivityWindowInfoListener, never()).accept(activityClientRecord.token,
                    activityClientRecord.getActivityWindowInfo());

            // Try relaunch with different ActivityWindowInfo
            final Configuration currentConfig = activity.getResources().getConfiguration();
            final ActivityWindowInfo newInfo = new ActivityWindowInfo();
            newInfo.set(true /* isEmbedded */, new Rect(0, 0, 1000, 2000),
                    new Rect(0, 0, 1000, 1000));
            final ActivityRelaunchItem relaunchItem = new ActivityRelaunchItem(
                    activity.getActivityToken(), null, null, 0,
                    new MergedConfiguration(currentConfig, currentConfig),
                    false /* preserveWindow */, newInfo, DEFAULT_DISPLAY);
            final ClientTransaction transaction = newTransaction(activity);
            transaction.addTransactionItem(relaunchItem);

            clearInvocations(mActivityWindowInfoListener);
            activityThread.executeTransaction(transaction);

            // Trigger callback with a different ActivityWindowInfo
            verify(mActivityWindowInfoListener).accept(activityClientRecord.token, newInfo);
        });
    }

    @Test
    public void testActivityWindowInfoChanged_activityConfigurationChanged() {
        ClientTransactionListenerController.getInstance().registerActivityWindowInfoChangedListener(
                mActivityWindowInfoListener);

        final Activity activity = mActivityTestRule.launchActivity(new Intent());
        mActivityWindowInfoListener.await();

        final ActivityThread activityThread = activity.getActivityThread();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // Trigger callback with different ActivityWindowInfo
            final Configuration config = new Configuration(activity.getResources()
                    .getConfiguration());
            config.seq++;
            final Rect taskBounds = new Rect(0, 0, 1000, 2000);
            final Rect taskFragmentBounds = new Rect(0, 0, 1000, 1000);
            final ActivityWindowInfo activityWindowInfo = new ActivityWindowInfo();
            activityWindowInfo.set(true /* isEmbedded */, taskBounds, taskFragmentBounds);
            final ActivityConfigurationChangeItem activityConfigurationChangeItem =
                    new ActivityConfigurationChangeItem(activity.getActivityToken(), config,
                            activityWindowInfo, DEFAULT_DISPLAY);
            final ClientTransaction transaction = newTransaction(activity);
            transaction.addTransactionItem(activityConfigurationChangeItem);

            clearInvocations(mActivityWindowInfoListener);
            activityThread.executeTransaction(transaction);

            // Trigger callback with a different ActivityWindowInfo
            verify(mActivityWindowInfoListener).accept(activity.getActivityToken(),
                    activityWindowInfo);

            // Try callback with the same ActivityWindowInfo
            final ActivityWindowInfo activityWindowInfo2 =
                    new ActivityWindowInfo(activityWindowInfo);
            config.seq++;
            final ActivityConfigurationChangeItem activityConfigurationChangeItem2 =
                    new ActivityConfigurationChangeItem(activity.getActivityToken(), config,
                            activityWindowInfo2, DEFAULT_DISPLAY);
            final ClientTransaction transaction2 = newTransaction(activity);
            transaction2.addTransactionItem(activityConfigurationChangeItem2);

            clearInvocations(mActivityWindowInfoListener);
            activityThread.executeTransaction(transaction);

            // The same ActivityWindowInfo won't trigger duplicated callback.
            verify(mActivityWindowInfoListener, never()).accept(any(), any());
        });
    }

    /**
     * Verifies that {@link ActivityThread#handleApplicationInfoChanged} does send updates to the
     * system context, when given the system application info.
     */
    @EnableFlags(android.content.res.Flags.FLAG_SYSTEM_CONTEXT_HANDLE_APP_INFO_CHANGED)
    @Test
    public void testHandleApplicationInfoChanged_systemContext() {
        Looper.prepare();
        final var systemThread = ActivityThread.createSystemActivityThreadForTesting();

        final Context systemContext = systemThread.getSystemContext();
        final var appInfo = systemContext.getApplicationInfo();
        // sourceDir must not be null, and contain at least a '/', for handleApplicationInfoChanged.
        appInfo.sourceDir = "/";

        // Create a copy of the application info.
        final var newAppInfo = new ApplicationInfo(appInfo);
        newAppInfo.sourceDir = "/";
        assertWithMessage("New application info is a separate instance")
                .that(systemContext.getApplicationInfo()).isNotSameInstanceAs(newAppInfo);

        systemThread.handleApplicationInfoChanged(newAppInfo);
        assertWithMessage("Application info was updated successfully")
                .that(systemContext.getApplicationInfo()).isSameInstanceAs(newAppInfo);
    }

    @Test
    public void tesScheduleReceiver_withLaunchDisplayId_receivesDisplayContext() {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final Display virtualDisplay = createVirtualDisplay(context, 100 /* w */, 100 /* h */);
        final int virtualDisplayId = virtualDisplay.getDisplayId();
        final ActivityOptions activityOptions =
                ActivityOptions.makeBasic().setLaunchDisplayId(virtualDisplayId);
        final ActivityThread activityThread = ActivityThread.currentActivityThread();

        final ReceiverData data = createReceiverData(activityOptions.toBundle());
        final Context resultContext =
                activityThread.createDisplayContextIfNeeded(context, data);

        final Display resultDisplay = resultContext.getDisplayNoVerify();
        assertThat(resultDisplay).isNotNull();
        assertThat(resultDisplay.getDisplayId()).isEqualTo(virtualDisplayId);
        assertThat(resultContext.getAssociatedDisplayId()).isEqualTo(virtualDisplayId);
    }

    @Test
    public void tesScheduleReceiver_withNotExistDisplayId_receivesNoneUiContext() {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final Display virtualDisplay = createVirtualDisplay(context, 100 /* w */, 100 /* h */);
        final int virtualDisplayId = virtualDisplay.getDisplayId();
        final ActivityOptions activityOptions =
                ActivityOptions.makeBasic().setLaunchDisplayId(virtualDisplayId);
        final ActivityThread activityThread = ActivityThread.currentActivityThread();
        tearDownVirtualDisplays();

        final ReceiverData data = createReceiverData(activityOptions.toBundle());
        final Context resultContext = activityThread.createDisplayContextIfNeeded(context, data);

        assertThat(resultContext).isEqualTo(context);
    }

    @Test
    public void tesScheduleReceiver_withInvalidDisplay_receivesNoneUiContext() {
        final Context context = mock(Context.class);
        final ActivityOptions activityOptions =
                ActivityOptions.makeBasic().setLaunchDisplayId(INVALID_DISPLAY);
        final ActivityThread activityThread = ActivityThread.currentActivityThread();

        final ReceiverData data = createReceiverData(activityOptions.toBundle());
        final Context resultContext = activityThread.createDisplayContextIfNeeded(context, data);

        verify(context, never()).createDisplayContext(any());
        assertThat(resultContext).isEqualTo(context);
    }

    @Test
    public void tesScheduleReceiver_withoutDisplayManagerService_receivesNoneUiContext() {
        final Context context = mock(Context.class);
        when(context.getSystemService(DisplayManager.class)).thenReturn(null);
        final ActivityThread activityThread = ActivityThread.currentActivityThread();

        final ReceiverData data = createReceiverData(null /* resultExtras */);
        final Context resultContext = activityThread.createDisplayContextIfNeeded(context, data);

        verify(context, never()).createDisplayContext(any());
        assertThat(resultContext).isEqualTo(context);
    }

    @Test
    public void tesScheduleReceiver_withoutActivityOptions_receivesNoneUiContext() {
        final Context context = mock(Context.class);
        final ActivityThread activityThread = ActivityThread.currentActivityThread();

        final ReceiverData data = createReceiverData(null /* resultExtras */);
        final Context resultContext = activityThread.createDisplayContextIfNeeded(context, data);

        verify(context, never()).createDisplayContext(any());
        assertThat(resultContext).isEqualTo(context);
    }

    @NonNull
    private ReceiverData createReceiverData(@Nullable Bundle resultExtras) {
        return new ReceiverData(new Intent("test.action.WIDGET_ITEM_CLICK"),
                0 /* resultCode */, null /* resultData */, resultExtras, false /* ordered */,
                false /* sticky */, false /* assumeDelivered */, null /* token */,
                0 /* sendingUser */, -1 /* sendingUid */, null /* sendingPackage */);
    }

    /**
     * Calls {@link ActivityThread#handleActivityConfigurationChanged(ActivityClientRecord,
     * Configuration, int, ActivityWindowInfo)} to try to push activity configuration to the
     * activity for the given sequence number.
     * <p>
     * It uses orientation to push the configuration and it tries a different orientation if the
     * first attempt doesn't make through, to rule out the possibility that the previous
     * configuration already has the same orientation.
     *
     * @param activity the test target activity
     * @param seq the specified sequence number
     * @return the sequence number this method tried with the last time, so that the caller can use
     * the next sequence number for next configuration update.
     */
    private int applyConfigurationChange(TestActivity activity, int seq) {
        final ActivityThread activityThread = activity.getActivityThread();
        final ActivityClientRecord r = getActivityClientRecord(activity);

        final int numOfConfig = activity.mNumOfConfigChanges;
        Configuration config = new Configuration();
        config.orientation = ORIENTATION_PORTRAIT;
        config.seq = seq;
        if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            activityThread.handleActivityConfigurationChanged(r, config, INVALID_DISPLAY,
                    new ActivityWindowInfo());
        } else {
            activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                    config, new ActivityWindowInfo(), INVALID_DISPLAY);
            activityThread.handleActivityConfigurationChanged(r);
        }

        if (activity.mNumOfConfigChanges > numOfConfig) {
            return config.seq;
        }

        config = new Configuration();
        config.orientation = ORIENTATION_LANDSCAPE;
        config.seq = seq + 1;
        if (!com.android.window.flags.Flags.improveFluidResizingPerformance()) {
            activityThread.handleActivityConfigurationChanged(r, config, INVALID_DISPLAY,
                    new ActivityWindowInfo());
        } else {
            activityThread.updatePendingActivityConfiguration(activity.getActivityToken(),
                    config, new ActivityWindowInfo(), INVALID_DISPLAY);
            activityThread.handleActivityConfigurationChanged(r);
        }

        return config.seq;
    }

    private Display createVirtualDisplay(Context context, int w, int h) {
        final DisplayManager dm = context.getSystemService(DisplayManager.class);
        final VirtualDisplay virtualDisplay = dm.createVirtualDisplay("virtual-display", w, h,
                200 /* densityDpi */, null /* surface */, 0 /* flags */);
        if (mCreatedVirtualDisplays == null) {
            mCreatedVirtualDisplays = new ArrayList<>();
        }
        mCreatedVirtualDisplays.add(virtualDisplay);
        return virtualDisplay.getDisplay();
    }

    private void tearDownVirtualDisplays() {
        if (mCreatedVirtualDisplays != null) {
            mCreatedVirtualDisplays.forEach(VirtualDisplay::release);
            mCreatedVirtualDisplays = null;
        }
    }

    private static ActivityClientRecord getActivityClientRecord(Activity activity) {
        final ActivityThread thread = activity.getActivityThread();
        final IBinder token = activity.getActivityToken();
        return thread.getActivityClient(token);
    }

    @NonNull
    private static ClientTransaction newRelaunchResumeTransaction(@NonNull Activity activity) {
        final Configuration currentConfig = activity.getResources().getConfiguration();
        final ActivityClientRecord record = getActivityClientRecord(activity);
        final ActivityWindowInfo activityWindowInfo;
        if (record == null) {
            Log.d(TAG, "The ActivityClientRecord of r=" + activity + " is not created yet. "
                    + "Likely because this call doesn't wait until activity launch.");
            activityWindowInfo = new ActivityWindowInfo();
        } else {
            activityWindowInfo = record.getActivityWindowInfo();
        }
        final ClientTransactionItem callbackItem = new ActivityRelaunchItem(
                activity.getActivityToken(), null, null, 0,
                new MergedConfiguration(currentConfig, currentConfig),
                false /* preserveWindow */, activityWindowInfo, DEFAULT_DISPLAY);
        final ResumeActivityItem resumeStateRequest =
                new ResumeActivityItem(activity.getActivityToken(), true /* isForward */,
                        false /* shouldSendCompatFakeFocus*/);

        final ClientTransaction transaction = newTransaction(activity);
        transaction.addTransactionItem(callbackItem);
        transaction.addTransactionItem(resumeStateRequest);

        return transaction;
    }

    @NonNull
    private static ClientTransaction newResumeTransaction(@NonNull Activity activity) {
        final ResumeActivityItem resumeStateRequest =
                new ResumeActivityItem(activity.getActivityToken(), true /* isForward */,
                        false /* shouldSendCompatFakeFocus */);

        final ClientTransaction transaction = newTransaction(activity);
        transaction.addTransactionItem(resumeStateRequest);

        return transaction;
    }

    @NonNull
    private static ClientTransaction newStopTransaction(@NonNull Activity activity) {
        final StopActivityItem stopStateRequest = new StopActivityItem(activity.getActivityToken());

        final ClientTransaction transaction = newTransaction(activity);
        transaction.addTransactionItem(stopStateRequest);

        return transaction;
    }

    @NonNull
    private static ClientTransaction newActivityConfigTransaction(@NonNull Activity activity,
            @NonNull Configuration config) {
        final ActivityConfigurationChangeItem item = new ActivityConfigurationChangeItem(
                activity.getActivityToken(), config, new ActivityWindowInfo(), DEFAULT_DISPLAY);

        final ClientTransaction transaction = newTransaction(activity);
        transaction.addTransactionItem(item);

        return transaction;
    }

    @NonNull
    private static ClientTransaction newNewIntentTransaction(@NonNull Activity activity,
            @NonNull List<ReferrerIntent> intents, boolean resume) {
        final NewIntentItem item = new NewIntentItem(activity.getActivityToken(), intents, resume);

        final ClientTransaction transaction = newTransaction(activity);
        transaction.addTransactionItem(item);

        return transaction;
    }

    @NonNull
    private static ClientTransaction newTransaction(@NonNull Activity activity) {
        return newTransaction(activity.getActivityThread());
    }

    @NonNull
    private static ClientTransaction newTransaction(@NonNull ActivityThread activityThread) {
        return new ClientTransaction(activityThread.getApplicationThread());
    }

    // Test activity
    public static class TestActivity extends Activity {
        static final String PIP_REQUESTED_OVERRIDE_ENTER = "pip_requested_override_enter";
        static final String PIP_REQUESTED_OVERRIDE_SKIP = "pip_requested_override_skip";

        int mNumOfConfigChanges;
        final Configuration mConfig = new Configuration();

        private boolean mPipRequested;
        private boolean mPipEntered;
        private boolean mPipEnterSkipped;

        /**
         * A latch used to notify tests that we're about to wait for configuration latch. This
         * is used to notify test code that preExecute phase for activity configuration change
         * transaction has passed.
         */
        volatile CountDownLatch mTestLatch;
        /**
         * If not {@code null} {@link #onConfigurationChanged(Configuration)} won't return until the
         * latch reaches 0.
         */
        volatile CountDownLatch mConfigLatch;
        /**
         * A latch used to notify tests that we're about to wait for the
         * onPictureInPictureUiStateChanged callback.
         */
        volatile CountDownLatch mPipUiStateLatch;

        private EditText mEditText;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            getWindow().getDecorView().setKeepScreenOn(true);
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            mEditText = new EditText(this);
            setContentView(mEditText);
        }

        @Override
        public void onConfigurationChanged(Configuration config) {
            super.onConfigurationChanged(config);
            mConfig.setTo(config);
            ++mNumOfConfigChanges;

            final CountDownLatch configLatch = mConfigLatch;
            if (configLatch != null) {
                if (mTestLatch != null) {
                    mTestLatch.countDown();
                }
                try {
                    configLatch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }

        @Override
        public boolean onPictureInPictureRequested() {
            mPipRequested = true;
            if (getIntent().getBooleanExtra(PIP_REQUESTED_OVERRIDE_ENTER, false)) {
                enterPictureInPictureMode(new PictureInPictureParams.Builder().build());
                mPipEntered = true;
                // Await for onPictureInPictureUiStateChanged callback if applicable
                if (mPipUiStateLatch != null) {
                    try {
                        mPipUiStateLatch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                }
                return true;
            } else if (getIntent().getBooleanExtra(PIP_REQUESTED_OVERRIDE_SKIP, false)) {
                mPipEnterSkipped = true;
                return false;
            }
            return super.onPictureInPictureRequested();
        }

        @Override
        public void onPictureInPictureUiStateChanged(PictureInPictureUiState pipState) {
            if (mPipUiStateLatch != null && pipState.isTransitioningToPip()) {
                mPipUiStateLatch.countDown();
            }
        }

        boolean pipRequested() {
            return mPipRequested;
        }

        boolean enteredPip() {
            return mPipEntered;
        }

        boolean enterPipSkipped() {
            return mPipEnterSkipped;
        }
    }

    public static class ActivityWindowInfoListener implements
            BiConsumer<IBinder, ActivityWindowInfo> {

        CountDownLatch mCallbackLatch = new CountDownLatch(1);

        @Override
        public void accept(@NonNull IBinder activityToken,
                @NonNull ActivityWindowInfo activityWindowInfo) {
            mCallbackLatch.countDown();
        }

        /**
         * When the test is expecting to receive a callback, waits until the callback is triggered.
         */
        void await() {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            try {
                mCallbackLatch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * Creates and returns a {@link Debug.MemoryInfo} instance populated with deterministic test
     * memory metrics.
     */
    private static Debug.MemoryInfo createTestMemoryInfo(boolean hasSwappedOutPss) {
        final Debug.MemoryInfo memInfo = new Debug.MemoryInfo();
        memInfo.nativePss = 1000;
        memInfo.nativeSwappablePss = 100;
        memInfo.nativeRss = 1200;
        memInfo.nativePrivateDirty = 200;
        memInfo.nativeSharedDirty = 300;
        memInfo.nativePrivateClean = 400;
        memInfo.nativeSharedClean = 500;
        memInfo.nativeSwappedOut = 600;
        memInfo.nativeSwappedOutPss = 700;

        memInfo.dalvikPss = 2000;
        memInfo.dalvikSwappablePss = 200;
        memInfo.dalvikRss = 2200;
        memInfo.dalvikPrivateDirty = 300;
        memInfo.dalvikSharedDirty = 400;
        memInfo.dalvikPrivateClean = 500;
        memInfo.dalvikSharedClean = 600;
        memInfo.dalvikSwappedOut = 700;
        memInfo.dalvikSwappedOutPss = 800;

        memInfo.otherPss = 3000;
        memInfo.otherSwappablePss = 300;
        memInfo.otherRss = 3200;
        memInfo.otherPrivateDirty = 400;
        memInfo.otherSharedDirty = 500;
        memInfo.otherPrivateClean = 600;
        memInfo.otherSharedClean = 700;
        memInfo.otherSwappedOut = 800;
        memInfo.otherSwappedOutPss = 900;

        memInfo.hasSwappedOutPss = hasSwappedOutPss;
        return memInfo;
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly formats the normal (non-full)
     * memory info table with all values set.
     */
    @Test
    public void testDumpMemInfoTable_normal() {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ true);
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoTable(pw, memInfo, /* checkin= */ false,
                /* dumpFullInfo= */ false, /* dumpDalvik= */ true, /* dumpSummaryOnly= */ false,
                /* pid= */ 1234, "testProcess",
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
                   Pss  Private  Private  SwapPss      Rss     Heap     Heap     Heap
                 Total    Dirty    Clean    Dirty    Total     Size    Alloc     Free
                ------   ------   ------   ------   ------   ------   ------   ------
  Native Heap     1000      200      400      700     1200    10000     6000     4000
  Dalvik Heap     2000      300      500      800     2200    20000    12000     8000
      Unknown     3000      400      600      900     3200                          \s
        TOTAL     8400      900     1500     2400     6600    30000    18000    12000
\s
 Dalvik Details
\s
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:      300                           2200
         Native Heap:      200                           1200
                Code:        0                              0
               Stack:        0                              0
            Graphics:        0                              0
       Private Other:     1900
              System:     6000
             Unknown:                                    3200
\s
           TOTAL PSS:     8400            TOTAL RSS:     6600       TOTAL SWAP PSS:     2400
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly formats the memory info table
     * when {@code hasSwappedOutPss} is {@code false}.
     */
    @Test
    public void testDumpMemInfoTable_hasSwappedOutPssFalse() {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ false);
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoTable(pw, memInfo, /* checkin= */ false,
                /* dumpFullInfo= */ false, /* dumpDalvik= */ true, /* dumpSummaryOnly= */ false,
                /* pid= */ 1234, "testProcess",
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
                   Pss  Private  Private     Swap      Rss     Heap     Heap     Heap
                 Total    Dirty    Clean    Dirty    Total     Size    Alloc     Free
                ------   ------   ------   ------   ------   ------   ------   ------
  Native Heap     1000      200      400      600     1200    10000     6000     4000
  Dalvik Heap     2000      300      500      700     2200    20000    12000     8000
      Unknown     3000      400      600      800     3200                          \s
        TOTAL     8400      900     1500     2100     6600    30000    18000    12000
\s
 Dalvik Details
\s
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:      300                           2200
         Native Heap:      200                           1200
                Code:        0                              0
               Stack:        0                              0
            Graphics:        0                              0
       Private Other:     1900
              System:     6000
             Unknown:                                    3200
\s
           TOTAL PSS:     8400            TOTAL RSS:     6600      TOTAL SWAP (KB):     2100
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly formats the full
     * memory info table with all values set.
     */
    @Test
    public void testDumpMemInfoTable_full() {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ true);
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoTable(pw, memInfo, /* checkin= */ false,
                /* dumpFullInfo= */ true, /* dumpDalvik= */ true, /* dumpSummaryOnly= */ false,
                /* pid= */ 1234, "testProcess",
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
                   Pss      Pss   Shared  Private   Shared  Private  SwapPss      Rss     Heap     Heap     Heap
                 Total    Clean    Dirty    Dirty    Clean    Clean    Dirty    Total     Size    Alloc     Free
                ------   ------   ------   ------   ------   ------   ------   ------   ------   ------   ------
  Native Heap     1000      100      300      200      500      400      700     1200    10000     6000     4000
  Dalvik Heap     2000      200      400      300      600      500      800     2200    20000    12000     8000
      Unknown     3000      300      500      400      700      600      900     3200                          \s
        TOTAL     8400      600     1200      900     1800     1500     2400     6600    30000    18000    12000
\s
 Dalvik Details
\s
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:      300                           2200
         Native Heap:      200                           1200
                Code:        0                              0
               Stack:        0                              0
            Graphics:        0                              0
       Private Other:     1900
              System:     6000
             Unknown:                                    3200
\s
           TOTAL PSS:     8400            TOTAL RSS:     6600       TOTAL SWAP PSS:     2400
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly formats the memory info table
     * when only summary information is requested.
     */
    @Test
    public void testDumpMemInfoTable_summaryOnly() {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ true);
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoTable(pw, memInfo, /* checkin= */ false,
                /* dumpFullInfo= */ false, /* dumpDalvik= */ true, /* dumpSummaryOnly= */ true,
                /* pid= */ 1234, "testProcess",
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:      300                           2200
         Native Heap:      200                           1200
                Code:        0                              0
               Stack:        0                              0
            Graphics:        0                              0
       Private Other:     1900
              System:     6000
             Unknown:                                    3200
\s
           TOTAL PSS:     8400            TOTAL RSS:     6600       TOTAL SWAP PSS:     2400
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly formats the memory info table
     * for a frozen process (where {@code dumpDalvik} is {@code false}, {@code dumpSummaryOnly} is
     * {@code true}, zeroed runtime heap metrics are passed, and {@code hasSwappedOutPss} is
     * {@code false}).
     */
    @Test
    public void testDumpMemInfoTable_frozenProcess() {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ false);
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoTable(pw, memInfo, /* checkin= */ false,
                /* dumpFullInfo= */ false, /* dumpDalvik= */ false, /* dumpSummaryOnly= */ true,
                /* pid= */ 1234, "testProcess",
                /* nativeMax= */ 0, /* nativeAllocated= */ 0, /* nativeFree= */ 0,
                /* dalvikMax= */ 0, /* dalvikAllocated= */ 0, /* dalvikFree= */ 0);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:      300                           2200
         Native Heap:      200                           1200
                Code:        0                              0
               Stack:        0                              0
            Graphics:        0                              0
       Private Other:     1900
              System:     6000
             Unknown:                                    3200
\s
           TOTAL PSS:     8400            TOTAL RSS:     6600      TOTAL SWAP (KB):     2100
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly writes only the summary proto
     * fields for a frozen process.
     */
    @Test
    public void testDumpMemInfoTable_proto_frozenProcess() throws Exception {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ false);
        final ProtoOutputStream proto = new ProtoOutputStream();

        ActivityThread.dumpMemInfoTable(proto, memInfo, /* dumpDalvik= */ false,
                /* dumpSummaryOnly= */ true,
                /* nativeMax= */ 0, /* nativeAllocated= */ 0, /* nativeFree= */ 0,
                /* dalvikMax= */ 0, /* dalvikAllocated= */ 0, /* dalvikFree= */ 0);

        assertProtoMemInfoFields(proto, /* expectSummary= */ true,
                /* expectNativeHeap= */ false, /* expectDalvikHeap= */ false,
                /* expectDalvikDetails= */ false);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly writes all proto fields when
     * {@code dumpSummaryOnly} is {@code false} and {@code dumpDalvik} is {@code true}.
     */
    @Test
    public void testDumpMemInfoTable_proto_normal() throws Exception {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ false);
        setDalvikDetailPss(memInfo, Debug.MemoryInfo.OTHER_DALVIK_NORMAL, 100);
        final ProtoOutputStream proto = new ProtoOutputStream();

        ActivityThread.dumpMemInfoTable(proto, memInfo, /* dumpDalvik= */ true,
                /* dumpSummaryOnly= */ false,
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);

        assertProtoMemInfoFields(proto, /* expectSummary= */ true,
                /* expectNativeHeap= */ true, /* expectDalvikHeap= */ true,
                /* expectDalvikDetails= */ true);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoTable} correctly writes proto fields without
     * Dalvik details when {@code dumpSummaryOnly} is {@code false} and {@code dumpDalvik} is
     * {@code false}.
     */
    @Test
    public void testDumpMemInfoTable_proto_withoutDalvikDetails() throws Exception {
        final Debug.MemoryInfo memInfo = createTestMemoryInfo(/* hasSwappedOutPss= */ false);
        setDalvikDetailPss(memInfo, Debug.MemoryInfo.OTHER_DALVIK_NORMAL, 100);
        final ProtoOutputStream proto = new ProtoOutputStream();

        ActivityThread.dumpMemInfoTable(proto, memInfo, /* dumpDalvik= */ false,
                /* dumpSummaryOnly= */ false,
                /* nativeMax= */ 10000, /* nativeAllocated= */ 6000, /* nativeFree= */ 4000,
                /* dalvikMax= */ 20000, /* dalvikAllocated= */ 12000, /* dalvikFree= */ 8000);

        assertProtoMemInfoFields(proto, /* expectSummary= */ true,
                /* expectNativeHeap= */ true, /* expectDalvikHeap= */ true,
                /* expectDalvikDetails= */ false);
    }

    private static void setDalvikDetailPss(Debug.MemoryInfo memInfo, int which, int pss) {
        try {
            final Field field = Debug.MemoryInfo.class.getDeclaredField("otherStats");
            field.setAccessible(true);
            final int[] otherStats = (int[]) field.get(memInfo);
            otherStats[which * Debug.MemoryInfo.NUM_CATEGORIES + Debug.MemoryInfo.OFFSET_PSS] = pss;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to set otherStats", e);
        }
    }

    /**
     * Asserts whether specific memory sections are present or absent in the serialized proto.
     *
     * @param proto the serialized memory info proto output
     * @param expectSummary whether the app summary section is expected
     * @param expectNativeHeap whether the native heap section is expected
     * @param expectDalvikHeap whether the Dalvik heap section is expected
     * @param expectDalvikDetails whether the Dalvik details section is expected
     */
    private static void assertProtoMemInfoFields(ProtoOutputStream proto,
            boolean expectSummary, boolean expectNativeHeap, boolean expectDalvikHeap,
            boolean expectDalvikDetails) throws Exception {
        final ProtoInputStream pis = new ProtoInputStream(proto.getBytes());
        boolean hasSummary = false;
        boolean hasNativeHeap = false;
        boolean hasDalvikHeap = false;
        boolean hasDalvikDetails = false;
        while (pis.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (pis.getFieldNumber()) {
                case (int) MemInfoDumpProto.ProcessMemory.APP_SUMMARY -> hasSummary = true;
                case (int) MemInfoDumpProto.ProcessMemory.NATIVE_HEAP -> hasNativeHeap = true;
                case (int) MemInfoDumpProto.ProcessMemory.DALVIK_HEAP -> hasDalvikHeap = true;
                case (int) MemInfoDumpProto.ProcessMemory.DALVIK_DETAILS -> hasDalvikDetails = true;
                default -> { }
            }
        }
        assertThat(hasSummary).isEqualTo(expectSummary);
        assertThat(hasNativeHeap).isEqualTo(expectNativeHeap);
        assertThat(hasDalvikHeap).isEqualTo(expectDalvikHeap);
        assertThat(hasDalvikDetails).isEqualTo(expectDalvikDetails);
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoNativeAllocations} correctly formats
     * the native allocations section header and metrics table with live metrics.
     */
    @Test
    public void testDumpMemInfoNativeAllocations() {
        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoNativeAllocations(pw);
        pw.flush();

        final String result = sw.toString();
        assertThat(result).contains(" Native Allocations");
        assertThat(result).contains("Count");
        assertThat(result).contains("Total(kB)");
        assertThat(result).contains("------");
    }

    /**
     * Helper method to construct a {@link NativeAllocationRegistry.Metrics} instance via reflection
     * for unit testing.
     */
    private static NativeAllocationRegistry.Metrics createTestNativeAllocationMetrics(
            String className, int mallocedCount, long mallocedBytes,
            int nonmallocedCount, long nonmallocedBytes) throws Exception {
        final Constructor<NativeAllocationRegistry.Metrics> ctor =
                NativeAllocationRegistry.Metrics.class.getDeclaredConstructor(String.class);
        ctor.setAccessible(true);
        final NativeAllocationRegistry.Metrics m = ctor.newInstance(className);

        final Field fMallocedCount =
                NativeAllocationRegistry.Metrics.class.getDeclaredField("mallocedCount");
        fMallocedCount.setAccessible(true);
        fMallocedCount.setInt(m, mallocedCount);

        final Field fMallocedBytes =
                NativeAllocationRegistry.Metrics.class.getDeclaredField("mallocedBytes");
        fMallocedBytes.setAccessible(true);
        fMallocedBytes.setLong(m, mallocedBytes);

        final Field fNonmallocedCount =
                NativeAllocationRegistry.Metrics.class.getDeclaredField("nonmallocedCount");
        fNonmallocedCount.setAccessible(true);
        fNonmallocedCount.setInt(m, nonmallocedCount);

        final Field fNonmallocedBytes =
                NativeAllocationRegistry.Metrics.class.getDeclaredField("nonmallocedBytes");
        fNonmallocedBytes.setAccessible(true);
        fNonmallocedBytes.setLong(m, nonmallocedBytes);

        return m;
    }

    /**
     * Verifies that {@link ActivityThread#dumpMemInfoNativeAllocations} correctly formats
     * native allocation metrics grouped by Bitmap, HardwareBuffer, and Other categories.
     */
    @Test
    public void testDumpMemInfoNativeAllocations_withMetrics() throws Exception {
        final NativeAllocationRegistry.Metrics bitmapMetrics = createTestNativeAllocationMetrics(
                "android.graphics.Bitmap",
                /* mallocedCount= */ 10,
                /* mallocedBytes= */ 20480L,
                /* nonmallocedCount= */ 0,
                /* nonmallocedBytes= */ 0L);
        final NativeAllocationRegistry.Metrics hwBufferMetrics = createTestNativeAllocationMetrics(
                "android.hardware.HardwareBuffer",
                /* mallocedCount= */ 2,
                /* mallocedBytes= */ 1048576L,
                /* nonmallocedCount= */ 0,
                /* nonmallocedBytes= */ 0L);
        final NativeAllocationRegistry.Metrics otherMetrics = createTestNativeAllocationMetrics(
                "java.lang.String",
                /* mallocedCount= */ 5,
                /* mallocedBytes= */ 5120L,
                /* nonmallocedCount= */ 1,
                /* nonmallocedBytes= */ 2048L);

        final List<NativeAllocationRegistry.Metrics> metricsList = List.of(
                bitmapMetrics, hwBufferMetrics, otherMetrics);

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpMemInfoNativeAllocations(pw, metricsList);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 Native Allocations
                         Count                       Total(kB)
                        ------                         ------
   Bitmap (malloced):       10                             20
HardwareBuffer (malloced):        2                           1024
    Other (malloced):        5                              5
 Other (nonmalloced):        1                              2
                """;

        assertThat(result).isEqualTo(expected);
    }

    /** Verifies that {@link ActivityThread#dumpDbStats} correctly formats database statistics. */
    @Test
    public void testDumpDbStats() {
        final SQLiteDebug.PagerStats stats = new SQLiteDebug.PagerStats();
        stats.memoryUsed = 2048 * 1024;
        stats.pageCacheOverflow = 512 * 1024;
        stats.largestMemAlloc = 1024 * 1024;
        stats.dbStats = new ArrayList<>();
        stats.dbStats.add(new SQLiteDebug.DbStats(
                "testConnDb", 100, 4096, /* lookaside= */ 10, /* hits= */ 5, /* misses= */ 2,
                /* cacheSize= */ 20, /* arePoolStats= */ false));
        stats.dbStats.add(new SQLiteDebug.DbStats(
                "testPoolDb", 200, 4096, /* lookaside= */ 0, /* hits= */ 15, /* misses= */ 4,
                /* cacheSize= */ 50, /* arePoolStats= */ true));

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpDbStats(pw, stats);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 SQL
         MEMORY_USED:     2048
  PAGECACHE_OVERFLOW:      512          MALLOC_SIZE:     1024
\s
 DATABASES
      pgsz     dbsz   Lookaside(b) cache hits cache misses cache size  Dbname
PER CONNECTION STATS
         4      400             10     5     2    20  testConnDb
POOL STATS
     cache hits  cache misses    cache size  Dbname
             15             4            50  testPoolDb
                """;

        assertThat(result).isEqualTo(expected);
    }

    /** Verifies that {@link ActivityThread#dumpDbStats} handles empty dbStats gracefully. */
    @Test
    public void testDumpDbStats_emptyDbStats() {
        final SQLiteDebug.PagerStats stats = new SQLiteDebug.PagerStats();
        stats.memoryUsed = 1024 * 1024;
        stats.pageCacheOverflow = 256 * 1024;
        stats.largestMemAlloc = 512 * 1024;
        stats.dbStats = new ArrayList<>();

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpDbStats(pw, stats);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 SQL
         MEMORY_USED:     1024
  PAGECACHE_OVERFLOW:      256          MALLOC_SIZE:      512
\s
                """;

        assertThat(result).isEqualTo(expected);
    }

    /** Verifies that {@link ActivityThread#dumpDbStats} handles null dbStats gracefully. */
    @Test
    public void testDumpDbStats_nullDbStats() {
        final SQLiteDebug.PagerStats stats = new SQLiteDebug.PagerStats();
        stats.memoryUsed = 1024 * 1024;
        stats.pageCacheOverflow = 256 * 1024;
        stats.largestMemAlloc = 512 * 1024;
        stats.dbStats = null;

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpDbStats(pw, stats);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 SQL
         MEMORY_USED:     1024
  PAGECACHE_OVERFLOW:      256          MALLOC_SIZE:      512
\s
                """;

        assertThat(result).isEqualTo(expected);
    }

    /**
     * Verifies that {@link ActivityThread#dumpDbStats} renders blank padding for connection stats
     * when pageSize, dbSize, or lookaside are <= 0.
     */
    @Test
    public void testDumpDbStats_zeroConnectionStats() {
        final SQLiteDebug.PagerStats stats = new SQLiteDebug.PagerStats();
        stats.memoryUsed = 1024 * 1024;
        stats.pageCacheOverflow = 256 * 1024;
        stats.largestMemAlloc = 512 * 1024;
        stats.dbStats = new ArrayList<>();
        stats.dbStats.add(new SQLiteDebug.DbStats(
                "testZeroDb", 0, 0, /* lookaside= */ 0, /* hits= */ 5, /* misses= */ 2,
                /* cacheSize= */ 20, /* arePoolStats= */ false));

        final StringWriter sw = new StringWriter();
        final PrintWriter pw = new PrintWriter(sw);

        ActivityThread.dumpDbStats(pw, stats);
        pw.flush();

        final String result = sw.toString();
        final String expected = """
\s
 SQL
         MEMORY_USED:     1024
  PAGECACHE_OVERFLOW:      256          MALLOC_SIZE:      512
\s
 DATABASES
      pgsz     dbsz   Lookaside(b) cache hits cache misses cache size  Dbname
PER CONNECTION STATS
                                       5     2    20  testZeroDb
POOL STATS
     cache hits  cache misses    cache size  Dbname
                """;

        assertThat(result).isEqualTo(expected);
    }

    @Test
    @EnableFlags(Flags.FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS)
    public void testAcquireProviderInterrupted_releasesConnection() throws Exception {
        verifyAcquireProviderInterruptedBehavior(/* flagEnabled= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS)
    public void testAcquireProviderInterrupted_doesNotReleaseConnection_flagDisabled()
            throws Exception {
        verifyAcquireProviderInterruptedBehavior(/* flagEnabled= */ false);
    }

    @Test
    @EnableFlags(Flags.FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS)
    public void testAcquireProviderTimeout_releasesConnection() throws Exception {
        verifyAcquireProviderTimeoutBehavior(/* flagEnabled= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS)
    public void testAcquireProviderTimeout_doesNotReleaseConnection_flagDisabled()
            throws Exception {
        verifyAcquireProviderTimeoutBehavior(/* flagEnabled= */ false);
    }

    /**
     * Interface representing a test action to be executed within the context of
     * {@link #runAcquireProviderTest(boolean, AcquireProviderTestRunnable)}.
     */
    private interface AcquireProviderTestRunnable {
        /**
         * Runs the test action.
         *
         * @param context the target context for the test.
         * @param mockAm the mocked {@link IActivityManager} instance.
         * @param mockConnection the mocked {@link IBinder} connection.
         * @throws Exception if any error occurs during execution.
         */
        void run(Context context, IActivityManager mockAm, IBinder mockConnection)
                throws Exception;
    }

    /**
     * Helper method to run a test for {@link ActivityThread#acquireProvider} behavior.
     *
     * <p>This method sets up a mocked {@link IActivityManager} and a mocked provider connection,
     * executes the provided test {@code runnable}, and verifies whether the provider connection
     * was cleaned up (removed) based on the {@code flagEnabled} status.
     *
     * @param flagEnabled {@code true} if {@link Flags#FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS}
     *                    is enabled and cleanup is expected; {@code false} otherwise.
     * @param runnable the test action to execute.
     * @throws Exception if any error occurs during reflection setup or test execution.
     */
    private void runAcquireProviderTest(boolean flagEnabled, AcquireProviderTestRunnable runnable)
            throws Exception {
        final IActivityManager originalAm = ActivityManager.getService();
        final IActivityManager mockAm = mock(IActivityManager.class);
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        // Setup mock connection and content provider holder
        final ContentProviderHolder holder = new ContentProviderHolder(new ProviderInfo());
        final IBinder mockConnection = mock(IBinder.class);
        holder.connection = mockConnection;
        holder.provider = null; // Forces waiting on the content provider
        holder.mLocal = false;

        when(mockAm.getContentProvider(any(), any(), any(), anyInt(), anyBoolean()))
                .thenReturn(holder);
        doAnswer(invocation -> {
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
            return null;
        }).when(mockAm).removeContentProvider(any(), anyBoolean());

        // Substitute the Mock ActivityManager
        final Field field = ActivityManager.class.getDeclaredField("IActivityManagerSingleton");
        field.setAccessible(true);
        final Singleton<IActivityManager> singleton = (Singleton<IActivityManager>) field.get(null);
        final Field valField = Singleton.class.getDeclaredField("mInstance");
        valField.setAccessible(true);
        valField.set(singleton, mockAm);

        try {
            runnable.run(context, mockAm, mockConnection);

            if (flagEnabled) {
                // Verify that removeContentProvider was called to clean up the registered
                // connection
                verify(mockAm).removeContentProvider(mockConnection, true);
            } else {
                // Verify that removeContentProvider was NEVER called when flag is disabled
                verify(mockAm, never()).removeContentProvider(any(), anyBoolean());
            }
        } finally {
            // Restore original ActivityManager
            valField.set(singleton, originalAm);
        }
    }

    /**
     * Helper method to verify the behavior of {@link ActivityThread#acquireProvider} when
     * the calling thread is interrupted while waiting for the target provider.
     *
     * <p>When a provider is being acquired, if the provider is not yet ready, the acquiring
     * thread blocks. If the thread is interrupted during this block:
     * <ul>
     *   <li>With {@code flagEnabled} set to {@code true}, the registered connection is removed and
     *       the interrupted status of the thread is restored.
     *   <li>With {@code flagEnabled} set to {@code false}, the connection is not cleaned up and
     *       the thread's interrupted status is cleared.
     * </ul>
     *
     * @param flagEnabled {@code true} if {@link Flags#FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS}
     *                    is enabled; {@code false} otherwise.
     * @throws Exception if any error occurs during reflection or provider acquisition mock setups.
     */
    private void verifyAcquireProviderInterruptedBehavior(boolean flagEnabled) throws Exception {
        runAcquireProviderTest(flagEnabled, (context, mockAm, mockConnection) -> {
            try {
                // Set the thread interrupted status so `wait()` throws immediately
                Thread.currentThread().interrupt();

                final IContentProvider provider = ActivityThread.currentActivityThread()
                        .acquireProvider(context, "test-auth", 0, true);

                // The provider acquisition must fail and return null
                assertThat(provider).isNull();

                if (flagEnabled) {
                    // Verify the interrupted status is restored
                    assertThat(Thread.currentThread().isInterrupted()).isTrue();
                } else {
                    // Verify the interrupted status is NOT restored when flag is disabled
                    assertThat(Thread.currentThread().isInterrupted()).isFalse();
                }
            } finally {
                // Clear interrupted status of the current thread just in case
                Thread.interrupted();
            }
        });
    }

    /**
     * Helper method to verify the behavior of {@link ActivityThread#acquireProvider} when
     * a timeout (or failure) occurs while waiting for the target provider to be published.
     *
     * <p>When a provider is being acquired, if the provider is not yet ready, the acquiring
     * thread blocks. This method simulates a timeout/failure to publish the provider:
     * <ul>
     *   <li>With {@code flagEnabled} set to {@code true}, the registered connection must be
     *       removed (cleaned up).
     *   <li>With {@code flagEnabled} set to {@code false}, the connection is not cleaned up.
     * </ul>
     *
     * @param flagEnabled {@code true} if {@link Flags#FLAG_CLEAN_UP_SPURIOUS_PROVIDER_CONNECTIONS}
     *                    is enabled; {@code false} otherwise.
     * @throws Exception if any error occurs during execution.
     */
    private void verifyAcquireProviderTimeoutBehavior(boolean flagEnabled) throws Exception {
        runAcquireProviderTest(flagEnabled, (context, mockAm, mockConnection) -> {
            final IContentProvider[] acquiredProvider = new IContentProvider[1];
            final Exception[] exception = new Exception[1];
            final CountDownLatch latch = new CountDownLatch(1);

            // Start a separate thread to acquire the provider, as it will block
            Thread thread = new Thread(() -> {
                try {
                    latch.countDown();
                    acquiredProvider[0] = ActivityThread.currentActivityThread()
                            .acquireProvider(context, "test-auth", 0, true);
                } catch (Exception e) {
                    exception[0] = e;
                }
            });

            thread.start();
            latch.await();

            // Wait for the thread to enter TIMED_WAITING state (waiting on the provider lock)
            PollingCheck.waitFor(2000, () -> thread.getState() == Thread.State.TIMED_WAITING);

            // Simulate timeout/failure to publish by notifying the thread with a holder that
            // has a null provider. This will cause acquireProvider to return null and trigger
            // cleanup.
            ContentProviderHolder failedHolder = new ContentProviderHolder(new ProviderInfo());
            failedHolder.provider = null;

            IApplicationThread appThread = ActivityThread.currentActivityThread()
                    .getApplicationThread();
            // published=false signals failure to publish to the waiting thread
            appThread.notifyContentProviderPublishStatus(failedHolder, "test-auth", 0, false);

            thread.join(5000);

            if (thread.isAlive()) {
                thread.interrupt();
                fail("Thread did not wake up after notification");
            }

            if (exception[0] != null) {
                throw exception[0];
            }

            // The acquireProvider call should have returned null due to the timeout/failure
            assertThat(acquiredProvider[0]).isNull();
        });
    }
}
