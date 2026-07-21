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

import static android.app.ActivityManager.MAX_PROCESS_STATE;
import static android.app.ActivityManager.MIN_PROCESS_STATE;
import static android.app.ActivityManager.PROCESS_STATE_BACKUP;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY_CLIENT;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_RECENT;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_TOP_SLEEPING;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_NONE;
import static android.content.Context.BIND_ABOVE_CLIENT;
import static android.content.Context.BIND_ALLOW_OOM_MANAGEMENT;
import static android.content.Context.BIND_FOREGROUND_SERVICE;
import static android.content.Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE;
import static android.content.Context.BIND_IMPORTANT;
import static android.content.Context.BIND_IMPORTANT_BACKGROUND;
import static android.content.Context.BIND_NOT_FOREGROUND;
import static android.content.Context.BIND_TREAT_LIKE_ACTIVITY;
import static android.content.Context.BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE;
import static android.content.Context.BIND_WAIVE_PRIORITY;

import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING;
import static com.android.server.wm.ActivityStateFlags.ACTIVITY_STATE_FLAG_IS_VISIBLE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.ActivityManager.ProcessState;
import android.platform.test.annotations.Presubmit;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessEdge;
import com.android.server.am.psc.TestGraphElements.TestEdge;
import com.android.server.am.psc.TestGraphElements.TestProcessNode;
import com.android.server.am.psc.TestGraphElements.TestProcessProviderRecord;
import com.android.server.am.psc.TestGraphElements.TestProviderBindingEdge;
import com.android.server.am.psc.TestGraphElements.TestServiceBindingEdge;
import com.android.server.am.psc.TestGraphElements.TestSystemNode;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * Unit tests for {@link ProcStateController}.
 * Build/Install/Run:
 * atest FrameworksServicesTests:ProcStateControllerTest
 * atest FrameworksServicesTestsRavenwood_ProcessStateController:ProcStateControllerTest
 */
@Presubmit
@RavenwoodKeepWholeClass
@SuppressWarnings("GuardedBy")
public class ProcStateControllerTest {
    private OomAdjuster.GlobalState mOomGlobalState;
    private GlobalArgs mGlobalArgs;
    private ProcStateController mProcStateController;

    @Before
    public void setUp() {
        mOomGlobalState = mock(OomAdjuster.GlobalState.class);
        mGlobalArgs = new GlobalArgs(mOomGlobalState, new OomAdjuster.Constants());
        mProcStateController = new ProcStateController(mGlobalArgs, /*serviceLock=*/ new Object(),
                /*procLock=*/ new Object());
    }

    @Test
    public void fullUpdate_DijkstraTraversal() {
        //        ------- [ System Node ]----------
        //       /         |           \           \
        //   (5)/      (10)|        (15)\            \ (7)
        //    v            v             v            v
        //   [A] --(6)--> [B] --(17)--> [C] <--(8)-- [D]
        //    ^ |\        /                           |
        //    |  \__(9)_/                             |
        //    |                                       |
        //    \------------------(10)----------------/
        TestSystemNode systemNode = new TestSystemNode();
        TestProcessNode nodeA = new TestProcessNode.Builder().build();
        TestProcessNode nodeB = new TestProcessNode.Builder().build();
        TestProcessNode nodeC = new TestProcessNode.Builder().build();
        TestProcessNode nodeD = new TestProcessNode.Builder().build();
        createTestEdge(systemNode, nodeA, 5);
        createTestEdge(systemNode, nodeB, 10);
        createTestEdge(systemNode, nodeC, 15);
        createTestEdge(systemNode, nodeD, 7);
        createTestEdge(nodeA, nodeB, 6);
        createTestEdge(nodeB, nodeC, 17);
        createTestEdge(nodeD, nodeC, 8);
        createTestEdge(nodeD, nodeA, 10);
        createTestEdge(nodeB, nodeA, 9);

        mProcStateController.fullUpdate(systemNode, OOM_ADJ_REASON_NONE);

        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(6);
        assertThat(nodeC.getProcState()).isEqualTo(8);
        assertThat(nodeD.getProcState()).isEqualTo(7);
    }

    @Test
    public void partialUpdate_UpgradePriority() {
        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A] --(10)--> [B] --(15)--> [C]
        TestSystemNode systemNode = new TestSystemNode();
        TestProcessNode nodeA = new TestProcessNode.Builder().build();
        TestProcessNode nodeB = new TestProcessNode.Builder().build();
        TestProcessNode nodeC = new TestProcessNode.Builder().build();
        createTestEdge(systemNode, nodeA, 5);
        createTestEdge(systemNode, nodeB, 20);
        createTestEdge(systemNode, nodeC, 18);
        final TestEdge edgeAB = createTestEdge(nodeA, nodeB, 10);
        final TestEdge edgeBC = createTestEdge(nodeB, nodeC, 15);

        mProcStateController.fullUpdate(systemNode, OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(15);

        //        -- [ System Node ]---
        //       /         |           \
        //   (5)/      (20)|        (18)\
        //    v            v             v
        //   [A] --(7)--> [B] --(8)---> [C]
        edgeAB.setEvaluatedProcState(7);
        edgeBC.setEvaluatedProcState(8);

        mProcStateController.partialUpdate(List.of(edgeAB, edgeBC), List.of(nodeB, nodeC),
                OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(7);
        assertThat(nodeC.getProcState()).isEqualTo(8);
    }

    @Test
    public void partialUpdate_DegradePriority() {
        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A] --(10)--> [B] --(15)--> [C]
        TestSystemNode systemNode = new TestSystemNode();
        TestProcessNode nodeA = new TestProcessNode.Builder().build();
        TestProcessNode nodeB = new TestProcessNode.Builder().build();
        TestProcessNode nodeC = new TestProcessNode.Builder().build();
        createTestEdge(systemNode, nodeA, 5);
        createTestEdge(systemNode, nodeB, 20);
        createTestEdge(systemNode, nodeC, 18);
        createTestEdge(nodeA, nodeB, 10);
        final TestEdge edgeBC = createTestEdge(nodeB, nodeC, 15);

        mProcStateController.fullUpdate(systemNode, OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(15);

        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A] --(10)--> [B] --(19)--> [C]
        edgeBC.setEvaluatedProcState(19);

        mProcStateController.partialUpdate(List.of(edgeBC), List.of(nodeC), OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(18);
    }

    @Test
    public void partialUpdate_AddEdge() {
        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A]           [B] --(20)--> [C]
        TestSystemNode systemNode = new TestSystemNode();
        TestProcessNode nodeA = new TestProcessNode.Builder().build();
        TestProcessNode nodeB = new TestProcessNode.Builder().build();
        TestProcessNode nodeC = new TestProcessNode.Builder().build();
        createTestEdge(systemNode, nodeA, 5);
        createTestEdge(systemNode, nodeB, 20);
        createTestEdge(systemNode, nodeC, 18);
        final TestEdge edgeBC = createTestEdge(nodeB, nodeC, 20);

        mProcStateController.fullUpdate(systemNode, OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(20);
        assertThat(nodeC.getProcState()).isEqualTo(18);

        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A] --(10)--> [B] --(12)--> [C]
        final TestEdge edgeAB = createTestEdge(nodeA, nodeB, 10);
        edgeBC.setEvaluatedProcState(12);

        mProcStateController.partialUpdate(List.of(edgeAB, edgeBC), List.of(nodeB, nodeC),
                OOM_ADJ_REASON_NONE);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(12);
    }

    /**
     * Creates a test edge between a source and a target node with a predefined evaluated process
     * state.
     *
     * @param source The source node of the edge.
     * @param target The target node of the edge.
     * @param evaluatedProcState The process state that this edge will propagate.
     * @return The created {@link TestEdge} instance.
     */
    private static TestEdge createTestEdge(@NonNull GraphNode source,
            @NonNull TestProcessNode target, int evaluatedProcState) {
        final TestEdge edge = new TestEdge.Builder(source, target)
                .withEvaluatedProcState(evaluatedProcState)
                .build();
        if (source instanceof TestSystemNode) {
            ((TestSystemNode) source).addOutgoingEdge(edge);
        } else if (source instanceof TestProcessNode) {
            ((TestProcessNode) source).addOutgoingEdge(edge);
        } else {
            throw new IllegalArgumentException("Unknown source type");
        }
        target.addIncomingEdge(edge);
        return edge;
    }

    @Test
    public void evaluateProcState_ProcessEdge_ProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluateProcState_ProcessEdge_SystemProcess_NoUi() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateSystemProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
    }

    @Test
    public void evaluateProcState_ProcessEdge_SystemProcess_NoUi_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_PERSISTENT,
                ProcStateController.evaluateSystemProcessPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateProcState_ProcessEdge_SystemProcess_IsScreenOnOrAnimating() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(true)
                .withIsScreenOnOrAnimating(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateSystemProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT_UI);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT_UI);
    }

    @Test
    public void evaluateProcState_ProcessEdge_SystemProcess_AsleepNotDoze() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(true)
                .withIsScreenOnOrAnimating(false)
                .withIsVisibleDozeUi(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateSystemProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateProcState_ProcessEdge_SystemProcess_AsleepDoze() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(true)
                .withIsScreenOnOrAnimating(false)
                .withIsVisibleDozeUi(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateSystemProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
    }

    @Test
    public void evaluateProcState_ProcessEdge_PendingFinishAttach_Top() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(true)
                .withIsScreenOnOrAnimating(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePendingAttachingProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
    }

    @Test
    public void evaluateProcState_ProcessEdge_PendingFinishAttach_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(true)
                .withIsScreenOnOrAnimating(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePendingAttachingProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluateProcState_ProcessEdge_PendingFinishAttach_BypassBySystemProcess() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withHasUi(true)
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(true)
                .withIsScreenOnOrAnimating(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePendingAttachingProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_PERSISTENT_UI);
    }

    @Test
    public void evaluateProcState_ProcessEdge_PendingFinishAttach_NoForegroundActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(false)
                .withIsScreenOnOrAnimating(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePendingAttachingProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluateProcState_ProcessEdge_PendingFinishAttach_ScreenOff() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(true)
                .withIsScreenOnOrAnimating(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePendingAttachingProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluateTopPolicy_TopApp() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        // Case 1: Target process is the top app and the current top state is TOP.
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, node, 0);
        assertThat(ProcStateController.evaluateTopPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);

        // Case 2: Target process is the top app and the current top state is TOP_SLEEPING.
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP_SLEEPING, node, 0);
        assertThat(ProcStateController.evaluateTopPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP_SLEEPING);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP_SLEEPING);
    }

    @Test
    public void evaluateTopPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, node, 0);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_TOP,
                ProcStateController.evaluateTopPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateTopPolicy_NotTopApp() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateTopPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateRunningRemoteAnimationPolicy_Running() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withRunningRemoteAnimation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateRunningRemoteAnimationPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);
    }

    @Test
    public void evaluateRunningRemoteAnimationPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withRunningRemoteAnimation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_TOP,
                ProcStateController.evaluateRunningRemoteAnimationPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateRunningRemoteAnimationPolicy_NotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateRunningRemoteAnimationPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateActivityPolicy_NoActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateActivityPolicy_TopApp() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_VISIBLE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, node, 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateActivityPolicy_Visible() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_VISIBLE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);
    }

    @Test
    public void evaluateActivityPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_VISIBLE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_TOP,
                ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateActivityPolicy_Paused() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);
    }

    @Test
    public void evaluateActivityPolicy_StoppingNotFinishing() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_STOPPING)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void evaluateActivityPolicy_StoppingFinishing() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_STOPPING
                        | ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateActivityPolicy_PerceptibleTaskWithinTimeout() {
        final long nowMs = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(nowMs - PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_BACKGROUND);
    }

    @Test
    public void evaluateActivityPolicy_PerceptibleTaskAtExactTimeout() {
        final long nowMs = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(nowMs - PERCEPTIBLE_TASK_TIMEOUT_MILLIS)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void evaluateActivityPolicy_PerceptibleTaskExceedsTimeout() {
        final long nowMs = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(nowMs - PERCEPTIBLE_TASK_TIMEOUT_MILLIS - 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void evaluateActivityPolicy_NoPerceptibleTaskStoppedTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(-1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY);
    }

    @Test
    public void evaluateActiveInstrumentationPolicy_Active() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActiveInstrumentationPolicy(edge))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateActiveInstrumentationPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasActiveInstrumentation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_FOREGROUND_SERVICE,
                ProcStateController.evaluateActiveInstrumentationPolicy(edge));
    }

    @Test
    public void evaluateActiveInstrumentationPolicy_Inactive() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateActiveInstrumentationPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateForegroundServicePolicy_NonShort() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateForegroundServicePolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_FOREGROUND_SERVICE,
                ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateForegroundServicePolicy_ShortNotTimedOut() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(false)
                .withAreAllShortForegroundServicesProcstateTimedOut(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateForegroundServicePolicy_ShortTimedOut() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(false)
                .withAreAllShortForegroundServicesProcstateTimedOut(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateForegroundServicePolicy_NoFgs() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasExternalProcessHandlePolicy_HasExternalHandle() {
        final TestProcessProviderRecord provider = new TestProcessProviderRecord(true);
        final TestProcessNode node = new TestProcessNode.Builder()
                .addProvider(provider)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);
    }

    @Test
    public void evaluateHasExternalProcessHandlePolicy_BypassByProcessNotRunning() {
        final TestProcessProviderRecord provider = new TestProcessProviderRecord(true);
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .addProvider(provider)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_IMPORTANT_FOREGROUND,
                ProcStateController.evaluateHasExternalProcessHandlePolicy(edge));
    }

    @Test
    public void evaluateHasExternalProcessHandlePolicy_NoExternalHandle() {
        final TestProcessProviderRecord provider = new TestProcessProviderRecord(false);
        final TestProcessNode node = new TestProcessNode.Builder()
                .addProvider(provider)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasExternalProcessHandlePolicy_NoProviders() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasOverlayUiPolicy_HasOverlayUi() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasOverlayUi(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasOverlayUiPolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);
    }

    @Test
    public void evaluateHasOverlayUiPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasOverlayUi(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_IMPORTANT_FOREGROUND,
                ProcStateController.evaluateHasOverlayUiPolicy(edge));
    }

    @Test
    public void evaluateHasOverlayUiPolicy_NoOverlayUi() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasOverlayUi(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasOverlayUiPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateForceToImportantPolicy_Forcing() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withForcedToImportant(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TRANSIENT_BACKGROUND);
    }

    @Test
    public void evaluateForceToImportantPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withForcedToImportant(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_TRANSIENT_BACKGROUND,
                ProcStateController.evaluateForceToImportantPolicy(edge));
    }

    @Test
    public void evaluateForceToImportantPolicy_NotForcing() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withForcedToImportant(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateToastPolicy_Active() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withToastActive(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateToastPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TRANSIENT_BACKGROUND);
    }

    @Test
    public void evaluateToastPolicy_Inactive() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withToastActive(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateToastPolicy(edge)).isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateBackupProcessPolicy_IsBackup() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsBackupProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BACKUP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BACKUP);
    }

    @Test
    public void evaluateBackupProcessPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsBackupProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_BACKUP,
                ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateBackupProcessPolicy_IsNotBackup() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsBackupProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateStartRequestedServicePolicy_StartRequested() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasStartedServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateStartRequestedServicePolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_SERVICE);
    }

    @Test
    public void evaluateStartRequestedServicePolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasStartedServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_SERVICE,
                ProcStateController.evaluateStartRequestedServicePolicy(edge));
    }

    @Test
    public void evaluateStartRequestedServicePolicy_StartNotRequested() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasStartedServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateStartRequestedServicePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasExecutingServicesPolicy_HasExecutingServices() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasExecutingServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExecutingServicesPolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_SERVICE);
    }

    @Test
    public void evaluateHasExecutingServicesPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasExecutingServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_SERVICE,
                ProcStateController.evaluateHasExecutingServicesPolicy(edge));
    }

    @Test
    public void evaluateHasExecutingServicesPolicy_NoExecutingServices() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasExecutingServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExecutingServicesPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateReceivingBroadcastPolicy_Receiving() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withReceivingBroadcast(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateReceivingBroadcastPolicy(edge))
                .isEqualTo(PROCESS_STATE_RECEIVER);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_RECEIVER);
    }

    @Test
    public void evaluateReceivingBroadcastPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withReceivingBroadcast(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_RECEIVER,
                ProcStateController.evaluateReceivingBroadcastPolicy(edge));
    }

    @Test
    public void evaluateReceivingBroadcastPolicy_NotReceiving() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withReceivingBroadcast(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateReceivingBroadcastPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHeavyWeightProcessPolicy_IsHeavyWeight() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHeavyWeightProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HEAVY_WEIGHT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_HEAVY_WEIGHT);
    }

    @Test
    public void evaluateHeavyWeightProcessPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsHeavyWeightProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_HEAVY_WEIGHT,
                ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateHeavyWeightProcessPolicy_IsNotHeavyWeight() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHeavyWeightProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHomeProcessPolicy_IsHome() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHomeProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HOME);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_HOME);
    }

    @Test
    public void evaluateHomeProcessPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsHomeProcess(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_HOME,
                ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateHomeProcessPolicy_IsNotHome() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHomeProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateProviderRetainTimePolicy_Retained() {
        final long nowMs = 1000000;
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);

        final TestProcessNode node = new TestProcessNode.Builder()
                .withProviderRetainTimeMs(nowMs + 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateProviderRetainTimePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void evaluateProviderRetainTimePolicy_BypassByProcessNotRunning() {
        final long nowMs = 1000000;
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);

        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withProviderRetainTimeMs(nowMs + 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_LAST_ACTIVITY,
                ProcStateController.evaluateProviderRetainTimePolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluateProviderRetainTimePolicy_Expired() {
        final long nowMs = 1000000;
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), nowMs);

        final TestProcessNode node = new TestProcessNode.Builder()
                .withProviderRetainTimeMs(nowMs)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateProviderRetainTimePolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePreviousProcessPolicy_IsPreviousWithActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPreviousProcess(true)
                .withHasActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void evaluatePreviousProcessPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsPreviousProcess(true)
                .withHasActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_LAST_ACTIVITY,
                ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs));
    }

    @Test
    public void evaluatePreviousProcessPolicy_IsPreviousWithoutActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPreviousProcess(true)
                .withHasActivities(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePreviousProcessPolicy_IsNotPrevious() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPreviousProcess(false)
                .withHasActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_IsTreatLikeActivity() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsTreatLikeActivity(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withIsTreatLikeActivity(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_CACHED_ACTIVITY,
                ProcStateController.evaluateTreatLikeActivityPolicy(edge));
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_IsNotTreatLikeActivity() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsTreatLikeActivity(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasClientActivitiesPolicy_HasClientActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasClientActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasClientActivitiesPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY_CLIENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY_CLIENT);
    }

    @Test
    public void evaluateHasClientActivitiesPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasClientActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_CACHED_ACTIVITY_CLIENT,
                ProcStateController.evaluateHasClientActivitiesPolicy(edge));
    }

    @Test
    public void evaluateHasClientActivitiesPolicy_NoClientActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasClientActivities(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasClientActivitiesPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateHasRecentTasksPolicy_HasRecentTasks() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasRecentTasks(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasRecentTasksPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_RECENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_RECENT);
    }

    @Test
    public void evaluateHasRecentTasksPolicy_BypassByProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withHasRecentTasks(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertBypassByProcessNotRunning(edge, PROCESS_STATE_CACHED_RECENT,
                ProcStateController.evaluateHasRecentTasksPolicy(edge));
    }

    @Test
    public void evaluateHasRecentTasksPolicy_NoRecentTasks() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasRecentTasks(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasRecentTasksPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    /**
     * Asserts that priority overriding and {@link Math#min(int, int)} aggregation function
     * correctly across the policies evaluated in {@link ProcStateController#evaluateProcState}.
     * Specifically, this verifies that each policy overrides lower-priority policies and is
     * overridden by higher-priority policies.
     */
    @Test
    public void evaluateProcState_ProcessEdge_PolicyOverrides() {
        final long nowMs = 1000000;
        final TestProcessNode topApp = new TestProcessNode.Builder().build();

        // Top (2) vs ActiveInstrumentation (4)
        TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .build();
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, node, nowMs);
        ProcessEdge edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateTopPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateActiveInstrumentationPolicy(edge))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);

        // ActiveInstrumentation (4) vs HasExternalProcessHandle (6)
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, topApp, nowMs);
        node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .addProvider(new TestProcessProviderRecord(true))
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateActiveInstrumentationPolicy(edge))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);

        // RunningRemoteAnimation (2) vs ForegroundService (4)
        node = new TestProcessNode.Builder()
                .withRunningRemoteAnimation(true)
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateRunningRemoteAnimationPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);

        // ForegroundService (4) vs Activity (Perceptible: 7)
        node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(nowMs - PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 1)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);

        // Activity (Visible: 2) vs HasOverlayUi (6)
        node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withActivityStateFlags(ACTIVITY_STATE_FLAG_IS_VISIBLE)
                .withHasOverlayUi(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateHasOverlayUiPolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TOP);

        // HasExternalProcessHandle (6) vs ForceToImportant (8)
        node = new TestProcessNode.Builder()
                .addProvider(new TestProcessProviderRecord(true))
                .withForcedToImportant(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);

        // HasOverlayUi (6) vs Toast (8)
        node = new TestProcessNode.Builder()
                .withHasOverlayUi(true)
                .withToastActive(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHasOverlayUiPolicy(edge))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateToastPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);

        // Activity (Perceptible: 7) vs ForceToImportant (8)
        node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(nowMs - PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 1)
                .withForcedToImportant(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // ForceToImportant (8) vs Backup (9)
        node = new TestProcessNode.Builder()
                .withForcedToImportant(true)
                .withIsBackupProcess(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BACKUP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TRANSIENT_BACKGROUND);

        // Toast (8) vs StartRequestedService (10)
        node = new TestProcessNode.Builder()
                .withToastActive(true)
                .withHasStartedServices(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateToastPolicy(edge))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateStartRequestedServicePolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TRANSIENT_BACKGROUND);

        // Backup (9) vs HasExecutingServices (10)
        node = new TestProcessNode.Builder()
                .withIsBackupProcess(true)
                .withHasExecutingServices(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BACKUP);
        assertThat(ProcStateController.evaluateHasExecutingServicesPolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BACKUP);

        // StartRequestedService (10) vs ReceivingBroadcast (11)
        node = new TestProcessNode.Builder()
                .withHasStartedServices(true)
                .withReceivingBroadcast(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateStartRequestedServicePolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateReceivingBroadcastPolicy(edge))
                .isEqualTo(PROCESS_STATE_RECEIVER);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_SERVICE);

        // HasExecutingServices (10) vs HeavyWeight (13)
        node = new TestProcessNode.Builder()
                .withHasExecutingServices(true)
                .withIsHeavyWeightProcess(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHasExecutingServicesPolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HEAVY_WEIGHT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_SERVICE);

        // ReceivingBroadcast (11) vs Home (14)
        node = new TestProcessNode.Builder()
                .withReceivingBroadcast(true)
                .withIsHomeProcess(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateReceivingBroadcastPolicy(edge))
                .isEqualTo(PROCESS_STATE_RECEIVER);
        assertThat(ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HOME);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_RECEIVER);

        // HeavyWeight (13) vs ProviderRetainTime (16)
        node = new TestProcessNode.Builder()
                .withIsHeavyWeightProcess(true)
                .withProviderRetainTimeMs(nowMs + 1000)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HEAVY_WEIGHT);
        assertThat(ProcStateController.evaluateProviderRetainTimePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_HEAVY_WEIGHT);

        // Home (14) vs PreviousProcess (16)
        node = new TestProcessNode.Builder()
                .withIsHomeProcess(true)
                .withIsPreviousProcess(true)
                .withHasActivities(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_HOME);
        assertThat(ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_HOME);

        // ProviderRetainTime (16) vs TreatLikeActivity (17)
        node = new TestProcessNode.Builder()
                .withProviderRetainTimeMs(nowMs + 1000)
                .withIsTreatLikeActivity(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateProviderRetainTimePolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);

        // PreviousProcess (16) vs HasClientActivities (18)
        node = new TestProcessNode.Builder()
                .withIsPreviousProcess(true)
                .withHasActivities(true)
                .withHasClientActivities(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluatePreviousProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateHasClientActivitiesPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY_CLIENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);

        // TreatLikeActivity (17) vs HasRecentTasks (19)
        node = new TestProcessNode.Builder()
                .withIsTreatLikeActivity(true)
                .withHasRecentTasks(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateHasRecentTasksPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_RECENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY);

        // HasClientActivities (18) vs HasRecentTasks (19)
        node = new TestProcessNode.Builder()
                .withHasClientActivities(true)
                .withHasRecentTasks(true)
                .build();
        edge = new ProcessEdge(node);
        assertThat(ProcStateController.evaluateHasClientActivitiesPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY_CLIENT);
        assertThat(ProcStateController.evaluateHasRecentTasksPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_RECENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY_CLIENT);
    }

    /**
     * Asserts that while the individual policy evaluates to an expected high-priority state,
     * the overall process state evaluation (evaluateProcState) correctly bypasses these policies
     * and returns {@link android.app.ActivityManager#PROCESS_STATE_CACHED_EMPTY} when the process
     * is not running.
     *
     * @param edge The process edge being evaluated.
     * @param expectedPolicyState The state expected to be returned by the individual policy method.
     * @param actualPolicyState The actual state returned by the individual policy method.
     */
    private void assertBypassByProcessNotRunning(@NonNull ProcessEdge edge,
            @ProcessState int expectedPolicyState, @ProcessState int actualPolicyState) {
        assertThat(actualPolicyState).isEqualTo(expectedPolicyState);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluateProviderPolicy_Top() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProviderPolicy(edge))
                .isEqualTo(PROCESS_STATE_BOUND_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_TOP);
    }

    @Test
    public void evaluateProviderPolicy_BypassByPendingFinishAttach() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProviderPolicy(edge))
                .isEqualTo(PROCESS_STATE_BOUND_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateProviderPolicy_ForegroundService() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        source.setProcState(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProviderPolicy(edge))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateProviderPolicy_Cached() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        source.setProcState(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProviderPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    /**
     * Tests {@link ProcStateController#evaluateProviderPolicy(ProcessEdge)} when the source
     * process has a state other than {@link android.app.ActivityManager#PROCESS_STATE_TOP},
     * {@link android.app.ActivityManager#PROCESS_STATE_FOREGROUND_SERVICE}, or a cached state.
     */
    @Test
    public void evaluateProviderPolicy_Other() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        source.setProcState(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProviderPolicy(edge))
                .isEqualTo(PROCESS_STATE_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_SERVICE);
    }

    @Test
    public void evaluateProviderPolicy_BoundBySourceProcState() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);

        for (int procState = MIN_PROCESS_STATE; procState <= MAX_PROCESS_STATE; ++procState) {
            source.setProcState(procState);
            assertThat(ProcStateController.evaluateProviderPolicy(edge)).isAtLeast(procState);
        }
    }

    @Test
    public void evaluateProcState_ServiceBindingEdge_PendingFinishAttach() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateProcState_ServiceBindingEdge_BindWaivePriority() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_WAIVE_PRIORITY)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateProcState_ServiceBindingEdge_BindAllowOomManagement() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withHasShownUi(true)
                .withIsHomeProcess(false)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ALLOW_OOM_MANAGEMENT)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateProcState_ServiceBindingEdge_SourceCached() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .build();

        // Source is cached activity, should return PROCESS_STATE_CACHED_EMPTY.
        source.setProcState(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);

        // Source is cached empty, should return PROCESS_STATE_CACHED_EMPTY.
        source.setProcState(PROCESS_STATE_CACHED_EMPTY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void evaluatePersistentPolicy_BindAboveClient() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_PERSISTENT);
    }

    @Test
    public void evaluatePersistentPolicy_BindAboveClient_PersistentUi() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT_UI);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(PROCESS_STATE_PERSISTENT_UI);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_PERSISTENT_UI);
    }

    @Test
    public void evaluatePersistentPolicy_NonPersistent() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePersistentPolicy_BindImportant_Persistent() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_IMPORTANT)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_PERSISTENT);
    }

    @Test
    public void evaluatePersistentPolicy_NoFlags() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(0)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePersistentPolicy_BypassByPendingAttach() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT | BIND_IMPORTANT)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePersistentPolicy_BypassByWaivePriority() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT | BIND_IMPORTANT | BIND_WAIVE_PRIORITY)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluatePersistentPolicy_BypassByAllowOomManagement() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withHasShownUi(true)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_ABOVE_CLIENT | BIND_IMPORTANT | BIND_ALLOW_OOM_MANAGEMENT)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluatePersistentPolicy(edge))
                .isEqualTo(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateMainPolicy_BindImportantBackground() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_IMPORTANT_BACKGROUND)
                .build();

        // Source state < PROCESS_STATE_IMPORTANT_BACKGROUND
        source.setProcState(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_BACKGROUND);

        // Source state >= PROCESS_STATE_IMPORTANT_BACKGROUND
        source.setProcState(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_BACKGROUND);
    }

    @Test
    public void evaluateMainPolicy_BindNotForeground() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_NOT_FOREGROUND)
                .build();

        // Source state < PROCESS_STATE_TRANSIENT_BACKGROUND
        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_TRANSIENT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_TRANSIENT_BACKGROUND);

        // Source state >= PROCESS_STATE_TRANSIENT_BACKGROUND
        source.setProcState(PROCESS_STATE_BACKUP);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BACKUP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BACKUP);
    }

    @Test
    public void evaluateMainPolicy_SourceStateAtMostTop() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(0)
                .build();

        // Source state > PROCESS_STATE_TOP
        source.setProcState(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);

        // Source state == PROCESS_STATE_TOP
        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_TOP);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BOUND_TOP);
    }

    @Test
    public void evaluateMainPolicy_AboveTopStates_NoFlags() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(0)
                .build();

        // Source state < PROCESS_STATE_TOP (persistent process)
        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);
    }

    @Test
    public void evaluateMainPolicy_AboveTopStates_TreatLikeVisibleFgs() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_VISIBLE_FOREGROUND_SERVICE)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateMainPolicy_AboveTopStates_ForegroundService() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_FOREGROUND_SERVICE)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
    }

    @Test
    public void evaluateMainPolicy_AboveTopStates_FgsWhileAwake() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_FOREGROUND_SERVICE_WHILE_AWAKE)
                .build();

        source.setProcState(PROCESS_STATE_PERSISTENT);

        // Device is awake
        when(mOomGlobalState.isAwake()).thenReturn(true);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_BOUND_FOREGROUND_SERVICE);

        // Device is asleep
        when(mOomGlobalState.isAwake()).thenReturn(false);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_FOREGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_FOREGROUND);
    }

    @Test
    public void evaluateMainPolicy_BypassByWaivePriority() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_WAIVE_PRIORITY | BIND_IMPORTANT_BACKGROUND)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateMainPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_SourceLastActivity() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY)
                .build();

        source.setProcState(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_SourceCachedEmpty() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY)
                .build();

        source.setProcState(PROCESS_STATE_CACHED_EMPTY);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_NoFlags() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(0)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_BypassByPendingAttach() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_NotBypassedByWaivePriority() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY | BIND_WAIVE_PRIORITY)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_CACHED_ACTIVITY);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_BypassByAllowOomManagement() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withHasShownUi(true)
                .withIsHomeProcess(false)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY | BIND_ALLOW_OOM_MANAGEMENT)
                .build();

        source.setProcState(PROCESS_STATE_TOP);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void evaluateTreatLikeActivityPolicy_BypassByCached() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withTarget(target)
                .withFlags(BIND_TREAT_LIKE_ACTIVITY)
                .build();

        source.setProcState(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateTreatLikeActivityPolicy(edge))
                .isEqualTo(PROCESS_STATE_CACHED_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }
}

