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

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.app.personalcontext.understander.FeedbackRequest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.service.personalcontext.embedded.IInsightSurfaceClient;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.embedded.IVisualizationEventCallback;
import android.service.personalcontext.embedded.IVisualizerViewHost;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.PersonalContextManagerInternal;
import com.android.server.personalcontext.component.Renderer;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

/**
 * A {@link Renderer} responsible for managing interactive visualizer sessions hosted by a
 * persistent visualizer view host service.
 */
public class SurfaceEmbeddedInsightRenderer implements Renderer {
    private static final String TAG = "SurfaceEmbeddedRenderer";

    private final UUID mComponentId = UUID.randomUUID();
    private final Context mContext;
    private final ExecutorService mExecutorService;
    private boolean mIsRegistered;

    private final Map<UUID, InsightSurfaceClientInfo> mRegisteredClients = new ArrayMap<>();
    /**
     * Component IDs of clients that registered before the visualizer view host service connected.
     *
     * <p>We delay sending them the {@link IInsightSurfaceClient#onRegistered()} callback until the
     * visualizer view host service connects so that clients don't send hints before we're ready to
     * render visualizations.</p>
     */
    private final Set<UUID> mPendingOnRegisteredClients = new ArraySet<>();
    private final Map<UUID, SessionRecord> mVisualizerSessions = new ArrayMap<>();
    private IVisualizerViewHost mVisualizerViewHost;
    private boolean mVisualizerViewHostBound;

    private record SessionRecord(
            @NonNull IInsightVisualizer visualizerBinder,
            @NonNull AutoCloseable keepAliveLease,
            @NonNull InsightRenderParams params) {}

    public SurfaceEmbeddedInsightRenderer(
            @NonNull Context context, @NonNull ExecutorService executorService) {
        mContext = context;
        mExecutorService = executorService;
    }

    /**
     * Sends hints directly to an active visualizer session's view host.
     *
     * <p>Once the session is established, the visualizer generates visualizations directly from
     * hints, so there's no need to go through the normal hint workflow.
     *
     * @return true if successful or if the hint is recorded, false to fall back to discovery.
     */
    public boolean routeHintsToVisualizerSession(UUID clientId, Set<ContextHint> hints) {
        try {
            return mExecutorService
                    .submit(() -> routeHintsToVisualizerSessionInternal(clientId, hints))
                    .get();
        } catch (InterruptedException | ExecutionException e) {
            Slog.e(TAG, "Exception while routing hints to visualizer session", e);
            return false;
        }
    }

    private boolean routeHintsToVisualizerSessionInternal(UUID clientId, Set<ContextHint> hints) {
        final SessionRecord record = mVisualizerSessions.get(clientId);
        if (record == null || record.visualizerBinder == null) {
            logDebug("Did not find visualizer session for client, id=" + clientId);
            return false;
        }
        if (mVisualizerViewHost == null) {
            logDebug("Visualizer view host not connected");
            return false;
        }
        try {
            mVisualizerViewHost.sendHints(
                    new ParcelUuid(clientId), ContextHintWrapper.wrapList(hints));
            logDebug("Forwarded hints directly to visualizer view host");
            return true;
        } catch (RemoteException e) {
            Slog.e(TAG, "Error routing hints to visualizer view host", e);
            return false;
        }
    }

    private final IVisualizationEventCallback mVisualizationEventCallback =
            new IVisualizationEventCallback.Stub() {
                @RequiresNoPermission
                @Override
                public void onSessionClosedByHost(ParcelUuid clientIdParcel) {
                    if (clientIdParcel == null) {
                        Slog.w(TAG, "Received null clientId in onSessionClosedByHost");
                        return;
                    }
                    mExecutorService.execute(
                            () ->
                                    removeAndCleanUpSession(
                                            clientIdParcel.getUuid(),
                                            /* closeHostSession= */ false));
                }

                @RequiresNoPermission
                @Override
                public void onFeedbackRequested(
                        ParcelUuid clientIdParcel, FeedbackRequest feedbackRequest) {
                    if (clientIdParcel == null) {
                        Slog.w(TAG, "Received null clientId in onFeedbackRequested");
                        return;
                    }
                    mExecutorService.execute(
                            () ->
                                    onFeedbackRequestedInternal(
                                            clientIdParcel.getUuid(), feedbackRequest));
                }
            };

    private void onFeedbackRequestedInternal(UUID clientId, FeedbackRequest feedbackRequest) {
        if (feedbackRequest == null) {
            logDebug("No feedbackRequest supplied");
            return;
        }
        final SessionRecord record = mVisualizerSessions.get(clientId);
        if (record == null || record.params() == null) {
            logDebug("Did not find visualizer session or params for feedback, id=" + clientId);
            return;
        }
        final PersonalContextManagerInternal internalService =
                LocalServices.getService(PersonalContextManagerInternal.class);
        if (internalService == null) {
            Slog.e(TAG, "PersonalContextManagerInternal is null");
            return;
        }
        internalService.triggerFeedback(
                mContext.getUserId(),
                record.params().getFeedbackActivity(),
                feedbackRequest);
    }

    private final ServiceConnection mVisualizerHostConnection =
            new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder service) {
                    mExecutorService.execute(
                            () -> {
                                logDebug("Connected to visualizer view host service");
                                mVisualizerViewHost = IVisualizerViewHost.Stub.asInterface(service);

                                // Send onRegistered callbacks to clients that registered before the
                                // host connection was ready.
                                notifyPendingRegisteredClients();
                            });
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    mExecutorService.execute(() -> mVisualizerViewHost = null);
                }

                @Override
                public void onBindingDied(ComponentName name) {
                    mExecutorService.execute(
                            () -> {
                                Slog.w(TAG, "Binding died to visualizer view host service");
                                unbindVisualizerHostInternal();
                            });
                }

                @Override
                public void onNullBinding(ComponentName name) {
                    mExecutorService.execute(
                            () -> {
                                Slog.w(TAG, "Null binding from visualizer view host service");
                                unbindVisualizerHostInternal();
                            });
                }
            };

    /** Called when this renderer has been registered with the personal context manager service. */
    public void onRegistered() {
        mExecutorService.execute(this::onRegisteredInternal);
    }

    private void onRegisteredInternal() {
        logDebug("registering...");
        if (mIsRegistered) {
            Slog.w(TAG, "Already registered!");
            return;
        }
        bindVisualizerHostInternal();
        mIsRegistered = true;
    }

    /**
     * Called when this renderer has been unregistered from the personal context manager service.
     */
    public void onUnregistered() {
        mExecutorService.execute(this::onUnregisteredInternal);
    }

    private void onUnregisteredInternal() {
        logDebug("unregistering...");
        if (!mIsRegistered) {
            Slog.w(TAG, "Not registered!");
            return;
        }
        unbindVisualizerHostInternal();
        for (UUID id : new ArrayList<>(mRegisteredClients.keySet())) {
            unregisterInsightSurfaceClientInternal(id);
        }
        for (UUID id : new ArrayList<>(mVisualizerSessions.keySet())) {
            removeAndCleanUpSession(id, /* closeHostSession= */ true);
        }
        mIsRegistered = false;
    }

    private void bindVisualizerHostInternal() {
        if (mVisualizerViewHostBound) {
            Slog.w(TAG, "Visualizer view host already bound");
            return;
        }
        final String componentNameStr =
                mContext.getString(R.string.config_personalContextVisualizerHostService);
        if (componentNameStr.isEmpty()) {
            Slog.w(TAG, "No visualizer view host service configured");
            unbindVisualizerHostInternal();
            return;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(componentNameStr);
        final Intent intent = new Intent();
        intent.setComponent(componentName);
        try {
            mVisualizerViewHostBound =
                    mContext.bindService(
                            intent, mVisualizerHostConnection, Context.BIND_AUTO_CREATE);
            if (mVisualizerViewHostBound) {
                logDebug("Bound to visualizer view host: " + componentNameStr);
            } else {
                Slog.e(TAG, "bindService to visualizer view host service returned false");
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed binding to visualizer view host service", e);
            mVisualizerViewHostBound = false;
        }
        if (!mVisualizerViewHostBound) {
            unbindVisualizerHostInternal();
        }
    }

    private void unbindVisualizerHostInternal() {
        if (mVisualizerViewHostBound) {
            mContext.unbindService(mVisualizerHostConnection);
            mVisualizerViewHostBound = false;
            mVisualizerViewHost = null;
        }

        // Send onRegistered callbacks to clients that registered before the visualizer view host
        // service connected. Hitting this code path means something went wrong with connecting to
        // the visualizer view host service, such as bindService failing. However, we should still
        // send onRegistered because the client and understander may still be producing
        // visualizations using the legacy flow, which should work regardless of this renderer's
        // state. If the understander utilizes the surface-based rendering flow, we will return an
        // error to the client in renderInternal.
        notifyPendingRegisteredClients();
    }

    private void notifyPendingRegisteredClients() {
        for (UUID clientId : mPendingOnRegisteredClients) {
            final InsightSurfaceClientInfo client = mRegisteredClients.get(clientId);
            if (client != null) {
                client.onRegistered();
            }
        }
        mPendingOnRegisteredClients.clear();
    }

    /** Register an insight surface client. */
    public void registerInsightSurfaceClient(InsightSurfaceClientInfo clientInfo) {
        mExecutorService.execute(() -> registerInsightSurfaceClientInternal(clientInfo));
    }

    private void registerInsightSurfaceClientInternal(InsightSurfaceClientInfo clientInfo) {
        logDebug("registering insight surface client, id=" + clientInfo.getId());
        mRegisteredClients.put(clientInfo.getId(), clientInfo);
        if (mVisualizerViewHost != null) {
            clientInfo.onRegistered();
        } else {
            mPendingOnRegisteredClients.add(clientInfo.getId());
            if (!mVisualizerViewHostBound) {
                Slog.i(TAG, "Visualizer host not connected, re-binding on client registration");
                bindVisualizerHostInternal();
            }
        }
        try {
            clientInfo
                    .getClient()
                    .asBinder()
                    .linkToDeath(
                            () -> {
                                logDebug("client has died: " + clientInfo.getId());
                                unregisterInsightSurfaceClient(clientInfo.getId());
                            },
                            0);
        } catch (RemoteException e) {
            Slog.e(TAG, "Error linking to client death, id=" + clientInfo.getId(), e);
        }
    }

    /** Return the renderer's registered clients. */
    @VisibleForTesting
    public List<InsightSurfaceClientInfo> getClients() {
        return new ArrayList<>(mRegisteredClients.values());
    }

    /** Unregister the insight surface client with the given id. */
    public void unregisterInsightSurfaceClient(UUID id) {
        mExecutorService.execute(() -> unregisterInsightSurfaceClientInternal(id));
    }

    private void unregisterInsightSurfaceClientInternal(UUID id) {
        logDebug("unregistering insight surface client, id=" + id);
        mPendingOnRegisteredClients.remove(id);
        final InsightSurfaceClientInfo clientInfo = mRegisteredClients.remove(id);
        if (clientInfo == null) {
            Slog.w(TAG, "client not found for id=" + id);
            return;
        }

        removeAndCleanUpSession(id, /* closeHostSession= */ true);
    }

    private void removeAndCleanUpSession(UUID clientId, boolean closeHostSession) {
        final SessionRecord record = mVisualizerSessions.remove(clientId);
        if (record != null) {
            try {
                record.visualizerBinder().onClientDisconnected();
            } catch (RemoteException e) {
                Slog.e(TAG, "Error notifying visualizer session of onClientDisconnected", e);
            }
            try {
                record.keepAliveLease().close();
            } catch (Exception e) {
                Slog.e(TAG, "Error closing keep-alive lease for visualizer session", e);
            }
        }
        if (closeHostSession && mVisualizerViewHost != null) {
            try {
                mVisualizerViewHost.closeSession(new ParcelUuid(clientId));
            } catch (RemoteException e) {
                Slog.e(TAG, "Error terminating visualizer session in host", e);
            }
        }
    }

    @Override
    public void render(
            @NonNull InsightRenderParams params, @NonNull ContextSurface contextSurface) {
        mExecutorService.execute(() -> renderInternal(params, contextSurface));
    }

    private void renderInternal(
            @NonNull InsightRenderParams params, @NonNull ContextSurface contextSurface) {
        if (!(contextSurface instanceof EmbeddedContextSurface)) {
            Slog.w(TAG, "SurfaceEmbeddedInsightRenderer requires an EmbeddedContextSurface");
            return;
        }

        final UUID clientId = ((EmbeddedContextSurface) contextSurface).getClientId();
        final InsightSurfaceClientInfo client = mRegisteredClients.get(clientId);
        if (client == null) {
            logDebug("no client found for insight");
            return;
        }

        final IInsightVisualizer visualizerBinder = params.getVisualizerBinder();
        if (visualizerBinder == null) {
            Slog.w(TAG, "InsightRenderParams missing visualizerBinder.");
            return;
        }
        final UUID understanderComponentId = params.getUnderstanderComponentId();

        if (mVisualizerViewHost == null) {
            Slog.w(TAG, "Visualizer view host service not connected, cannot create session");
            client.onVisualizationError(ERROR_FAILED_TO_CREATE_SESSION);
            if (!mVisualizerViewHostBound) {
                bindVisualizerHostInternal();
            }
            return;
        }

        // Keep the understander alive for the duration of the visualization.
        final AutoCloseable keepAliveLease = params.acquireKeepAlive(clientId);
        if (keepAliveLease == null) {
            Slog.w(TAG, "InsightRenderParams missing keep-alive lease for visualizer session.");
            return;
        }

        mVisualizerSessions.put(
                client.getId(),
                new SessionRecord(visualizerBinder, keepAliveLease, params));
        try {
            logDebug(
                    "Forwarding session creation to visualizer view host for client "
                            + client.getId());
            mVisualizerViewHost.createVisualizerSession(
                    new ParcelUuid(client.getId()),
                    new ParcelUuid(understanderComponentId),
                    mContext.getUser(),
                    client,
                    visualizerBinder,
                    mVisualizationEventCallback);
            final Set<ContextHint> hints = ((EmbeddedContextSurface) contextSurface).getHints();
            if (!hints.isEmpty()) {
                mVisualizerViewHost.sendHints(
                        new ParcelUuid(client.getId()), ContextHintWrapper.wrapList(hints));
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to create visualizer session or send initial hints", e);
            removeAndCleanUpSession(client.getId(), /* closeHostSession= */ true);
        }
    }

    @Override
    public UUID getComponentId() {
        return mComponentId;
    }

    /** Dump info about connected clients and visualizers. */
    public void dump(@NonNull PrintWriter fout) {
        try {
            // Use get because dump needs to run synchronously.
            mExecutorService.submit(() -> dumpInternal(fout)).get();
        } catch (InterruptedException | ExecutionException e) {
            Slog.e(TAG, "Exception while dumping", e);
        }
    }

    private void dumpInternal(@NonNull PrintWriter fout) {
        fout.write("SurfaceEmbeddedInsightRenderer\n");
        fout.write("==============================\n");
        fout.println(" isRegistered=" + mIsRegistered);
        fout.println(" hostBound=" + mVisualizerViewHostBound);
        fout.println(" hostConnected=" + (mVisualizerViewHost != null));
        fout.write("\n");

        fout.write(" Clients:\n");
        if (mRegisteredClients.isEmpty()) {
            fout.write("  (None)\n");
        } else {
            for (InsightSurfaceClientInfo client : mRegisteredClients.values()) {
                fout.write(TextUtils.formatSimple(
                        "  Client ID: %s, Package: %s, Display: %d\n",
                        client.getId(), client.getPackageName(), client.getDisplayId()));
            }
        }

        fout.write(" Active Sessions:\n");
        if (mVisualizerSessions.isEmpty()) {
            fout.write("  (None)\n");
        } else {
            for (Map.Entry<UUID, SessionRecord> entry : mVisualizerSessions.entrySet()) {
                final UUID clientId = entry.getKey();
                final SessionRecord record = entry.getValue();
                fout.write(TextUtils.formatSimple(
                        "  Client ID: %s, Understander: %s\n",
                        clientId, record.params().getUnderstanderComponentId()));
            }
        }
        fout.write("\n");
    }

    private static void logDebug(String msg) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, msg);
        }
    }
}
