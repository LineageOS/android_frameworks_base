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

import android.annotation.EnforcePermission;
import android.annotation.Hide;
import android.annotation.PermissionManuallyEnforced;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.PermissionEnforcer;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.hint.PublishedContextHintWrapper;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.PublishedContextInsightWrapper;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IGetFilterCallback;
import android.service.personalcontext.refiner.IRefineCallbackLegacy;
import android.service.personalcontext.refiner.IRefinerLegacy;
import android.util.Slog;

import androidx.annotation.NonNull;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.LegacyRefinerWorkflow;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.component.Refiner;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Client for legacy refiner services.
 */
@Hide
public class ServiceClientRefinerLegacy
        extends BaseServiceClientComponent<IRefinerLegacy> implements Refiner {
    private static final String TAG = "ServiceClientRefinerLegacy";

    private HintFilter mFilter = null;

    public ServiceClientRefinerLegacy(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            OperatingModeProvider operatingModeProvider) {
        this(
                context,
                accessController,
                componentId,
                serviceInfo,
                userHandle,
                Executors.newSingleThreadExecutor(),
                new Handler(Looper.getMainLooper()),
                operatingModeProvider);
    }

    protected ServiceClientRefinerLegacy(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            Executor executor,
            Handler handler,
            OperatingModeProvider operatingModeProvider) {
        super(context, accessController, componentId, serviceInfo, userHandle, executor, handler,
                operatingModeProvider);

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
    protected IRefinerLegacy getServiceWrapper(IBinder binder) {
        return IRefinerLegacy.Stub.asInterface(binder);
    }

    @Override
    public void refine(
            @NonNull Set<ContextHint> inputHints,
            @NonNull Consumer<Set<ContextHint>> callback) {
        throw new UnsupportedOperationException(
                "new refine method can't be called from legacy code");
    }

    @Override
    public Set<PublishedContextHint> getInterestedHintClustersLegacy(
            Set<PublishedContextHint> allContextHints) {
        if (mFilter == null) {
            return null;
        } else {
            return mFilter.getInterestedHintClustersLegacy(allContextHints);
        }
    }

    @Override
    public void refine(
            @NonNull Set<PublishedContextHint> inputHints,
            @NonNull Consumer<Set<ContextHint>> callback,
            @NonNull LegacyRefinerWorkflow.InsightConsumer insightCallback) {
        if (!isAllowed(AccessController.ACCESS_RECEIVE_HINTS_PERMISSION)) {
            Slog.w(TAG, getComponentName() + " is not allowed to receive hints.");
            callback.accept(Collections.emptySet());
            return;
        }

        final IRefineCallbackLegacy.Stub refinerCallback =
                new IRefineCallbackLegacy.Stub(PermissionEnforcer.fromContext(mContext)) {
                    // Suppressing warning as enforcement is currently behind a flag
                    @SuppressWarnings("MissingEnforcePermissionHelper")
                    @EnforcePermission(android.Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
                    @Override
                    public void onHintsRefined(
                            List<android.app.personalcontext.hint.ContextHintWrapper> hints) {
                        enforcePermissions(
                                getCallingPid(),
                                getCallingUid(),
                                AccessController.ACCESS_PUBLISH_HINTS_PERMISSION);

                        callback.accept(
                                ContextHintWrapper.unwrapInto(
                                        HintConversionUtils.toServiceList(hints), new HashSet<>()));
                    }

                    @PermissionManuallyEnforced
                    @Override
                    public void onUnderstood(
                            List<android.app.personalcontext.insight.ContextInsightWrapper>
                                    insights) {
                        enforcePermissions(
                                getCallingPid(),
                                getCallingUid(),
                                AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION);

                        Set<android.app.personalcontext.insight.ContextInsight> appInsights =
                                android.app.personalcontext.insight.ContextInsightWrapper
                                        .unwrapInto(insights, new HashSet<>());
                        Set<android.service.personalcontext.insight.ContextInsight>
                                serviceInsights = new HashSet<>();
                        for (android.app.personalcontext.insight.ContextInsight appInsight :
                                appInsights) {
                            serviceInsights.add(HintConversionUtils.toService(appInsight));
                        }

                        insightCallback.accept(getComponentId(), serviceInsights);
                    }
                };

        final List<PublishedContextHintWrapper> hints =
                PublishedContextHintWrapper.wrapList(inputHints);

        runWithScopedBinder((binder, opCallback) -> {
            try {
                binder.refine(
                        getParcelComponentId(),
                        HintConversionUtils.toAppPublishedList(hints),
                        refinerCallback,
                        opCallback);
            } catch (RemoteException e) {
                Slog.w(TAG, this + " refine() failed", e);
                callback.accept(Collections.emptySet());
            }
        });
    }

    @Override
    public void handleEvent(@NonNull String packageName, @NonNull InsightEvent event) {
        runWithScopedBinder(
                (binder, opCallback) -> {
                    try {
                        Parcel parcel = Parcel.obtain();
                        android.app.personalcontext.insight.interaction.InsightEvent appEvent;
                        try {
                            event.writeToParcel(parcel, 0);
                            parcel.setDataPosition(0);
                            appEvent =
                                    android.app.personalcontext.insight.interaction.InsightEvent
                                            .CREATOR
                                            .createFromParcel(parcel);
                        } finally {
                            parcel.recycle();
                        }
                        binder.handleEvent(
                                getParcelComponentId(), packageName, appEvent, opCallback);
                    } catch (RemoteException e) {
                        Slog.w(TAG, this + " handleEvent() failed", e);
                    }
                });
    }

    @Override
    public void handleFeedback(PublishedContextInsight insight, Bundle feedback) {
        runWithScopedBinder(
                (binder, opCallback) -> {
                    try {
                        android.os.Parcel parcel = android.os.Parcel.obtain();
                        android.app.personalcontext.insight.PublishedContextInsightWrapper
                                appWrapper;
                        try {
                            new PublishedContextInsightWrapper(insight).writeToParcel(parcel, 0);
                            parcel.setDataPosition(0);
                            appWrapper =
                                    android.app.personalcontext.insight
                                            .PublishedContextInsightWrapper.CREATOR
                                            .createFromParcel(parcel);
                        } finally {
                            parcel.recycle();
                        }
                        binder.handleFeedback(
                                getParcelComponentId(), appWrapper, feedback, opCallback);
                    } catch (RemoteException e) {
                        Slog.w(TAG, this + " handleFeedback() failed", e);
                    }
                });
    }
}
