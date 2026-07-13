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

package com.android.server.wm;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.Display.STATE_ON;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import android.app.WindowConfiguration;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.media.projection.StopReason;
import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.util.TypedValue;
import android.view.ContentRecordingSession;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.SurfaceControl;

import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.input.InputManagerInternal;
import com.android.server.wm.ContentRecorder.MediaProjectionManagerWrapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;


/**
 * Tests for the {@link ContentRecorder} class.
 *
 * Build/Install/Run:
 *  atest WmTests:ContentRecorderTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class ContentRecorderTests extends WindowTestsBase {
    private static IBinder sTaskWindowContainerToken;
    private DisplayContent mVirtualDisplayContent;
    private Task mTask;
    private final ContentRecordingSession mDisplaySession =
            ContentRecordingSession.createDisplaySession(DEFAULT_DISPLAY);
    private final ContentRecordingSession mWaitingDisplaySession =
            ContentRecordingSession.createDisplaySession(DEFAULT_DISPLAY);
    private final ContentRecordingSession mOverlaySession =
            ContentRecordingSession.createOverlaySession(DEFAULT_DISPLAY, 1234, null);
    private ContentRecordingSession mTaskSession;
    private Point mSurfaceSize;
    private ContentRecorder mContentRecorder;
    @Mock private MediaProjectionManagerWrapper mMediaProjectionManagerWrapper;
    private SurfaceControl mRecordedSurface;
    private SurfaceControl mRecordedPointer;

    @Before public void setUp() {
        mDisplayInfo.type = Display.TYPE_VIRTUAL;
        MockitoAnnotations.initMocks(this);

        doReturn(INVALID_DISPLAY).when(mWm.mDisplayManagerInternal).getDisplayIdToMirror(anyInt());
        doReturn(false).when(mWm.mDisplayManagerInternal).isDisplayReadyForMirroring(anyInt());

        // Skip unnecessary operations of relayout.
        spyOn(mWm.mWindowPlacerLocked);
        doNothing().when(mWm.mWindowPlacerLocked).performSurfacePlacement(anyBoolean());

        LocalServices.removeServiceForTest(InputManagerInternal.class);
        LocalServices.addService(InputManagerInternal.class, mock(InputManagerInternal.class));
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.addService(VirtualDeviceManagerInternal.class,
                mock(VirtualDeviceManagerInternal.class));
    }

    @After public void tearDown() {
        LocalServices.removeServiceForTest(InputManagerInternal.class);
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
    }

    private void defaultInit() {
        createContentRecorder(createDefaultDisplayInfo());
    }

    private DisplayInfo createDefaultDisplayInfo() {
        return createDisplayInfo(mDefaultDisplay.getDefaultTaskDisplayArea().getBounds().width(),
                mDefaultDisplay.getDefaultTaskDisplayArea().getBounds().height());
    }

    private DisplayInfo createDisplayInfo(int width, int height) {
        // GIVEN SurfaceControl can successfully mirror the provided surface.
        mSurfaceSize = new Point(width, height);
        mRecordedSurface = surfaceControlMirrors(mSurfaceSize);
        mRecordedPointer = surfaceControlMirrorsWithCrop();

        DisplayInfo displayInfo = mDisplayInfo;
        displayInfo.logicalWidth = width;
        displayInfo.logicalHeight = height;
        displayInfo.state = STATE_ON;
        return displayInfo;
    }

    private void createContentRecorder(DisplayInfo displayInfo) {
        mVirtualDisplayContent = createNewDisplay(displayInfo);
        final int displayId = mVirtualDisplayContent.getDisplayId();
        mContentRecorder = new ContentRecorder(mVirtualDisplayContent,
                mMediaProjectionManagerWrapper);
        spyOn(mVirtualDisplayContent);

        // GIVEN MediaProjection has already initialized the WindowToken of the DisplayArea to
        // record.
        mDisplaySession.setVirtualDisplayId(displayId);
        mDisplaySession.setDisplayToRecord(mDefaultDisplay.mDisplayId);

        // GIVEN there is a window token associated with a task to record.
        sTaskWindowContainerToken = setUpTaskWindowContainerToken(mVirtualDisplayContent);
        mTaskSession = ContentRecordingSession.createTaskSession(
                sTaskWindowContainerToken, 1 /* taskId */);
        mTaskSession.setVirtualDisplayId(displayId);

        // GIVEN MediaProjection is recording as an overlay
        mOverlaySession.setVirtualDisplayId(displayId);
        mOverlaySession.setDisplayToRecord(mDefaultDisplay.mDisplayId);

        // GIVEN a session is waiting for the user to review consent.
        mWaitingDisplaySession.setVirtualDisplayId(displayId);
        mWaitingDisplaySession.setWaitingForConsent(true);
    }

    @Test
    public void testIsCurrentlyRecording() {
        defaultInit();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();

        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testUpdateRecording_display() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testUpdateRecording_externalDisplayWithoutUserConfirmation() {
        mDisplayInfo.type = Display.TYPE_EXTERNAL;
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testUpdateRecording_externalDisplayWithUserConfirmation() {
        doReturn(true).when(mWm.mDisplayManagerInternal).isDisplayReadyForMirroring(anyInt());
        mDisplayInfo.type = Display.TYPE_EXTERNAL;
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testUpdateRecording_display_invalidDisplayIdToMirror() {
        defaultInit();
        ContentRecordingSession session = ContentRecordingSession.createDisplaySession(
                INVALID_DISPLAY);
        mContentRecorder.setContentRecordingSession(session);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testUpdateRecording_display_noDisplayContentToMirror() {
        defaultInit();
        doReturn(null).when(
                mWm.mRoot).getDisplayContent(anyInt());
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testUpdateRecording_task_nullToken() {
        defaultInit();
        ContentRecordingSession session = mTaskSession;
        session.setVirtualDisplayId(mDisplaySession.getVirtualDisplayId());
        session.setTokenToRecord(null);
        mContentRecorder.setContentRecordingSession(session);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
        verify(mMediaProjectionManagerWrapper).stopActiveProjection(StopReason.STOP_ERROR);
    }

    @Test
    public void testUpdateRecording_task_noWindowContainer() {
        defaultInit();
        // Use the window container token of the DisplayContent, rather than task.
        ContentRecordingSession invalidTaskSession = ContentRecordingSession.createTaskSession(
                new WindowContainer.RemoteToken(mDisplayContent), 1 /* taskId */);
        mContentRecorder.setContentRecordingSession(invalidTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
        verify(mMediaProjectionManagerWrapper).stopActiveProjection(StopReason.STOP_ERROR);
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testUpdateRecording_task_noWindowContainer_vdmSession_flagEnabled() {
        defaultInit();

        final VirtualDeviceManagerInternal vdmMock = mock(VirtualDeviceManagerInternal.class);
        final int displayId = mVirtualDisplayContent.getDisplayId();
        doReturn(1).when(vdmMock).getDeviceIdForDisplayId(eq(displayId));
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.addService(VirtualDeviceManagerInternal.class, vdmMock);

        try {
            // 2. Use invalid task session (null window container)
            ContentRecordingSession invalidTaskSession = ContentRecordingSession.createTaskSession(
                    new WindowContainer.RemoteToken(mDisplayContent));
            mContentRecorder.setContentRecordingSession(invalidTaskSession);

            // 3. Update recording
            mContentRecorder.updateRecording();

            // 4. Verify stopActiveProjection is NEVER called (persistent VDM session is preserved)
            assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
            verify(mMediaProjectionManagerWrapper, never()).stopActiveProjection(anyInt());
        } finally {
            // 5. Clean up mock service to avoid test leakage
            LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        }
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MIRROR_WITH_CROP)
    @EnableFlags(com.android.window.flags.Flags.FLAG_SHOW_POINTER_IN_APP_RECORDING)
    public void testUpdateRecording_task_recordPointer() {
        defaultInit();
        mTask.setBounds(new Rect(0, 0, 100, 100));
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        // The mirrored pointer is added to the content of the virtual display.
        verify(mTransaction).reparent(eq(mRecordedPointer),
                eq(mVirtualDisplayContent.getSurfaceControl()));
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MIRROR_WITH_CROP)
    @EnableFlags(com.android.window.flags.Flags.FLAG_SHOW_POINTER_IN_APP_RECORDING)
    public void testUpdateRecording_task_hidePointerWhenLostFocus() {
        defaultInit();
        mTask.setBounds(new Rect(0, 0, 100, 100));
        mContentRecorder.setContentRecordingSession(mTaskSession);
        doReturn(true).when(mTask).isFocused();
        mContentRecorder.updateRecording();
        verify(mTransaction).reparent(eq(mRecordedPointer),
                eq(mVirtualDisplayContent.getSurfaceControl()));

        // Simulate the task losing focus.
        doReturn(false).when(mTask).isFocused();
        mContentRecorder.updateRecording();
        verify(mTransaction).hide(eq(mRecordedPointer));
    }

    @Test
    public void testUpdateRecording_wasPaused() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        mContentRecorder.pauseRecording();
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testUpdateRecording_waitingForConsent() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mWaitingDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();


        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MIRROR_WITH_CROP)
    @EnableFlags(com.android.window.flags.Flags.FLAG_SHOW_POINTER_IN_APP_RECORDING)
    public void testOnDisplayChanged_updatesPointer() {
        defaultInit();
        mTask.setBounds(new Rect(0, 0, 100, 100));
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        verify(mTransaction).reparent(eq(mRecordedPointer),
                eq(mVirtualDisplayContent.getSurfaceControl()));

        clearInvocations(mTransaction);

        SurfaceControl oldPointer = mRecordedPointer;

        DisplayContent newDisplayContent = createNewDisplay(createDefaultDisplayInfo());
        mContentRecorder.onDisplayChanged(newDisplayContent);

        // The previous pointer surface is removed.
        verify(mTransaction).remove(eq(oldPointer));
        // The new mirrored pointer is added to the content of the virtual display.
        verify(mTransaction).reparent(eq(mRecordedPointer),
                eq(mVirtualDisplayContent.getSurfaceControl()));
    }

    @Test
    public void testOnConfigurationChanged_neverRecording() {
        defaultInit();
        mContentRecorder.onConfigurationChanged(ORIENTATION_PORTRAIT, WINDOWING_MODE_FULLSCREEN);

        verify(mTransaction, never()).setPosition(eq(mRecordedSurface), anyFloat(), anyFloat());
        verify(mTransaction, never()).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());
    }

    @Test
    public void testOnConfigurationChanged_resizesSurface() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        // Ensure a different orientation when we check if something has changed.
        @Configuration.Orientation final int lastOrientation =
                mDisplayContent.getConfiguration().orientation == ORIENTATION_PORTRAIT
                        ? ORIENTATION_LANDSCAPE : ORIENTATION_PORTRAIT;
        mContentRecorder.onConfigurationChanged(lastOrientation, WINDOWING_MODE_FULLSCREEN);

        verify(mTransaction, atLeast(2)).setPosition(eq(mRecordedSurface), anyFloat(),
                anyFloat());
        verify(mTransaction, atLeast(2)).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());
    }

    @Test
    public void testOnConfigurationChanged_resizesVirtualDisplay() {
        defaultInit();
        final int newWidth = 55;
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        // The user rotates the device, so the host app resizes the virtual display for the capture.
        resizeDisplay(mDisplayContent, newWidth, mSurfaceSize.y);
        resizeDisplay(mVirtualDisplayContent, newWidth, mSurfaceSize.y);
        mContentRecorder.onConfigurationChanged(
                mDisplayContent.getConfiguration().orientation, WINDOWING_MODE_FULLSCREEN);

        verify(mTransaction, atLeast(2)).setPosition(eq(mRecordedSurface), anyFloat(),
                anyFloat());
        verify(mTransaction, atLeast(2)).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());
    }

    @Test
    public void testOnConfigurationChanged_rotateVirtualDisplay() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        // Change a value that we shouldn't rely upon; it has the wrong type.
        mVirtualDisplayContent.setOverrideOrientation(SCREEN_ORIENTATION_FULL_SENSOR);
        mContentRecorder.onConfigurationChanged(
                mVirtualDisplayContent.getConfiguration().orientation, WINDOWING_MODE_FULLSCREEN);

        // No resize is issued, only the initial transformations when we started recording.
        verify(mTransaction).setPosition(eq(mRecordedSurface), anyFloat(), anyFloat());
        verify(mTransaction).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());
    }

    /**
     * Test that resizing the output surface results in resizing the mirrored content to fit.
     */
    @Test
    public void testOnConfigurationChanged_resizeSurface() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        // Resize the output surface.
        final Point newSurfaceSize = new Point(Math.round(mSurfaceSize.x / 2f), mSurfaceSize.y * 2);
        doReturn(newSurfaceSize).when(mWm.mDisplayManagerInternal).getDisplaySurfaceDefaultSize(
                anyInt());
        mContentRecorder.onConfigurationChanged(
                mVirtualDisplayContent.getConfiguration().orientation, WINDOWING_MODE_FULLSCREEN);

        // No resize is issued, only the initial transformations when we started recording.
        verify(mTransaction, atLeast(2)).setPosition(eq(mRecordedSurface), anyFloat(),
                anyFloat());
        verify(mTransaction, atLeast(2)).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());

    }

    @Test
    public void testOnTaskOrientationConfigurationChanged_resizesSurface() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        Configuration config = mTask.getConfiguration();
        // Ensure a different orientation when we compare.
        @Configuration.Orientation final int orientation =
                config.orientation == ORIENTATION_PORTRAIT ? ORIENTATION_LANDSCAPE
                        : ORIENTATION_PORTRAIT;
        final Rect lastBounds = config.windowConfiguration.getBounds();
        config.orientation = orientation;
        config.windowConfiguration.setBounds(
                new Rect(0, 0, lastBounds.height(), lastBounds.width()));
        mTask.onConfigurationChanged(config);

        verify(mTransaction, atLeast(2)).setPosition(eq(mRecordedSurface), anyFloat(),
                anyFloat());
        verify(mTransaction, atLeast(2)).setMatrix(eq(mRecordedSurface), anyFloat(), anyFloat(),
                anyFloat(), anyFloat());
    }

    @Test
    public void testOnTaskBoundsConfigurationChanged_notifiesCallback() {
        defaultInit();
        mTask.getRootTask().setWindowingMode(WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW);

        final int minWidth = 222;
        final int minHeight = 777;
        final int recordedWidth = 333;
        final int recordedHeight = 999;

        final ActivityInfo info = new ActivityInfo();
        info.windowLayout = createWindowLayoutWithMinSize(minWidth, minHeight,
                mContext.getResources().getDisplayMetrics(), TypedValue.COMPLEX_UNIT_PX);
        mTask.setMinDimensions(info);

        // WHEN a recording is ongoing.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // WHEN a configuration change arrives, and the recorded content is a different size.
        Configuration configuration = mTask.getConfiguration();
        Rect newBounds = new Rect(0, 0, recordedWidth, recordedHeight);
        configuration.windowConfiguration.setBounds(newBounds);
        configuration.windowConfiguration.setAppBounds(newBounds);
        mTask.onConfigurationChanged(configuration);
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN content in the captured DisplayArea is scaled to fit the surface size.
        verify(mTransaction, atLeastOnce()).setMatrix(
                eq(mRecordedSurface), anyFloat(), eq(0f), eq(0f), anyFloat());
        // THEN the resize callback is notified.
        verify(mMediaProjectionManagerWrapper).notifyCaptureBoundsChanged(
                mTaskSession.getContentToRecord(), mTaskSession.getTargetUid(), newBounds);
    }

    @Test
    public void testTaskWindowingModeChanged_changeWindowMode_notifyWindowModeChanged() {
        defaultInit();
        // WHEN a recording is ongoing.
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN the windowing mode change callback is notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mTaskSession.getContentToRecord(),
                        mTaskSession.getTargetUid(), WINDOWING_MODE_FULLSCREEN);

        // WHEN a configuration change arrives, and the task is now multi-window mode.
        mTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);
        Configuration configuration = mTask.getConfiguration();
        mTask.onConfigurationChanged(configuration);

        // THEN windowing mode change callback is notified again.
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mTaskSession.getContentToRecord(),
                mTaskSession.getTargetUid(), WINDOWING_MODE_MULTI_WINDOW);
    }

    @Test
    public void testTaskWindowingModeChanged_sameWindowMode_notifyWindowModeChanged() {
        defaultInit();
        // WHEN a recording is ongoing.
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN the windowing mode change callback is notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mTaskSession.getContentToRecord(),
                        mTaskSession.getTargetUid(), WINDOWING_MODE_FULLSCREEN);

        // WHEN a configuration change arrives, and the task is STILL fullscreen.
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        Configuration configuration = mTask.getConfiguration();
        mTask.onConfigurationChanged(configuration);

        // THEN the windowing mode change callback is NOT called notified again.
        verify(mMediaProjectionManagerWrapper, times(1))
                .notifyWindowingModeChanged(anyInt(), anyInt(), anyInt());
    }

    @Test
    public void testTaskWindowingModeChanged_pip_stopsRecording() {
        defaultInit();
        // WHEN a recording is ongoing.
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // WHEN a configuration change arrives, and the task is now pinned.
        mTask.setWindowingMode(WINDOWING_MODE_PINNED);
        Configuration configuration = mTask.getConfiguration();
        mTask.onConfigurationChanged(configuration);

        // THEN recording is paused.
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testTaskWindowingModeChanged_fullscreen_startsRecording() {
        defaultInit();
        // WHEN a recording is ongoing.
        mTask.setWindowingMode(WINDOWING_MODE_PINNED);
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();

        // WHEN the task is now fullscreen.
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        mContentRecorder.updateRecording();

        // THEN recording is started.
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testStartRecording_notifiesCallback_taskSession() {
        defaultInit();
        // WHEN a recording is ongoing.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN the visibility change & windowing mode change callbacks are notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyActiveProjectionCapturedContentVisibilityChanged(true);
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mTaskSession.getContentToRecord(),
                        mTaskSession.getTargetUid(), mRootWindowContainer.getWindowingMode());
    }

    @Test
    public void testStartRecording_notifiesCallback_displaySession() {
        defaultInit();
        // WHEN a recording is ongoing.
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN the visibility change & windowing mode change callbacks are notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyActiveProjectionCapturedContentVisibilityChanged(true);
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mDisplaySession.getContentToRecord(),
                        mDisplaySession.getTargetUid(), mRootWindowContainer.getWindowingMode());
    }

    @Test
    public void testStartRecording_notifiesCallback_overlaySession() {
        defaultInit();
        // WHEN a recording is ongoing.
        mContentRecorder.setContentRecordingSession(mOverlaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN the visibility change & windowing mode change callbacks are notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyActiveProjectionCapturedContentVisibilityChanged(true);
        verify(mMediaProjectionManagerWrapper)
                .notifyWindowingModeChanged(mOverlaySession.getContentToRecord(),
                        mOverlaySession.getTargetUid(), mRootWindowContainer.getWindowingMode());
    }

    @Test
    public void testStartRecording_taskInPIP_recordingNotStarted() {
        defaultInit();
        // GIVEN a task is in PIP.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mTask.setWindowingMode(WINDOWING_MODE_PINNED);

        // WHEN a recording tries to start.
        mContentRecorder.updateRecording();

        // THEN recording does not start.
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testStartRecording_taskInSplit_recordingStarted() {
        defaultInit();
        // GIVEN a task is in split screen.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mTask.setWindowingMode(WINDOWING_MODE_MULTI_WINDOW);

        // WHEN a recording tries to start.
        mContentRecorder.updateRecording();

        // THEN recording does not start.
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testStartRecording_taskInFullscreen_recordingStarted() {
        defaultInit();
        // GIVEN a task is in FULLSCREEN.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mTask.setWindowingMode(WINDOWING_MODE_FULLSCREEN);

        // WHEN a recording tries to start.
        mContentRecorder.updateRecording();

        // THEN recording does start.
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testStartRecording_overlayRecording_recordingStarted() {
        defaultInit();
        // GIVEN an overlay recording session
        mContentRecorder.setContentRecordingSession(mOverlaySession);

        // WHEN a recording tries to start.
        mContentRecorder.updateRecording();

        // THEN recording does start.
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();
    }

    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    @Test
    public void testStartRecording_shouldShowSystemDecorations_recordingNotStarted() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);

        spyOn(mVirtualDisplayContent.mDisplay);
        doReturn(true).when(mWm.mDisplayWindowSettings)
                .shouldShowSystemDecorsLocked(mVirtualDisplayContent);

        // WHEN a recording tries to start.
        mContentRecorder.updateRecording();

        // THEN recording does not start.
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testOnVisibleRequestedChanged_notifiesCallback() {
        defaultInit();
        // WHEN a recording is ongoing.
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // WHEN the child requests a visibility change.
        boolean isVisibleRequested = true;
        mContentRecorder.onVisibleRequestedChanged(isVisibleRequested);

        // THEN the visibility change callback is notified.
        verify(mMediaProjectionManagerWrapper, atLeastOnce())
                .notifyActiveProjectionCapturedContentVisibilityChanged(isVisibleRequested);

        // WHEN the child requests a visibility change.
        isVisibleRequested = false;
        mContentRecorder.onVisibleRequestedChanged(isVisibleRequested);

        // THEN the visibility change callback is notified.
        verify(mMediaProjectionManagerWrapper)
                .notifyActiveProjectionCapturedContentVisibilityChanged(isVisibleRequested);
    }

    @Test
    public void testOnVisibleRequestedChanged_noRecording_doesNotNotifyCallback() {
        defaultInit();
        // WHEN a recording is not ongoing.
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();

        // WHEN the child requests a visibility change.
        boolean isVisibleRequested = true;
        mContentRecorder.onVisibleRequestedChanged(isVisibleRequested);

        // THEN the visibility change callback is not notified.
        verify(mMediaProjectionManagerWrapper, never())
                .notifyActiveProjectionCapturedContentVisibilityChanged(isVisibleRequested);

        // WHEN the child requests a visibility change.
        isVisibleRequested = false;
        mContentRecorder.onVisibleRequestedChanged(isVisibleRequested);

        // THEN the visibility change callback is not notified.
        verify(mMediaProjectionManagerWrapper, never())
                .notifyActiveProjectionCapturedContentVisibilityChanged(isVisibleRequested);
    }

    @Test
    public void testPauseRecording_pausesRecording() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        mContentRecorder.pauseRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testPauseRecording_neverRecording() {
        defaultInit();
        mContentRecorder.pauseRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testStopRecording_stopsRecording() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();

        mContentRecorder.stopRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testStopRecording_neverRecording() {
        defaultInit();
        mContentRecorder.stopRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testUpdateRecording_task_invalidTokenBinder() {
        defaultInit();
        WindowContainer.RemoteToken invalidToken = mock(WindowContainer.RemoteToken.class);
        ContentRecordingSession session = ContentRecordingSession.createTaskSession(
                invalidToken, 1 /* taskId */);
        session.setVirtualDisplayId(mDisplaySession.getVirtualDisplayId());
        mContentRecorder.setContentRecordingSession(session);
        mContentRecorder.updateRecording();

        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
        verify(mMediaProjectionManagerWrapper).stopActiveProjection(StopReason.STOP_ERROR);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testStopRecording_pausedState_clearsSession() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // Pause recording (sets mRecordedSurface = null)
        mContentRecorder.pauseRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isFalse();
        assertThat(mContentRecorder.isContentRecordingSessionSet()).isTrue();

        // Stop recording while paused - must still clear the session from the controller
        mContentRecorder.stopRecording();
        assertThat(mContentRecorder.isContentRecordingSessionSet()).isFalse();
        assertThat(mWm.mContentRecordingController.getContentRecordingSessionLocked()).isNull();
    }

    @Test
    public void testRemoveTask_stopsRecording() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        mTask.removeImmediately();

        verify(mMediaProjectionManagerWrapper).stopActiveProjection(StopReason.STOP_TARGET_REMOVED);
    }

    @Test
    public void testRemoveTask_stopsRecording_nullSessionShouldNotThrowExceptions() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();
        mContentRecorder.setContentRecordingSession(null);
        mTask.removeImmediately();
    }

    @Test
    public void testUpdateMirroredSurface_capturedAreaResized() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // WHEN attempting to mirror on the virtual display, and the captured content is resized.
        float xScale = 0.7f;
        float yScale = 2f;
        Rect displayAreaBounds = new Rect(0, 0, Math.round(mSurfaceSize.x * xScale),
                Math.round(mSurfaceSize.y * yScale));
        mContentRecorder.updateMirroredSurface(mTransaction, displayAreaBounds, mSurfaceSize);
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        // THEN content in the captured DisplayArea is scaled to fit the surface size.
        verify(mTransaction, atLeastOnce()).setMatrix(mRecordedSurface, 1.0f / yScale, 0, 0,
                1.0f / yScale);
        // THEN captured content is positioned in the centre of the output surface.
        int scaledWidth = Math.round((float) displayAreaBounds.width() / xScale);
        int xInset = (mSurfaceSize.x - scaledWidth) / 2;
        verify(mTransaction, atLeastOnce()).setPosition(mRecordedSurface, xInset, 0);
        // THEN the resize callback is notified.
        verify(mMediaProjectionManagerWrapper).notifyCaptureBoundsChanged(
                mDisplaySession.getContentToRecord(), mDisplaySession.getTargetUid(),  displayAreaBounds);
    }

    @Test
    public void testUpdateMirroredSurface_isotropicPixel() {
        DisplayInfo displayInfo = createDefaultDisplayInfo();
        createContentRecorder(displayInfo);
        mContentRecorder.setContentRecordingSession(mDisplaySession);
        mContentRecorder.updateRecording();
        assertThat(mContentRecorder.isCurrentlyRecording()).isTrue();

        verify(mTransaction, atLeastOnce()).setMatrix(mRecordedSurface, 1, 0, 0, 1);
    }

    @Test
    public void testDisplayContentUpdatesRecording_withoutSurface() {
        defaultInit();
        // GIVEN MediaProjection has already initialized the WindowToken of the DisplayArea to
        // mirror.
        setUpDefaultTaskDisplayAreaWindowToken();

        // WHEN getting the DisplayContent for the new virtual display without providing a valid
        // size from getDisplaySurfaceDefaultSize, i.e. the case of null surface.
        final DisplayContent virtualDisplay =
                mRootWindowContainer.getDisplayContent(mDisplaySession.getVirtualDisplayId());
        doReturn(null).when(mWm.mDisplayManagerInternal).getDisplaySurfaceDefaultSize(anyInt());
        mWm.mContentRecordingController.setContentRecordingSessionLocked(mDisplaySession, mWm);
        virtualDisplay.updateRecording();

        // THEN mirroring is not started, since a null surface indicates the VirtualDisplay is off.
        assertThat(virtualDisplay.isCurrentlyRecording()).isFalse();
    }

    @Test
    public void testDisplayContentUpdatesRecording_withSurface() {
        defaultInit();
        // GIVEN MediaProjection has already initialized the WindowToken of the DisplayArea to
        // mirror.
        setUpDefaultTaskDisplayAreaWindowToken();

        // WHEN getting the DisplayContent for the virtual display with a valid size from
        // getDisplaySurfaceDefaultSize (done by surfaceControlMirrors in setUp).
        final DisplayContent virtualDisplay =
                mRootWindowContainer.getDisplayContent(mDisplaySession.getVirtualDisplayId());
        mWm.mContentRecordingController.setContentRecordingSessionLocked(mDisplaySession, mWm);
        virtualDisplay.updateRecording();

        // THEN mirroring is initiated for the default display's DisplayArea.
        assertThat(virtualDisplay.isCurrentlyRecording()).isTrue();
    }

    @Test
    public void testDisplayContentUpdatesRecording_displayMirroring() {
        defaultInit();
        // GIVEN MediaProjection has already initialized the WindowToken of the DisplayArea to
        // mirror.
        setUpDefaultTaskDisplayAreaWindowToken();

        // GIVEN SurfaceControl can successfully mirror the provided surface.
        surfaceControlMirrors(mSurfaceSize);
        // Initially disable getDisplayIdToMirror since the DMS may create the DC outside the direct
        // call in the test. We need to spy on the DC before updateRecording is called or we can't
        // verify setDisplayMirroring is called
        doReturn(INVALID_DISPLAY).when(mWm.mDisplayManagerInternal).getDisplayIdToMirror(anyInt());

        // WHEN getting the DisplayContent for the new virtual display.
        final DisplayContent virtualDisplay =
                mRootWindowContainer.getDisplayContent(mDisplaySession.getVirtualDisplayId());
        // Return the default display as the value to mirror to ensure the VD with flag mirroring
        // creates a ContentRecordingSession automatically.
        doReturn(DEFAULT_DISPLAY).when(mWm.mDisplayManagerInternal).getDisplayIdToMirror(anyInt());
        clearInvocations(virtualDisplay);
        virtualDisplay.updateRecording();

        // THEN mirroring is initiated for the default display's DisplayArea.
        verify(virtualDisplay).setDisplayMirroring();
        assertThat(virtualDisplay.isCurrentlyRecording()).isTrue();
    }

    /**
     * Creates a WindowToken associated with the default task DisplayArea, in order for that
     * DisplayArea to be mirrored.
     */
    private void setUpDefaultTaskDisplayAreaWindowToken() {
        // GIVEN the default task display area is represented by the WindowToken.
        spyOn(mWm.mWindowContextListenerController);
        doReturn(mDefaultDisplay.getDefaultTaskDisplayArea()).when(
                mWm.mWindowContextListenerController).getContainer(any());
    }

    /**
     * Creates a {@link android.window.WindowContainerToken} associated with a task, in order for
     * that task to be recorded.
     */
    private IBinder setUpTaskWindowContainerToken(DisplayContent displayContent) {
        final Task rootTask = createTask(displayContent);
        mTask = createTaskInRootTask(rootTask, 0 /* userId */);
        // Ensure the task is not empty.
        createActivityRecord(displayContent, mTask);
        return mTask.getTaskInfo().token.asBinder();
    }

    /**
     * SurfaceControl successfully creates a mirrored surface of the given size.
     */
    private SurfaceControl surfaceControlMirrors(Point surfaceSize) {
        // Do not set the parent, since the mirrored surface is the root of a new surface hierarchy.
        SurfaceControl mirroredSurface = new SurfaceControl.Builder()
                .setName("mirroredSurface")
                .setBufferSize(surfaceSize.x, surfaceSize.y)
                .setCallsite("mirrorSurface")
                .build();
        doReturn(mirroredSurface).when(() -> SurfaceControl.mirrorSurface(any()));
        doReturn(mirroredSurface).when(() -> SurfaceControl.mirrorSurface(any(), any()));
        doReturn(surfaceSize).when(mWm.mDisplayManagerInternal).getDisplaySurfaceDefaultSize(
                anyInt());
        return mirroredSurface;
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testStartRecording_overridesDisplayForNonPointerVirtualInputDevice() {
        defaultInit();
        doReturn(true).when(mWm.mDisplayManagerInternal).isDisplayReadyForMirroring(anyInt());
        VirtualDeviceManagerInternal vdmMock =
                LocalServices.getService(VirtualDeviceManagerInternal.class);
        doReturn(1).when(vdmMock).getDeviceIdForDisplayId(anyInt());

        InputManagerInternal inputManagerInternal =
                LocalServices.getService(InputManagerInternal.class);
        clearInvocations(inputManagerInternal);

        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        verify(inputManagerInternal).overrideDisplayForNonPointerVirtualInputDevice(
                eq(mVirtualDisplayContent.getDisplayId()), anyInt());
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testStopRecording_clearsDisplayOverrideForNonPointerVirtualInputDevice() {
        defaultInit();
        doReturn(true).when(mWm.mDisplayManagerInternal).isDisplayReadyForMirroring(anyInt());
        VirtualDeviceManagerInternal vdmMock =
                LocalServices.getService(VirtualDeviceManagerInternal.class);
        doReturn(1).when(vdmMock).getDeviceIdForDisplayId(anyInt());

        mContentRecorder.setContentRecordingSession(mTaskSession);
        mContentRecorder.updateRecording();

        InputManagerInternal inputManagerInternal =
                LocalServices.getService(InputManagerInternal.class);
        clearInvocations(inputManagerInternal);

        mContentRecorder.stopRecording();

        verify(inputManagerInternal).clearDisplayOverrideForNonPointerVirtualInputDevice(
                mVirtualDisplayContent.getDisplayId());
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testIsRecordingContentTask_returnsTrueForTaskSession() {
        defaultInit();
        mContentRecorder.setContentRecordingSession(mTaskSession);
        assertThat(mContentRecorder.isRecordingContentTask()).isTrue();
    }

    /**
     * surfaceControl successfully creates a mirrored surface with cropping.
     */
    private SurfaceControl surfaceControlMirrorsWithCrop() {
        SurfaceControl pointerSurface = new SurfaceControl.Builder()
                .setName("pointerSurface")
                .setBufferSize(100, 100)
                .setCallsite("mirrorPointer")
                .build();
        doReturn(pointerSurface).when(() -> SurfaceControl.mirrorWithCrop(any(), any()));
        doReturn(pointerSurface).when(() -> SurfaceControl.mirrorWithCrop(any(), any(), any()));
        return pointerSurface;
    }
}
