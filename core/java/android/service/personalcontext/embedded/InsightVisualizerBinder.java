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
import android.annotation.NonNull;
import android.app.personalcontext.hint.ContextHint;
import android.os.RemoteException;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintConversionUtils;
import android.util.Log;
import android.widget.RemoteViews;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Binder implementation that connects the visualizer with the service hosting the visualization
 * {@link android.view.SurfaceControlViewHost}.
 */
@Hide
public final class InsightVisualizerBinder extends IInsightVisualizer.Stub {
    private static final String TAG = "InsightVisualizerBinder";

    private final Executor mExecutor;
    private final InsightVisualizerSession mSession;

    /**
     * Creates an {@link InsightVisualizerBinder}.
     *
     * @param executor The {@link Executor} on which binder callbacks should execute.
     * @param session The {@link InsightVisualizerSession} handling visualization generation.
     */
    public InsightVisualizerBinder(
            @NonNull Executor executor, @NonNull InsightVisualizerSession session) {
        mExecutor = Objects.requireNonNull(executor, "executor cannot be null");
        mSession = Objects.requireNonNull(session, "session cannot be null");
    }

    @Override
    public void createRemoteViewsForHints(
            List<ContextHintWrapper> hintWrappers,
            InsightSurfaceClientInfo clientInfo,
            IRemoteViewsReceiver receiver) {
        mExecutor.execute(
                () -> createRemoteViewsForHintsInternal(hintWrappers, clientInfo, receiver));
    }

    private void createRemoteViewsForHintsInternal(
            List<ContextHintWrapper> hintWrappers,
            InsightSurfaceClientInfo clientInfo,
            IRemoteViewsReceiver receiver) {
        if (clientInfo == null || receiver == null) {
            Log.e(TAG, "Expected parameters not received, clientInfo=" + clientInfo);
            mSession.close(InsightVisualizerSession.CLOSE_REASON_ERROR);
            return;
        }
        final Set<ContextHint> currentHints = new HashSet<>();
        if (hintWrappers != null) {
            for (ContextHintWrapper wrapper : hintWrappers) {
                final android.service.personalcontext.hint.ContextHint serviceHint =
                        wrapper.getContextHint();
                final ContextHint appHint = HintConversionUtils.toApp(serviceHint);
                if (appHint != null) {
                    currentHints.add(appHint);
                }
            }
        }
        final InsightVisualizerClientConfig config = InsightVisualizerClientConfig.from(clientInfo);
        final RemoteViews remoteViews = mSession.createRemoteViewsForHints(currentHints, config);

        try {
            if (remoteViews != null) {
                receiver.onReceiveRemoteViews(remoteViews);
            } else {
                Log.e(TAG, "createRemoteViewsForHints returned null RemoteViews");
                receiver.onReceiveRemoteViews(null);
                mSession.close(InsightVisualizerSession.CLOSE_REASON_VISUALIZER_DECISION);
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Error sending RemoteViews result to receiver", e);
            mSession.close(InsightVisualizerSession.CLOSE_REASON_ERROR);
        }
    }

    @Override
    public void onClientDisconnected() {
        mExecutor.execute(
                () -> mSession.close(InsightVisualizerSession.CLOSE_REASON_CLIENT_DISCONNECTED));
    }
}
