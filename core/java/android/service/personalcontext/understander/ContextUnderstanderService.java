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

package android.service.personalcontext.understander;

import android.Manifest;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SdkConstant;
import android.annotation.SystemApi;
import android.app.Service;
import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.util.BinderRequestProcessor;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.InsightVisualizerBinder;
import android.service.personalcontext.embedded.InsightVisualizerSession;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.hint.PublishedContextHintWrapper;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.InsightCollection;
import android.service.personalcontext.insight.NoResultInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IGetFilterCallback;
import android.service.personalcontext.refiner.IRefinerLegacy;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * This is the base class for understander services to implement, handling service details.
 *
 * <p>An understander takes hints provided to the Personal Context system and interprets them. This
 * usually means taking one or more hints, running them through models, and generating zero or more
 * {@link ContextInsight}s based on the hints.
 *
 * <p>The Personal Context service will manage the lifetime of this service, and this service may be
 * stopped if not utilized for some time. Services should start as rapidly as possible to minimize
 * latency in the Personal Context workflow.
 *
 * <p>You must declare the service in the AndroidManifest of the app hosting the service with the
 * {@link Manifest.permission#BIND_CONTEXT_COMPONENT_SERVICE} permission, and include an intent
 * filter with the necessary action indicating that it is a {@link ContextUnderstanderService}
 * ({@link #SERVICE_INTERFACE}). The application must have the {@link
 * Manifest.permission#PERSONAL_CONTEXT_RECEIVE_HINTS} and {@link
 * Manifest.permission#PERSONAL_CONTEXT_PUBLISH_INSIGHTS} permissions.
 *
 * <p>For example:
 *
 * <pre>
 *     &lt;uses-permission
 *         android:name="android.permission.PERSONAL_CONTEXT_RECEIVE_HINTS"/&gt;
 *     &lt;uses-permission
 *         android:name="android.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS"/&gt;
 *
 *     &lt;service android:name=".ExampleContextUnderstanderService"
 *             android:exported="true"
 *             android:permission="android.permission.BIND_CONTEXT_COMPONENT_SERVICE"&gt;
 *         &lt;intent-filter&gt;
 *             &lt;action android:name=
 * "android.service.personalcontext.understander.ContextUnderstanderService" /&gt;
 *         &lt;/intent-filter&gt;
 *     &lt;/service&gt;
 * </pre>
 *
 * <p>Agent understanders can also provide interactive embedded visualizations to display in client
 * apps that request them. An understander is an agent understander if it was registered with {@link
 * android.service.personalcontext.PersonalContextManager.UnderstanderType#UNDERSTANDER_TYPE_AGENT}.
 *
 * <p>Requests for visualization are surfaced in the {@link #onUnderstand(UnderstandRequest)} call
 * as an {@link PersonalContextManager#DESTINATION_EMBEDDED} in the request. The understander can
 * establish the session by providing a {@link InsightVisualizerSession} in the {@link
 * UnderstandResult}. All calls on the provided session will be executed on the {@link Executor}
 * configured via {@link #setExecutor}, or on the main looper by default.
 */
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public abstract class ContextUnderstanderService extends Service {
    /**
     * The {@link Intent} action that must be declared as handled by the service.
     */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public static final String SERVICE_INTERFACE =
            "android.service.personalcontext.understander.ContextUnderstanderService";

    /**
     * Extra containing a boolean indicating whether the service is allowed to delegate
     * to the legacy {@code onUnderstand(List<PublishedContextHint>)} API.
     */
    @Hide
    public static final String EXTRA_ALLOW_LEGACY_UNDERSTAND =
            "android.service.personalcontext.extra.ALLOW_LEGACY_UNDERSTAND";

    private UUID mComponentId = null;

    /**
     * Executor to be used for binder callbacks. Can be set by the implementation in {@link
     * #onCreate()}, otherwise will be set to a default main thread executor in {@link
     * #onBind(Intent)}.
     *
     * @see #setExecutor(Executor)
     */
    private Executor mBinderExecutor = null;

    private boolean mAllowLegacyUnderstand = false;

    private void configure(UUID componentId) {
        if (mComponentId == null) {
            mComponentId = componentId;
            onConnected();
        }
    }

    /**
     * Sets the executor to be used when methods are invoked on this service. By default, an
     * Executor running on the main looper is used. This method should be called within
     * {@link #onCreate()}.
     *
     * @param executor The {@link Executor} to run calls on.
     */
    public final void setExecutor(@androidx.annotation.NonNull Executor executor) {
        mBinderExecutor = executor;
    }

    @Override
    @Nullable
    public final IBinder onBind(@Nullable Intent intent) {
        if (intent != null) {
            mAllowLegacyUnderstand = intent.getBooleanExtra(EXTRA_ALLOW_LEGACY_UNDERSTAND, false);
        }
        if (mBinderExecutor == null) {
            mBinderExecutor = new HandlerExecutor(new Handler(Looper.getMainLooper()));
        }
        if (Flags.surfaceBasedWorkflows()) {
            return new Binder(this, mBinderExecutor);
        } else {
            return new RefinerBinder(this, mBinderExecutor);
        }
    }

    /**
     * Called when the understander has been configured and is ready to receive insights.
     * Any actions related to this method should complete before returning.
     */
    public void onConnected() {
        // Default implementation does nothing.
    }

    /**
     * The understander should return a {@link HintFilter} that will be used to filter the
     * hints that this understander's {@link #onUnderstand} method will be called with.
     *
     * <p>The result of this method will be cached and re-used between service bindings. If the
     * filter returned by this method changes, the changes will be ignored.
     *
     * @return a filter that restricts the {@link ContextHint}s this understander will receive
     */
    @SystemApi
    @NonNull
    public HintFilter onInitializeFilter() {
        return new HintFilter.Builder().build();
    }

    /**
     * Called when a new hint is available.
     *
     * <p>As each hint is provided to the Personal Context system it will be forwarded on to
     * understanding components. The understander can take these hints, cache them between calls,
     * and use one or more hints together to generate {@link ContextInsight}s.
     *
     * <p>If the understander does not have any results, it should return {@link
     * android.service.personalcontext.insight.NoResultInsight} to allow CUJs to stop waiting for
     * results.
     *
     * @param hints new hints that this understander has not seen before
     * @return a list of {@link ContextInsight} that this {@link ContextUnderstanderService}
     *     generated by processing the incoming hints.
     * @deprecated Use {@link #onUnderstand(UnderstandRequest)} instead.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    @Deprecated
    @RequiresPermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS)
    public List<ContextInsight> onUnderstand(@NonNull List<PublishedContextHint> hints) {
        return List.of(new NoResultInsight.Builder().build());
    }

    /**
     * Called when a new hint is available.
     *
     * <p>As each hint is provided to the Personal Context system it will be forwarded on to
     * understanding components. The understander can take these hints, cache them between calls,
     * and use one or more hints together to generate {@link ContextInsight}s.
     *
     * @param request The {@link UnderstandRequest} details.
     * @return an {@link UnderstandResult} that this {@link ContextUnderstanderService} generated
     *     by processing the incoming hints.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public UnderstandResult onUnderstand(@NonNull UnderstandRequest request) {
        // When restrict legacy understander api flag is enabled,
        // {@link ContextUnderstanderService} by default will not call the legacy
        // implementation onUnderstand. As a result, implementations will need to implement
        // {@link #onUnderstand(UnderstandRequest)} in order to respond to
        // hints. Otherwise a default empty result is returned.
        if (Flags.restrictLegacyUnderstanderApi() && !mAllowLegacyUnderstand) {
            return new UnderstandResult.Builder(request).build();
        }

        final SparseArray<ContextInsight> legacyInsights =
                callLegacyUnderstand(request.getHints(), request.getDestinations());
        final UnderstandResult.Builder builder = new UnderstandResult.Builder(request);
        for (int i = 0; i < legacyInsights.size(); i++) {
            builder.setResponseForDestination(
                    legacyInsights.keyAt(i),
                    HintConversionUtils.toApp(legacyInsights.valueAt(i)));
        }
        return builder.build();
    }

    private SparseArray<ContextInsight> callLegacyUnderstand(
            @NonNull Set<android.app.personalcontext.hint.ContextHint> hints,
            @PersonalContextManager.Destination int destinations) {
        // Convert ContextHints to PublishedContextHints for legacy implementations.
        final List<PublishedContextHint> publishedHintShims = new ArrayList<>();
        for (android.app.personalcontext.hint.ContextHint hint : hints) {
            publishedHintShims.add(new PublishedContextHint(HintConversionUtils.toService(hint)));
        }

        // Get the insights from the legacy implementation.
        final List<ContextInsight> insights = onUnderstand(publishedHintShims);

        // No insights? No insight.
        if (insights == null || insights.isEmpty()) return new SparseArray<>();

        final ContextInsight resultInsight;
        if (insights.size() == 1) {
            // If we only have one insight then use that one.
            resultInsight = insights.getFirst();

        } else {
            // If we have more than one insight, wrap it in an InsightCollection.
            InsightCollection.Builder insightBuilder = new InsightCollection.Builder();
            for (ContextInsight insight : insights) {
                insightBuilder.addInsight(insight);
            }
            resultInsight = insightBuilder.build();
        }

        // Use resultInsight as the insight for every legacy destination.
        SparseArray<ContextInsight> result = new SparseArray<>();
        if ((destinations & PersonalContextManager.DESTINATION_LEGACY_RENDER_TOKEN) != 0) {
            result.put(PersonalContextManager.DESTINATION_LEGACY_RENDER_TOKEN, resultInsight);
        }
        if ((destinations & PersonalContextManager.DESTINATION_LEGACY_CATCH_ALL) != 0) {
            result.put(PersonalContextManager.DESTINATION_LEGACY_CATCH_ALL, resultInsight);
        }
        if ((destinations & PersonalContextManager.DESTINATION_SCREEN_WHISPER) != 0) {
            result.put(PersonalContextManager.DESTINATION_SCREEN_WHISPER, resultInsight);
        }

        return result;
    }

    /**
     * Override this method to receive logging events for actions taken on the insight.
     *
     * <p>Invoked when an event has been reported on a {@link ContextInsight} originally
     * published by this {@link ContextUnderstanderService}.
     *
     * @param packageName the package of the application reporting the event.
     * @param event       The reported {@link InsightEvent}.
     */
    public void onHandleEvent(@NonNull String packageName, @NonNull InsightEvent event) {
        // Do nothing by default.
    }

    /**
     * Override this method to receive user feedback on an insight.
     *
     * @param insight  {@link ContextInsight} that the user feedback is related to
     * @param feedback information about the requested feedback and user responses
     */
    @SystemApi
    public void onHandleUserFeedback(@NonNull PublishedContextInsight insight,
            @NonNull Bundle feedback) {
        // TODO(b/516534291): Deprecate this.
        // Do nothing by default.
    }

    private static final class Binder extends IUnderstander.Stub {
        private final BinderRequestProcessor<ContextUnderstanderService> mRequestProcessor;

        private Binder(ContextUnderstanderService service, Executor executor) {
            mRequestProcessor = new BinderRequestProcessor.Builder<>(service, executor)
                    .setInitializer(ContextUnderstanderService::configure)
                    .build();
        }

        @Override
        public void understand(
                ParcelUuid componentId,
                String egressSessionId,
                List<android.app.personalcontext.hint.ContextHintWrapper> inputHints,
                List<ContextDestination> destinations,
                IUnderstandCallback callback,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                            opCallback, serviceInstance -> {
                        int destinationTypes = 0;
                        for (ContextDestination destination : destinations) {
                            destinationTypes |= destination.getDestinationType();
                        }

                        List<android.app.personalcontext.hint.ContextHint> appInputs =
                                android.app.personalcontext.hint.ContextHintWrapper.unwrapList(
                                        inputHints);

                        final UnderstandResult result =
                                serviceInstance.onUnderstand(
                                        new UnderstandRequest(
                                                new HashSet<>(appInputs),
                                                destinationTypes,
                                                egressSessionId));

                        Map<ContextDestination, ContextInsight> insights = new HashMap<>();
                        for (ContextDestination destination : destinations) {
                            android.app.personalcontext.insight.ContextInsight insight =
                                    result.getInsightMapping()
                                            .get(destination.getDestinationType());
                            if (insight != null) {
                                insights.put(destination, HintConversionUtils.toService(insight));
                            }
                        }

                        InsightVisualizerBinder visualizerBinder = null;
                        if (result.getVisualizerSession() != null) {
                            visualizerBinder =
                                    new InsightVisualizerBinder(
                                            serviceInstance.mBinderExecutor,
                                            result.getVisualizerSession());
                        }
                        callback.onUnderstood(
                                new UnderstandCallbackResponse(
                                        insights,
                                        result.getFeedbackActivity(),
                                        visualizerBinder));
                    }).setComponentId(componentId).build());
        }

        @Override
        public void getFilter(
                ParcelUuid componentId, IGetFilterCallback callback, IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                                    opCallback,
                                    serviceInstance -> {
                                        callback.updateFilter(
                                                HintConversionUtils.toApp(
                                                        serviceInstance.onInitializeFilter()));
                                    })
                            .setComponentId(componentId)
                            .build());
        }

        @Override
        public void handleEvent(ParcelUuid componentId, String packageName, InsightEvent event,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                            opCallback, serviceInstance -> serviceInstance.onHandleEvent(
                            packageName, event)
                    ).setComponentId(componentId).build());
        }
    }

    private static final class RefinerBinder extends IRefinerLegacy.Stub {
        private final BinderRequestProcessor<ContextUnderstanderService> mRequestProcessor;

        private RefinerBinder(ContextUnderstanderService service, Executor executor) {
            mRequestProcessor = new BinderRequestProcessor.Builder<>(service, executor)
                    .setInitializer(ContextUnderstanderService::configure)
                    .build();
        }

        @Override
        public void refine(
                ParcelUuid componentId,
                List<android.app.personalcontext.hint.PublishedContextHintWrapper> inputHints,
                android.service.personalcontext.refiner.IRefineCallbackLegacy callback,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                                    opCallback,
                                    serviceInstance -> {
                                        callback.onHintsRefined(Collections.emptyList());
                                        List<PublishedContextHint> serviceInputs =
                                                PublishedContextHintWrapper.unwrapList(
                                                        HintConversionUtils.toServicePublishedList(
                                                                inputHints));
                                        final List<ContextInsight> insights =
                                                serviceInstance.onUnderstand(serviceInputs);
                                        List<android.app.personalcontext.insight.ContextInsight>
                                                appInsights = new ArrayList<>();
                                        for (ContextInsight i : insights) {
                                            appInsights.add(HintConversionUtils.toApp(i));
                                        }
                                        callback.onUnderstood(
                                                android.app.personalcontext.insight
                                                        .ContextInsightWrapper.wrapList(
                                                        appInsights));
                                    })
                            .setComponentId(componentId)
                            .build());
        }

        @Override
        public void getFilter(
                ParcelUuid componentId,
                android.service.personalcontext.refiner.IGetFilterCallback callback,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                                    opCallback,
                                    serviceInstance -> {
                                        callback.updateFilter(
                                                HintConversionUtils.toApp(
                                                        serviceInstance.onInitializeFilter()));
                                    })
                            .setComponentId(componentId)
                            .build());
        }

        @Override
        public void handleEvent(
                ParcelUuid componentId,
                String packageName,
                android.app.personalcontext.insight.interaction.InsightEvent event,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                                    opCallback,
                                    serviceInstance -> {
                                        android.os.Parcel parcel = android.os.Parcel.obtain();
                                        android.service.personalcontext.insight.interaction
                                                        .InsightEvent
                                                serviceEvent;
                                        try {
                                            event.writeToParcel(parcel, 0);
                                            parcel.setDataPosition(0);
                                            serviceEvent =
                                                    android.service.personalcontext.insight
                                                            .interaction.InsightEvent.CREATOR
                                                            .createFromParcel(parcel);
                                        } finally {
                                            parcel.recycle();
                                        }
                                        serviceInstance.onHandleEvent(packageName, serviceEvent);
                                    })
                            .setComponentId(componentId)
                            .build());
        }

        @Override
        public void handleFeedback(
                ParcelUuid componentId,
                android.app.personalcontext.insight.PublishedContextInsightWrapper insight,
                Bundle feedback,
                IOpCallback opCallback) {
            mRequestProcessor.execute(
                    new BinderRequestProcessor.ExecutionParams.Builder<ContextUnderstanderService>(
                                    opCallback,
                                    serviceInstance -> {
                                        android.os.Parcel parcel = android.os.Parcel.obtain();
                                        android.service.personalcontext.insight
                                                        .PublishedContextInsight
                                                serviceInsight;
                                        try {
                                            insight.writeToParcel(parcel, 0);
                                            parcel.setDataPosition(0);
                                            serviceInsight =
                                                    android.service.personalcontext.insight
                                                            .PublishedContextInsightWrapper.CREATOR
                                                            .createFromParcel(parcel)
                                                            .getPublishedContextInsight();
                                        } finally {
                                            parcel.recycle();
                                        }
                                        serviceInstance.onHandleUserFeedback(
                                                serviceInsight, feedback);
                                    })
                            .setComponentId(componentId)
                            .build());
        }
    }
}
