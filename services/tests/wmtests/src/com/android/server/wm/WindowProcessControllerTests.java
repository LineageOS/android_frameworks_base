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

package com.android.server.wm;

import static android.app.ApplicationExitInfo.SUBREASON_RAPID_ACTIVITY_LAUNCH;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_UNDEFINED;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.content.pm.ActivityInfo.INSETS_DECOUPLED_CONFIGURATION_ENFORCED;
import static android.content.pm.ActivityInfo.OVERRIDE_ENABLE_INSETS_DECOUPLED_CONFIGURATION;
import static android.content.pm.ActivityInfo.PERSIST_ACROSS_REBOOTS;
import static android.content.res.Configuration.GRAMMATICAL_GENDER_NOT_SPECIFIED;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.never;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.wm.ActivityRecord.State.PAUSED;
import static com.android.server.wm.ActivityRecord.State.PAUSING;
import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.ActivityRecord.State.STARTED;
import static com.android.server.wm.ActivityRecord.State.STOPPED;
import static com.android.server.wm.ActivityRecord.State.STOPPING;
import static com.android.server.wm.ActivityTaskManagerService.APP_SWITCH_ALLOW;
import static com.android.server.wm.ActivityTaskManagerService.RELAUNCH_REASON_WINDOWING_MODE_RESIZE;
import static com.android.server.wm.ActivityTaskManagerService.relaunchReasonToString;
import static com.android.server.wm.ConfigurationContainer.applySizeOverrideIfNeeded;
import static com.android.server.wm.WindowProcessController.MAX_RAPID_ACTIVITY_LAUNCH_COUNT;
import static com.android.server.wm.WindowProcessController.RAPID_ACTIVITY_LAUNCH_MS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ApplicationExitInfo;
import android.app.ClientTransactionHandler;
import android.app.IApplicationThread;
import android.app.servertransaction.ConfigurationChangeItem;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.LocaleList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.Display;
import android.view.DisplayInfo;

import com.android.server.am.psc.ProcessRecordInternal;
import com.android.server.wm.utils.StubOrganizer;
import com.android.window.flags.Flags;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for the {@link WindowProcessController} class.
 *
 * Build/Install/Run:
 *  atest WmTests:WindowProcessControllerTests
 */
@Presubmit
@RunWith(WindowTestRunner.class)
public class WindowProcessControllerTests extends WindowTestsBase {

    WindowProcessController mWpc;
    WindowProcessListener mMockListener;
    StubOrganizer mStubOrganizer;

    @Before
    public void setUp() {
        mMockListener = mock(WindowProcessListener.class);
        final ProcessRecordInternal owner = mock(ProcessRecordInternal.class);

        ApplicationInfo info = mock(ApplicationInfo.class);
        info.packageName = "test.package.name";
        doReturn(true).when(info).isChangeEnabled(INSETS_DECOUPLED_CONFIGURATION_ENFORCED);
        mWpc = new WindowProcessController(
                mAtm, info, null, 0, -1, owner, mMockListener);
        mWpc.setThread(mock(IApplicationThread.class));
        mStubOrganizer = new StubOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(mStubOrganizer);
    }

    @Test
    public void testDisplayAreaConfigurationListener() {
        // By default, the process should not listen to any display area.
        assertNull(mWpc.getDisplayArea());

        // Register to ImeContainer on display 1 as a listener.
        final TestDisplayContent testDisplayContent1 = createTestDisplayContentInContainer();
        final ImeContainer imeContainer1 = testDisplayContent1.getImeContainer();
        mWpc.registerDisplayAreaConfigurationListener(imeContainer1);
        assertTrue(imeContainer1.containsListener(mWpc));
        assertEquals(imeContainer1, mWpc.getDisplayArea());

        // Register to ImeContainer on display 2 as a listener.
        final TestDisplayContent testDisplayContent2 = createTestDisplayContentInContainer();
        final ImeContainer imeContainer2 = testDisplayContent2.getImeContainer();
        mWpc.registerDisplayAreaConfigurationListener(imeContainer2);
        assertFalse(imeContainer1.containsListener(mWpc));
        assertTrue(imeContainer2.containsListener(mWpc));
        assertEquals(imeContainer2, mWpc.getDisplayArea());

        // Null DisplayArea will not change anything.
        mWpc.registerDisplayAreaConfigurationListener(null);
        assertTrue(imeContainer2.containsListener(mWpc));
        assertEquals(imeContainer2, mWpc.getDisplayArea());

        // Unregister listener will remove the wpc from registered display area.
        mWpc.unregisterDisplayAreaConfigurationListener();
        assertFalse(imeContainer1.containsListener(mWpc));
        assertFalse(imeContainer2.containsListener(mWpc));
        assertNull(mWpc.getDisplayArea());

        // Unregistration still work even if the display was removed.
        mWpc.registerDisplayAreaConfigurationListener(imeContainer1);
        assertEquals(imeContainer1, mWpc.getDisplayArea());
        mRootWindowContainer.removeChild(testDisplayContent1);
        mWpc.unregisterDisplayAreaConfigurationListener();
        assertNull(mWpc.getDisplayArea());
    }

    @Test
    public void testDisplayAreaConfigurationListener_verifyConfig() {
        final Rect displayBounds = new Rect(0, 0, 2000, 1000);
        final DisplayContent display = new TestDisplayContent.Builder(
                mAtm, displayBounds.width(), displayBounds.height())
                .setDensityDpi(300)
                .setPosition(DisplayContent.POSITION_TOP)
                .build();
        final ImeContainer imeContainer = display.getImeContainer();

        // Register to the ime container.
        mWpc.registerDisplayAreaConfigurationListener(imeContainer);

        assertEquals(displayBounds, mWpc.getConfiguration().windowConfiguration.getBounds());

        // Resize the ime container.
        final Rect resizeImeBounds = new Rect(0, 0, 1000, 1000);
        imeContainer.setBounds(resizeImeBounds);

        assertEquals(resizeImeBounds, mWpc.getConfiguration().windowConfiguration.getBounds());

        // Register to the display.
        mWpc.registerDisplayAreaConfigurationListener(display);

        assertEquals(displayBounds, mWpc.getConfiguration().windowConfiguration.getBounds());
    }

    @Test
    public void testDestroy_unregistersDisplayAreaListener() {
        final TestDisplayContent testDisplayContent1 = createTestDisplayContentInContainer();
        final ImeContainer imeContainer1 = testDisplayContent1.getImeContainer();
        mWpc.registerDisplayAreaConfigurationListener(imeContainer1);

        mWpc.destroy();

        assertNull(mWpc.getDisplayArea());
    }

    @Test
    public void testSetAnimatingReason() {
        mWpc.addAnimatingReason(WindowProcessController.ANIMATING_REASON_REMOTE_ANIMATION);
        assertTrue(mWpc.isRunningRemoteTransition());
        mWpc.addAnimatingReason(WindowProcessController.ANIMATING_REASON_WAKEFULNESS_CHANGE);
        mWpc.removeAnimatingReason(WindowProcessController.ANIMATING_REASON_REMOTE_ANIMATION);
        assertFalse(mWpc.isRunningRemoteTransition());
        mWpc.removeAnimatingReason(WindowProcessController.ANIMATING_REASON_WAKEFULNESS_CHANGE);
        waitHandlerIdle(mAtm.mH);

        InOrder orderVerifier = Mockito.inOrder(mMockListener);
        orderVerifier.verify(mMockListener).setRunningRemoteAnimation(eq(true));
        orderVerifier.verify(mMockListener).setRunningRemoteAnimation(eq(false));
    }

    @Test
    public void testSetRunningRemoteAnimation() {
        mWpc.setRunningRemoteAnimation(true);
        mWpc.setRunningRemoteAnimation(false);
        waitHandlerIdle(mAtm.mH);

        InOrder orderVerifier = Mockito.inOrder(mMockListener);
        orderVerifier.verify(mMockListener).setRunningRemoteAnimation(eq(true));
        orderVerifier.verify(mMockListener).setRunningRemoteAnimation(eq(false));
    }

    @Test
    public void testConfigurationForSecondaryScreenDisplayArea() {
        // By default, the process should not listen to any display area.
        assertNull(mWpc.getDisplayArea());

        // Register to the ImeContainer on the new display as a listener.
        final DisplayContent display = new TestDisplayContent.Builder(mAtm, 2000, 1000)
                .setDensityDpi(300).setPosition(DisplayContent.POSITION_TOP).build();
        final ImeContainer imeContainer = display.getImeContainer();
        mWpc.registerDisplayAreaConfigurationListener(imeContainer);

        assertEquals(imeContainer, mWpc.getDisplayArea());
        final Configuration expectedConfig = mAtm.mRootWindowContainer.getConfiguration();
        expectedConfig.updateFrom(imeContainer.getConfiguration());
        assertEquals(expectedConfig, mWpc.getConfiguration());
    }

    @Test
    public void testActivityNotOverridingSystemUiProcessConfig() {
        final ComponentName systemUiServiceComponent = mAtm.getSysUiServiceComponentLocked();
        ApplicationInfo applicationInfo = mock(ApplicationInfo.class);
        applicationInfo.packageName = systemUiServiceComponent.getPackageName();
        final ProcessRecordInternal owner = mock(ProcessRecordInternal.class);

        WindowProcessController wpc = new WindowProcessController(
                mAtm, applicationInfo, null, 0, -1, owner, mMockListener);
        wpc.setThread(mock(IApplicationThread.class));

        final ActivityRecord activity = createActivityRecord(wpc);
        wpc.addActivityIfNeeded(activity);
        // System UI owned processes should not be registered for activity config changes.
        assertFalse(wpc.registeredForActivityConfigChanges());
    }

    @Test
    public void testActivityNotOverridingImeProcessConfig() {
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.permission = Manifest.permission.BIND_INPUT_METHOD;
        // Notify WPC that this process has started an IME service.
        mWpc.onServiceStarted(serviceInfo);

        final ActivityRecord activity = createActivityRecord(mWpc);
        mWpc.addActivityIfNeeded(activity);
        // IME processes should not be registered for activity config changes.
        assertFalse(mWpc.registeredForActivityConfigChanges());
    }

    @Test
    public void testActivityNotOverridingAllyProcessConfig() {
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.permission = Manifest.permission.BIND_ACCESSIBILITY_SERVICE;
        // Notify WPC that this process has started an ally service.
        mWpc.onServiceStarted(serviceInfo);

        final ActivityRecord activity = createActivityRecord(mWpc);
        mWpc.addActivityIfNeeded(activity);
        // Ally processes should not be registered for activity config changes.
        assertFalse(mWpc.registeredForActivityConfigChanges());
    }

    @Test
    public void testActivityNotOverridingVoiceInteractionProcessConfig() {
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.permission = Manifest.permission.BIND_VOICE_INTERACTION;
        // Notify WPC that this process has started an voice interaction service.
        mWpc.onServiceStarted(serviceInfo);

        final ActivityRecord activity = createActivityRecord(mWpc);
        mWpc.addActivityIfNeeded(activity);
        // Voice interaction service processes should not be registered for activity config changes.
        assertFalse(mWpc.registeredForActivityConfigChanges());
    }

    @Test
    public void testProcessLevelConfiguration() {
        Configuration config = new Configuration();
        config.windowConfiguration.setActivityType(ACTIVITY_TYPE_HOME);
        mWpc.onRequestedOverrideConfigurationChanged(config);
        assertEquals(ACTIVITY_TYPE_HOME, config.windowConfiguration.getActivityType());
        assertEquals(ACTIVITY_TYPE_UNDEFINED, mWpc.getActivityType());

        mWpc.onMergedOverrideConfigurationChanged(config);
        assertEquals(ACTIVITY_TYPE_HOME, config.windowConfiguration.getActivityType());
        assertEquals(ACTIVITY_TYPE_UNDEFINED, mWpc.getActivityType());

        final int globalSeq = 100;
        mRootWindowContainer.getConfiguration().seq = globalSeq;
        invertOrientation(mWpc.getConfiguration());
        createActivityRecord(mWpc);

        assertTrue(mWpc.registeredForActivityConfigChanges());
        assertEquals("Config seq of process should not be affected by activity",
                mWpc.getConfiguration().seq, globalSeq);
    }

    @Test
    public void testResolveOverrideConfiguration_clearsActivityTypeInRequestedConfig() {
        // Set a requested override configuration with a specific activity type.
        Configuration requestedOverride = new Configuration();
        requestedOverride.windowConfiguration.setActivityType(ACTIVITY_TYPE_HOME);
        mWpc.onRequestedOverrideConfigurationChanged(requestedOverride);

        // After a configuration change, the requested override should have its activity type
        // cleared. This is because resolveOverrideConfiguration modifies the requested config
        // directly.
        assertEquals(ACTIVITY_TYPE_UNDEFINED,
                mWpc.getRequestedOverrideConfiguration().windowConfiguration.getActivityType());

        // And the resolved config should also have it cleared.
        assertEquals(ACTIVITY_TYPE_UNDEFINED,
                mWpc.getResolvedOverrideConfiguration().windowConfiguration.getActivityType());
    }

    @Test
    public void testCachedStateConfigurationChange() throws RemoteException {
        doReturn(true).when(mClientLifecycleManager).scheduleTransactionItemNow(any(), any());
        final IApplicationThread thread = mWpc.getThread();
        final Configuration newConfig = new Configuration(mWpc.getConfiguration());
        newConfig.densityDpi += 100;
        mWpc.mWindowSession = getTestSession();
        mWpc.mWindowSession.onWindowAdded(mock(WindowState.class));
        // Non-cached state will send the change directly.
        mWpc.setReportedProcState(ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND);
        clearInvocations(mClientLifecycleManager);
        mWpc.onConfigurationChanged(newConfig);
        verify(mClientLifecycleManager).scheduleTransactionItem(eq(thread), any());

        // Cached state won't send the change.
        clearInvocations(mClientLifecycleManager);
        mWpc.setReportedProcState(ActivityManager.PROCESS_STATE_CACHED_ACTIVITY);
        newConfig.densityDpi += 100;
        mWpc.onConfigurationChanged(newConfig);
        verify(mClientLifecycleManager, never()).scheduleTransactionItem(eq(thread), any());
        verify(mClientLifecycleManager, never()).scheduleTransactionItems(eq(thread), any());
        verify(mClientLifecycleManager, never()).scheduleTransactionItemNow(eq(thread), any());

        // Cached -> non-cached will send the previous deferred config immediately.
        mWpc.setReportedProcState(ActivityManager.PROCESS_STATE_RECEIVER);
        final ArgumentCaptor<ConfigurationChangeItem> captor =
                ArgumentCaptor.forClass(ConfigurationChangeItem.class);
        verify(mClientLifecycleManager).scheduleTransactionItemNow(
                eq(thread), captor.capture());
        final ClientTransactionHandler client = mock(ClientTransactionHandler.class);
        captor.getValue().preExecute(client);
        verify(client).updatePendingConfiguration(newConfig);
    }

    @Test
    public void testComputeOomAdjFromActivities() {
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setVisibleRequested(true);

        // onStartActivity should refresh the state immediately.
        mWpc.onStartActivity(0 /* topProcessState */, activity.info);
        int flags = mWpc.getActivityStateFlags();
        assertEquals(1 /* minTaskLayer */,
                flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_MASK_MIN_TASK_LAYER);
        final int visibleFlags = ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_WINDOW_VISIBLE
                | ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_TASK;
        flags = mWpc.getActivityStateFlags() & visibleFlags;
        assertEquals(visibleFlags, flags);

        activity.setVisibleRequested(false);
        activity.setState(PAUSED, "test");
        final int exclusiveFlags = ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_VISIBLE
                | ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED
                | ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING;
        flags = mWpc.getActivityStateFlags() & exclusiveFlags;
        assertEquals(ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED, flags);

        activity.setState(STOPPING, "test");
        flags = mWpc.getActivityStateFlags() & exclusiveFlags;
        assertEquals(ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING, flags);

        activity.setState(STOPPED, "test");
        flags = mWpc.getActivityStateFlags() & exclusiveFlags;
        assertEquals(0, flags);

        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");
        activity.makeInvisible();
        flags = mWpc.getActivityStateFlags() & exclusiveFlags;
        assertEquals(ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED, flags);
    }

    @Test
    public void testComputeProcessActivityState() {
        final VisibleActivityProcessTracker tracker = mAtm.mVisibleActivityProcessTracker;
        spyOn(tracker);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setVisibleRequested(true);
        activity.setState(STARTED, "test");

        verify(tracker).onAnyActivityVisible(mWpc);
        assertTrue(mWpc.hasVisibleActivities());

        activity.setState(RESUMED, "test");

        verify(tracker).onActivityResumedWhileVisible(mWpc);
        assertTrue(tracker.hasResumedActivity(mWpc.mUid));

        mAtm.mTopApp = null;
        activity.makeFinishingLocked();
        activity.setState(PAUSING, "test");

        assertFalse(tracker.hasResumedActivity(mWpc.mUid));
        assertTrue(mWpc.hasForegroundActivities());

        activity.setVisibleRequested(false);
        assertTrue("PAUSING is visible", mWpc.hasVisibleActivities());
        activity.setState(PAUSED, "test");
        verify(tracker).onAllActivitiesInvisible(mWpc);
        assertFalse(mWpc.hasVisibleActivities());

        activity.setState(STOPPED, "test");
        assertFalse(mWpc.hasForegroundActivities());
    }

    private ActivityRecord createActivityRecord(WindowProcessController wpc) {
        return new ActivityBuilder(mAtm).setCreateTask(true).setUseProcess(wpc).build();
    }

    @Test
    public void testTopActivityUiModeChangeScheduleConfigChange() {
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setVisibleRequested(true);
        doReturn(true).when(activity).applyAppSpecificConfig(anyInt(), any(), anyInt());
        mWpc.updateAppSpecificSettingsForAllActivitiesInPackage(DEFAULT_COMPONENT_PACKAGE_NAME,
                Configuration.UI_MODE_NIGHT_YES, LocaleList.forLanguageTags("en-XA"),
                GRAMMATICAL_GENDER_NOT_SPECIFIED);
        verify(activity).ensureActivityConfiguration();
    }

    @Test
    public void testTopActivityUiModeChangeForDifferentPackage_noScheduledConfigChange() {
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setVisibleRequested(true);
        mWpc.updateAppSpecificSettingsForAllActivitiesInPackage("com.different.package",
                Configuration.UI_MODE_NIGHT_YES, LocaleList.forLanguageTags("en-XA"),
                GRAMMATICAL_GENDER_NOT_SPECIFIED);
        verify(activity, never()).applyAppSpecificConfig(anyInt(), any(), anyInt());
        verify(activity, never()).ensureActivityConfiguration();
    }

    @Test
    public void testTopActivityDisplayAreaMatchesTopMostActivity_noActivities() {
        assertNull(mWpc.getTopActivityDisplayArea());
    }

    @Test
    public void testTopActivityDisplayAreaMatchesTopMostActivity_singleActivity() {
        final ActivityRecord activityRecord = new ActivityBuilder(mSupervisor.mService).build();
        final TaskDisplayArea expectedDisplayArea = mock(TaskDisplayArea.class);

        when(activityRecord.getDisplayArea())
                .thenReturn(expectedDisplayArea);

        mWpc.addActivityIfNeeded(activityRecord);

        assertEquals(expectedDisplayArea, mWpc.getTopActivityDisplayArea());
    }

    /**
     * Test that top most activity respects z-order.
     */
    @Test
    public void testTopActivityDisplayAreaMatchesTopMostActivity_multipleActivities() {
        final ActivityRecord bottomRecord = new ActivityBuilder(mSupervisor.mService).build();
        final TaskDisplayArea bottomDisplayArea = mock(TaskDisplayArea.class);
        final ActivityRecord topRecord = new ActivityBuilder(mSupervisor.mService).build();
        final TaskDisplayArea topDisplayArea = mock(TaskDisplayArea.class);

        when(bottomRecord.getDisplayArea()).thenReturn(bottomDisplayArea);
        when(topRecord.getDisplayArea()).thenReturn(topDisplayArea);
        doReturn(-1).when(bottomRecord).compareTo(topRecord);
        doReturn(1).when(topRecord).compareTo(bottomRecord);

        mWpc.addActivityIfNeeded(topRecord);
        mWpc.addActivityIfNeeded(bottomRecord);

        assertEquals(topDisplayArea, mWpc.getTopActivityDisplayArea());
    }

    @Test
    public void testOverrideConfigurationApplied() {
        final DisplayContent displayContent = new TestDisplayContent.Builder(mAtm, 1000, 1500)
                .setSystemDecorations(true).setDensityDpi(160).build();
        final DisplayPolicy displayPolicy = displayContent.getDisplayPolicy();
        // Setup the decor insets info.
        final DisplayPolicy.DecorInsets.Info decorInsetsInfo = new DisplayPolicy.DecorInsets.Info();
        decorInsetsInfo.mOverrideConfigInsets.set(new Rect(0, 100, 0, 200));
        decorInsetsInfo.mOverrideNonDecorInsets.set(new Rect(0, 0, 0, 200));
        decorInsetsInfo.mOverrideConfigFrame.set(new Rect(0, 100, 1000, 1300));
        decorInsetsInfo.mOverrideNonDecorFrame.set(new Rect(0, 0, 1000, 1300));
        doReturn(decorInsetsInfo).when(displayPolicy)
                .getDecorInsetsInfo(anyInt(), anyInt(), anyInt());

        final Configuration newParentConfig = displayContent.getConfiguration();
        final Configuration resolvedConfig = new Configuration();

        // Mock the app info to not enforce the decoupled configuration to apply the override.
        final ApplicationInfo appInfo = mock(ApplicationInfo.class);
        doReturn(false).when(appInfo)
                .isChangeEnabled(INSETS_DECOUPLED_CONFIGURATION_ENFORCED);
        doReturn(false).when(appInfo)
                .isChangeEnabled(OVERRIDE_ENABLE_INSETS_DECOUPLED_CONFIGURATION);

        // No value should be set before override.
        assertNull(resolvedConfig.windowConfiguration.getAppBounds());
        applySizeOverrideIfNeeded(
                displayContent,
                appInfo,
                newParentConfig,
                resolvedConfig,
                false /* optsOutEdgeToEdge */,
                false /* hasFixedRotationTransform */,
                false /* hasCompatDisplayInsets */,
                null /* task */);

        // Assert the override config insets are applied.
        // Status bars, and all non-decor insets should be deducted for the config screen size.
        assertEquals(1200, resolvedConfig.screenHeightDp);
        // Only the non-decor insets should be deducted for the app bounds.
        assertNotNull(resolvedConfig.windowConfiguration.getAppBounds());
        assertEquals(1300, resolvedConfig.windowConfiguration.getAppBounds().height());
    }

    @Test
    public void testGetCrashTag_desktopModeFalse() {
        doReturn(false).when(() -> DesktopModeHelper.canEnterDesktopMode(mContext));
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setWindowingMode(WINDOWING_MODE_FREEFORM);

        assertNull(mWpc.getCrashTag());
    }

    @Test
    public void testGetCrashTag_desktopModeFalse_relaunchReason() {
        doReturn(false).when(() -> DesktopModeHelper.canEnterDesktopMode(mContext));
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.mRelaunchReason = RELAUNCH_REASON_WINDOWING_MODE_RESIZE;

        assertEquals(
                "Relaunch-Reason=" + relaunchReasonToString(RELAUNCH_REASON_WINDOWING_MODE_RESIZE),
                mWpc.getCrashTag());
    }

    @Test
    public void testGetCrashTag_desktopModeTrue_freeform() {
        doReturn(true).when(() -> DesktopModeHelper.canEnterDesktopMode(mContext));
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.getTask().setWindowingMode(WINDOWING_MODE_FREEFORM);

        assertEquals("Freeform-Tasks=1", mWpc.getCrashTag());
    }

    @Test
    public void testGetCrashTag_desktopModeTrue_freeformOnExternalDisplay() {
        doReturn(true).when(() -> DesktopModeHelper.canEnterDesktopMode(mContext));
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.copyFrom(mDisplayInfo);
        displayInfo.type = Display.TYPE_EXTERNAL;
        final DisplayContent dc = createNewDisplay(displayInfo);

        final TaskBuilder taskBuilder = new TaskBuilder(mSupervisor);
        final Task task = taskBuilder.setDisplay(dc).setWindowingMode(
                WINDOWING_MODE_FREEFORM).build();
        mWpc.addRecentTask(task);

        assertEquals(
                "Freeform-Tasks=1 Tasks-On-External-Display=1 Tasks-On-Secondary-Display=1",
                mWpc.getCrashTag());
    }

    @Test
    public void testStopAndKillProcess_rootPersistableActivity_isStoppedAnKilled() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.getTask().mHandlePackageUpdate = true;
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity.setState(RESUMED, "test");
        spyOn(activity);

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(activity, never()).stopIfPossible();
        assertEquals(o.mUpdatingTaskInfos.get(0).taskId, activity.getTask().mTaskId);

        mWpc.onActivityStopped(activity);
        mWpc.onTaskPackageUpdateHandled(activity.getTask());

        verify(mAtm).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_rootPersistableActivity_taskNotHandled_doesNothing() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.getTask().mHandlePackageUpdate = true;
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity.setState(RESUMED, "test");
        spyOn(activity);

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(activity, never()).stopIfPossible();
        assertEquals(o.mUpdatingTaskInfos.get(0).taskId, activity.getTask().mTaskId);

        mWpc.onActivityStopped(activity);

        verify(mAtm, never()).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_notHandled_rootPersistableActivity_isStoppedAnKilled() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        final Task task = activity.getTask();
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity.setState(RESUMED, "test");
        spyOn(activity);
        spyOn(task);

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(task).moveTaskToBack(task);
        verify(activity).stopIfPossible();

        // Set state to STOPPING, or ActivityRecord#activityStoppedLocked() call will be ignored.
        mWpc.onActivityStopped(activity);
        waitHandlerIdle(mAtm.mH);

        verify(mAtm).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_noActivitiesToStopTaskHandled_killsProcess() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.getTask().mHandlePackageUpdate = true;
        activity.setState(STOPPED, "test");

        mWpc.stopAndKillProcessForUpdate(activity.packageName);
        assertEquals(o.mUpdatingTaskInfos.get(0).taskId, activity.getTask().mTaskId);

        mWpc.onTaskPackageUpdateHandled(activity.getTask());
        verify(activity, never()).stopIfPossible();
        verify(mAtm).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_noActivitiesToStop_taskHandled_wrongPkg_doesNotNotify() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.getTask().mHandlePackageUpdate = true;
        activity.setState(STOPPED, "test");

        mWpc.stopAndKillProcessForUpdate("wrong.pkg");
        mWpc.onTaskPackageUpdateHandled(activity.getTask());

        assertTrue(o.mUpdatingTaskInfos.isEmpty());
    }

    @Test
    public void testStopAndKillProcess_noActivitiesToStopTaskNotHandled_killsProcess() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setState(STOPPED, "test");

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(activity, never()).stopIfPossible();
        verify(mAtm).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_noHandlePackageUpdate_noActivitiesToStop_killsProcess() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.setState(STOPPED, "test");

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(activity, never()).stopIfPossible();
        verify(mAtm).onProcessReadyToBeKilled(activity.packageName, mWpc);
    }

    @Test
    public void testStopAndKillProcess_handlePackageUpdateOnRoot_marksLeafUpdating() {
        class PackageUpdateOrganizer extends StubOrganizer {
            List<ActivityManager.RunningTaskInfo> mUpdatingTaskInfos = new ArrayList<>();

            @Override
            public void onPackageUpdateRequested(
                    List<ActivityManager.RunningTaskInfo> updatingTaskInfos) {
                mUpdatingTaskInfos = updatingTaskInfos;
            }
        }
        final PackageUpdateOrganizer o = new PackageUpdateOrganizer();
        mWm.mAtmService.mTaskOrganizerController.registerTaskOrganizer(o);
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity = createActivityRecord(mWpc);
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity.setState(RESUMED, "test");

        // Set up root task
        final Task rootTask = createTask(mDisplayContent, WINDOWING_MODE_MULTI_WINDOW,
                ACTIVITY_TYPE_STANDARD);
        activity.getTask().setParent(rootTask);
        activity.getTask().mTaskOrganizer = o;
        rootTask.mHandlePackageUpdate = true;
        spyOn(activity);

        mWpc.stopAndKillProcessForUpdate(activity.packageName);

        verify(activity, never()).stopIfPossible();
        assertEquals(o.mUpdatingTaskInfos.get(0).taskId, activity.getTask().mTaskId);
    }

    @Test
    public void testOnActivityStoppedForUpdate_killsProcessWhenLastActivityStopped() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity1 = createActivityRecord(mWpc);
        activity1.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity1.setState(RESUMED, "test");
        spyOn(activity1);
        final ActivityRecord activity2 = createActivityRecord(mWpc);
        activity2.info.persistableMode = PERSIST_ACROSS_REBOOTS;
        activity2.setState(RESUMED, "test");
        spyOn(activity2);

        mWpc.stopAndKillProcessForUpdate(activity1.packageName);
        verify(activity1).stopIfPossible();
        verify(activity2).stopIfPossible();

        mWpc.onActivityStopped(activity1);
        verify(mAtm, never()).onProcessReadyToBeKilled(activity1.packageName, mWpc);

        mWpc.onActivityStopped(activity2);
        verify(mAtm).onProcessReadyToBeKilled(activity1.packageName, mWpc);
    }

    @Test
    public void testOnActivityStoppedForUpdate_noActivitiesToBeStopped_doesNothing() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final ActivityRecord activity1 = createActivityRecord(mWpc);
        activity1.setState(STOPPED, "test");
        spyOn(activity1);

        mWpc.onActivityStopped(activity1);

        verify(mAtm, never()).onProcessReadyToBeKilled(activity1.packageName, mWpc);
    }

    @Test
    public void testSetThreadNull_removesProcessFromStoppingMap() {
        // Spy on ActivityTaskManagerService to verify the method call
        spyOn(mAtm);

        // Set the thread to null, simulating the process becoming inactive/killed
        mWpc.setThread(null);

        // Verify that the process is removed from the stopping map
        verify(mAtm).removeProcessFromStoppingMap(eq(mWpc.getPackageList()), eq(mWpc.getPid()));
    }

    /**
     * Verifies that when an application launches activities too rapidly (exceeding the
     * threshold), the process is killed with the correct {@link ApplicationExitInfo} reason.
     */
    @Test
    public void testRapidActivityLaunch_notesCorrectAppExitReason() {
        mAtm.mAmInternal = mock(ActivityManagerInternal.class);
        final Task task = new TaskBuilder(mSupervisor)
                .setCreateActivity(true)
                .build();
        final ActivityRecord activity = task.getTopMostActivity();

        long launchTimeMs = SystemClock.uptimeMillis();
        long lastLaunchTimeMs = launchTimeMs - RAPID_ACTIVITY_LAUNCH_MS / 2;
        // Exceeding the limit should trigger the kill.
        for (int i = 0; i <= MAX_RAPID_ACTIVITY_LAUNCH_COUNT; i++) {
            mWpc.updateRapidActivityLaunch(activity, launchTimeMs, lastLaunchTimeMs);
            lastLaunchTimeMs = launchTimeMs;
            launchTimeMs += RAPID_ACTIVITY_LAUNCH_MS / 2;
        }

        waitHandlerIdle(mAtm.mH);
        verify(mAtm.mAmInternal).killProcess(eq(mWpc.mName), eq(mWpc.mUid), anyString(),
                eq(SUBREASON_RAPID_ACTIVITY_LAUNCH));
    }

    @Test
    public void testComputeProcessActivityState_untrustedDisplay_notVisible() {
        final VisibleActivityProcessTracker tracker = mAtm.mVisibleActivityProcessTracker;
        spyOn(tracker);

        // Create an untrusted display
        final DisplayContent untrustedDisplay = new TestDisplayContent.Builder(mAtm,
                1000 /* width */, 1500 /* height */)
                .build();
        doReturn(false).when(untrustedDisplay).isTrusted();

        // Create a task on that display
        final Task task = createTask(untrustedDisplay);

        // Create an activity in that task associated with our WPC
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();

        // Set the activity as visible requested
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        // Force compute process activity state
        mWpc.computeProcessActivityState();

        // Verify that the process is not considered to have visible activities
        assertFalse(mWpc.hasVisibleActivities());
        assertFalse(mWpc.hasVisibleNotPinnedActivity());
        verify(tracker, never()).onAnyActivityVisible(mWpc);
    }

    @Test
    public void testComputeProcessActivityState_detachedActivity_ignored() {
        final VisibleActivityProcessTracker tracker = mAtm.mVisibleActivityProcessTracker;
        spyOn(tracker);

        // Create a task
        final Task task = createTask(mDisplayContent);
        // Create an activity
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        // Detach the task from display (so activity.getDisplayContent() returns null)
        spyOn(activity);
        doReturn(null).when(activity).getDisplayContent();

        // Clear invocations on tracker because setting up the activity state above
        // might have triggered visibility callbacks while it was still attached.
        // We want to verify that computeProcessActivityState() below does NOT trigger it.
        clearInvocations(tracker);

        mWpc.computeProcessActivityState();

        assertFalse(mWpc.hasVisibleActivities());
        verify(tracker, never()).onAnyActivityVisible(mWpc);
    }

    @Test
    @DisableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testComputeProcessActivityState_freeformTask_perceptible_flagDisabled() {
        final Task task = createTask(mDisplayContent);
        task.setWindowingMode(WINDOWING_MODE_FREEFORM);

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        task.mLayerRank = 2;
        task.mFreeResizeVisibleAreaRatio = 100;

        mWpc.computeProcessActivityState();

        final int flags = mWpc.getActivityStateFlags();
        assertTrue((flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE) != 0);
        assertFalse((flags
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE) != 0);
    }

    @Test
    @DisableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testComputeProcessActivityState_freeformTask_occluded_flagDisabled() {
        final Task task = createTask(mDisplayContent);
        task.setWindowingMode(WINDOWING_MODE_FREEFORM);

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        task.mLayerRank = 2;
        task.mFreeResizeVisibleAreaRatio = 0;

        mWpc.computeProcessActivityState();

        final int flags = mWpc.getActivityStateFlags();
        assertFalse((flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE) != 0);
        assertTrue((flags
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE) != 0);
    }

    @Test
    @DisableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testComputeProcessActivityState_freeResizeTask_flagDisabled_ignored() {
        final Task parentRootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                .build();
        parentRootTask.setCanLeafTasksResizeFreely(true);
        final Task task = new TaskBuilder(mSupervisor)
                .setParentTask(parentRootTask)
                .build();

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        task.mLayerRank = 2;
        task.mFreeResizeVisibleAreaRatio = 100;

        mWpc.computeProcessActivityState();

        final int flags = mWpc.getActivityStateFlags();
        assertFalse((flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE) != 0);
        assertFalse((flags
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE) != 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testComputeProcessActivityState_freeResizeTask_perceptible_flagEnabled() {
        final Task parentRootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                .build();
        parentRootTask.setCanLeafTasksResizeFreely(true);
        final Task task = new TaskBuilder(mSupervisor)
                .setParentTask(parentRootTask)
                .build();

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        task.mLayerRank = 2;
        task.mFreeResizeVisibleAreaRatio = 100;

        mWpc.computeProcessActivityState();

        final int flags = mWpc.getActivityStateFlags();
        assertTrue((flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE) != 0);
        assertFalse((flags
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE) != 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_FREEFORM_DEPRECATION_ENABLED)
    public void testComputeProcessActivityState_freeResizeTask_occluded_flagEnabled() {
        final Task parentRootTask = new TaskBuilder(mSupervisor)
                .setCreatedByOrganizer(true)
                .setWindowingMode(WINDOWING_MODE_MULTI_WINDOW)
                .build();
        parentRootTask.setCanLeafTasksResizeFreely(true);
        final Task task = new TaskBuilder(mSupervisor)
                .setParentTask(parentRootTask)
                .build();

        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        activity.setVisibleRequested(true);
        activity.setState(RESUMED, "test");

        task.mLayerRank = 2;
        task.mFreeResizeVisibleAreaRatio = 0;

        mWpc.computeProcessActivityState();

        final int flags = mWpc.getActivityStateFlags();
        assertFalse((flags & ActivityStateFlags.ACTIVITY_STATE_FLAG_PERCEPTIBLE_FREE_RESIZE) != 0);
        assertTrue((flags
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_VISUALLY_OCCLUDED_FREE_RESIZE) != 0);
    }

    @Test
    public void testHasVisibleNotPinnedActivity_cachedInActivityStateFlags() {
        // 1. Initial state: no activities
        mWpc.computeProcessActivityState();
        assertFalse((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_VISIBLE_NOT_PINNED) != 0);
        assertFalse(mWpc.hasVisibleNotPinnedActivity());

        // 2. Add a PiP activity: visible, but pinned
        final ActivityRecord pipActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setUseProcess(mWpc)
                .build();
        pipActivity.setWindowingMode(WINDOWING_MODE_PINNED);
        pipActivity.setVisibleRequested(true);
        mWpc.computeProcessActivityState();

        assertFalse((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_VISIBLE_NOT_PINNED) != 0);
        assertFalse(mWpc.hasVisibleNotPinnedActivity());

        // 3. Add a visible fullscreen activity: visible and not pinned
        final ActivityRecord fsActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setUseProcess(mWpc)
                .build();
        fsActivity.setVisibleRequested(true);
        mWpc.computeProcessActivityState();

        assertTrue((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_VISIBLE_NOT_PINNED) != 0);
        assertTrue(mWpc.hasVisibleNotPinnedActivity());
    }

    @Test
    public void testHasActivityInVisibleNotPinnedTask_cachedInActivityStateFlags() {
        // 1. Initial state: no activities
        mWpc.computeProcessActivityState();
        assertFalse((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_NOT_PINNED_TASK)
                != 0);
        assertFalse(mWpc.hasActivityInVisibleNotPinnedTask());

        // 2. Add an activity in a visible pinned task
        final Task task = new TaskBuilder(mSupervisor).build();
        task.mLayerRank = 1;
        final ActivityRecord pipActivity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        pipActivity.setWindowingMode(WINDOWING_MODE_PINNED);
        mWpc.computeProcessActivityState();

        assertTrue((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_TASK) != 0);
        assertFalse((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_NOT_PINNED_TASK)
                != 0);
        assertFalse(mWpc.hasActivityInVisibleNotPinnedTask());

        // 3. Add an activity in a visible non-pinned task
        final Task task2 = new TaskBuilder(mSupervisor).build();
        task2.mLayerRank = 1;
        new ActivityBuilder(mAtm)
                .setTask(task2)
                .setUseProcess(mWpc)
                .build();
        mWpc.computeProcessActivityState();

        assertTrue((mWpc.getActivityStateFlags()
                & ActivityStateFlags.ACTIVITY_STATE_FLAG_HAS_ACTIVITY_IN_VISIBLE_NOT_PINNED_TASK)
                != 0);
        assertTrue(mWpc.hasActivityInVisibleNotPinnedTask());
    }

    @Test
    public void testIsExclusivelyInPinnedVisibleTask() {
        // 1. Initial state: no activities
        mWpc.computeProcessActivityState();
        assertFalse(mWpc.isExclusivelyInPinnedVisibleTask());

        // 2. PiP activity in a visible task
        final Task task = new TaskBuilder(mSupervisor).build();
        task.mLayerRank = 1;
        final ActivityRecord pipActivity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        pipActivity.setWindowingMode(WINDOWING_MODE_PINNED);
        mWpc.computeProcessActivityState();

        assertTrue(mWpc.isExclusivelyInPinnedVisibleTask());

        // 3. Add a non-pinned activity in a visible task
        final Task task2 = new TaskBuilder(mSupervisor).build();
        task2.mLayerRank = 1;
        new ActivityBuilder(mAtm)
                .setTask(task2)
                .setUseProcess(mWpc)
                .build();
        mWpc.computeProcessActivityState();

        assertFalse(mWpc.isExclusivelyInPinnedVisibleTask());
    }

    @Test
    public void testBalInPinnedWindowingMode_withA11yService_blocksActivityStart() {
        // Start an accessibility service in the process
        final ServiceInfo a11yService = new ServiceInfo();
        a11yService.permission = Manifest.permission.BIND_ACCESSIBILITY_SERVICE;
        a11yService.applicationInfo = mWpc.mInfo;
        mWpc.onServiceStarted(a11yService);

        // Add a PiP activity in a visible task
        final Task task = new TaskBuilder(mSupervisor).build();
        task.mLayerRank = 1; // Visible task
        final ActivityRecord pipActivity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        pipActivity.setWindowingMode(WINDOWING_MODE_PINNED);
        pipActivity.setVisibleRequested(true);
        mWpc.computeProcessActivityState();

        // Verify that the BAL check evaluates inPinnedWindow as true
        // (blocking BAL for activity starts)
        final BackgroundLaunchProcessController.BalCheckConfiguration activityStartConfig =
                new BackgroundLaunchProcessController.BalCheckConfiguration(
                        /* isCheckingForFgsStart */ false,
                        /* checkVisibility */ true,
                        /* checkOtherExemptions */ true,
                        /* gracePeriod */ 0);
        final BackgroundActivityStartController.BalVerdict verdict =
                mWpc.areBackgroundActivityStartsAllowed(
                        APP_SWITCH_ALLOW,
                        activityStartConfig);
        assertFalse(verdict.allows());
    }

    @Test
    public void testBalInPinnedWindowingMode_withA11yAndFullscreenActivity_allowsLaunch() {
        // Start an accessibility service in the process
        final ServiceInfo a11yService = new ServiceInfo();
        a11yService.permission = Manifest.permission.BIND_ACCESSIBILITY_SERVICE;
        a11yService.applicationInfo = mWpc.mInfo;
        mWpc.onServiceStarted(a11yService);

        // Add a PiP activity
        final ActivityRecord pipActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setUseProcess(mWpc)
                .build();
        pipActivity.setWindowingMode(WINDOWING_MODE_PINNED);
        pipActivity.setVisibleRequested(true);

        // Add a visible fullscreen activity
        final ActivityRecord fsActivity = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setUseProcess(mWpc)
                .build();
        fsActivity.setVisibleRequested(true);
        mWpc.computeProcessActivityState();

        // Verify that the BAL check evaluates inPinnedWindow as false (allowing BAL)
        final BackgroundActivityStartController.BalVerdict verdict =
                mWpc.areBackgroundActivityStartsAllowed(
                        APP_SWITCH_ALLOW,
                        BackgroundLaunchProcessController.CHECK_FOR_FGS_START);
        assertTrue(verdict.allows());
    }

    @Test
    public void testBalInPinnedWindowingMode_withOccludedActivity_blocksLaunch() {
        // Start an accessibility service in the process
        final ServiceInfo a11yService = new ServiceInfo();
        a11yService.permission = Manifest.permission.BIND_ACCESSIBILITY_SERVICE;
        a11yService.applicationInfo = mWpc.mInfo;
        mWpc.onServiceStarted(a11yService);

        // Add an activity in a task, but make it not visible requested (occluded)
        final Task task = new TaskBuilder(mSupervisor).build();
        task.mLayerRank = 1;
        final ActivityRecord occludedActivity = new ActivityBuilder(mAtm)
                .setTask(task)
                .setUseProcess(mWpc)
                .build();
        occludedActivity.setVisibleRequested(false);
        mWpc.computeProcessActivityState();

        // Verify that because the activity is occluded and its task is invisible, BAL is blocked
        final BackgroundActivityStartController.BalVerdict verdict =
                mWpc.areBackgroundActivityStartsAllowed(
                        APP_SWITCH_ALLOW,
                        BackgroundLaunchProcessController.CHECK_FOR_FGS_START);
        assertFalse(verdict.allows());
    }

    private TestDisplayContent createTestDisplayContentInContainer() {
        return new TestDisplayContent.Builder(mAtm, 1000, 1500).build();
    }

    private static void invertOrientation(Configuration config) {
        config.orientation = config.orientation == ORIENTATION_PORTRAIT
                ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;
    }
}
