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

package com.android.server.personalcontext.component.client;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.destination.CatchAllDestinationSpec;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.destination.EmbeddedDestinationSpec;
import android.app.personalcontext.destination.LegacyCatchAllDestinationSpec;
import android.app.personalcontext.destination.RemoteAutofillDestinationSpec;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;
import android.app.personalcontext.destination.UnknownDestinationSpec;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.ParcelUuid;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.permission.PermissionManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IGetFilterCallback;
import android.service.personalcontext.understander.IUnderstandCallback;
import android.service.personalcontext.understander.IUnderstander;
import android.service.personalcontext.understander.UnderstandCallbackResponse;
import android.testing.TestableContext;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.component.UnderstanderOutputParams;
import com.android.server.privatecompute.EgressValidationHelperInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ServiceClientUnderstanderTest {
    private static final String TEST_PACKAGE_NAME = "com.test.package";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final TestableContext mContext = new TestableContext(getInstrumentation().getContext());

    @Mock private UserHandle mUserHandle;
    @Mock private PermissionManager mPermissionManager;
    @Mock private Handler mHandler;
    @Mock private AccessController mAccessController;
    @Mock private OperatingModeProvider mOperatingModeProvider;
    @Mock private EgressValidationHelperInternal mEgressValidationHelper;

    private final FakeExecutor mFakeExecutor = new FakeExecutor();
    private ServiceClientUnderstander mServiceClientUnderstander;
    private TestIUnderstander mIUnderstander;
    private FakePermissionEnforcer mFakePermissionEnforcer;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mOperatingModeProvider.filterAccessFlags(anyInt())).thenAnswer(
                invocation -> invocation.getArgument(0)
        );

        LocalServices.addService(EgressValidationHelperInternal.class, mEgressValidationHelper);

        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mIUnderstander = new TestIUnderstander();

        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        mContext.addMockSystemService(Context.PERMISSION_ENFORCER_SERVICE, mFakePermissionEnforcer);
        mContext.addMockSystemService(PermissionManager.class, mPermissionManager);

        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        mContext.addMockService(
                new ComponentName(serviceInfo.packageName, serviceInfo.name),
                mIUnderstander.asBinder());

        mServiceClientUnderstander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                        AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        /* allowCatchallFallback= */ false);
        mFakeExecutor.runAll();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_EGRESS_VALIDATION_FOR_UNDERSTANDER)
    public void testUnderstandWithEgressValidationEnabled() throws Exception {
        when(mAccessController.isClientAllowed(
                any(),
                eq(AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE
                        | AccessController.ACCESS_BIND_CONTEXT_PERMISSION)))
                .thenReturn(true);
        when(mEgressValidationHelper.startSession()).thenReturn("test-session-id");
        when(mUserHandle.getIdentifier()).thenReturn(0);

        final BundleHint hint = new BundleHint.Builder().build();
        final ContextDestination destination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        final Map<UUID, Map<ContextDestination, ContextInsight>> resultCallback = new HashMap<>();
        mServiceClientUnderstander.understand(
                Set.of(hint),
                Set.of(destination),
                params -> resultCallback.put(params.getComponentId(), params.getInsights()));

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        verify(mEgressValidationHelper).startSession();
        verify(mEgressValidationHelper).streamHints(
                eq(0), eq("test-session-id"), any());

        assertThat(mIUnderstander.mEgressSessionId).isEqualTo("test-session-id");
        assertThat(mIUnderstander.mInputHints).hasSize(1);
        assertThat(
                HintConversionUtils.toService(
                        mIUnderstander.mInputHints.get(0).getContextHint()))
                .isEqualTo(hint);

        // Complete callback
        assertThat(mIUnderstander.mCallback).isNotNull();
        mIUnderstander.mCallback.onUnderstood(
                new UnderstandCallbackResponse(new HashMap<>(), null, null));

        mFakeExecutor.runAll();
        verify(mEgressValidationHelper).endSession(eq(0), eq("test-session-id"));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_EGRESS_VALIDATION_FOR_UNDERSTANDER)
    public void testUnderstandWithEgressValidationDisabled() throws Exception {
        when(mAccessController.isClientAllowed(
                any(),
                eq(AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE
                        | AccessController.ACCESS_BIND_CONTEXT_PERMISSION)))
                .thenReturn(true);

        final BundleHint hint = new BundleHint.Builder().build();
        final ContextDestination destination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        final Map<UUID, Map<ContextDestination, ContextInsight>> resultCallback = new HashMap<>();
        mServiceClientUnderstander.understand(
                Set.of(hint),
                Set.of(destination),
                params -> resultCallback.put(params.getComponentId(), params.getInsights()));

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        verify(mEgressValidationHelper, never()).startSession();
        verify(mEgressValidationHelper, never()).streamHints(anyInt(), any(), any());

        assertThat(mIUnderstander.mEgressSessionId).isNull();

        assertThat(mIUnderstander.mCallback).isNotNull();
        mIUnderstander.mCallback.onUnderstood(
                new UnderstandCallbackResponse(new HashMap<>(), null, null));

        mFakeExecutor.runAll();
        verify(mEgressValidationHelper, never()).endSession(anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_EGRESS_VALIDATION_FOR_UNDERSTANDER)
    public void testUnderstandWithEgressValidationEnabled_oemUnderstander_doesNotTriggerEgress()
            throws Exception {
        // Re-create understander with OEM type
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        mServiceClientUnderstander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_OEM,
                        AccessController.ACCESS_SYSTEM_PACKAGE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        /* allowCatchallFallback= */ false);
        mFakeExecutor.runAll();

        when(mAccessController.isClientAllowed(
                any(),
                eq(AccessController.ACCESS_SYSTEM_PACKAGE
                        | AccessController.ACCESS_BIND_CONTEXT_PERMISSION)))
                .thenReturn(true);

        final BundleHint hint = new BundleHint.Builder().build();
        final ContextDestination destination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        final Map<UUID, Map<ContextDestination, ContextInsight>> resultCallback = new HashMap<>();
        mServiceClientUnderstander.understand(
                Set.of(hint),
                Set.of(destination),
                params -> resultCallback.put(params.getComponentId(), params.getInsights()));

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        verify(mEgressValidationHelper, never()).startSession();
        verify(mEgressValidationHelper, never()).streamHints(anyInt(), any(), any());

        assertThat(mIUnderstander.mEgressSessionId).isNull();

        assertThat(mIUnderstander.mCallback).isNotNull();
        mIUnderstander.mCallback.onUnderstood(
                new UnderstandCallbackResponse(new HashMap<>(), null, null));

        mFakeExecutor.runAll();
        verify(mEgressValidationHelper, never()).endSession(anyInt(), any());
    }

    @Test
    public void testGetAccessFlags() {
        assertThat(mServiceClientUnderstander.getAccessFlags()).isEqualTo(
                AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE
                        | AccessController.ACCESS_BIND_CONTEXT_PERMISSION);
    }

    @Test
    public void testUnderstand_agentUnderstander_filtersDestinations() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);
        final ContextDestination autofillDestination =
                new ContextDestination(RemoteAutofillDestinationSpec.INSTANCE);
        final ContextDestination embeddedDestination =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);
        final ContextDestination legacyCatchAllDestination =
                new ContextDestination(LegacyCatchAllDestinationSpec.INSTANCE);
        final ContextDestination unknownDestination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(
                        whisperDestination,
                        autofillDestination,
                        embeddedDestination,
                        legacyCatchAllDestination,
                        unknownDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations)
                .containsExactly(
                        whisperDestination,
                        autofillDestination,
                        embeddedDestination,
                        unknownDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(legacyCatchAllDestination);
    }

    @Test
    public void testUnderstand_agentUnderstander_filtersCatchAllDestination() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);
        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination, whisperDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).containsExactly(whisperDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(catchAllDestination);
    }

    @Test
    public void
            testUnderstand_agent_fallbackEnabled_noWhisperOrAutofill_allowsCatchAll() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        mServiceClientUnderstander = createServiceClientUnderstander(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                /* allowCatchallFallback= */ true);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).containsExactly(catchAllDestination);
    }

    @Test
    public void
            testUnderstand_agent_fallbackEnabled_withWhisper_filtersCatchAll() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        mServiceClientUnderstander = createServiceClientUnderstander(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                /* allowCatchallFallback= */ true);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);
        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination, whisperDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).containsExactly(whisperDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(catchAllDestination);
    }

    @Test
    public void
            testUnderstand_agent_fallbackEnabled_withAutofill_filtersCatchAll() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        mServiceClientUnderstander = createServiceClientUnderstander(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                /* allowCatchallFallback= */ true);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);
        final ContextDestination autofillDestination =
                new ContextDestination(RemoteAutofillDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination, autofillDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).containsExactly(autofillDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(catchAllDestination);
    }

    @Test
    public void
            testUnderstand_agent_fallbackDisabled_noWhisperOrAutofill_filtersCatchAll() {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        mServiceClientUnderstander = createServiceClientUnderstander(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                /* allowCatchallFallback= */ false);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).doesNotContain(catchAllDestination);
    }

    private ServiceClientUnderstander createServiceClientUnderstander(
            @PersonalContextManager.UnderstanderType int type,
            boolean allowCatchallFallback) {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        final ServiceClientUnderstander understander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        type,
                        AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        allowCatchallFallback);
        mFakeExecutor.runAll();
        return understander;
    }

    @Test
    public void testUnderstand_oemUnderstander_filtersDestinations() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        mServiceClientUnderstander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_OEM,
                        AccessController.ACCESS_SYSTEM_PACKAGE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        /* allowCatchallFallback= */ false);
        mFakeExecutor.runAll();

        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);
        final ContextDestination autofillDestination =
                new ContextDestination(RemoteAutofillDestinationSpec.INSTANCE);
        final ContextDestination embeddedDestination =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);
        final ContextDestination legacyCatchAllDestination =
                new ContextDestination(LegacyCatchAllDestinationSpec.INSTANCE);
        final ContextDestination unknownDestination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(
                        whisperDestination,
                        autofillDestination,
                        embeddedDestination,
                        legacyCatchAllDestination,
                        unknownDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations)
                .containsExactly(embeddedDestination, unknownDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(whisperDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(autofillDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(legacyCatchAllDestination);
    }

    @Test
    public void testUnderstand_oemUnderstander_allowsCatchAllDestination() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        mServiceClientUnderstander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_OEM,
                        AccessController.ACCESS_SYSTEM_PACKAGE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        /* allowCatchallFallback= */ false);
        mFakeExecutor.runAll();

        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination catchAllDestination =
                new ContextDestination(CatchAllDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(catchAllDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations).containsExactly(catchAllDestination);
    }

    @Test
    public void testUnderstand_unknownUnderstander_filtersDestinations() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "bar";
        mServiceClientUnderstander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ true,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN,
                        AccessController.ACCESS_SYSTEM_PACKAGE
                                | AccessController.ACCESS_BIND_CONTEXT_PERMISSION,
                        /* allowCatchallFallback= */ false);
        mFakeExecutor.runAll();

        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);
        final ContextDestination autofillDestination =
                new ContextDestination(RemoteAutofillDestinationSpec.INSTANCE);
        final ContextDestination embeddedDestination =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);
        final ContextDestination legacyCatchAllDestination =
                new ContextDestination(LegacyCatchAllDestinationSpec.INSTANCE);
        final ContextDestination unknownDestination =
                new ContextDestination(UnknownDestinationSpec.INSTANCE);

        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(
                        whisperDestination,
                        autofillDestination,
                        embeddedDestination,
                        legacyCatchAllDestination,
                        unknownDestination),
                params -> {});

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mDestinations).isNotNull();
        assertThat(mIUnderstander.mDestinations)
                .containsExactly(legacyCatchAllDestination, unknownDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(whisperDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(autofillDestination);
        assertThat(mIUnderstander.mDestinations).doesNotContain(embeddedDestination);
    }

    @Test
    public void testGetInterestedHintClusters_typeUnknown_filterIsNull() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "unknownTypeService";

        ServiceClientUnderstander understander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN,
                        AccessController.ACCESS_ACTIVE_ASSISTANT_ROLE,
                        /* allowCatchallFallback= */ false);

        final BundleHint hint = new BundleHint.Builder().build();
        assertThat(understander.getInterestedHintClusters(Set.of(hint))).isNull();
    }

    @Test
    public void testGetInterestedHintClusters_typeAgent_filterIsDefaultNonNull() {
        final BundleHint hint = new BundleHint.Builder().build();
        assertThat(mServiceClientUnderstander.getInterestedHintClusters(Set.of(hint)))
                .containsExactly(hint);
    }

    @Test
    public void testAllowBackgroundActivityStarts_agentType_returnsFalse() {
        assertThat(mServiceClientUnderstander.allowBackgroundActivityStarts()).isFalse();
    }

    @Test
    public void testAllowBackgroundActivityStarts_oemType_returnsFalse() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "oemService";

        final ServiceClientUnderstander understander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_OEM,
                        AccessController.ACCESS_SYSTEM_PACKAGE,
                        /* allowCatchallFallback= */ false);

        assertThat(understander.allowBackgroundActivityStarts()).isFalse();
    }

    @Test
    public void testAllowBackgroundActivityStarts_unknownType_returnsTrue() {
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "unknownService";

        final ServiceClientUnderstander understander =
                new ServiceClientUnderstander(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        /* allowLegacyUnderstand= */ false,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider,
                        PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN,
                        AccessController.ACCESS_SYSTEM_PACKAGE,
                        /* allowCatchallFallback= */ false);

        assertThat(understander.allowBackgroundActivityStarts()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testUnderstand_withVisualizerSession_attachesKeepAliveSupplier() throws Exception {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final IInsightVisualizer testVisualizer =
                new IInsightVisualizer.Stub() {
                    @Override
                    public void createRemoteViewsForHints(
                            List<android.service.personalcontext.hint.ContextHintWrapper> hints,
                            android.service.personalcontext.embedded.InsightSurfaceClientInfo
                                    clientInfo,
                            android.service.personalcontext.embedded.IRemoteViewsReceiver
                                    receiver) {}

                    @Override
                    public void onClientDisconnected() {}
                };
        final ContextDestination embeddedDestination =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);

        final AtomicReference<UnderstanderOutputParams> outputParamsRef = new AtomicReference<>();
        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(embeddedDestination),
                outputParamsRef::set);

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mCallback).isNotNull();
        mIUnderstander.mCallback.onUnderstood(
                new UnderstandCallbackResponse(new HashMap<>(), null, testVisualizer));

        mFakeExecutor.runAll();

        assertThat(outputParamsRef.get()).isNotNull();
        assertThat(outputParamsRef.get().getVisualizerBinder()).isEqualTo(testVisualizer);
        assertThat(outputParamsRef.get().getKeepAliveSupplier()).isNotNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testUnderstand_withoutVisualizerSession_keepAliveSupplierIsNull() throws Exception {
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);

        final ContextDestination embeddedDestination =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);

        final AtomicReference<UnderstanderOutputParams> outputParamsRef = new AtomicReference<>();
        mServiceClientUnderstander.understand(
                Set.of(new BundleHint.Builder().build()),
                Set.of(embeddedDestination),
                outputParamsRef::set);

        mFakeExecutor.runAll();
        mServiceClientUnderstander.onStarted(mIUnderstander);
        mFakeExecutor.runAll();

        assertThat(mIUnderstander.mCallback).isNotNull();
        mIUnderstander.mCallback.onUnderstood(
                new UnderstandCallbackResponse(new HashMap<>(), null, null));

        mFakeExecutor.runAll();

        assertThat(outputParamsRef.get()).isNotNull();
        assertThat(outputParamsRef.get().getVisualizerBinder()).isNull();
        assertThat(outputParamsRef.get().getKeepAliveSupplier()).isNull();
    }

    private static final class FakeExecutor implements Executor {
        private final Queue<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            mQueue.add(command);
        }

        public void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove().run();
            }
        }
    }

    private static class TestIUnderstander extends IUnderstander.Stub {
        ParcelUuid mComponentId;
        String mEgressSessionId;
        List<android.app.personalcontext.hint.ContextHintWrapper> mInputHints;
        List<android.app.personalcontext.destination.ContextDestination> mDestinations;
        IUnderstandCallback mCallback;

        @Override
        public void understand(
                ParcelUuid componentId,
                String egressSessionId,
                List<android.app.personalcontext.hint.ContextHintWrapper> inputHints,
                List<android.app.personalcontext.destination.ContextDestination> destinations,
                IUnderstandCallback callback,
                IOpCallback opCallback) {
            mComponentId = componentId;
            mEgressSessionId = egressSessionId;
            mInputHints = inputHints;
            mDestinations = destinations;
            mCallback = callback;
        }

        @Override
        public void getFilter(
                ParcelUuid componentId, IGetFilterCallback callback, IOpCallback opCallback) {}

        @Override
        public void handleEvent(
                ParcelUuid componentId,
                String packageName,
                InsightEvent event,
                IOpCallback opCallback) {}
    }
}
