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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.os.RemoteException;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.testutil.FakeExecutor;
import android.view.View;
import android.widget.RemoteViews;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightVisualizerBinderTest {
    @Mock private InsightVisualizerSession mSession;
    @Mock private IInsightSurfaceClient mClient;
    @Mock private IRemoteViewsReceiver mReceiver;
    @Mock private RemoteViews mRemoteViews;

    private final ContextHintWrapper mHintWrapper =
            new ContextHintWrapper(new BundleHint.Builder().build());
    private final FakeExecutor mFakeExecutor = new FakeExecutor();
    private final UUID mClientId = UUID.randomUUID();
    private final String mPackageName = "com.test.client";

    private InsightSurfaceClientInfo mClientInfo;
    private InsightVisualizerBinder mBinder;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);

        mClientInfo =
                new InsightSurfaceClientInfo(
                        mClientId,
                        /* displayId= */ 0,
                        /* measureSpecWidth= */ View.MeasureSpec.makeMeasureSpec(
                                100, View.MeasureSpec.EXACTLY),
                        /* measureSpecHeight= */ View.MeasureSpec.makeMeasureSpec(
                                200, View.MeasureSpec.EXACTLY),
                        Color.valueOf(Color.RED),
                        /* nestedScrollAxes= */ 0,
                        /* nestedScrollAxisLocked= */ false,
                        /* shouldBlur= */ false,
                        /* themeResourceId= */ 0,
                        mPackageName,
                        new Configuration(),
                        Bundle.EMPTY,
                        mClient);
        mBinder = new InsightVisualizerBinder(mFakeExecutor, mSession);
    }

    @Test
    public void testCreateVisualization_returnsRemoteViews_notifiesReceiver()
            throws RemoteException {
        when(mSession.createRemoteViewsForHints(any(), any())).thenReturn(mRemoteViews);

        mBinder.createRemoteViewsForHints(List.of(mHintWrapper), mClientInfo, mReceiver);
        mFakeExecutor.runAll();

        verify(mSession)
                .createRemoteViewsForHints(
                        any(), any(InsightVisualizerClientConfig.class));
        verify(mReceiver).onReceiveRemoteViews(eq(mRemoteViews));
    }

    @Test
    public void testCreateVisualization_nullRemoteViews_notifiesNullAndCloses()
            throws RemoteException {
        when(mSession.createRemoteViewsForHints(any(), any())).thenReturn(null);

        mBinder.createRemoteViewsForHints(List.of(mHintWrapper), mClientInfo, mReceiver);
        mFakeExecutor.runAll();

        verify(mReceiver).onReceiveRemoteViews(null);
        verify(mSession).close(InsightVisualizerSession.CLOSE_REASON_VISUALIZER_DECISION);
    }

    @Test
    public void testCreateVisualization_receiverThrowsException_closesWithError()
            throws RemoteException {
        when(mSession.createRemoteViewsForHints(any(), any())).thenReturn(mRemoteViews);
        doThrow(new RemoteException("IPC failed")).when(mReceiver).onReceiveRemoteViews(any());

        mBinder.createRemoteViewsForHints(List.of(mHintWrapper), mClientInfo, mReceiver);
        mFakeExecutor.runAll();

        verify(mSession).close(InsightVisualizerSession.CLOSE_REASON_ERROR);
    }

    @Test
    public void testOnClientDisconnected_closesWithClientDisconnectedReason() {
        mBinder.onClientDisconnected();
        mFakeExecutor.runAll();

        verify(mSession).close(InsightVisualizerSession.CLOSE_REASON_CLIENT_DISCONNECTED);
    }
}
