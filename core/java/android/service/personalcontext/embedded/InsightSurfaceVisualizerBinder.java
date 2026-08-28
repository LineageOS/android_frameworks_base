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
import android.annotation.Hide;
import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.RenderToken;
import android.app.personalcontext.util.BinderRequestProcessor;
import android.content.Context;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.View;
import android.view.ViewTreeObserver;
import android.window.InputTransferToken;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
/**
 * Binder implementation for {@link InsightSurfaceVisualizerService}.
 */
@Hide
public final class InsightSurfaceVisualizerBinder extends IInsightSurfaceVisualizer.Stub {
    private static final String TAG = "InsightSurfaceVisBinder";

    public interface SurfaceControlViewHostFactory {
        /**
         * Create a {@link SurfaceControlViewHost}.
         */
        SurfaceControlViewHost createSurfaceControlViewHost(
                @NonNull Context context,
                @NonNull Display display,
                @Nullable InputTransferToken inputTransferToken);
    }

    private final Context mContext;
    private final Display mDisplay;

    private final SurfaceControlViewHostFactory mSurfaceControlViewHostFactory;
    private final Map<UUID, SurfaceInfo> mSurfacesByClient = new HashMap<>();
    private final BinderRequestProcessor<InsightSurfaceVisualizerHost> mRequestProcessor;

    public InsightSurfaceVisualizerBinder(
            InsightSurfaceVisualizerHost host,
            Context context,
            Display display,
            Executor executor,
            SurfaceControlViewHostFactory surfaceControlViewHostFactory) {
        mContext = context;
        mDisplay = display;
        mSurfaceControlViewHostFactory = surfaceControlViewHostFactory;
        mRequestProcessor = new BinderRequestProcessor.Builder<>(host, executor)
                .build();
    }

    @Override
    public void createVisualizationForClient(
            ContextInsightWrapper insightWrapper,
            InsightSurfaceClientInfo clientInfo,
            RenderToken renderToken,
            IVisualizationResult result,
            IOpCallback opCallback) {
        mRequestProcessor.execute(new BinderRequestProcessor.ExecutionParams
                .Builder<InsightSurfaceVisualizerHost>(opCallback, hostInstance -> {
                    final PublishedContextInsight publishedInsight = new PublishedContextInsight(
                            insightWrapper.getContextInsight(), UUID.randomUUID());

                    final View view = hostInstance.onCreateEmbeddedView(
                            mContext,
                            publishedInsight,
                            android.service.personalcontext.RenderToken.toService(renderToken),
                            clientInfo);

                    final SurfaceInfo existingSurface =
                            mSurfacesByClient.get(clientInfo.getId());

                    if (view == null) {
                        Log.e(TAG, "onCreateEmbeddedView returned null for client: "
                                + clientInfo);
                        disconnectClient(clientInfo, hostInstance, /* notifyClient= */ true);
                        sendResult(/*visualizationCreated= */ false, result);
                        return;
                    }

                    if (existingSurface == null) {
                        final SurfaceControlViewHost newSurfaceHost =
                                mSurfaceControlViewHostFactory.createSurfaceControlViewHost(
                                        mContext, mDisplay, null);

                        final EmbeddedSurfaceRootView rootView =
                                new EmbeddedSurfaceRootView(mContext, clientInfo, newSurfaceHost);
                        // Set the SCVH to not focusable in order to avoid the keyboard being
                        // incorrectly dismissed in certain situations (e.g. when users
                        // long-press on the embedded view).
                        newSurfaceHost.setView(
                                rootView,
                                new SurfaceControlViewHost.LayoutParams(
                                        /* width= */ 0,
                                        /* height= */ 0,
                                        /* focusable= */ false));
                        rootView.setContentView(view);

                        final SurfaceInfo newSurface =
                                new SurfaceInfo(
                                        rootView,
                                        newSurfaceHost,
                                        newSurfaceHost.getSurfacePackage());
                        mSurfacesByClient.put(clientInfo.getId(), newSurface);
                        scheduleOnSurfaceCreated(
                                rootView, clientInfo, newSurface.surfacePackage());

                        // Tell the visualizer that a new client is now connected.
                        hostInstance.onClientConnected(clientInfo);
                    } else {
                        existingSurface.rootView().setContentView(view);
                        clientInfo.onSurfaceUpdated(existingSurface.surfacePackage());
                    }

                    sendResult(/*visualizationCreated= */ true, result);
                }).build());
    }

    private void scheduleOnSurfaceCreated(
            EmbeddedSurfaceRootView rootView,
            InsightSurfaceClientInfo clientInfo,
            SurfaceControlViewHost.SurfacePackage surfacePackage) {
        rootView.getViewTreeObserver().addOnPreDrawListener(
                new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        clientInfo.onSurfaceCreated(
                                surfacePackage,
                                new IInsightSurfaceSession.Stub() {
                                    @Override
                                    public void onClientUpdated(
                                            InsightSurfaceClientUpdate update,
                                            ResultReceiver receiver,
                                            IOpCallback opCallback) {
                                        handleClientUpdate(
                                                clientInfo,
                                                update,
                                                receiver,
                                                opCallback);
                                    }
                                });
                        rootView.getViewTreeObserver()
                                .removeOnPreDrawListener(this);
                        return true;
                    }
                });
    }

    private void handleClientUpdate(
            InsightSurfaceClientInfo clientInfo,
            InsightSurfaceClientUpdate update,
            ResultReceiver receiver,
            IOpCallback opCallback) {
        mRequestProcessor.execute(
                new BinderRequestProcessor.ExecutionParams.Builder<InsightSurfaceVisualizerHost>(
                                opCallback,
                                hostInstance -> {
                                    final SurfaceInfo surface =
                                            mSurfacesByClient.get(clientInfo.getId());
                                    final InsightSurfaceClientInfo oldClientInfo =
                                            surface != null
                                                    ? surface.rootView().getClientInfo()
                                                    : clientInfo;
                                    final InsightSurfaceClientInfo newClientInfo =
                                            oldClientInfo.createInfoFromUpdate(update);
                                    if (surface != null) {
                                        surface.rootView().updateClientInfo(newClientInfo);
                                    }
                                    boolean success =
                                            hostInstance.onClientUpdated(
                                                    oldClientInfo, newClientInfo);
                                    if (receiver != null) {
                                        receiver.send(
                                                success
                                                        ? IInsightSurfaceSession.UPDATE_OK
                                                        : IInsightSurfaceSession.UPDATE_DECLINED,
                                                null);
                                    }
                                })
                        .build());
    }

    @Override
    public void onClientDisconnected(InsightSurfaceClientInfo client, IOpCallback callback) {
        mRequestProcessor.execute(new BinderRequestProcessor
                .ExecutionParams.Builder<InsightSurfaceVisualizerHost>(
                        callback,
                        hostInstance -> disconnectClient(
                                client, hostInstance, /* notifyClient= */ false)
                ).build());
    }

    private void disconnectClient(
            InsightSurfaceClientInfo client,
            InsightSurfaceVisualizerHost host,
            boolean notifyClient) {
        if (releaseSurfaceForClient(client, notifyClient)) {
            host.onClientDisconnected(client);
        }
    }

    private boolean releaseSurfaceForClient(InsightSurfaceClientInfo client, boolean notifyClient) {
        final SurfaceInfo surface = mSurfacesByClient.remove(client.getId());
        if (surface == null) {
            return false;
        }

        if (notifyClient) {
            client.onSurfaceReleased(surface.surfacePackage());
        }
        surface.rootView().onDestroy();
        surface.host().release();
        return true;
    }

    private void sendResult(
            boolean visualizationCreated, IVisualizationResult result) {
        try {
            result.onResult(visualizationCreated);
        } catch (RemoteException e) {
            Log.e(TAG, "Error sending result", e);
        }
    }

    record SurfaceInfo(
            EmbeddedSurfaceRootView rootView,
            SurfaceControlViewHost host,
            SurfaceControlViewHost.SurfacePackage surfacePackage) {}
}
