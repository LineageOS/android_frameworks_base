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

package android.service.personalcontext.embedded;
import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.RenderToken;
import android.app.personalcontext.testutil.FakeExecutor;
import android.content.Context;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;
@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightSurfaceVisualizerBinderTest {
    @Mock private InsightSurfaceVisualizerHost mHost;
    @Mock private InsightSurfaceClientInfo mClientInfo;
    @Mock private IVisualizationResult mResult;
    @Mock private Display mDisplay;
    @Mock private SurfaceControlViewHost mSurfaceControlViewHost;
    @Mock private IOpCallback mOpCallback;

    private final ContextInsightWrapper mInsight =
            new ContextInsightWrapper(new BundleInsight.Builder().build());
    private final RenderToken mRenderToken = new RenderToken(UUID.randomUUID(), null);
    private final FakeExecutor mFakeExecutor = new FakeExecutor();
    private final UUID mClientId = UUID.randomUUID();

    private InsightSurfaceVisualizerBinder mBinder;
    private Context mContext;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
        mContext = ApplicationProvider.getApplicationContext();
        when(mClientInfo.getId()).thenReturn(mClientId);

        mBinder =
                new InsightSurfaceVisualizerBinder(
                        mHost,
                        mContext,
                        mDisplay,
                        mFakeExecutor,
                        (context, display, token) -> mSurfaceControlViewHost);
    }

    @Test
    public void testCreateVisualization_success() throws RemoteException {
        View view = new View(mContext);
        when(mHost.onCreateEmbeddedView(any(), any(), any(), any())).thenReturn(view);

        mBinder.createVisualizationForClient(
                mInsight, mClientInfo, mRenderToken, mResult, mOpCallback);
        mFakeExecutor.runAll();

        verify(mHost)
                .onCreateEmbeddedView(
                        eq(mContext),
                        any(),
                        eq(mRenderToken.toServicePersonalContextPackageRenderToken()),
                        eq(mClientInfo));
        verify(mHost).onClientConnected(mClientInfo);
        verify(mResult).onResult(true);

        // Verify SurfaceControlViewHost.setView was called with EmbeddedSurfaceRootView
        ArgumentCaptor<View> viewCaptor = ArgumentCaptor.forClass(View.class);
        verify(mSurfaceControlViewHost)
                .setView(viewCaptor.capture(), any(SurfaceControlViewHost.LayoutParams.class));
        assertThat(viewCaptor.getValue()).isInstanceOf(EmbeddedSurfaceRootView.class);
        EmbeddedSurfaceRootView rootView = (EmbeddedSurfaceRootView) viewCaptor.getValue();

        // Trigger pre-draw to verify onSurfaceCreated
        rootView.getViewTreeObserver().dispatchOnPreDraw();
        verify(mClientInfo).onSurfaceCreated(any(), any());
    }

    @Test
    public void testCreateVisualization_nullView_disconnects() throws RemoteException {
        when(mHost.onCreateEmbeddedView(any(), any(), any(), any())).thenReturn(null);

        mBinder.createVisualizationForClient(
                mInsight, mClientInfo, mRenderToken, mResult, mOpCallback);
        mFakeExecutor.runAll();

        verify(mHost)
                .onCreateEmbeddedView(
                        eq(mContext),
                        any(),
                        eq(mRenderToken.toServicePersonalContextPackageRenderToken()),
                        eq(mClientInfo));
        verify(mHost, never()).onClientConnected(any());
        // Not connected yet, so no disconnect callback
        verify(mHost, never()).onClientDisconnected(any());
        verify(mResult).onResult(false);
    }

    @Test
    public void testCreateVisualization_duplicateClient_updatesView() throws RemoteException {
        View view1 = new View(mContext);
        View view2 = new View(mContext);
        when(mHost.onCreateEmbeddedView(any(), any(), any(), any()))
                .thenReturn(view1)
                .thenReturn(view2);

        // First call
        mBinder.createVisualizationForClient(
                mInsight, mClientInfo, mRenderToken, mResult, mOpCallback);
        mFakeExecutor.runAll();
        verify(mHost).onClientConnected(mClientInfo);

        // Capture the EmbeddedSurfaceRootView
        ArgumentCaptor<View> viewCaptor = ArgumentCaptor.forClass(View.class);
        verify(mSurfaceControlViewHost)
                .setView(viewCaptor.capture(), any(SurfaceControlViewHost.LayoutParams.class));
        EmbeddedSurfaceRootView rootView = (EmbeddedSurfaceRootView) viewCaptor.getValue();

        // Second call for same client
        mBinder.createVisualizationForClient(
                mInsight, mClientInfo, mRenderToken, mResult, mOpCallback);
        mFakeExecutor.runAll();

        // Should not call onClientConnected again (still exactly 1 call total)
        verify(mHost).onClientConnected(mClientInfo);
        // Should update surface
        verify(mClientInfo).onSurfaceUpdated(any());
    }

    @Test
    public void testOnClientDisconnected() throws RemoteException {
        connectClient();

        // Disconnect
        mBinder.onClientDisconnected(mClientInfo, mOpCallback);
        mFakeExecutor.runAll();

        verify(mClientInfo, never()).onSurfaceReleased(any());
        verify(mHost).onClientDisconnected(mClientInfo);
        verify(mSurfaceControlViewHost).release();
    }

    @Test
    public void testClientUpdateSession_success() throws RemoteException {
        when(mHost.onClientUpdated(any(), any())).thenReturn(true);
        InsightSurfaceClientInfo newClientInfo = mock(InsightSurfaceClientInfo.class);
        when(mClientInfo.createInfoFromUpdate(any())).thenReturn(newClientInfo);
        IInsightSurfaceSession session = connectClientAndGetSession();

        // Trigger update via session
        InsightSurfaceClientUpdate update =
                new InsightSurfaceClientUpdate.Builder().build();
        ResultReceiver receiver = mock(ResultReceiver.class);

        session.onClientUpdated(update, receiver, mOpCallback);
        mFakeExecutor.runAll();

        verify(mHost).onClientUpdated(mClientInfo, newClientInfo);
        verify(receiver).send(eq(IInsightSurfaceSession.UPDATE_OK), any());
    }

    @Test
    public void testClientUpdateSession_declined() throws RemoteException {
        when(mHost.onClientUpdated(any(), any())).thenReturn(false); // Decline
        InsightSurfaceClientInfo newClientInfo = mock(InsightSurfaceClientInfo.class);
        when(mClientInfo.createInfoFromUpdate(any())).thenReturn(newClientInfo);
        IInsightSurfaceSession session = connectClientAndGetSession();

        // Trigger update
        InsightSurfaceClientUpdate update =
                new InsightSurfaceClientUpdate.Builder().build();
        ResultReceiver receiver = mock(ResultReceiver.class);

        session.onClientUpdated(update, receiver, mOpCallback);
        mFakeExecutor.runAll();

        verify(mHost).onClientUpdated(mClientInfo, newClientInfo);
        verify(receiver).send(eq(IInsightSurfaceSession.UPDATE_DECLINED), any());
    }

    private void connectClient() throws RemoteException {
        View view = new View(mContext);
        when(mHost.onCreateEmbeddedView(any(), any(), any(), any())).thenReturn(view);
        mBinder.createVisualizationForClient(
                mInsight, mClientInfo, mRenderToken, mResult, mOpCallback);
        mFakeExecutor.runAll();
    }

    private IInsightSurfaceSession connectClientAndGetSession() throws RemoteException {
        connectClient();

        ArgumentCaptor<IInsightSurfaceSession> sessionCaptor =
                ArgumentCaptor.forClass(IInsightSurfaceSession.class);
        ArgumentCaptor<View> viewCaptor = ArgumentCaptor.forClass(View.class);
        verify(mSurfaceControlViewHost)
                .setView(viewCaptor.capture(), any(SurfaceControlViewHost.LayoutParams.class));
        EmbeddedSurfaceRootView rootView = (EmbeddedSurfaceRootView) viewCaptor.getValue();
        rootView.getViewTreeObserver().dispatchOnPreDraw();
        verify(mClientInfo).onSurfaceCreated(any(), sessionCaptor.capture());
        return sessionCaptor.getValue();
    }
}
