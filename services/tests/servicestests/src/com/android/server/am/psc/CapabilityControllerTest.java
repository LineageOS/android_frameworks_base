/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static android.app.ActivityManager.PROCESS_CAPABILITY_ALL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_BFSL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_CPU_TIME;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_CAMERA;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_LOCATION;
import static android.app.ActivityManager.PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_IMPLICIT_CPU_TIME;
import static android.app.ActivityManager.PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS;
import static android.app.ActivityManager.PROCESS_CAPABILITY_NONE;
import static android.app.ActivityManager.PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_CACHED_ACTIVITY;
import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT;
import static android.app.ActivityManager.PROCESS_STATE_PERSISTENT_UI;
import static android.app.ActivityManager.PROCESS_STATE_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_NONE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
import static android.platform.test.flag.junit.SetFlagsRule.DefaultInitValueType.NULL_DEFAULT;

import static com.android.server.am.psc.Constants.FOREGROUND_APP_ADJ;
import static com.android.server.am.psc.OomAdjuster.ALL_CPU_TIME_CAPABILITIES;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_ALLOW_LIST;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.OomAdjuster.CPU_TIME_REASON_FREEZE_DEBOUNCE;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_NONE;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_OTHER;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED;
import static com.android.server.am.psc.OomAdjuster.IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_LEGACY;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NONE;
import static com.android.server.am.psc.OomAdjusterImpl.Connection.CPU_TIME_TRANSMISSION_NORMAL;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

import android.annotation.NonNull;
import android.app.ActivityManager.ProcessCapability;
import android.app.ActivityManager.ProcessState;
import android.content.Context;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.server.am.Flags;
import com.android.server.am.psc.ProcessGraph.GlobalArgs;
import com.android.server.am.psc.ProcessGraph.GraphNode;
import com.android.server.am.psc.ProcessGraph.ProcessEdge;
import com.android.server.am.psc.ProcessGraph.ProcessNode;
import com.android.server.am.psc.TestGraphElements.TestEdge;
import com.android.server.am.psc.TestGraphElements.TestProcessNode;
import com.android.server.am.psc.TestGraphElements.TestProviderBindingEdge;
import com.android.server.am.psc.TestGraphElements.TestServiceBindingEdge;
import com.android.server.am.psc.TestGraphElements.TestServiceRecord;
import com.android.server.am.psc.TestGraphElements.TestSystemNode;
import com.android.server.tests.assertutils.FlagAssert;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;

/**
 * Unit tests for {@link CapabilityController}.
 * Build/Install/Run:
 * atest FrameworksServicesTests:CapabilityControllerTest
 * atest FrameworksServicesTestsRavenwood_ProcessStateController:CapabilityControllerTest
 */
@Presubmit
public class CapabilityControllerTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(NULL_DEFAULT);

    private CapabilityController mCapabilityController;
    private GlobalArgs mGlobalArgs;

    @Before
    public void setUp() {
        mGlobalArgs = createGlobalArgsForTest();
        mCapabilityController = new CapabilityController(mGlobalArgs,
                /*serviceLock=*/ new Object(), /*procLock=*/ new Object());
    }

    private GlobalArgs createGlobalArgsForTest() {
        OomAdjuster.GlobalState globalState = mock(OomAdjuster.GlobalState.class);
        return new GlobalArgs(globalState, new OomAdjuster.Constants());
    }

    @Test
    public void testDefaultNode_GrantsNoCapabilities() {
        TestProcessNode node = new TestProcessNode.Builder().build();
        ProcessEdge edge = new ProcessEdge(node);

        assertEquals(PROCESS_CAPABILITY_NONE, edge.evaluateCapabilityFilter(mGlobalArgs));
        assertEquals(CPU_TIME_REASON_NONE, edge.getCpuTimeReasons());
    }

    @Test
    public void testEvaluateProcessEdgeFilter_NonRunningProcess_GrantsNoCapabilities() {
        // A non-running process should never have any capabilities, even if other conditions for
        // granting capabilities are met.
        TestProcessNode node = new TestProcessNode.Builder()
                .withProcessRunning(false)
                .withMaxAdj(FOREGROUND_APP_ADJ) // This would normally grant all capabilities.
                .withHasActiveInstrumentation(true) // This would normally grant BFSL.
                .build();
        ProcessEdge edge = new ProcessEdge(node);

        assertEquals(PROCESS_CAPABILITY_NONE, edge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testEvaluateSpecialProcessEdge_MaxAdjForegroundProcStateBfgs_GrantsAll() {
        TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withCurProcState(PROCESS_STATE_BOUND_FOREGROUND_SERVICE)
                .build();
        ProcessEdge edge = new ProcessEdge(node);

        assertEquals(PROCESS_CAPABILITY_ALL, edge.evaluateCapabilityFilter(mGlobalArgs));
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateSpecialProcessEdge_MaxAdjForegroundProcStateImpf_RevokesCaps() {
        TestProcessNode node = new TestProcessNode.Builder()
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        ProcessEdge edge = new ProcessEdge(node);

        assertEquals(PROCESS_CAPABILITY_ALL & ~PROCESS_CAPABILITY_BFSL
                        & ~PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL,
                edge.evaluateCapabilityFilter(mGlobalArgs));
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateSpecialProcessEdge_AttachingNoForegroundActivities_GrantsAllCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(ALL_CPU_TIME_CAPABILITIES);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateSpecialProcessEdge_AttachingWithForegroundActivities_GrantsAll() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(PROCESS_CAPABILITY_ALL);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateSpecialProcessEdge_AttachingSystemProcess_GrantsAll() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(false)
                .withMaxAdj(FOREGROUND_APP_ADJ)
                .withCurProcState(PROCESS_STATE_BOUND_FOREGROUND_SERVICE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        // When a process is both attaching and a system process, system process logic takes
        // precedence, yielding PROCESS_CAPABILITY_ALL rather than ALL_CPU_TIME_CAPABILITIES.
        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(PROCESS_CAPABILITY_ALL);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateSpecialProcessEdge_AttachingProcess_BypassesNormalPolicies() {
        // Create an attaching process node (without foreground activities) that also satisfies
        // normal policy conditions (e.g., has a regular non-short FGS).
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withHasForegroundActivities(false)
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        // Capability filter is evaluated by evaluateSpecialProcessEdge, yielding
        // ALL_CPU_TIME_CAPABILITIES. Note that PROCESS_CAPABILITY_BFSL is NOT granted because
        // evaluateForegroundServicePolicy is bypassed for special process edges. Similarly, network
        // capabilities are NOT granted because evaluateProcStatePolicy is bypassed.
        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(ALL_CPU_TIME_CAPABILITIES);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_RegularFgs_GrantsBfsl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_RegularFgsProcStateImpf_DoesNotGrantBfsl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(true)
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasNotSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_ShortFgs_DoesNotGrantBfsl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withHasNonShortForegroundServices(false)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasNotSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    @RequiresFlagsEnabled(android.media.audio.Flags.FLAG_RO_FOREGROUND_AUDIO_CONTROL)
    public void testEvaluateForegroundServicePolicy_Fgs_GrantsAudioControl() {
        final TestServiceRecord service = new TestServiceRecord.Builder().build();
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .addService(service)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @Test
    @RequiresFlagsEnabled(android.media.audio.Flags.FLAG_RO_FOREGROUND_AUDIO_CONTROL)
    public void testEvaluateForegroundServicePolicy_ProcStateNotFgs_NoAudioControl() {
        final TestServiceRecord service = new TestServiceRecord.Builder().build();
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .withCurProcState(PROCESS_STATE_SERVICE)
                .addService(service)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_FgsWithLocation_GrantsLocation() {
        final TestServiceRecord service = new TestServiceRecord.Builder()
                .withForegroundServiceType(FOREGROUND_SERVICE_TYPE_LOCATION)
                .build();
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .addService(service)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_FOREGROUND_LOCATION);
    }

    @Test
    public void testEvaluateForegroundServicePolicy_FgsWithCameraMic_GrantsCameraMic() {
        final TestServiceRecord service = new TestServiceRecord.Builder()
                .withForegroundServiceType(
                        FOREGROUND_SERVICE_TYPE_CAMERA | FOREGROUND_SERVICE_TYPE_MICROPHONE)
                .build();
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .addService(service)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_FOREGROUND_CAMERA | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
    }


    @Test
    @RequiresFlagsEnabled(android.media.audio.Flags.FLAG_RO_FOREGROUND_AUDIO_CONTROL)
    public void testEvaluateForegroundServicePolicy_MultipleServices_GrantsCombinedCapabilities() {
        // Service 1: Location
        final TestServiceRecord service1 = new TestServiceRecord.Builder()
                .withForegroundServiceType(FOREGROUND_SERVICE_TYPE_LOCATION)
                .build();

        // Service 2: Camera
        final TestServiceRecord service2 = new TestServiceRecord.Builder()
                .withForegroundServiceType(FOREGROUND_SERVICE_TYPE_CAMERA)
                .build();

        // Service 3: Microphone
        final TestServiceRecord service3 = new TestServiceRecord.Builder()
                .withForegroundServiceType(FOREGROUND_SERVICE_TYPE_MICROPHONE)
                .build();

        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .addService(service1)
                .addService(service2)
                .addService(service3)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_FOREGROUND_LOCATION
                        | PROCESS_CAPABILITY_FOREGROUND_CAMERA
                        | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE
                        | PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @Test
    public void testEvaluateProcStatePolicy_HasActiveInstrumentationFgs_GrantsBfSl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    public void testEvaluateProcStatePolicy_HasActiveInstrumentationImpf_NoBfSl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasNotSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    @DisableFlags(Flags.FLAG_EXPLICIT_CPU_CAPABILITY_FOR_TOP_PROCESSES)
    public void testEvaluateProcStatePolicy_TopOrBetter_GrantsAll() {
        // States that are better than or equal to TOP.
        final @ProcessState int[] states = {
                PROCESS_STATE_PERSISTENT,
                PROCESS_STATE_PERSISTENT_UI,
                PROCESS_STATE_TOP,
        };
        for (final @ProcessState int state : states) {
            final TestProcessNode node = new TestProcessNode.Builder()
                    .withCurProcState(state)
                    .build();
            final ProcessEdge edge = new ProcessEdge(node);

            assertEquals(PROCESS_CAPABILITY_ALL,
                    edge.evaluateCapabilityFilter(mGlobalArgs));
            assertEquals(CPU_TIME_REASON_OTHER, edge.getCpuTimeReasons());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_EXPLICIT_CPU_CAPABILITY_FOR_TOP_PROCESSES)
    public void testEvaluateProcStatePolicy_TopOrBetter_HasCpuCapability() {
        // States that are better than or equal to TOP.
        final @ProcessState int[] states = {
                PROCESS_STATE_PERSISTENT,
                PROCESS_STATE_PERSISTENT_UI,
                PROCESS_STATE_TOP,
        };
        for (final @ProcessState int state : states) {
            final TestProcessNode node = new TestProcessNode.Builder().withCurProcState(
                    state).build();
            final ProcessEdge edge = new ProcessEdge(node);

            FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                    PROCESS_CAPABILITY_CPU_TIME);
            assertEquals(CPU_TIME_REASON_OTHER, edge.getCpuTimeReasons());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ALIGN_PROCESS_FREEZE_EXECUTION)
    public void testEvaluateCpuTimePolicy_isFreezeDebouncing_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withIsFreezeDebouncing(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_CPU_TIME);
        assertEquals(CPU_TIME_REASON_FREEZE_DEBOUNCE, edge.getCpuTimeReasons());
    }

    @Test
    @EnableFlags(Flags.FLAG_EXPLICIT_CPU_CAPABILITY_FOR_TOP_PROCESSES)
    public void testEvaluateProcStatePolicy_TopOrBetter_NotHasImplicitCpuCapability() {
        // States that are better than or equal to TOP.
        final @ProcessState int[] states = {
                PROCESS_STATE_PERSISTENT,
                PROCESS_STATE_PERSISTENT_UI,
                PROCESS_STATE_TOP,
        };
        for (final @ProcessState int state : states) {
            final TestProcessNode node = new TestProcessNode.Builder().withCurProcState(
                    state).build();
            final ProcessEdge edge = new ProcessEdge(node);

            FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                    PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        }
    }

    @Test
    public void testEvaluateProcStatePolicy_BtopNoInstrumentation_GrantsBfsl() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_BOUND_TOP)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_BFSL);
    }

    @Test
    public void testEvaluateProcStatePolicy_BtopWithInstrumentation_GrantsInstrDefaults() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_BOUND_TOP)
                .withHasActiveInstrumentation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS);
    }

    @Test
    public void testEvaluateProcStatePolicy_FgsWithInstrumentation_GrantsInstrDefaults() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .withHasActiveInstrumentation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_INSTRUMENTATION_DEFAULTS);
    }

    @Test
    public void testEvaluateProcStatePolicy_BfgsOrBetter_GrantsNetworkCapabilities() {
        final @ProcessCapability int networkCapabilities =
                PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK
                        | PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK;

        // States that are better than or equal to BFGS.
        final @ProcessState int[] states = {
                PROCESS_STATE_PERSISTENT,
                PROCESS_STATE_PERSISTENT_UI,
                PROCESS_STATE_TOP,
                PROCESS_STATE_BOUND_TOP,
                PROCESS_STATE_BOUND_FOREGROUND_SERVICE,
        };
        for (final @ProcessState int state : states) {
            final TestProcessNode node = new TestProcessNode.Builder()
                    .withCurProcState(state)
                    .build();
            final ProcessEdge edge = new ProcessEdge(node);

            FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                    .hasSet(networkCapabilities);
        }

        // Network capabilities should not be granted for other states.
        final TestProcessNode node = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasNotSet(networkCapabilities);
    }

    @Test
    public void testEvaluateCpuTimePolicy_AllowListed_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder().withCurAllowListed(true).build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_ALLOW_LIST);
    }

    @Test
    public void testEvaluateCpuTimePolicy_HasForegroundActivities_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundActivities(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateCpuTimePolicy_HasExecutingServices_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasExecutingServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateCpuTimePolicy_HasForegroundServices_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasForegroundServices(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateCpuTimePolicy_IsReceivingBroadcast_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withReceivingBroadcast(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateCpuTimePolicy_HasActiveInstrumentation_GrantsCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasActiveInstrumentation(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(edge.getCpuTimeReasons()).hasSet(CPU_TIME_REASON_OTHER);
    }

    @Test
    public void testEvaluateCpuTimePolicy_PolicyNotSatisfied_DoesNotGrantCpuTime() {
        final TestServiceRecord service = new TestServiceRecord.Builder()
                .withForegroundService(false)
                .build();
        final TestProcessNode node = new TestProcessNode.Builder()
                .addService(service)
                .withHasForegroundServices(false)
                .withCurProcState(PROCESS_STATE_SERVICE)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                PROCESS_CAPABILITY_CPU_TIME);
        assertEquals(CPU_TIME_REASON_NONE, edge.getCpuTimeReasons());
    }

    @Test
    public void testEvaluateImplicitCpuTimePolicy_IntrinsicImplicitCpuTime_GrantsImplicitCpuTime() {
        final TestProcessNode node = new TestProcessNode.Builder()
                .withHasIntrinsicImplicitCpuTime(true)
                .build();
        final ProcessEdge edge = new ProcessEdge(node);

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
    }

    @Test
    public void testDefaultProviderBindingEdge_FgsTarget_GrantsOnlyBfslAndCpuTime() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);
        assertEquals(PROCESS_CAPABILITY_BFSL | ALL_CPU_TIME_CAPABILITIES,
                edge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testDefaultProviderBindingEdge_ImpfTarget_GrantsOnlyCpuTime() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);
        // BFSL is not granted.
        assertEquals(ALL_CPU_TIME_CAPABILITIES, edge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testEvaluateProviderBindingEdge_AttachingTarget_GrantsNoCapabilities() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final TestProviderBindingEdge edge = new TestProviderBindingEdge(source, target);
        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(PROCESS_CAPABILITY_NONE);
    }

    @Test
    public void testDefaultServiceBindingEdge_FgsTarget_GrantsOnlyBfslAndAudioControl() {
        final TestProcessNode target = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withTarget(target)
                .build();
        assertEquals(PROCESS_CAPABILITY_BFSL | PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL,
                edge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testDefaultServiceBindingEdge_ImpfTarget_GrantsNoCapabilities() {
        final TestProcessNode target = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withTarget(target)
                .build();
        assertEquals(PROCESS_CAPABILITY_NONE, edge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testEvaluateServiceBindingEdge_AttachingTarget_GrantsNoCapabilities() {
        final TestProcessNode target = new TestProcessNode.Builder()
                .withIsPendingFinishAttach(true)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withTarget(target)
                .withFlags(Context.BIND_INCLUDE_CAPABILITIES)
                .build();
        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(PROCESS_CAPABILITY_NONE);
    }

    @Test
    public void testEvaluateServiceBindingEdge_WaivePriority_GrantsOnlyDefault() {
        final TestProcessNode source = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_TOP)
                .build();

        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                // Context.BIND_INCLUDE_CAPABILITIES and network flags should have no effect.
                .withFlags(Context.BIND_WAIVE_PRIORITY
                        | Context.BIND_INCLUDE_CAPABILITIES
                        | Context.BIND_BYPASS_POWER_NETWORK_RESTRICTIONS
                        | Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)
                // The top source should have no effect.
                .withSource(source)
                .build();
        final TestServiceBindingEdge defaultEdge = new TestServiceBindingEdge.Builder().build();

        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs))
                .isEqualTo(defaultEdge.evaluateCapabilityFilter(mGlobalArgs));
    }

    @Test
    public void testEvaluateServiceBindingCpuTimePolicy_TransmissionTypes() {
        final TestServiceBindingEdge edge1 = new TestServiceBindingEdge.Builder()
                .withCpuTimeTransmissionType(CPU_TIME_TRANSMISSION_NORMAL)
                .build();
        FlagAssert.assertThat(edge1.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(ALL_CPU_TIME_CAPABILITIES);

        final TestServiceBindingEdge edge2 = new TestServiceBindingEdge.Builder()
                .withCpuTimeTransmissionType(CPU_TIME_TRANSMISSION_LEGACY)
                .build();
        FlagAssert.assertThat(edge2.evaluateCapabilityFilter(mGlobalArgs))
                .hasSet(ALL_CPU_TIME_CAPABILITIES);

        final TestServiceBindingEdge edge3 = new TestServiceBindingEdge.Builder()
                .withCpuTimeTransmissionType(CPU_TIME_TRANSMISSION_NONE)
                .build();
        FlagAssert.assertThat(edge3.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                ALL_CPU_TIME_CAPABILITIES);
    }

    @Test
    public void testEvaluateBindIncludeCapabilitiesPolicy_HasFlag_GrantsAll() {
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withFlags(Context.BIND_INCLUDE_CAPABILITIES)
                .build();

        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(PROCESS_CAPABILITY_ALL);
    }

    @Test
    public void testEvaluateBindIncludeCapabilitiesPolicy_ImpfTarget_RevokesBfslAndAudio() {
        final TestProcessNode target = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withFlags(Context.BIND_INCLUDE_CAPABILITIES)
                .withTarget(target)
                .build();

        assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).isEqualTo(
                PROCESS_CAPABILITY_ALL & ~PROCESS_CAPABILITY_BFSL
                        & ~PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL);
    }

    @Test
    public void testEvaluateNetworkPolicy_HasPowerNetworkFlag_GrantsPowerNetwork() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withFlags(Context.BIND_BYPASS_POWER_NETWORK_RESTRICTIONS)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK);
    }

    @Test
    public void testevaluateNetworkPolicy_NoPowerNetworkFlag_NoPowerNetwork() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK);
    }

    @Test
    public void testevaluateNetworkPolicy_ImportantSourceHasUserNetworkFlag_GrantsUserNetwork() {
        final TestProcessNode source = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withFlags(Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK);
    }

    @Test
    public void testevaluateNetworkPolicy_UnimportantSource_NoUserNetwork() {
        final TestProcessNode source = new TestProcessNode.Builder()
                // CAC (16) > IMPF (6)
                .withCurProcState(PROCESS_STATE_CACHED_ACTIVITY)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                // The flag should have no effect.
                .withFlags(Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK);
    }

    @Test
    public void testevaluateNetworkPolicy_NoUserNetworkFlag_NoUserNetwork() {
        final TestProcessNode source = new TestProcessNode.Builder()
                .withCurProcState(PROCESS_STATE_IMPORTANT_FOREGROUND)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasNotSet(
                PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK);
    }

    @Test
    public void testevaluateNetworkPolicy_MultipleFlags_GrantsCombinedCapabilities() {
        final TestProcessNode source = new TestProcessNode.Builder()
                // FGS (4) < IMPF (6)
                .withCurProcState(PROCESS_STATE_FOREGROUND_SERVICE)
                .build();
        final TestServiceBindingEdge edge = new TestServiceBindingEdge.Builder()
                .withSource(source)
                .withFlags(Context.BIND_BYPASS_POWER_NETWORK_RESTRICTIONS
                        | Context.BIND_BYPASS_USER_NETWORK_RESTRICTIONS)
                .build();

        FlagAssert.assertThat(edge.evaluateCapabilityFilter(mGlobalArgs)).hasSet(
                PROCESS_CAPABILITY_POWER_RESTRICTED_NETWORK
                        | PROCESS_CAPABILITY_USER_RESTRICTED_NETWORK);
    }

    @Test
    public void testEvaluateOutputCapability_ProcessSource() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_FOREGROUND_CAMERA
                | PROCESS_CAPABILITY_FOREGROUND_LOCATION
                | PROCESS_CAPABILITY_CPU_TIME);
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestEdge edge = createTestEdge(source, target, PROCESS_CAPABILITY_FOREGROUND_CAMERA
                | PROCESS_CAPABILITY_FOREGROUND_LOCATION
                | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);

        assertThat(CapabilityController.evaluateOutputCapability(edge)).isEqualTo(
                PROCESS_CAPABILITY_FOREGROUND_CAMERA
                        | PROCESS_CAPABILITY_FOREGROUND_LOCATION);
    }

    @Test
    public void testEvaluateOutputCapability_SystemSource() {
        final TestProcessNode target = new TestProcessNode.Builder().build();
        final TestEdge edge = createTestEdge(new TestSystemNode(), target,
                PROCESS_CAPABILITY_FOREGROUND_CAMERA);

        assertThat(CapabilityController.evaluateOutputCapability(edge)).isEqualTo(
                PROCESS_CAPABILITY_FOREGROUND_CAMERA);
    }

    @Test
    public void testGetTransmittedCpuTimeReasons_sourceNoCapability() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_NONE);

        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(CPU_TIME_REASON_NONE);
    }

    @Test
    public void testGetTransmittedCpuTimeReasons_sourceReasonOther() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_CPU_TIME);
        source.addCpuTimeReasons(CPU_TIME_REASON_OTHER);

        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(CPU_TIME_REASON_TRANSMITTED);
    }

    @Test
    public void testGetTransmittedCpuTimeReasons_sourceReasonLegacy() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_CPU_TIME);
        source.addCpuTimeReasons(CPU_TIME_REASON_TRANSMITTED_LEGACY);

        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(CPU_TIME_REASON_TRANSMITTED_LEGACY);
    }

    @Test
    public void testGetTransmittedCpuTimeReasons_sourceReasonOtherAndLegacy() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_CPU_TIME);
        source.addCpuTimeReasons(CPU_TIME_REASON_OTHER | CPU_TIME_REASON_TRANSMITTED_LEGACY);

        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(
                CPU_TIME_REASON_TRANSMITTED | CPU_TIME_REASON_TRANSMITTED_LEGACY);
    }

    @Test
    public void testGetTransmittedImplicitCpuTimeReasons_sourceNoCapability() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_NONE);

        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
    }

    @Test
    public void testGetTransmittedImplicitCpuTimeReasons_sourceReasonOther() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        source.addImplicitCpuTimeReasons(IMPLICIT_CPU_TIME_REASON_OTHER);

        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(IMPLICIT_CPU_TIME_REASON_TRANSMITTED);
    }

    @Test
    public void testGetTransmittedImplicitCpuTimeReasons_sourceReasonLegacy() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        source.addImplicitCpuTimeReasons(IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);

        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
    }

    @Test
    public void testGetTransmittedImplicitCpuTimeReasons_sourceReasonOtherAndLegacy() {
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        source.addImplicitCpuTimeReasons(
                IMPLICIT_CPU_TIME_REASON_OTHER | IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);

        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NONE)).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_LEGACY)).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
        assertThat(CapabilityController.getTransmittedImplicitCpuTimeReasons(source,
                CPU_TIME_TRANSMISSION_NORMAL)).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED | IMPLICIT_CPU_TIME_REASON_TRANSMITTED_LEGACY);
    }

    @Test
    public void testUpdateTargetCapability_NoChange_ReturnsFalse() {
        final TestProcessNode target = new TestProcessNode.Builder().build();
        // Assume the target node has already got some capabilities.
        target.addCapability(PROCESS_CAPABILITY_FOREGROUND_CAMERA
                | PROCESS_CAPABILITY_FOREGROUND_LOCATION);
        final TestProcessNode source = new TestProcessNode.Builder().build();
        source.addCapability(PROCESS_CAPABILITY_FOREGROUND_CAMERA);
        // The edge does not bring any new capability to the target.
        final TestEdge edge = createTestEdge(source, target, PROCESS_CAPABILITY_FOREGROUND_CAMERA);

        assertThat(CapabilityController.updateTargetCapability(edge)).isFalse();
    }

    /**
     * Tests that in a partial update, the capabilities on a reachable node are cleared and
     * re-initialized from the incoming edge.
     */
    @Test
    public void testUpdate_ClearsAndInitializesCapabilities() {
        final TestProcessNode target = new TestProcessNode.Builder().build();
        // The node has a capability before the update.
        target.addCapability(PROCESS_CAPABILITY_CPU_TIME);
        // The incoming edge grants a different capability to the target.
        createTestEdge(new TestSystemNode(), target, PROCESS_CAPABILITY_FOREGROUND_LOCATION);

        final ArrayList<ProcessNode> reachableNodes = new ArrayList<>();
        reachableNodes.add(target);

        mCapabilityController.partialUpdate(reachableNodes, OOM_ADJ_REASON_NONE);

        // Target capabilities should be cleared, then updated from its incoming edge.
        assertThat(target.getCapability()).isEqualTo(PROCESS_CAPABILITY_FOREGROUND_LOCATION);
    }

    @Test
    public void testUpdate_PropagatesCpuTimeReasons() {
        // Graph structure:
        //
        //   System --(T|I)--> A --(T|I)--> B --(T)--> C
        //
        // Abbreviations:
        // T: CPU_TIME
        // I: IMPLICIT_CPU_TIME
        final TestSystemNode system = new TestSystemNode();
        final TestProcessNode nodeA = new TestProcessNode.Builder().build();
        final TestProcessNode nodeB = new TestProcessNode.Builder().build();
        final TestProcessNode nodeC = new TestProcessNode.Builder().build();

        createTestEdge(system, nodeA,
                PROCESS_CAPABILITY_CPU_TIME | PROCESS_CAPABILITY_IMPLICIT_CPU_TIME,
                CPU_TIME_REASON_OTHER, IMPLICIT_CPU_TIME_REASON_OTHER);

        createTestEdge(nodeA, nodeB,
                PROCESS_CAPABILITY_CPU_TIME | PROCESS_CAPABILITY_IMPLICIT_CPU_TIME,
                CPU_TIME_REASON_TRANSMITTED, IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        createTestEdge(nodeB, nodeC, PROCESS_CAPABILITY_CPU_TIME,
                CPU_TIME_REASON_TRANSMITTED, IMPLICIT_CPU_TIME_REASON_NONE);

        final ArrayList<ProcessNode> reachableNodes = new ArrayList<>();
        reachableNodes.add(nodeA);
        reachableNodes.add(nodeB);
        reachableNodes.add(nodeC);

        mCapabilityController.partialUpdate(reachableNodes, OOM_ADJ_REASON_NONE);

        assertThat(nodeA.getCapability()).isEqualTo(PROCESS_CAPABILITY_CPU_TIME
                | PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        assertThat(nodeA.getCpuTimeReasons()).isEqualTo(CPU_TIME_REASON_OTHER);
        assertThat(nodeA.getImplicitCpuTimeReasons()).isEqualTo(IMPLICIT_CPU_TIME_REASON_OTHER);

        assertThat(nodeB.getCapability()).isEqualTo(PROCESS_CAPABILITY_CPU_TIME
                | PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        assertThat(nodeB.getCpuTimeReasons()).isEqualTo(CPU_TIME_REASON_TRANSMITTED);
        assertThat(nodeB.getImplicitCpuTimeReasons()).isEqualTo(
                IMPLICIT_CPU_TIME_REASON_TRANSMITTED);

        assertThat(nodeC.getCapability()).isEqualTo(PROCESS_CAPABILITY_CPU_TIME);
        assertThat(nodeC.getCpuTimeReasons()).isEqualTo(CPU_TIME_REASON_TRANSMITTED);
        assertThat(nodeC.getImplicitCpuTimeReasons()).isEqualTo(IMPLICIT_CPU_TIME_REASON_NONE);
    }

    @Test
    public void testUpdate_DAG() {
        // Graph structure:
        //
        //   System --(C)-----> A --(ALL)---.
        //                                  |--> C
        //   System --(M)-----> B --(ALL)---'
        //
        // Abbreviations:
        // C: FOREGROUND_CAMERA
        // M: FOREGROUND_MICROPHONE
        final TestSystemNode system = new TestSystemNode();
        final TestProcessNode nodeA = new TestProcessNode.Builder().build();
        final TestProcessNode nodeB = new TestProcessNode.Builder().build();
        final TestProcessNode nodeC = new TestProcessNode.Builder().build();

        createTestEdge(system, nodeA, PROCESS_CAPABILITY_FOREGROUND_CAMERA);
        createTestEdge(system, nodeB, PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
        createTestEdge(nodeA, nodeC, PROCESS_CAPABILITY_ALL);
        createTestEdge(nodeB, nodeC, PROCESS_CAPABILITY_ALL);

        final ArrayList<ProcessNode> reachableNodes = new ArrayList<>();
        reachableNodes.add(nodeA);
        reachableNodes.add(nodeB);
        reachableNodes.add(nodeC);

        mCapabilityController.partialUpdate(reachableNodes, OOM_ADJ_REASON_NONE);

        assertThat(nodeA.getCapability()).isEqualTo(PROCESS_CAPABILITY_FOREGROUND_CAMERA);
        assertThat(nodeB.getCapability()).isEqualTo(PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
        assertThat(nodeC.getCapability()).isEqualTo(
                PROCESS_CAPABILITY_FOREGROUND_CAMERA | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
    }

    @Test
    public void testUpdate_Cycle() {
        // Graph structure:
        //
        //      System(L|C|A)          System(A)         System(A)
        //            |                    |                |
        //            v                    v                v
        //            A ----(L|C|M)------> B -----(M)-----> D
        //            ^                    |
        //            |                    |
        //            '-(L|C|M)- C <-(L|C)-'
        //                       ^
        //                       |
        //                    System(M)
        //
        // Abbreviations:
        // L: FOREGROUND_LOCATION
        // C: FOREGROUND_CAMERA
        // M: FOREGROUND_MICROPHONE
        // A: FOREGROUND_AUDIO_CONTROL
        final @ProcessCapability int capL = PROCESS_CAPABILITY_FOREGROUND_LOCATION;
        final @ProcessCapability int capC = PROCESS_CAPABILITY_FOREGROUND_CAMERA;
        final @ProcessCapability int capM = PROCESS_CAPABILITY_FOREGROUND_MICROPHONE;
        final @ProcessCapability int capA = PROCESS_CAPABILITY_FOREGROUND_AUDIO_CONTROL;

        final TestSystemNode system = new TestSystemNode();
        final TestProcessNode nodeA = new TestProcessNode.Builder().build();
        final TestProcessNode nodeB = new TestProcessNode.Builder().build();
        final TestProcessNode nodeC = new TestProcessNode.Builder().build();
        final TestProcessNode nodeD = new TestProcessNode.Builder().build();

        createTestEdge(system, nodeA, capL | capC | capA);
        createTestEdge(system, nodeB, capA);
        createTestEdge(system, nodeC, capM);
        createTestEdge(system, nodeD, capA);
        createTestEdge(nodeA, nodeB, capL | capC | capM);
        createTestEdge(nodeB, nodeC, capL | capC);
        createTestEdge(nodeC, nodeA, capL | capC | capM);
        createTestEdge(nodeB, nodeD, capM);

        final ArrayList<ProcessNode> reachableNodes = new ArrayList<>();
        reachableNodes.add(nodeA);
        reachableNodes.add(nodeB);
        reachableNodes.add(nodeC);
        reachableNodes.add(nodeD);

        // Expected final states:
        // A: L|C|M|A
        // B: L|C|M|A
        // C: L|C|M
        // D: M|A
        final @ProcessCapability int expectedCapA = capL | capC | capM | capA;
        final @ProcessCapability int expectedCapB = capL | capC | capM | capA;
        final @ProcessCapability int expectedCapC = capL | capC | capM;
        final @ProcessCapability int expectedCapD = capM | capA;

        mCapabilityController.partialUpdate(reachableNodes, OOM_ADJ_REASON_NONE);

        // Verify partial update result.
        assertThat(nodeA.getCapability()).isEqualTo(expectedCapA);
        assertThat(nodeB.getCapability()).isEqualTo(expectedCapB);
        assertThat(nodeC.getCapability()).isEqualTo(expectedCapC);
        assertThat(nodeD.getCapability()).isEqualTo(expectedCapD);

        // Reset all the nodes.
        nodeA.clearCapability();
        nodeB.clearCapability();
        nodeC.clearCapability();
        nodeD.clearCapability();

        mCapabilityController.fullUpdate(system, OOM_ADJ_REASON_NONE);

        // Verify full update result, which should be the same as partial update result.
        assertThat(nodeA.getCapability()).isEqualTo(expectedCapA);
        assertThat(nodeB.getCapability()).isEqualTo(expectedCapB);
        assertThat(nodeC.getCapability()).isEqualTo(expectedCapC);
        assertThat(nodeD.getCapability()).isEqualTo(expectedCapD);
    }

    /** Tests an update where only part of the graph is updated. */
    @Test
    public void testUpdate_PartialUpdate() {
        // Graph structure: similar to testUpdate_DAG, but only B and C are updated.
        //
        //   A (has capC, not updated) --(ALL)---.
        //                                       |--> C
        //        System --(M)-----> B --(ALL)---'
        //
        // Abbreviations:
        // C: FOREGROUND_CAMERA
        // M: FOREGROUND_MICROPHONE
        final TestSystemNode system = new TestSystemNode();
        final TestProcessNode nodeA = new TestProcessNode.Builder().build();
        final TestProcessNode nodeB = new TestProcessNode.Builder().build();
        final TestProcessNode nodeC = new TestProcessNode.Builder().build();

        nodeA.addCapability(PROCESS_CAPABILITY_FOREGROUND_CAMERA);
        createTestEdge(system, nodeB, PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
        createTestEdge(nodeA, nodeC, PROCESS_CAPABILITY_ALL);
        createTestEdge(nodeB, nodeC, PROCESS_CAPABILITY_ALL);

        final ArrayList<ProcessNode> reachableNodes = new ArrayList<>();
        reachableNodes.add(nodeB);
        reachableNodes.add(nodeC);

        mCapabilityController.partialUpdate(reachableNodes, OOM_ADJ_REASON_NONE);

        assertThat(nodeA.getCapability()).isEqualTo(PROCESS_CAPABILITY_FOREGROUND_CAMERA);
        assertThat(nodeB.getCapability()).isEqualTo(PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
        assertThat(nodeC.getCapability()).isEqualTo(
                PROCESS_CAPABILITY_FOREGROUND_CAMERA | PROCESS_CAPABILITY_FOREGROUND_MICROPHONE);
    }

    private static @NonNull TestEdge createTestEdge(@NonNull GraphNode source,
            @NonNull TestProcessNode target, @ProcessCapability int capabilityFilter) {
        TestEdge edge = new TestEdge.Builder(source, target)
                .withCapabilityFilter(capabilityFilter)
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

    private static @NonNull TestEdge createTestEdge(@NonNull GraphNode source,
            @NonNull TestProcessNode target, @ProcessCapability int capabilityFilter,
            @OomAdjuster.CpuTimeReasons int cpuTimeReasons,
            @OomAdjuster.ImplicitCpuTimeReasons int implicitCpuTimeReasons) {
        TestEdge edge = new TestEdge.Builder(source, target)
                .withCapabilityFilter(capabilityFilter)
                .withCpuTimeReasons(cpuTimeReasons)
                .withImplicitCpuTimeReasons(implicitCpuTimeReasons)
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
}
