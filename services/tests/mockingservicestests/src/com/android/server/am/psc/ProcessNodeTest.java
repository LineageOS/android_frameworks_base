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

package com.android.server.am.psc;

import static android.app.ActivityManager.PROCESS_CAPABILITY_NONE;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_TOP;

import static com.android.server.am.psc.OomAdjuster.ALL_CPU_TIME_CAPABILITIES;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.ProcessGraph.GlobalArgs;
import static com.android.server.am.psc.ProcessGraph.GraphEdge;
import static com.android.server.am.psc.ProcessGraph.ProcessEdge;
import static com.android.server.am.psc.ProcessGraph.ProcessNode;
import static com.android.server.am.psc.ProcessGraph.ProviderBindingEdge;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.platform.test.annotations.Presubmit;
import android.util.Log;
import android.util.Log.TerribleFailure;
import android.util.Log.TerribleFailureHandler;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.function.Consumer;

@Presubmit
@SuppressWarnings("GuardedBy")
@RunWith(MockitoJUnitRunner.class)
public final class ProcessNodeTest {
    @Mock
    private ProcessRecordInternal mProc;
    @Mock
    private ProcessProviderRecordInternal mPpr;
    @Mock
    private ProcessServiceRecordInternal mPsr;
    @Mock
    private Consumer<GraphEdge> mConsumer;
    @Mock
    private OomAdjuster.GlobalState mGlobalState;
    @Mock
    private OomAdjuster.Constants mConstants;

    private GlobalArgs mArgs;
    private ProcessNode mProcessNode;

    @Before
    public void setUp() {
        mArgs = new GlobalArgs(mGlobalState, mConstants);

        when(mProc.getProviders()).thenReturn(mPpr);
        when(mProc.getServices()).thenReturn(mPsr);
        mProcessNode = new ProcessNode(mProc, /*serviceLock=*/ new Object(),
                /*procLock=*/ new Object());
        final ProcessEdge processEdge = new ProcessEdge(mProcessNode);
        when(mProc.getProcessNode()).thenReturn(mProcessNode);
        when(mProc.getProcessEdge()).thenReturn(processEdge);
    }

    @Test
    public void testIsBackupProcess() {
        when(mGlobalState.getBackupTarget(anyInt())).thenReturn(mProc);
        assertThat(mProcessNode.isBackupProcess(mArgs)).isTrue();

        when(mGlobalState.getBackupTarget(anyInt())).thenReturn(mock(ProcessRecordInternal.class));
        assertThat(mProcessNode.isBackupProcess(mArgs)).isFalse();
    }

    @Test
    public void testIsHeavyWeightProcess() {
        when(mGlobalState.getHeavyWeightProcess()).thenReturn(mProc);
        assertThat(mProcessNode.isHeavyWeightProcess(mArgs)).isTrue();

        when(mGlobalState.getHeavyWeightProcess()).thenReturn(mock(ProcessRecordInternal.class));
        assertThat(mProcessNode.isHeavyWeightProcess(mArgs)).isFalse();

        when(mGlobalState.getHeavyWeightProcess()).thenReturn(null);
        assertThat(mProcessNode.isHeavyWeightProcess(mArgs)).isFalse();
    }

    @Test
    public void testIsHomeProcess() {
        when(mGlobalState.getHomeProcess()).thenReturn(mProc);
        assertThat(mProcessNode.isHomeProcess(mArgs)).isTrue();

        when(mGlobalState.getHomeProcess()).thenReturn(mock(ProcessRecordInternal.class));
        assertThat(mProcessNode.isHomeProcess(mArgs)).isFalse();
    }

    @Test
    public void testIsPreviousProcess() {
        when(mGlobalState.getPreviousProcess()).thenReturn(mProc);
        assertThat(mProcessNode.isPreviousProcess(mArgs)).isTrue();

        when(mGlobalState.getPreviousProcess()).thenReturn(mock(ProcessRecordInternal.class));
        assertThat(mProcessNode.isPreviousProcess(mArgs)).isFalse();

        when(mGlobalState.getPreviousProcess()).thenReturn(null);
        assertThat(mProcessNode.isPreviousProcess(mArgs)).isFalse();
    }

    @Test
    public void testForEachIncomingEdge_PublishedProvider_AcceptsEdge() {
        final ContentProviderRecordInternal cpr = mock(ContentProviderRecordInternal.class);
        // Simulate a published provider by returning a non-null host process.
        when(cpr.getHostProcess()).thenReturn(mProc);

        when(mPsr.numberOfRunningServices()).thenReturn(0);
        when(mPpr.numberOfProviders()).thenReturn(1);
        when(mPpr.getProviderInternalAt(0)).thenReturn(cpr);

        final ContentProviderConnectionInternal conn = mock(
                ContentProviderConnectionInternal.class);
        final ProviderBindingEdge edge = new ProviderBindingEdge(conn);
        when(conn.getProviderBindingEdge()).thenReturn(edge);
        when(conn.getProvider()).thenReturn(cpr);
        // Ensure the edge's source is not the current ProcessNode to allow consumer.accept().
        final ProcessRecordInternal client = mock(ProcessRecordInternal.class);
        when(client.getProcessNode()).thenReturn(mock(ProcessNode.class));
        when(conn.getClient()).thenReturn(client);

        when(cpr.numberOfConnections()).thenReturn(1);
        when(cpr.getConnectionsAt(0)).thenReturn(conn);

        mProcessNode.forEachIncomingEdge(mConsumer);

        // Verify that the consumer accepted the edge.
        verify(mConsumer).accept(edge);
    }

    @Test
    public void testForEachIncomingEdge_UnpublishedProvider_SkipsEdge() {
        final ContentProviderRecordInternal cpr = mock(ContentProviderRecordInternal.class);
        // Simulate an unpublished provider by returning a null host process.
        when(cpr.getHostProcess()).thenReturn(null);

        when(mPsr.numberOfRunningServices()).thenReturn(0);
        when(mPpr.numberOfProviders()).thenReturn(1);
        when(mPpr.getProviderInternalAt(0)).thenReturn(cpr);

        // Even if there are connections, they should be skipped due to the unpublished provider.
        final ContentProviderConnectionInternal conn = mock(
                ContentProviderConnectionInternal.class);
        final ProviderBindingEdge edge = new ProviderBindingEdge(conn);
        when(conn.getProviderBindingEdge()).thenReturn(edge);
        when(conn.getProvider()).thenReturn(cpr);

        when(cpr.numberOfConnections()).thenReturn(1);
        when(cpr.getConnectionsAt(0)).thenReturn(conn);

        mProcessNode.forEachIncomingEdge(mConsumer);

        // Verify that the consumer was never called with any ProviderBindingEdge.
        verify(mConsumer, never()).accept(any(ProviderBindingEdge.class));
    }

    @Test
    public void testHasStartedServices_true() {
        when(mPsr.getNumStartedServices()).thenReturn(1);
        assertThat(mProcessNode.hasStartedServices()).isTrue();

        when(mPsr.getNumStartedServices()).thenReturn(2);
        assertThat(mProcessNode.hasStartedServices()).isTrue();
    }

    @Test
    public void testHasStartedServices_false() {
        when(mPsr.getNumStartedServices()).thenReturn(0);
        assertThat(mProcessNode.hasStartedServices()).isFalse();
    }

    @Test
    public void testUpdateCachedFields_HasUi_NoUi() {
        when(mProc.getHasTopUi()).thenReturn(false);
        when(mProc.getHasVisibleActivities()).thenReturn(false);
        // The process node is not the top app.
        mArgs.updateArgs(PROCESS_STATE_TOP, mock(ProcessNode.class), /*nowMs=*/ 0);

        mProcessNode.updateCachedFields(mArgs);
        assertThat(mProcessNode.hasUi()).isFalse();
    }

    @Test
    public void testUpdateCachedFields_HasUi_TopApp() {
        when(mProc.getHasTopUi()).thenReturn(false);
        when(mProc.getHasVisibleActivities()).thenReturn(false);
        // The process node is the top app.
        mArgs.updateArgs(PROCESS_STATE_TOP, mProcessNode, /*nowMs=*/ 0);

        mProcessNode.updateCachedFields(mArgs);
        assertThat(mProcessNode.hasUi()).isTrue();
    }

    @Test
    public void testUpdateCachedFields_HasUi_HasTopUi() {
        when(mProc.getHasTopUi()).thenReturn(true);
        when(mProc.getHasVisibleActivities()).thenReturn(false);
        mArgs.updateArgs(PROCESS_STATE_TOP, mock(ProcessNode.class), /*nowMs=*/ 0);

        mProcessNode.updateCachedFields(mArgs);
        assertThat(mProcessNode.hasUi()).isTrue();
    }

    @Test
    public void testUpdateCachedFields_HasUi_HasVisibleActivities() {
        when(mProc.getHasTopUi()).thenReturn(false);
        when(mProc.getHasVisibleActivities()).thenReturn(true);
        mArgs.updateArgs(PROCESS_STATE_TOP, mock(ProcessNode.class), /*nowMs=*/ 0);

        mProcessNode.updateCachedFields(mArgs);
        assertThat(mProcessNode.hasUi()).isTrue();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsScreenOnOrAnimating_Awake() {
        when(mGlobalState.isAwake()).thenReturn(true);
        when(mProc.isRunningRemoteAnimation()).thenReturn(false);

        assertThat(mProcessNode.isScreenOnOrAnimating(mArgs)).isTrue();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsScreenOnOrAnimating_RunningRemoteAnimation() {
        when(mGlobalState.isAwake()).thenReturn(false);
        when(mProc.isRunningRemoteAnimation()).thenReturn(true);

        assertThat(mProcessNode.isScreenOnOrAnimating(mArgs)).isTrue();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsScreenOnOrAnimating_NotAwakeNorAnimating() {
        when(mGlobalState.isAwake()).thenReturn(false);
        when(mProc.isRunningRemoteAnimation()).thenReturn(false);

        assertThat(mProcessNode.isScreenOnOrAnimating(mArgs)).isFalse();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsVisibleDozeUiProcess_Matches() {
        when(mGlobalState.getShowingUiWhileDozingProcess()).thenReturn(mProc);

        assertThat(mProcessNode.isVisibleDozeUiProcess(mArgs)).isTrue();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testIsVisibleDozeUiProcess_DoesNotMatch() {
        ProcessRecordInternal otherProc = mock(ProcessRecordInternal.class);
        when(mGlobalState.getShowingUiWhileDozingProcess()).thenReturn(otherProc);

        assertThat(mProcessNode.isVisibleDozeUiProcess(mArgs)).isFalse();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testSetAttachingProcessStates() {
        mProcessNode.setAttachingProcessStates(PROCESS_STATE_CACHED_EMPTY,
                ALL_CPU_TIME_CAPABILITIES);

        assertThat(mProcessNode.getProcState()).isEqualTo(PROCESS_STATE_CACHED_EMPTY);
        assertThat(mProcessNode.getCapability()).isEqualTo(ALL_CPU_TIME_CAPABILITIES);
        assertThat(mProcessNode.getCpuTimeReasons()).isEqualTo(CPU_TIME_REASON_OTHER);
        assertThat(mProcessNode.getImplicitCpuTimeReasons())
                .isEqualTo(IMPLICIT_CPU_TIME_REASON_OTHER);
        assertThat(mProcessNode.hasIntrinsicImplicitCpuTime()).isTrue();
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testSetAttachingProcessStates_MissingCpuTimeCapabilities_LogsWtfAndFixesUp() {
        final TerribleFailure[] captured = new TerribleFailure[1];
        final TerribleFailureHandler prevWtfHandler = Log.setWtfHandler(
                (tag, what, system) -> captured[0] = what);
        try {
            mProcessNode.setAttachingProcessStates(
                    PROCESS_STATE_CACHED_EMPTY, PROCESS_CAPABILITY_NONE);

            assertThat(captured[0]).isNotNull();
            assertThat(captured[0].getMessage()).contains("ALL_CPU_TIME_CAPABILITIES");
            assertThat(mProcessNode.getProcState()).isEqualTo(PROCESS_STATE_CACHED_EMPTY);
            assertThat(mProcessNode.getCapability()).isEqualTo(ALL_CPU_TIME_CAPABILITIES);
            assertThat(mProcessNode.getCpuTimeReasons()).isEqualTo(CPU_TIME_REASON_OTHER);
            assertThat(mProcessNode.getImplicitCpuTimeReasons())
                    .isEqualTo(IMPLICIT_CPU_TIME_REASON_OTHER);
            assertThat(mProcessNode.hasIntrinsicImplicitCpuTime()).isTrue();
        } finally {
            // Restore the original TerribleFailureHandler to prevent polluting subsequent tests.
            Log.setWtfHandler(prevWtfHandler);
        }
    }
}
