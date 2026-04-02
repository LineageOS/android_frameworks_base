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
import static android.app.ActivityManager.PROCESS_STATE_BACKUP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_EMPTY;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_HOME;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_BACKGROUND;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_LAST_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManager.PROCESS_STATE_TOP_SLEEPING;
import static android.app.ActivityManager.PROCESS_STATE_TRANSIENT_BACKGROUND;

import static com.android.server.am.psc.OomAdjuster.PERCEPTIBLE_TASK_TIMEOUT_MILLIS;
import static com.android.server.wm.WindowProcessController.ACTIVITY_STATE_FLAG_IS_PAUSING_OR_PAUSED;
import static com.android.server.wm.WindowProcessController.ACTIVITY_STATE_FLAG_IS_STOPPING;
import static com.android.server.wm.WindowProcessController.ACTIVITY_STATE_FLAG_IS_STOPPING_FINISHING;
import static com.android.server.wm.WindowProcessController.ACTIVITY_STATE_FLAG_IS_VISIBLE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.annotation.NonNull;
import android.platform.test.annotations.Presubmit;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessEdge;
import com.android.server.am.psc.TestGraphElements.TestEdge;
import com.android.server.am.psc.TestGraphElements.TestProcessNode;
import com.android.server.am.psc.TestGraphElements.TestProcessProviderRecord;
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
public class ProcStateControllerTest {
    private GlobalArgs mGlobalArgs;
    private ProcStateController mProcStateController;

    @Before
    public void setUp() {
        mGlobalArgs = new GlobalArgs(mock(OomAdjuster.GlobalState.class),
                new OomAdjuster.Constants());
        mProcStateController = new ProcStateController(mGlobalArgs);
    }

    @Test
    public void testFullUpdate_DijkstraTraversal() {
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

        mProcStateController.fullUpdate(systemNode);

        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(6);
        assertThat(nodeC.getProcState()).isEqualTo(8);
        assertThat(nodeD.getProcState()).isEqualTo(7);
    }

    @Test
    public void testPartialUpdate_UpgradePriority() {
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

        mProcStateController.fullUpdate(systemNode);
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

        mProcStateController.partialUpdate(List.of(edgeAB, edgeBC), List.of(nodeB, nodeC));
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(7);
        assertThat(nodeC.getProcState()).isEqualTo(8);
    }

    @Test
    public void testPartialUpdate_DegradePriority() {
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

        mProcStateController.fullUpdate(systemNode);
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(15);

        //        -- [ System Node ]---
        //       /          |           \
        //   (5)/       (20)|        (18)\
        //    v             v             v
        //   [A] --(10)--> [B] --(19)--> [C]
        edgeBC.setEvaluatedProcState(19);

        mProcStateController.partialUpdate(List.of(edgeBC), List.of(nodeC));
        assertThat(nodeA.getProcState()).isEqualTo(5);
        assertThat(nodeB.getProcState()).isEqualTo(10);
        assertThat(nodeC.getProcState()).isEqualTo(18);
    }

    @Test
    public void testPartialUpdate_AddEdge() {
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

        mProcStateController.fullUpdate(systemNode);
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

        mProcStateController.partialUpdate(List.of(edgeAB, edgeBC), List.of(nodeB, nodeC));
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
    public void testEvaluateProcState_ProcessEdge_ProcessNotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_CACHED_EMPTY);
    }

    @Test
    public void testEvaluateTopPolicy_TopApp() {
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
    public void testEvaluateTopPolicy_NotTopApp() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateTopPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateRunningRemoteAnimationPolicy_Running() {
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
    public void testEvaluateRunningRemoteAnimationPolicy_NotRunning() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateRunningRemoteAnimationPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateActivityPolicy_NoActivities() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateActivityPolicy_TopApp() {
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
    public void testEvaluateActivityPolicy_Visible() {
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
    public void testEvaluateActivityPolicy_Paused() {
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
    public void testEvaluateActivityPolicy_StoppingNotFinishing() {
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
    public void testEvaluateActivityPolicy_StoppingFinishing() {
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
    public void testEvaluateActivityPolicy_PerceptibleTaskWithinTimeout() {
        final long now = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(now - PERCEPTIBLE_TASK_TIMEOUT_MILLIS + 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), now);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_IMPORTANT_BACKGROUND);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_IMPORTANT_BACKGROUND);
    }

    @Test
    public void testEvaluateActivityPolicy_PerceptibleTaskAtExactTimeout() {
        final long now = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(now - PERCEPTIBLE_TASK_TIMEOUT_MILLIS)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), now);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void testEvaluateActivityPolicy_PerceptibleTaskExceedsTimeout() {
        final long now = 1000000;
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActivities(true)
                .withPerceptibleTaskStoppedTimeMillis(now - PERCEPTIBLE_TASK_TIMEOUT_MILLIS - 1)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);
        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), now);
        assertThat(ProcStateController.evaluateActivityPolicy(edge, mGlobalArgs))
                .isEqualTo(PROCESS_STATE_LAST_ACTIVITY);
        assertThat(ProcStateController.evaluateProcState(edge, mGlobalArgs))
                .isAtMost(PROCESS_STATE_LAST_ACTIVITY);
    }

    @Test
    public void testEvaluateActivityPolicy_NoPerceptibleTaskStoppedTime() {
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
    public void testEvaluateActiveInstrumentationPolicy_Active() {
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
    public void testEvaluateActiveInstrumentationPolicy_Inactive() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateActiveInstrumentationPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_NonShort() {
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
    public void testEvaluateForegroundServicePolicy_ShortNotTimedOut() {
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
    public void testEvaluateForegroundServicePolicy_ShortTimedOut() {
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
    public void testEvaluateForegroundServicePolicy_NoFgs() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        mGlobalArgs.updateArgs(PROCESS_STATE_TOP, new TestProcessNode.Builder().build(), 0);
        assertThat(ProcStateController.evaluateForegroundServicePolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHasExternalProcessHandlePolicy_HasExternalHandle() {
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
    public void testEvaluateHasExternalProcessHandlePolicy_NoExternalHandle() {
        final TestProcessProviderRecord provider = new TestProcessProviderRecord(false);
        final TestProcessNode node = new TestProcessNode.Builder()
                .addProvider(provider)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHasExternalProcessHandlePolicy_NoProviders() {
        final TestProcessNode node = new TestProcessNode.Builder().build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExternalProcessHandlePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHasOverlayUiPolicy_HasOverlayUi() {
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
    public void testEvaluateHasOverlayUiPolicy_NoOverlayUi() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasOverlayUi(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasOverlayUiPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateForceToImportantPolicy_Forcing() {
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
    public void testEvaluateForceToImportantPolicy_NotForcing() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withForcedToImportant(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateForceToImportantPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateToastPolicy_Active() {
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
    public void testEvaluateToastPolicy_Inactive() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withToastActive(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateToastPolicy(edge)).isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateBackupProcessPolicy_IsBackup() {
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
    public void testEvaluateBackupProcessPolicy_IsNotBackup() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsBackupProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateBackupProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateStartRequestedServicePolicy_StartRequested() {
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
    public void testEvaluateStartRequestedServicePolicy_StartNotRequested() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasStartedServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateStartRequestedServicePolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHasExecutingServicesPolicy_HasExecutingServices() {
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
    public void testEvaluateHasExecutingServicesPolicy_NoExecutingServices() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasExecutingServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHasExecutingServicesPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateReceivingBroadcastPolicy_Receiving() {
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
    public void testEvaluateReceivingBroadcastPolicy_NotReceiving() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withReceivingBroadcast(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateReceivingBroadcastPolicy(edge))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHeavyWeightProcessPolicy_IsHeavyWeight() {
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
    public void testEvaluateHeavyWeightProcessPolicy_IsNotHeavyWeight() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHeavyWeightProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHeavyWeightProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }

    @Test
    public void testEvaluateHomeProcessPolicy_IsHome() {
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
    public void testEvaluateHomeProcessPolicy_IsNotHome() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsHomeProcess(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(ProcStateController.evaluateHomeProcessPolicy(edge, mGlobalArgs))
                .isEqualTo(MAX_PROCESS_STATE);
    }
}
