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

package com.android.server.display;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.SurfaceControl;

import androidx.test.filters.SmallTest;

import com.android.graphics.surfaceflinger.flags.Flags;
import com.android.server.display.ModeRequestManager.RequestStatus;
import com.android.server.display.mode.DisplayModeDirector;
import com.android.server.testutils.OffsettableClock;
import com.android.server.testutils.TestHandler;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@SmallTest
@RunWith(JUnit4.class)
@EnableFlags({Flags.FLAG_MODESET_MULTI_DISPLAY,
        com.android.server.display.feature.flags.Flags.FLAG_ATOMIC_MODE_SET_AGGREGATION_ENABLED})
public class ModeRequestManagerTest {
    private ModeRequestManager mManager;
    private TestHandler mHandler;
    private OffsettableClock mClock;
    private ModeRequestManager.ModeSetter mModeSetter;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() {
        mClock = new OffsettableClock();
        mHandler = new TestHandler(null, mClock);
        mModeSetter = mock(ModeRequestManager.ModeSetter.class);
        mManager = new ModeRequestManager(mHandler, mModeSetter);
        mManager.setLogicalDisplayGetter((device) -> null);
    }

    @Test
    public void testOnUserPreferredModesRequestedLocked() {
        int displayId1 = 1;
        Display.Mode mode1 = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request1 =
                new ModeRequestManager.UserPreferredModeRequest(displayId1, mode1, true);

        int displayId2 = 2;
        Display.Mode mode2 = new Display.Mode(2, 3840, 2160, 120f);
        ModeRequestManager.UserPreferredModeRequest request2 =
                new ModeRequestManager.UserPreferredModeRequest(displayId2, mode2, false);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId1, mockLogicalDisplay(displayId1, 1));
        displays.put(displayId2, mockLogicalDisplay(displayId2, 2));

        assertThat(mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request1, request2},
                displays)).isTrue();

        assertThat(mManager.getStatus(displayId1)).isEqualTo(RequestStatus.IDLE);
        assertThat(mManager.getStatus(displayId2)).isEqualTo(RequestStatus.IDLE);

        // Verify timeout is scheduled but not executed
        verify(mModeSetter, never()).setModes(any());
        mClock.fastForward(5000);
        mHandler.timeAdvance();
        verify(mModeSetter).setModes(any());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testOnUserPreferredModesRequestedLocked_InvalidDisplay() {
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(Display.INVALID_DISPLAY, null,
                        true);
        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, new SparseArray<>());
    }

    @Test
    public void testOnUserPreferredModesRequestedLocked_InProgress() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        assertThat(mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays)).isTrue();
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.IDLE);
    }

    @Test
    public void testClearRequests() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);

        mManager.clearRequests();
        assertThat(mManager.isRequestInProgress(displayId)).isFalse();
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.IDLE);

        // Verify timeout is canceled and not executed after flush
        mHandler.flush();
        verify(mModeSetter, never()).setModes(any());
    }

    @Test
    public void testUpdateStatus() {
        int displayId = 1;
        // initialize
        mManager.updateStatus(displayId, RequestStatus.IDLE);

        // update
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_DEVICE_INFO);

        // Should not downgrade
        mManager.updateStatus(displayId, RequestStatus.IDLE);
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_DEVICE_INFO);

        // should not skip levels
        mManager.updateStatus(displayId, RequestStatus.MODE_SPECS_SET);
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_DEVICE_INFO);
    }

    @Test
    public void testInfoUpdated() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);

        DisplayInfo info = new DisplayInfo();
        info.userPreferredModeId = 1;

        mManager.infoUpdated(displayId, info);
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.DEVICE_INFO_CREATED);
    }

    @Test
    public void testInfoUpdated_Mismatch_DoesNotProgress() {
        int displayId = 1;
        Display.Mode requestedMode = new Display.Mode(1, 1920, 1080, 60f);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(
                                displayId, requestedMode, true)}, displays);
        mManager.waitingForDeviceInfo(displayId);

        // Simulate a mismatch: requested mode 1, but device inforeports mode 2
        DisplayInfo info = new DisplayInfo();
        info.userPreferredModeId = 2;
        mManager.infoUpdated(displayId, info);

        // Status should still be WAITING_FOR_DEVICE_INFO, not DEVICE_INFO_CREATED
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_DEVICE_INFO);
    }

    @Test
    public void testInfoUpdated_NullRequestedMode_MatchesInvalidId() {
        int displayId = 1;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, Display.Mode.INVALID_MODE_ID));

        // Requesting null (reset)
        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new  ModeRequestManager.UserPreferredModeRequest(
                                displayId, null, true)}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);

        DisplayInfo info = new DisplayInfo();
        info.userPreferredModeId = Display.Mode.INVALID_MODE_ID;
        mManager.infoUpdated(displayId, info);

        // Should progress because null matches INVALID_MODE_ID (0)
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.DEVICE_INFO_CREATED);
    }

    @Test
    public void testVotesReady() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        mManager.votesReady(displayId, 1);
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_MODE_SPECS);
    }

    @Test
    public void testVotesReady_Mismatch_DoesNotProgress() {
        int displayId = 1;
        Display.Mode requestedMode = new Display.Mode(1, 1920, 1080, 60f);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(
                                displayId, requestedMode, true)}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        // Mismatch: requested mode 1, but director reports mode 2
        mManager.votesReady(displayId, 2);
        // We do not progress in this case
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.DEVICE_INFO_CREATED);
    }

    @Test
    public void testVotesReady_NullRequestedMode_MatchesInvalidId() {
        int displayId = 1;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, Display.Mode.INVALID_MODE_ID));

        // Requesting null (reset)
        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new  ModeRequestManager.UserPreferredModeRequest(
                                displayId, null, true)}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        mManager.votesReady(displayId, /* userPreferredModeId */ Display.Mode.INVALID_MODE_ID);

        // Should progress because null matches INVALID_MODE_ID (0)
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_MODE_SPECS);
    }

    @Test
    public void testAllDisplaysReachedStatus() {
        int displayId1 = 1;
        int displayId2 = 2;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest r1 =
                new ModeRequestManager.UserPreferredModeRequest(displayId1, mode, true);
        ModeRequestManager.UserPreferredModeRequest r2 =
                new ModeRequestManager.UserPreferredModeRequest(displayId2, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId1, mockLogicalDisplay(displayId1, 1));
        displays.put(displayId2, mockLogicalDisplay(displayId2, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{r1, r2}, displays);

        assertThat(mManager.allDisplaysReachedStatus(RequestStatus.MODE_SPECS_SET)).isFalse();

        // the states must be advanced in order
        mManager.updateStatus(displayId1, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId2, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId1, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId2, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId1, RequestStatus.WAITING_FOR_MODE_SPECS);
        mManager.updateStatus(displayId2, RequestStatus.WAITING_FOR_MODE_SPECS);

        // start by setting only one
        mManager.updateStatus(displayId1, RequestStatus.MODE_SPECS_SET);
        assertThat(mManager.allDisplaysReachedStatus(RequestStatus.MODE_SPECS_SET)).isFalse();

        mManager.updateStatus(displayId2, RequestStatus.MODE_SPECS_SET);
        assertThat(mManager.allDisplaysReachedStatus(RequestStatus.MODE_SPECS_SET)).isTrue();
    }

    @Test
    public void testGetDisplayInfo_ReturnsCachedDuringRequest() {
        int displayId = 1;
        DisplayInfo cachedInfo = new DisplayInfo();
        cachedInfo.displayId = displayId;
        DisplayInfo realInfo = new DisplayInfo();
        realInfo.displayId = displayId;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, cachedInfo));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(
                                displayId, null, true)}, displays);

        // Should return realInfo when IDLE
        assertThat(mManager.getDisplayInfo(displayId, realInfo)).isEqualTo(realInfo);

        // Should return cachedInfo when request is in progress
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        assertThat(mManager.getDisplayInfo(displayId, realInfo)).isEqualTo(cachedInfo);
    }

    @Test
    public void testOnDisplayRemoved_UnblocksBatch() {
        int displayId1 = 1;
        int displayId2 = 2;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId1, mockLogicalDisplay(displayId1, 1));
        displays.put(displayId2, mockLogicalDisplay(displayId2, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId1, null, true),
                        new ModeRequestManager.UserPreferredModeRequest(displayId2, null, true)},
                displays);

        mManager.updateStatus(displayId1, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId1, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId1, RequestStatus.WAITING_FOR_MODE_SPECS);
        mManager.updateStatus(displayId1, RequestStatus.MODE_SPECS_SET);
        assertThat(mManager.allDisplaysReachedStatus(RequestStatus.MODE_SPECS_SET)).isFalse();

        mManager.onDisplayRemoved(displayId2);
        // Now batch is ready because d2 is gone
        assertThat(mManager.allDisplaysReachedStatus(RequestStatus.MODE_SPECS_SET)).isTrue();
    }

    @Test
    public void testGetRollbackData() {
        int displayId = 1;
        Display.Mode oldMode = new Display.Mode(1, 800, 600, 60f);
        DisplayInfo oldInfo = new DisplayInfo();
        oldInfo.userPreferredModeId = 1;
        oldInfo.supportedModes = new Display.Mode[] {oldMode};

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, oldInfo));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(
                                displayId, null, true)}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        ModeRequestManager.UserPreferredModeRequest[] rollback = mManager.getRollbackData();
        assertThat(rollback.length).isEqualTo(1);
        assertThat(rollback[0].mDisplayId).isEqualTo(displayId);
        assertThat(rollback[0].mMode).isEqualTo(oldMode);
    }

    @Test
    public void testTimeoutTriggered() {
        int displayId = 1;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId, null, true)},
                displays);

        // Verify timeout is scheduled but not executed
        verify(mModeSetter, never()).setModes(any());
        mClock.fastForward(5000);
        mHandler.timeAdvance();
        verify(mModeSetter).setModes(any());
    }

    @Test
    public void testCancelAndRollback_ClearsRequests() {
        int displayId = 1;

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId, null, true)},
                displays);
        mManager.updateStatus(displayId, ModeRequestManager.RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, ModeRequestManager.RequestStatus.DEVICE_INFO_CREATED);

        assertThat(mManager.hasActiveRequests()).isTrue();
        mManager.cancelAndRollback();

        assertThat(mManager.hasActiveRequests()).isFalse();
        mHandler.flush();
        verify(mModeSetter, atLeast(1)).setModes(any());
    }

    @Test
    public void testNextRequestQueued() {
        int displayId1 = 1;
        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId1, mockLogicalDisplay(displayId1, 1));

        // Start first request (timeout 5000ms)
        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId1, null, true)},
                displays);

        // Add a pending request (timeout 2500ms)
        int displayId2 = 2;
        mManager.addNewPendingRequests(new ModeRequestManager.UserPreferredModeRequest[]{
                new ModeRequestManager.UserPreferredModeRequest(displayId2, null, true)});

        // Advance time to trigger only the "info addition" timeout (2500ms)
        mClock.fastForward(2500);
        mHandler.timeAdvance();

        // Since it's queued (first batch is still active), status is still not tracked in mStates
        assertThat(mManager.isRequestInProgress(displayId2)).isFalse();

        // Trigger the timeout for the first batch (5000ms total)
        mClock.fastForward(2500);
        mHandler.timeAdvance();

        // After d1 times out, it calls clearRequests() which should trigger
        // addPendingRequestsToFlow() and it should call mModeSetter.setModes for d2.
        verify(mModeSetter, atLeast(1)).setModes(any());

        // In the real system, the listener (DMS) would call onUserPreferredModesRequestedLocked
        // for the new requests.
        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId2, null, true)},
                displays);

        assertThat(mManager.isRequestInProgress(displayId1)).isFalse();
        assertThat(mManager.isRequestInProgress(displayId2)).isTrue();
    }

    @Test
    public void testCancelAndRollback_NoActiveRequests() {
        mManager.cancelAndRollback();
        verifyNoInteractions(mModeSetter);
    }

    @Test
    public void testPendingDisplay_Aggregation() {
        String uniqueId1 = "unique_id_1";
        int displayId1 = 1;
        DisplayInfo info1 = new DisplayInfo();
        info1.displayId = displayId1;

        String uniqueId2 = "unique_id_2";
        int displayId2 = 2;
        DisplayInfo info2 = new DisplayInfo();
        info2.displayId = displayId2;

        // 1. Add first pending display
        mManager.onDisplayConnected(uniqueId1);
        mManager.mapAddedLogicalDisplay(uniqueId1, info1);

        // Verify not yet added to flow (status is IDLE)
        assertThat(mManager.getStatus(displayId1)).isEqualTo(RequestStatus.IDLE);

        // 2. Add second pending display (should reschedule timeout)
        mManager.onDisplayConnected(uniqueId2);
        mManager.mapAddedLogicalDisplay(uniqueId2, info2);

        assertThat(mManager.getStatus(displayId2)).isEqualTo(RequestStatus.IDLE);

        // 3. Trigger the timeout for the pending batch
        mClock.fastForward(2500);
        mHandler.timeAdvance();

        // 4. Verify both are now in WAITING_FOR_MODE_SPECS
        assertThat(mManager.getStatus(displayId1)).isEqualTo(RequestStatus.WAITING_FOR_MODE_SPECS);
        assertThat(mManager.getStatus(displayId2)).isEqualTo(RequestStatus.WAITING_FOR_MODE_SPECS);

        // Verify cached infos are updated
        assertThat(mManager.getDisplayInfo(displayId1, null)).isEqualTo(info1);
        assertThat(mManager.getDisplayInfo(displayId2, null)).isEqualTo(info2);
    }

    @Test
    public void testMapPendingLogicalDisplay_WithoutAddPending_DoesNothing() {
        String uniqueId = "unique_id";
        int displayId = 1;
        DisplayInfo info = new DisplayInfo();
        info.displayId = displayId;

        // Map without adding to pending devices first
        mManager.mapAddedLogicalDisplay(uniqueId, info);

        // Flush handler
        mHandler.flush();

        // Verify it did NOT advance to DEVICE_INFO_CREATED
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.IDLE);
    }

    @Test
    public void testOnLogicalDisplayUpdated() {
        int displayId = 1;
        int modeId = 1;
        Display.Mode mode = new Display.Mode(modeId, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, modeId));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_MODE_SPECS);
        mManager.updateStatus(displayId, RequestStatus.MODE_SPECS_SET);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_SF);

        DisplayInfo newInfo = new DisplayInfo();
        newInfo.userPreferredModeId = modeId;
        newInfo.modeId = modeId;

        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.modeId = modeId;

        DisplayDevice displayDevice = mock(DisplayDevice.class);
        when(displayDevice.getDisplayDeviceInfoLocked()).thenReturn(displayDeviceInfo);
        mManager.onModeAndFrameRateOverridesChanged(displayDevice, true);
        assertThat(mManager.onLogicalDisplayUpdated(displayId, newInfo, displayDevice)).isTrue();
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_HWC);
        assertThat(mManager.getDisplayInfo(displayId, null)).isEqualTo(newInfo);
    }

    @Test
    public void testOnLogicalDisplayUpdated_Mismatch_DoesNotProgress() {
        int displayId = 1;
        int modeId = 1;
        int mismatchModeId = 2;
        Display.Mode mode = new Display.Mode(modeId, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, modeId));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_MODE_SPECS);
        mManager.updateStatus(displayId, RequestStatus.MODE_SPECS_SET);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_SF);

        DisplayInfo mismatchInfo = new DisplayInfo();
        mismatchInfo.modeId = mismatchModeId;

        DisplayDeviceInfo displayDeviceInfo = new DisplayDeviceInfo();
        displayDeviceInfo.modeId = modeId;

        DisplayDevice displayDevice = mock(DisplayDevice.class);
        when(displayDevice.getDisplayDeviceInfoLocked()).thenReturn(displayDeviceInfo);
        mManager.onModeAndFrameRateOverridesChanged(displayDevice, true);

        assertThat(mManager.onLogicalDisplayUpdated(displayId, mismatchInfo, displayDevice))
                .isFalse();

        // Should NOT progress to WAITING_FOR_HWC
        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_SF);
    }

    @Test
    public void testOnDisplayModeChange_Success_ClearsRequests() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);

        IBinder applyToken = mManager.getActiveApplyToken();
        assertThat(applyToken).isNotNull();
        assertThat(mManager.hasActiveRequests()).isTrue();

        mManager.onDisplayModeChange(applyToken, SurfaceControl.ModeChangeResult.SUCCESS);

        assertThat(mManager.hasActiveRequests()).isFalse();
        assertThat(mManager.getActiveApplyToken()).isNull();
    }

    @Test
    public void testOnDisplayModeChange_Failure_CancelsAndRollsBack() {
        int displayId = 1;
        Display.Mode oldMode = new Display.Mode(1, 800, 600, 60f);
        DisplayInfo oldInfo = new DisplayInfo();
        oldInfo.userPreferredModeId = 1;
        oldInfo.supportedModes = new Display.Mode[] {oldMode};

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, oldInfo));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId, null, true)},
                        displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        IBinder applyToken = mManager.getActiveApplyToken();
        assertThat(applyToken).isNotNull();

        mManager.onDisplayModeChange(applyToken, SurfaceControl.ModeChangeResult.FAILURE);

        assertThat(mManager.hasActiveRequests()).isFalse();
        assertThat(mManager.getActiveApplyToken()).isNull();
        mHandler.flush();
        verify(mModeSetter, atLeast(1)).setModes(any());
    }

    @Test
    public void testOnDisplayModeChange_Rejected_CancelsAndRollsBack() {
        int displayId = 1;
        Display.Mode oldMode = new Display.Mode(1, 800, 600, 60f);
        DisplayInfo oldInfo = new DisplayInfo();
        oldInfo.userPreferredModeId = 1;
        oldInfo.supportedModes = new Display.Mode[] {oldMode};

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, oldInfo));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{
                        new ModeRequestManager.UserPreferredModeRequest(displayId, null, true)},
                        displays);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);

        IBinder applyToken = mManager.getActiveApplyToken();
        assertThat(applyToken).isNotNull();

        mManager.onDisplayModeChange(applyToken, SurfaceControl.ModeChangeResult.REJECTED);

        assertThat(mManager.hasActiveRequests()).isFalse();
        assertThat(mManager.getActiveApplyToken()).isNull();
        mHandler.flush();
        verify(mModeSetter, atLeast(1)).setModes(any());
    }

    @Test
    public void testOnDisplayModeChange_MismatchedToken_Ignored() {
        int displayId = 1;
        Display.Mode mode = new Display.Mode(1, 1920, 1080, 60f);
        ModeRequestManager.UserPreferredModeRequest request =
                new ModeRequestManager.UserPreferredModeRequest(displayId, mode, true);

        SparseArray<LogicalDisplay> displays = new SparseArray<>();
        displays.put(displayId, mockLogicalDisplay(displayId, 1));

        mManager.onUserPreferredModesRequestedLocked(
                new ModeRequestManager.UserPreferredModeRequest[]{request}, displays);

        IBinder applyToken = new android.os.Binder();
        mManager.onDisplayModeChange(applyToken, SurfaceControl.ModeChangeResult.SUCCESS);

        assertThat(mManager.hasActiveRequests()).isTrue();
        assertThat(mManager.getActiveApplyToken()).isNotNull();
    }

    @Test
    public void testSetSpecs_NegativeBaseModeId_Ignored() {
        int displayId = 1;
        DisplayDevice device = mock(DisplayDevice.class);
        DisplayModeDirector.DesiredDisplayModeSpecs specs =
                new DisplayModeDirector.DesiredDisplayModeSpecs();
        specs.baseModeId = -1;

        mManager.updateStatus(displayId, RequestStatus.IDLE);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_DEVICE_INFO);
        mManager.updateStatus(displayId, RequestStatus.DEVICE_INFO_CREATED);
        mManager.updateStatus(displayId, RequestStatus.WAITING_FOR_MODE_SPECS);

        mManager.setSpecs(displayId, device, specs);

        assertThat(mManager.getStatus(displayId)).isEqualTo(RequestStatus.WAITING_FOR_MODE_SPECS);
        assertThat(mManager.getSpecs()).doesNotContainKey(device);
    }

    private LogicalDisplay mockLogicalDisplay(int displayId, int modeId) {
        DisplayInfo info = new DisplayInfo();
        info.userPreferredModeId = modeId;
        return mockLogicalDisplay(displayId, info);
    }

    private LogicalDisplay mockLogicalDisplay(int displayId, DisplayInfo info) {
        LogicalDisplay display = mock(LogicalDisplay.class);
        when(display.getDisplayIdLocked()).thenReturn(displayId);
        when(display.getDisplayInfoLocked()).thenReturn(info);
        return display;
    }
}
