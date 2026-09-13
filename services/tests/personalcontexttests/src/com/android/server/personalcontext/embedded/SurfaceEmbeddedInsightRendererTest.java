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

package com.android.server.personalcontext.embedded;

import static android.service.personalcontext.embedded.InsightSurfaceSessionException.ERROR_FAILED_TO_CREATE_SESSION;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.PendingIntent;
import android.app.personalcontext.understander.FeedbackRequest;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.service.personalcontext.embedded.IInsightSurfaceClient;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.embedded.IVisualizationEventCallback;
import android.service.personalcontext.embedded.IVisualizerViewHost;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.PersonalContextManagerInternal;
import com.android.server.personalcontext.util.TestExecutorUtil;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Set;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class SurfaceEmbeddedInsightRendererTest {
    private static final ComponentName FAKE_VISUALIZER_HOST =
            new ComponentName("com.test", ".VisualizerHostService");

    @Mock private Context mContext;
    private SurfaceEmbeddedInsightRenderer mRenderer;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mRenderer =
                new SurfaceEmbeddedInsightRenderer(
                        mContext, TestExecutorUtil.buildInlineExecutor());

        when(mContext.getString(
                        com.android.internal.R.string.config_personalContextVisualizerHostService))
                .thenReturn(FAKE_VISUALIZER_HOST.flattenToString());
    }

    @Test
    public void testRegisterInsightSurfaceClient() {
        final InsightSurfaceClientInfo client = createClient();
        mRenderer.registerInsightSurfaceClient(client);
        assertThat(mRenderer.getClients()).containsExactly(client);
    }

    @Test
    public void testRegisterInsightSurfaceClient_whenHostConnected_callsOnRegistered()
            throws Exception {
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightSurfaceClient mockClientBinder = mock(IInsightSurfaceClient.class);
        final InsightSurfaceClientInfo client =
                createMockClient(UUID.randomUUID(), mockClientBinder);

        mRenderer.registerInsightSurfaceClient(client);

        assertThat(mRenderer.getClients()).containsExactly(client);
        verify(mockClientBinder).onRegistered();
    }

    @Test
    public void testRegisterInsightSurfaceClient_whenHostNotConnected_defersOnRegistered()
            throws Exception {
        final IInsightSurfaceClient mockClientBinder = mock(IInsightSurfaceClient.class);
        final InsightSurfaceClientInfo client =
                createMockClient(UUID.randomUUID(), mockClientBinder);

        // Capture the ServiceConnection and return true from bindService to simulate an in-flight
        // asynchronous binding without immediately triggering onServiceConnected.
        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindService(any(), connectionCaptor.capture(), anyInt())).thenReturn(true);

        mRenderer.registerInsightSurfaceClient(client);

        assertThat(mRenderer.getClients()).containsExactly(client);
        verify(mockClientBinder, never()).onRegistered();

        // Simulate the host service successfully connecting.
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        final IBinder serviceBinder = mock(IBinder.class);
        when(serviceBinder.queryLocalInterface(any())).thenReturn(mockHostService);
        connectionCaptor
                .getValue()
                .onServiceConnected(FAKE_VISUALIZER_HOST, serviceBinder);

        verify(mockClientBinder).onRegistered();
    }

    @Test
    public void testRegisterInsightSurfaceClient_whenUnregistered_callsOnRegistered()
            throws Exception {
        final IInsightSurfaceClient mockClientBinder = mock(IInsightSurfaceClient.class);
        final InsightSurfaceClientInfo client =
                createMockClient(UUID.randomUUID(), mockClientBinder);

        // Capture and return true for bindService to simulate an in-flight background binding,
        // and initialize the renderer lifecycle.
        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindService(any(), connectionCaptor.capture(), anyInt())).thenReturn(true);
        mRenderer.onRegistered();

        // Register the client while the host connection is in-flight.
        mRenderer.registerInsightSurfaceClient(client);

        assertThat(mRenderer.getClients()).containsExactly(client);
        verify(mockClientBinder, never()).onRegistered();

        // Trigger teardown from the Personal Context Engine. Since mIsRegistered is true,
        // onUnregisteredInternal will invoke unbindVisualizerHostInternal and release all pending
        // clients.
        mRenderer.onUnregistered();

        verify(mockClientBinder).onRegistered();
    }

    @Test
    public void testRender_whenHostNotConnected_callsOnVisualizationError() throws RemoteException {
        final IInsightSurfaceClient mockClientBinder = mock(IInsightSurfaceClient.class);
        final InsightSurfaceClientInfo client =
                createMockClient(UUID.randomUUID(), mockClientBinder);
        mRenderer.registerInsightSurfaceClient(client);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final Set<ContextHint> hints = Set.of(new BundleHint.Builder().build());

        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), null, null, mockBinder),
                new EmbeddedContextSurface(mRenderer.getComponentId(), client.getId(), hints));

        verify(mockClientBinder).onVisualizationError(eq(ERROR_FAILED_TO_CREATE_SESSION));
    }

    @Test
    public void testUnregisterInsightSurfaceClient() {
        final InsightSurfaceClientInfo client = createClient();
        mRenderer.registerInsightSurfaceClient(client);
        assertThat(mRenderer.getClients()).containsExactly(client);

        mRenderer.unregisterInsightSurfaceClient(client.getId());
        assertThat(mRenderer.getClients()).isEmpty();
    }

    @Test
    public void testRenderWithVisualizerBinder_forwardsInitialHint() throws RemoteException {
        final InsightSurfaceClientInfo client = createClient();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final Set<ContextHint> hints = Set.of(new BundleHint.Builder().build());
        mRenderer.render(
                new InsightRenderParams(
                        UUID.randomUUID(), null, null, mockBinder, id -> mockLease),
                new EmbeddedContextSurface(mRenderer.getComponentId(), client.getId(), hints));

        verify(mockHostService)
                .createVisualizerSession(
                        eq(new ParcelUuid(client.getId())),
                        any(),
                        any(),
                        eq(client),
                        eq(mockBinder),
                        any());
        verify(mockHostService).sendHints(eq(new ParcelUuid(client.getId())), any());
    }

    @Test
    public void testRender_whenKeepAliveLeaseNull_doesNotCreateSession() throws RemoteException {
        final InsightSurfaceClientInfo client = createClient();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final Set<ContextHint> hints = Set.of(new BundleHint.Builder().build());

        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), null, null, mockBinder),
                new EmbeddedContextSurface(mRenderer.getComponentId(), client.getId(), hints));

        verify(mockHostService, never())
                .createVisualizerSession(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void testRouteHintsToVisualizerSession_visualizerIsActive_returnsTrue()
            throws RemoteException {
        final InsightSurfaceClientInfo client = createClient();
        final UUID clientId = client.getId();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        mRenderer.render(
                new InsightRenderParams(
                        UUID.randomUUID(), null, null, mockBinder, id -> mockLease),
                new EmbeddedContextSurface(mRenderer.getComponentId(), clientId, Set.of()));
        final Set<ContextHint> hints = Set.of(new BundleHint.Builder().build());
        assertThat(mRenderer.routeHintsToVisualizerSession(clientId, hints)).isTrue();

        verify(mockHostService).sendHints(eq(new ParcelUuid(clientId)), any());
    }

    @Test
    public void testRouteHintsToVisualizerSession_noActiveSession_returnsFalse() {
        final InsightSurfaceClientInfo client = createClient();
        final UUID clientId = client.getId();
        mRenderer.registerInsightSurfaceClient(client);
        final Set<ContextHint> hints = Set.of(new BundleHint.Builder().build());
        assertThat(mRenderer.routeHintsToVisualizerSession(clientId, hints)).isFalse();
    }

    @Test
    public void testUnregisterInsightSurfaceClient_terminatesActiveSession() throws Exception {
        final InsightSurfaceClientInfo client = createClient();
        final UUID clientId = client.getId();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), null, null, mockBinder, id -> mockLease),
                new EmbeddedContextSurface(mRenderer.getComponentId(), clientId, Set.of()));

        verify(mockLease, never()).close();

        mRenderer.unregisterInsightSurfaceClient(clientId);

        verify(mockBinder).onClientDisconnected();
        verify(mockHostService).closeSession(eq(new ParcelUuid(clientId)));
        verify(mockLease).close();
    }

    @Test
    public void testOnSessionClosedByHost_closesKeepAliveLease() throws Exception {
        final InsightSurfaceClientInfo client = createClient();
        final UUID clientId = client.getId();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final UUID understanderComponentId = UUID.randomUUID();

        mRenderer.render(
                new InsightRenderParams(
                        understanderComponentId, null, null, mockBinder, id -> mockLease),
                new EmbeddedContextSurface(mRenderer.getComponentId(), clientId, Set.of()));

        final ArgumentCaptor<IVisualizationEventCallback> callbackCaptor =
                ArgumentCaptor.forClass(IVisualizationEventCallback.class);
        verify(mockHostService)
                .createVisualizerSession(
                        eq(new ParcelUuid(clientId)),
                        any(),
                        any(),
                        eq(client),
                        eq(mockBinder),
                        callbackCaptor.capture());

        callbackCaptor.getValue().onSessionClosedByHost(new ParcelUuid(clientId));

        verify(mockBinder).onClientDisconnected();
        verify(mockLease).close();
    }

    @Test
    public void testOnUnregistered_closesKeepAliveLease() throws Exception {
        final InsightSurfaceClientInfo client = createClient();
        final UUID clientId = client.getId();
        mRenderer.registerInsightSurfaceClient(client);
        final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
        bindVisualizerViewHost(mockHostService);
        final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final UUID understanderComponentId = UUID.randomUUID();

        mRenderer.render(
                new InsightRenderParams(
                        understanderComponentId, null, null, mockBinder, id -> mockLease),
                new EmbeddedContextSurface(mRenderer.getComponentId(), clientId, Set.of()));

        mRenderer.onUnregistered();

        verify(mockLease).close();
    }

    @Test
    public void testOnFeedbackRequested_triggersFeedback() throws Exception {
        final PersonalContextManagerInternal mockInternalService =
                mock(PersonalContextManagerInternal.class);
        LocalServices.removeServiceForTest(PersonalContextManagerInternal.class);
        LocalServices.addService(PersonalContextManagerInternal.class, mockInternalService);

        try {
            final InsightSurfaceClientInfo client = createClient();
            final UUID clientId = client.getId();
            mRenderer.registerInsightSurfaceClient(client);
            final IVisualizerViewHost mockHostService = mock(IVisualizerViewHost.class);
            bindVisualizerViewHost(mockHostService);
            final IInsightVisualizer mockBinder = mock(IInsightVisualizer.class);
            final AutoCloseable mockLease = mock(AutoCloseable.class);
            final PendingIntent mockFeedbackActivity = mock(PendingIntent.class);
            final InsightRenderParams params = new InsightRenderParams(
                    UUID.randomUUID(),
                    null,
                    mockFeedbackActivity,
                    mockBinder,
                    id -> mockLease);

            mRenderer.render(
                    params,
                    new EmbeddedContextSurface(mRenderer.getComponentId(), clientId, Set.of()));

            final ArgumentCaptor<IVisualizationEventCallback> callbackCaptor =
                    ArgumentCaptor.forClass(IVisualizationEventCallback.class);
            verify(mockHostService)
                    .createVisualizerSession(
                            eq(new ParcelUuid(clientId)),
                            any(),
                            any(),
                            eq(client),
                            eq(mockBinder),
                            callbackCaptor.capture());

            final FeedbackRequest mockFeedbackRequest = mock(FeedbackRequest.class);
            callbackCaptor
                    .getValue()
                    .onFeedbackRequested(new ParcelUuid(clientId), mockFeedbackRequest);

            verify(mockInternalService)
                    .triggerFeedback(anyInt(), eq(mockFeedbackActivity), eq(mockFeedbackRequest));
        } finally {
            LocalServices.removeServiceForTest(PersonalContextManagerInternal.class);
        }
    }

    private void bindVisualizerViewHost(IVisualizerViewHost mockHostService) {
        doAnswer(
                        invocation -> {
                            final ServiceConnection connection = invocation.getArgument(1);
                            final IBinder serviceBinder = mock(IBinder.class);
                            when(serviceBinder.queryLocalInterface(any()))
                                    .thenReturn(mockHostService);
                            connection.onServiceConnected(FAKE_VISUALIZER_HOST, serviceBinder);
                            return true;
                        })
                .when(mContext)
                .bindService(any(), any(), anyInt());
        mRenderer.onRegistered();
    }

    private InsightSurfaceClientInfo createClient() {
        return createClient(
                UUID.randomUUID(), IInsightSurfaceClient.Stub.asInterface(new Binder()));
    }

    private InsightSurfaceClientInfo createMockClient(
            UUID clientId, IInsightSurfaceClient mockClient) {
        when(mockClient.asBinder()).thenReturn(mock(IBinder.class));
        return createClient(clientId, mockClient);
    }

    private InsightSurfaceClientInfo createClient(UUID clientId, IInsightSurfaceClient client) {
        return new InsightSurfaceClientInfo(
                clientId,
                1,
                2,
                3,
                Color.valueOf(Color.RED),
                View.SCROLL_AXIS_NONE,
                false,
                false,
                Resources.ID_NULL,
                "package.name",
                new Configuration(),
                Bundle.EMPTY,
                client);
    }
}
