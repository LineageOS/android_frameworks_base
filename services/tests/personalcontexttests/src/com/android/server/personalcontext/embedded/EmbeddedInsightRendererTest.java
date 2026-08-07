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

package com.android.server.personalcontext.embedded;

import static android.service.personalcontext.embedded.InsightSurfaceSessionException.ERROR_FAILED_TO_CREATE_SESSION;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Bundle;
import android.os.RemoteException;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.embedded.IInsightSurfaceClient;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class EmbeddedInsightRendererTest {
    @Mock
    private ClientRegistry mClientRegistry;
    @Mock
    private VisualizerRegistry mVisualizerRegistry;
    @Mock
    AccessController mAccessController;
    private EmbeddedInsightRenderer mEmbeddedInsightRenderer;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mEmbeddedInsightRenderer =
                new EmbeddedInsightRenderer(mClientRegistry, mVisualizerRegistry, Runnable::run);
    }

    @Test
    public void testRegisterInsightSurfaceClient() {
        final InsightSurfaceClientInfo client = createClient();
        mEmbeddedInsightRenderer.registerInsightSurfaceClient(client);
    }

    @Test
    public void testRegisterInsightSurfaceClient_RemoteException_NoExceptionThrown()
            throws RemoteException {
        IInsightSurfaceClient mockClient = mock(IInsightSurfaceClient.class);
        android.os.IBinder mockBinder = mock(android.os.IBinder.class);
        when(mockClient.asBinder()).thenReturn(mockBinder);
        doThrow(new RemoteException()).when(mockBinder).linkToDeath(any(), eq(0));

        final InsightSurfaceClientInfo client = createClient(UUID.randomUUID(), mockClient);
        mEmbeddedInsightRenderer.registerInsightSurfaceClient(client);
    }

    @Test
    public void testClientDies_unregistersClient() throws RemoteException {
        IInsightSurfaceClient mockClient = mock(IInsightSurfaceClient.class);
        android.os.IBinder mockBinder = mock(android.os.IBinder.class);
        when(mockClient.asBinder()).thenReturn(mockBinder);
        ArgumentCaptor<android.os.IBinder.DeathRecipient> deathRecipientCaptor =
                ArgumentCaptor.forClass(android.os.IBinder.DeathRecipient.class);

        final InsightSurfaceClientInfo client = createClient(UUID.randomUUID(), mockClient);
        mEmbeddedInsightRenderer.registerInsightSurfaceClient(client);

        verify(mockBinder).linkToDeath(deathRecipientCaptor.capture(), eq(0));
        when(mClientRegistry.removeClient(client.getId())).thenReturn(client);

        // Trigger the death notification.
        deathRecipientCaptor.getValue().binderDied();

        verify(mClientRegistry).removeClient(client.getId());
    }

    @Test
    public void testUnregisterInsightSurfaceClient() {
        final InsightSurfaceClientInfo client = createClient();
        when(mClientRegistry.removeClient(client.getId())).thenReturn(client);

        mEmbeddedInsightRenderer.registerInsightSurfaceClient(client);
        mEmbeddedInsightRenderer.unregisterInsightSurfaceClient(client.getId());
        verify(mClientRegistry).removeClient(client.getId());
    }

    @Test
    public void testRender() {
        final InsightSurfaceClientInfo client = createClient();
        final RenderToken renderToken = mEmbeddedInsightRenderer.mintRenderToken();
        when(mClientRegistry.isEmpty()).thenReturn(false);
        when(mClientRegistry.getClientForRenderToken(eq(renderToken))).thenReturn(client);
        when(mVisualizerRegistry.isEmpty()).thenReturn(false);

        final ContextInsight insight = new BundleInsight.Builder().build();
        mEmbeddedInsightRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null),
                new ContextSurface.RenderTokenContextSurface(renderToken));

        verify(mVisualizerRegistry).createVisualizationForClient(
                eq(insight), eq(client), eq(renderToken));
    }

    @Test
    public void testVisualizerDies_callsClientOnVisualizationError() throws RemoteException {
        ArgumentCaptor<Consumer<Set<UUID>>> onVisualizerDiedCallbackCaptor =
                ArgumentCaptor.forClass(Consumer.class);
        mEmbeddedInsightRenderer.onRegistered();
        verify(mVisualizerRegistry)
                .startRegisteringVisualizers(onVisualizerDiedCallbackCaptor.capture());

        UUID clientId1 = UUID.randomUUID();
        UUID clientId2 = UUID.randomUUID();
        Set<UUID> diedClientIds = Set.of(clientId1, clientId2);

        IInsightSurfaceClient mockClient1 = mock(IInsightSurfaceClient.class);
        IInsightSurfaceClient mockClient2 = mock(IInsightSurfaceClient.class);
        when(mClientRegistry.getClient(clientId1)).thenReturn(createClient(clientId1, mockClient1));
        when(mClientRegistry.getClient(clientId2)).thenReturn(createClient(clientId2, mockClient2));

        // Trigger the callback.
        onVisualizerDiedCallbackCaptor.getValue().accept(diedClientIds);

        // Verify onVisualizationError is called for each client.
        verify(mockClient1).onVisualizationError(ERROR_FAILED_TO_CREATE_SESSION);
        verify(mockClient2).onVisualizationError(ERROR_FAILED_TO_CREATE_SESSION);
    }

    private InsightSurfaceClientInfo createClient() {
        return createClient(UUID.randomUUID(),
                IInsightSurfaceClient.Stub.asInterface(new android.os.Binder()));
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
