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

package com.android.server.personalcontext.component.client;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.PermissionManuallyEnforced;
import android.app.personalcontext.PersonalContextManager;
import android.app.personalcontext.PersonalContextManager.UnderstanderType;
import android.app.personalcontext.destination.CatchAllDestinationSpec;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.destination.DestinationSpec;
import android.app.personalcontext.destination.EmbeddedDestinationSpec;
import android.app.personalcontext.destination.LegacyCatchAllDestinationSpec;
import android.app.personalcontext.destination.RemoteAutofillDestinationSpec;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.personalcontext.Flags;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IGetFilterCallback;
import android.service.personalcontext.understander.ContextUnderstanderService;
import android.service.personalcontext.understander.IUnderstandCallback;
import android.service.personalcontext.understander.IUnderstander;
import android.service.personalcontext.understander.UnderstandCallbackResponse;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.UnderstanderOutputParams;
import com.android.server.privatecompute.EgressValidationHelperInternal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Client for understander services.
 */
@Hide
public class ServiceClientUnderstander
        extends BaseServiceClientComponent<IUnderstander> implements Understander {
    private static final String TAG = "ServiceClientUnderstander";

    private HintFilter mFilter;
    private final @UnderstanderType int mType;
    private final UserHandle mUserHandle;
    private final @AccessController.Access int mAccessFlags;
    private final boolean mAllowCatchallFallback;

    public ServiceClientUnderstander(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            boolean allowLegacyUnderstand,
            OperatingModeProvider operatingModeProvider,
            @UnderstanderType int type,
            @AccessController.Access int accessFlags,
            boolean allowCatchallFallback) {
        this(
                context,
                accessController,
                componentId,
                serviceInfo,
                userHandle,
                allowLegacyUnderstand,
                Executors.newSingleThreadExecutor(),
                new Handler(Looper.getMainLooper()),
                operatingModeProvider,
                type,
                accessFlags,
                allowCatchallFallback);
    }

    protected ServiceClientUnderstander(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            boolean allowLegacyUnderstand,
            Executor executor,
            Handler handler,
            OperatingModeProvider operatingModeProvider,
            @UnderstanderType int type,
            @AccessController.Access int accessFlags,
            boolean allowCatchallFallback) {
        super(context, accessController, componentId, serviceInfo, userHandle, executor, handler,
                operatingModeProvider);
        mType = type;
        mUserHandle = userHandle;
        mAccessFlags = accessFlags;
        mAllowCatchallFallback = allowCatchallFallback;
        mFilter =
                type != PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN
                        ? HintConversionUtils.toService(
                                new android.app.personalcontext.hint.HintFilter.Builder().build())
                        : null;
        getServiceIntent().putExtra(
                ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, allowLegacyUnderstand);

        runWithScopedBinder((binder, opCallback) -> {
            try {
                binder.getFilter(getParcelComponentId(), new IGetFilterCallback.Stub() {
                    @PermissionManuallyEnforced
                    @Override
                    public void updateFilter(android.app.personalcontext.hint.HintFilter filter) {
                        mFilter = HintConversionUtils.toService(filter);
                    }
                }, opCallback);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to get renderer filter", e);
            }
        });
    }

    @Override
    public Set<ContextHint> getInterestedHintClusters(Set<ContextHint> allContextHints) {
        if (mFilter == null) {
            return null;
        } else {
            return mFilter.getInterestedHintClusters(allContextHints);
        }
    }

    @Override
    protected boolean allowBackgroundActivityStarts() {
        // Only legacy understanders need to support BAL in order to launch their attribution and
        // feedback activities.
        return mType == PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN;
    }

    @Override
    protected IUnderstander getServiceWrapper(IBinder binder) {
        return IUnderstander.Stub.asInterface(binder);
    }

    @Override
    public void understand(
            @NonNull Set<ContextHint> inputHints,
            @NonNull Set<ContextDestination> destinations,
            @NonNull UnderstandCallback callback) {
        if (!isAllowed(getAccessFlags())) {
            Slog.w(TAG, getComponentName() + " is not allowed to receive hints.");
            return;
        }

        final EgressValidationHelperInternal egressValidationHelper =
                LocalServices.getService(EgressValidationHelperInternal.class);
        final String egressSessionId;
        if (egressValidationHelper != null
                && Flags.enableEgressValidationForUnderstander()
                && mType == PersonalContextManager.UNDERSTANDER_TYPE_AGENT) {
            egressSessionId = egressValidationHelper.startSession();
            egressValidationHelper.streamHints(
                    mUserHandle.getIdentifier(), egressSessionId,
                    new ArrayList<>(inputHints));
        } else {
            egressSessionId = null;
        }

        final IUnderstandCallback.Stub understandCallback =
                new IUnderstandCallback.Stub() {
                    @PermissionManuallyEnforced
                    @Override
                    public void onUnderstood(UnderstandCallbackResponse response) {
                        enforcePermissions(
                                getCallingPid(),
                                getCallingUid(),
                                getAccessFlags());

                        if (egressValidationHelper != null && egressSessionId != null) {
                            egressValidationHelper.endSession(
                                    mUserHandle.getIdentifier(), egressSessionId);
                        }
                        IInsightVisualizer visualizerBinder = response.getVisualizerBinder();
                        final Map<ContextDestination, ContextInsight> insights =
                                response.getInsights();
                        Function<UUID, AutoCloseable> keepAliveSupplier = null;
                        if (visualizerBinder != null) {
                            if (!Flags.surfaceBasedWorkflows()) {
                                Slog.w(
                                        TAG,
                                        "Understander returned visualizer session but "
                                                + "surfaceBasedWorkflows flag disabled, ignoring.");
                                visualizerBinder = null;
                            } else {
                                Slog.i(
                                        TAG,
                                        "Understander returned visualizer session for "
                                                + getComponentName());
                                // Only allow understander keep-alive for visualizer sessions.
                                keepAliveSupplier =
                                        ServiceClientUnderstander.this::acquireKeepAliveLease;
                            }
                        }
                        callback.accept(
                                new UnderstanderOutputParams(
                                        getComponentId(),
                                        insights,
                                        response.getFeedbackActivity(),
                                        visualizerBinder,
                                        keepAliveSupplier));
                    }
                };

        final List<ContextDestination> filteredDestinations = new ArrayList<>();
        for (ContextDestination destination : destinations) {
            if (isDestinationAllowed(destination, destinations)) {
                filteredDestinations.add(destination);
            }
        }

        runWithScopedBinder((binder, opCallback) -> {
            try {
                binder.understand(
                        getParcelComponentId(),
                        egressSessionId,
                        HintConversionUtils.toAppList(ContextHintWrapper.wrapList(inputHints)),
                        filteredDestinations,
                        understandCallback,
                        opCallback);
            } catch (RemoteException e) {
                Slog.w(TAG, this + " understand() failed", e);
                if (egressValidationHelper != null && egressSessionId != null) {
                    egressValidationHelper.endSession(
                            mUserHandle.getIdentifier(), egressSessionId);
                }
            }
        });
    }

    private static boolean hasScreenWhisperOrRemoteAutofill(
            @NonNull Set<ContextDestination> destinations) {
        for (ContextDestination destination : destinations) {
            final DestinationSpec spec = destination.getDestinationSpec();
            if (spec instanceof ScreenWhisperDestinationSpec
                    || spec instanceof RemoteAutofillDestinationSpec) {
                return true;
            }
        }
        return false;
    }

    private boolean isDestinationAllowed(
            @NonNull ContextDestination destination,
            @NonNull Set<ContextDestination> destinations) {
        final DestinationSpec spec = destination.getDestinationSpec();
        if (spec instanceof ScreenWhisperDestinationSpec
                || spec instanceof RemoteAutofillDestinationSpec) {
            return mType == PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
        }
        if (spec instanceof EmbeddedDestinationSpec) {
            return mType == PersonalContextManager.UNDERSTANDER_TYPE_AGENT
                    || mType == PersonalContextManager.UNDERSTANDER_TYPE_OEM;
        }
        if (spec instanceof CatchAllDestinationSpec) {
            if (mType == PersonalContextManager.UNDERSTANDER_TYPE_OEM) {
                return true;
            }
            if (mType == PersonalContextManager.UNDERSTANDER_TYPE_AGENT) {
                return mAllowCatchallFallback && !hasScreenWhisperOrRemoteAutofill(destinations);
            }
            return false;
        }
        if (spec instanceof LegacyCatchAllDestinationSpec) {
            return mType == PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN;
        }
        return true;
    }

    @Override
    public boolean isAgentUnderstander() {
        return mType == PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
    }

    @Override
    public void handleEvent(@NonNull String packageName, @NonNull InsightEvent event) {
        runWithScopedBinder((binder, opCallback) -> {
            try {
                binder.handleEvent(getParcelComponentId(), packageName, event, opCallback);
            } catch (RemoteException e) {
                Slog.w(TAG, this + " handleEvent() failed", e);
            }
        });
    }
    @Override
    public String toString() {
        return super.toString()
                + " (type=" + PersonalContextManager.understanderTypeToString(mType) + ")";
    }

    /** Gets the understander type for this component. */
    public @UnderstanderType int getType() {
        return mType;
    }

    /** Gets the access flags for this component. */
    public @AccessController.Access int getAccessFlags() {
        return mAccessFlags;
    }
}
