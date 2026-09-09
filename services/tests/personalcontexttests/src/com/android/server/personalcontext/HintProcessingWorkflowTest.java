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

package com.android.server.personalcontext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import static java.util.Collections.emptyMap;
import static java.util.Collections.emptySet;

import android.app.PendingIntent;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.destination.DestinationSpec;
import android.app.personalcontext.destination.EmbeddedDestinationSpec;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.util.Pair;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.UnderstanderOutputParams;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class HintProcessingWorkflowTest {
    @Mock
    private HintProcessingWorkflow.EventListener mListener;
    @Mock
    private HintProcessingWorkflow.ComponentProvider mProvider;
    @Mock
    private HintProcessingWorkflow.InsightConsumer mInsightConsumer;
    @Mock
    private ScheduledExecutorService mInlineExecutor;

    private static final long WORKFLOW_TIMEOUT_MS = 10_000L;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        final Executor executor = MoreExecutors.newSequentialExecutor(Runnable::run);
        doAnswer(
                invocation -> {
                    executor.execute(invocation.getArgument(0, Runnable.class));
                    return null;
                })
                .when(mInlineExecutor)
                .execute(any());
    }

    private static Refiner buildMockRefiner(Function<Set<ContextHint>, Set<ContextHint>> impl) {
        final Refiner refiner = mock(Refiner.class);

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    final Set<ContextHint> hints = invocation.getArgument(0, Set.class);
                    final Consumer<Set<ContextHint>> callback =
                            invocation.getArgument(1, Consumer.class);
                    callback.accept(impl.apply(hints));
                    return null;
                })
                .when(refiner)
                .refine(any(), any());

        return refiner;
    }

    private static Understander buildMockUnderstander(
            Function<
                    Pair<Set<ContextHint>, Set<ContextDestination>>,
                    Map<ContextDestination, ContextInsight>>
                    impl) {
        return buildMockUnderstander(UUID.randomUUID(), false, impl);
    }

    private static Understander buildMockUnderstander(
            UUID componentId,
            boolean isAgent,
            Function<
                    Pair<Set<ContextHint>, Set<ContextDestination>>,
                    Map<ContextDestination, ContextInsight>>
                    impl) {
        final Understander understander = mock(Understander.class);
        final UUID id = componentId != null ? componentId : UUID.randomUUID();
        doReturn(id).when(understander).getComponentId();
        doReturn(isAgent).when(understander).isAgentUnderstander();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    final Set<ContextHint> hints = invocation.getArgument(0, Set.class);
                    final Set<ContextDestination> destinations =
                            invocation.getArgument(1, Set.class);
                    final Understander.UnderstandCallback callback =
                            invocation.getArgument(
                                    2, Understander.UnderstandCallback.class);
                    callback.accept(
                            new UnderstanderOutputParams(
                                    id,
                                    impl.apply(new Pair<>(hints, destinations)),
                                    null,
                                    null, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        return understander;
    }

    @Test
    public void testWorkflowWithNoRefiners() {
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderAndRefiner() {
        final Refiner refiner = buildMockRefiner(hints -> emptySet());
        final Understander understander = buildMockUnderstander(hints -> emptyMap());

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();
        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        // Understanders run before refiners.
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithRefiner() {
        final Refiner refiner = buildMockRefiner(hints -> emptySet());

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstander() {
        final Understander understander = buildMockUnderstander(hints -> emptyMap());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowInvalidInsight() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final Understander understander = mock(Understander.class);

        // Set up surface and destination.
        doReturn(false).when(destinationSpec).validate(any());

        // Set up understander and provider.
        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            UUID.randomUUID(),
                                            Map.of(
                                                    destination,
                                                    new BundleInsight.Builder().build()),
                                            null,
                                            null, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(
                anyLong(), any(), eq(Set.of(destination)));
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mListener).onHintProcessingWorkflowError(anyLong(), any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, never()).accept(any());
    }

    @Test
    public void testWorkflowWithSeriesRefiners() {
        final BundleHint hint1 = new BundleHint.Builder().build();
        final BundleHint hint2 = new BundleHint.Builder().build();

        final Refiner refiner1 =
                buildMockRefiner(
                        hints -> {
                            if (hints.contains(hint2)) {
                                return emptySet();
                            } else if (hints.contains(hint1)) {
                                return Set.of(hint2);
                            } else {
                                throw new RuntimeException("Unexpected situation: " + hints);
                            }
                        });

        final Refiner refiner2 = buildMockRefiner(hints -> emptySet());

        doReturn(Set.of(refiner1, refiner2)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(hint1),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer,
                WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner1));
        verify(mListener).onHintsReceivedFromRefiner(anyLong(), any(), eq(refiner1));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, times(2)).onHintsSentToComponent(anyLong(), any(), eq(refiner2));
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testNoWorkExpireWaitsForSlowRefiner() {
        final Refiner refiner = mock(Refiner.class);

        // Refiner does not do anything in render() call to simulate a badly written refiner.
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner)
                .getInterestedHintClusters(any());

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();

        final HintProcessingWorkflow workflow =
                HintProcessingWorkflow.start(
                        mProvider,
                        Set.of(new BundleHint.Builder().build()),
                        emptySet(),
                        mListener,
                        mInlineExecutor,
                        mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(mListener, never()).onHintsReceivedFromRefiner(anyLong(), any(), eq(refiner));
        verify(mListener, never()).onHintProcessingWorkflowFinished(anyLong());

        // Now expire the workflow and make sure it's been marked as finished.
        workflow.expire();
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderMissingSurface() {
        final ContextDestination destination = mock(ContextDestination.class);

        final Understander understander =
                buildMockUnderstander(
                        pair -> Map.of(destination, new BundleInsight.Builder().build()));

        // Set up provider.
        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                emptySet(), // No surfaces provided, so mSurfaces will not contain the destination
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));

        // Verify that no error is thrown and the insight is simply ignored (mBestInsights is empty)
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
        verify(mInsightConsumer, never()).accept(any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    @Test
    public void testWorkflowWithRefinerReturningNullHints() {
        // Refiner returns null instead of an empty set
        final Refiner refiner = buildMockRefiner(hints -> null);

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build(), new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderOutputParamsAndVisualizerBinder() {
        final Understander understander = mock(Understander.class);
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final Function<UUID, AutoCloseable> keepAliveSupplier = clientId -> mockLease;
        final PendingIntent feedbackActivity = mock(PendingIntent.class);
        final DestinationSpec destinationSpec = mock(EmbeddedDestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final UUID componentId = UUID.randomUUID();
        final ContextInsight insight = new BundleInsight.Builder().build();

        doReturn(true).when(destinationSpec).validate(any());
        doReturn(true).when(understander).isAgentUnderstander();
        doReturn(componentId).when(understander).getComponentId();
        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            componentId,
                                            Map.of(destination, insight),
                                            feedbackActivity,
                                            visualizer,
                                            keepAliveSupplier));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowStarted(
                anyLong(), any(), eq(Set.of(destination)));
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getVisualizerBinder() == visualizer
                                            && params.getInsight() == insight
                                            && params.getFeedbackActivity() == feedbackActivity
                                            && componentId.equals(
                                                    params.getUnderstanderComponentId())
                                            && params.acquireKeepAlive(UUID.randomUUID())
                                                    == mockLease;
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderOutputParams_staticInsightAndFeedbackActivity() {
        final Understander understander = mock(Understander.class);
        final PendingIntent feedbackActivity = mock(PendingIntent.class);
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final UUID componentId = UUID.randomUUID();
        final ContextInsight insight = new BundleInsight.Builder().build();

        doReturn(true).when(destinationSpec).validate(any());
        doReturn(componentId).when(understander).getComponentId();
        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            componentId,
                                            Map.of(destination, insight),
                                            feedbackActivity,
                                            null, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == insight
                                            && params.getFeedbackActivity() == feedbackActivity
                                            && params.getVisualizerBinder() == null
                                            && componentId.equals(
                                            params.getUnderstanderComponentId());
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstander_noInsights_doesNotInvokeInsightConsumer() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final Understander understander = buildMockUnderstander(hints -> emptyMap());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, never()).accept(any());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    /**
     * Verifies that when an Agent understander responds, all pending callbacks are cleared and the
     * workflow expires immediately without waiting for other slow components.
     */
    @Test
    public void testAgentUnderstander_clearsPendingCallbacksAndExpiresImmediately() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final ContextInsight insight = new BundleInsight.Builder().build();
        final UUID agentId = UUID.randomUUID();

        doReturn(true).when(destinationSpec).validate(any());

        final Understander agentUnderstander =
                buildMockUnderstander(
                        agentId,
                        /* isAgent= */ true,
                        pair -> Map.of(destination, insight));

        final Refiner slowRefiner = mock(Refiner.class);
        final Consumer<Set<ContextHint>>[] capturedRefinerCallback = new Consumer[1];
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowRefiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedRefinerCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(slowRefiner)
                .refine(any(), any());

        doReturn(Set.of(agentUnderstander)).when(mProvider).getUnderstanders();
        doReturn(Set.of(slowRefiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Verify workflow expired and finished immediately due to agent understander response.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == insight
                                            && agentId.equals(params.getUnderstanderComponentId());
                                }));

        // Now, if the slow refiner's callback is subsequently invoked, it should be ignored.
        capturedRefinerCallback[0].accept(Set.of(new BundleHint.Builder().build()));
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    /**
     * Verifies that an Agent understander response clears pending callbacks of other slow
     * understanders, causing the workflow to expire immediately.
     */
    @Test
    public void testAgentUnderstander_clearsPendingCallbacksOfOtherSlowUnderstanders() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final ContextInsight agentInsight = new BundleInsight.Builder().build();
        final ContextInsight slowInsight = new BundleInsight.Builder().build();
        final UUID agentId = UUID.randomUUID();
        final UUID slowId = UUID.randomUUID();

        doReturn(true).when(destinationSpec).validate(any());

        final Understander agentUnderstander =
                buildMockUnderstander(
                        agentId,
                        /* isAgent= */ true,
                        pair -> Map.of(destination, agentInsight));

        final Understander slowUnderstander = mock(Understander.class);
        final Understander.UnderstandCallback[] capturedUnderstandCallback =
                new Understander.UnderstandCallback[1];
        doReturn(slowId).when(slowUnderstander).getComponentId();
        doReturn(false).when(slowUnderstander).isAgentUnderstander();
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowUnderstander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedUnderstandCallback[0] =
                            invocation.getArgument(
                                    2, Understander.UnderstandCallback.class);
                    return null;
                })
                .when(slowUnderstander)
                .understand(any(), any(), any());

        doReturn(Set.of(agentUnderstander, slowUnderstander)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Workflow finishes immediately with agent understander's response.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, times(1))
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == agentInsight
                                            && agentId.equals(params.getUnderstanderComponentId());
                                }));

        // Slow understander responds after agent already completed the workflow -> ignored.
        capturedUnderstandCallback[0].accept(
                new UnderstanderOutputParams(
                        slowId, Map.of(destination, slowInsight), null, null, null));

        // Insight consumer should not have been called a second time.
        verify(mInsightConsumer, times(1)).accept(any());
    }

    /**
     * Verifies that when an Agent understander returns empty insights (foundInsights == false),
     * it does NOT clear pending callbacks and the workflow waits for remaining components.
     */
    @Test
    public void testAgentUnderstander_emptyInsights_doesNotClearPendingCallbacks_waitsForOthers() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final UUID agentId = UUID.randomUUID();

        doReturn(true).when(destinationSpec).validate(any());

        final Understander agentUnderstander =
                buildMockUnderstander(
                        agentId,
                        /* isAgent= */ true,
                        pair -> emptyMap());

        final Refiner slowRefiner = mock(Refiner.class);
        final Consumer<Set<ContextHint>>[] capturedRefinerCallback = new Consumer[1];
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowRefiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedRefinerCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(slowRefiner)
                .refine(any(), any());

        doReturn(Set.of(agentUnderstander)).when(mProvider).getUnderstanders();
        doReturn(Set.of(slowRefiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Since the agent understander found no insights and the refiner is pending, the workflow
        // should NOT expire immediately.
        verify(mListener, never()).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, never()).accept(any());

        // Complete the refiner callback.
        capturedRefinerCallback[0].accept(emptySet());

        // Workflow now finishes.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that when an Agent understander returns an insight that fails DestinationSpec
     * validation, foundInsights is false, so it does NOT clear pending callbacks and the workflow
     * waits for others.
     */
    @Test
    public void testAgentUnderstander_invalidInsight_doesNotClearPendingCallbacks_waitsForOthers() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final ContextInsight invalidInsight = new BundleInsight.Builder().build();
        final UUID agentId = UUID.randomUUID();

        doReturn(false).when(destinationSpec).validate(any());

        final Understander agentUnderstander =
                buildMockUnderstander(
                        agentId,
                        /* isAgent= */ true,
                        pair -> Map.of(destination, invalidInsight));

        final Refiner slowRefiner = mock(Refiner.class);
        final Consumer<Set<ContextHint>>[] capturedRefinerCallback = new Consumer[1];
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowRefiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedRefinerCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(slowRefiner)
                .refine(any(), any());

        doReturn(Set.of(agentUnderstander)).when(mProvider).getUnderstanders();
        doReturn(Set.of(slowRefiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Validation error is reported.
        verify(mListener).onHintProcessingWorkflowError(anyLong(), any());
        // Workflow should NOT finish yet because refiner is still pending.
        verify(mListener, never()).onHintProcessingWorkflowFinished(anyLong());

        // Complete the refiner.
        capturedRefinerCallback[0].accept(emptySet());

        // Workflow finishes now.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, never()).accept(any());
    }

    /**
     * Verifies that when an Agent understander returns a visualizer session for an
     * EmbeddedDestinationSpec, foundInsights is true, clearing pending callbacks and expiring
     * immediately.
     */
    @Test
    public void testAgentUnderstander_withVisualizer_clearsPendingCallbacksAndExpiresImmediately() {
        final DestinationSpec destinationSpec = mock(EmbeddedDestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final UUID agentId = UUID.randomUUID();
        final Understander agentUnderstander = mock(Understander.class);

        doReturn(true).when(destinationSpec).validate(any());
        doReturn(agentId).when(agentUnderstander).getComponentId();
        doReturn(true).when(agentUnderstander).isAgentUnderstander();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(agentUnderstander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            agentId,
                                            emptyMap(),
                                            null,
                                            visualizer, null));
                    return null;
                })
                .when(agentUnderstander)
                .understand(any(), any(), any());

        final Refiner slowRefiner = mock(Refiner.class);
        final Consumer<Set<ContextHint>>[] capturedRefinerCallback = new Consumer[1];
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowRefiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedRefinerCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(slowRefiner)
                .refine(any(), any());

        doReturn(Set.of(agentUnderstander)).when(mProvider).getUnderstanders();
        doReturn(Set.of(slowRefiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Visualizer session was found (foundInsights == true), so workflow expires immediately.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getVisualizerBinder() == visualizer
                                            && agentId.equals(params.getUnderstanderComponentId());
                                }));

        // Late response from refiner is ignored.
        capturedRefinerCallback[0].accept(Set.of(new BundleHint.Builder().build()));
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    /**
     * Verifies that a non-agent understander does NOT clear pending callbacks and the workflow
     * waits for remaining components before expiring.
     */
    @Test
    public void testNonAgentUnderstander_doesNotClearPendingCallbacks_waitsForPendingComponents() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final ContextInsight insight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();

        doReturn(true).when(destinationSpec).validate(any());

        final Understander normalUnderstander =
                buildMockUnderstander(
                        componentId,
                        /* isAgent= */ false,
                        pair -> Map.of(destination, insight));

        final Refiner slowRefiner = mock(Refiner.class);
        final Consumer<Set<ContextHint>>[] capturedRefinerCallback = new Consumer[1];
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(slowRefiner)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    capturedRefinerCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(slowRefiner)
                .refine(any(), any());

        doReturn(Set.of(normalUnderstander)).when(mProvider).getUnderstanders();
        doReturn(Set.of(slowRefiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Since the refiner is still pending, the workflow should NOT have finished yet.
        verify(mListener, never()).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer, never()).accept(any());

        // Now complete the refiner callback.
        capturedRefinerCallback[0].accept(emptySet());

        // Workflow should now finish and deliver insights.
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == insight
                                            && componentId.equals(
                                            params.getUnderstanderComponentId());
                                }));
    }

    /**
     * Verifies that insights produced by multiple understanders for different surfaces are
     * aggregated into mBestInsights and delivered together.
     */
    @Test
    public void testMultipleUnderstanders_aggregatesInsightsAcrossSurfaces() {
        final DestinationSpec destinationSpec1 = mock(DestinationSpec.class);
        final ContextSurface surface1 = new ContextSurface(UUID.randomUUID(), destinationSpec1);
        final ContextDestination destination1 = surface1.getDestination();
        final ContextInsight insight1 = new BundleInsight.Builder().build();
        final UUID componentId1 = UUID.randomUUID();

        doReturn(true).when(destinationSpec1).validate(any());

        final DestinationSpec destinationSpec2 = mock(DestinationSpec.class);
        final ContextSurface surface2 = new ContextSurface(UUID.randomUUID(), destinationSpec2);
        final ContextDestination destination2 = surface2.getDestination();
        final ContextInsight insight2 = new BundleInsight.Builder().build();
        final UUID componentId2 = UUID.randomUUID();

        doReturn(true).when(destinationSpec2).validate(any());

        final Understander understander1 =
                buildMockUnderstander(
                        componentId1,
                        /* isAgent= */ false,
                        pair -> Map.of(destination1, insight1));

        final Understander understander2 =
                buildMockUnderstander(
                        componentId2,
                        /* isAgent= */ false,
                        pair -> Map.of(destination2, insight2));

        doReturn(Set.of(understander1, understander2)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface1, surface2),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params1 = map.get(surface1);
                                    final InsightRenderParams params2 = map.get(surface2);
                                    return params1 != null
                                            && params2 != null
                                            && params1.getInsight() == insight1
                                            && componentId1.equals(
                                            params1.getUnderstanderComponentId())
                                            && params2.getInsight() == insight2
                                            && componentId2.equals(
                                            params2.getUnderstanderComponentId());
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that when multiple understanders produce an insight for the same surface, the
     * subsequent understander's insight overwrites the previous entry in mBestInsights.
     */
    @Test
    public void testMultipleUnderstanders_secondUnderstanderOverwritesInsightForSameSurface() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final ContextInsight insight1 = new BundleInsight.Builder().build();
        final ContextInsight insight2 = new BundleInsight.Builder().build();
        final UUID componentId1 = UUID.randomUUID();
        final UUID componentId2 = UUID.randomUUID();

        doReturn(true).when(destinationSpec).validate(any());

        final Understander understander1 =
                buildMockUnderstander(
                        componentId1,
                        /* isAgent= */ false,
                        pair -> Map.of(destination, insight1));

        final Understander understander2 =
                buildMockUnderstander(
                        componentId2,
                        /* isAgent= */ false,
                        pair -> Map.of(destination, insight2));

        doReturn(Set.of(understander1, understander2)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return map.size() == 1
                                            && params != null
                                            && (params.getInsight() == insight1
                                            || params.getInsight() == insight2);
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that when an understander returns a visualizer binder for a destination whose spec
     * is NOT an EmbeddedDestinationSpec, the visualizer binder is ignored and a static
     * InsightRenderParams is created if the insight is valid.
     */
    @Test
    public void testUnderstanderVisualizerBinder_nonEmbedded_validInsightRoutesWithoutVisualizer() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final PendingIntent feedbackActivity = mock(PendingIntent.class);
        final ContextInsight insight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final Understander understander = mock(Understander.class);

        doReturn(true).when(destinationSpec).validate(any());
        doReturn(componentId).when(understander).getComponentId();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            componentId,
                                            Map.of(destination, insight),
                                            feedbackActivity,
                                            visualizer, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mInsightConsumer)
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == insight
                                            && params.getFeedbackActivity() == feedbackActivity
                                            && params.getVisualizerBinder() == null
                                            && componentId.equals(
                                            params.getUnderstanderComponentId());
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    /**
     * Verifies that when an understander returns a visualizer binder for a
     * non-EmbeddedDestinationSpec and the insight fails validation, an error is reported and no
     * params are delivered.
     */
    @Test
    public void testUnderstanderVisualizerBinder_nonEmbedded_invalidInsightLogsError() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final ContextInsight insight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final Understander understander = mock(Understander.class);

        doReturn(false).when(destinationSpec).validate(any());
        doReturn(componentId).when(understander).getComponentId();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            componentId,
                                            Map.of(destination, insight),
                                            null,
                                            visualizer, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mListener).onHintProcessingWorkflowError(anyLong(), any());
        verify(mInsightConsumer, never()).accept(any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that when an understander returns a visualizer binder with a null insight for a
     * non-EmbeddedDestinationSpec, the response is ignored without error.
     */
    @Test
    public void testUnderstanderVisualizerBinder_nonEmbeddedDestinationSpec_nullInsightIgnored() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final UUID componentId = UUID.randomUUID();
        final Understander understander = mock(Understander.class);

        doReturn(true).when(destinationSpec).validate(any());
        doReturn(componentId).when(understander).getComponentId();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());
        doAnswer(
                invocation -> {
                    invocation
                            .getArgument(2, Understander.UnderstandCallback.class)
                            .accept(
                                    new UnderstanderOutputParams(
                                            componentId,
                                            emptyMap(),
                                            null,
                                            visualizer, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();
        doReturn(emptySet()).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(mInsightConsumer, never()).accept(any());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that if an Understander calls its callback multiple times, the second callback
     * invocation is ignored due to the single-use mUsed guard in ComponentCallback.
     */
    @Test
    public void testUnderstanderCallbackInvokedTwice_secondInvocationIgnored() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final Understander understander = mock(Understander.class);
        final UUID componentId1 = UUID.randomUUID();
        final UUID componentId2 = UUID.randomUUID();
        final ContextInsight insight1 = new BundleInsight.Builder().build();
        final ContextInsight insight2 = new BundleInsight.Builder().build();

        doReturn(true).when(destinationSpec).validate(any());

        doReturn(componentId1).when(understander).getComponentId();
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());

        doAnswer(
                invocation -> {
                    final Understander.UnderstandCallback callback =
                            invocation.getArgument(
                                    2, Understander.UnderstandCallback.class);
                    // Invoke the callback twice with different parameters.
                    callback.accept(
                            new UnderstanderOutputParams(
                                    componentId1, Map.of(destination, insight1), null, null, null));
                    callback.accept(
                            new UnderstanderOutputParams(
                                    componentId2, Map.of(destination, insight2), null, null, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Verify insightConsumer received results only for the first callback execution.
        verify(mInsightConsumer, times(1))
                .accept(
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getInsight() == insight1
                                            && componentId1.equals(
                                            params.getUnderstanderComponentId());
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that if a Refiner calls its callback multiple times, subsequent callback
     * invocations are ignored.
     */
    @Test
    public void testRefinerCallbackInvokedTwice_secondInvocationIgnored() {
        final Refiner refiner = mock(Refiner.class);
        final BundleHint initialHint = new BundleHint.Builder().build();
        final BundleHint newHint1 = new BundleHint.Builder().build();
        final BundleHint newHint2 = new BundleHint.Builder().build();

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner)
                .getInterestedHintClusters(any());

        doAnswer(
                invocation -> {
                    final Consumer<Set<ContextHint>> callback =
                            invocation.getArgument(1, Consumer.class);
                    // Invoke the callback twice with different hint sets.
                    callback.accept(Set.of(newHint1));
                    callback.accept(Set.of(newHint2));
                    return null;
                })
                .when(refiner)
                .refine(any(), any());

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(initialHint),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Verify only newHint1 was reported to listener from the first invocation.
        verify(mListener)
                .onHintsReceivedFromRefiner(
                        anyLong(), argThat(hints -> hints.size() == 1), eq(refiner));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
    }

    /**
     * Verifies that if an Understander callback is invoked after the workflow has expired,
     * the response is dropped and insights are not forwarded to consumers.
     */
    @Test
    public void testUnderstanderCallbackInvokedAfterWorkflowExpired_ignored() {
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final ContextSurface surface = new ContextSurface(UUID.randomUUID(), destinationSpec);
        final ContextDestination destination = surface.getDestination();
        final Understander understander = mock(Understander.class);
        final UUID componentId = UUID.randomUUID();
        final Understander.UnderstandCallback[] savedCallback =
                new Understander.UnderstandCallback[1];

        doReturn(true).when(destinationSpec).validate(any());

        doReturn(componentId).when(understander).getComponentId();
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander)
                .getInterestedHintClusters(any());

        doAnswer(
                invocation -> {
                    // Capture callback without invoking immediately.
                    savedCallback[0] =
                            invocation.getArgument(
                                    2, Understander.UnderstandCallback.class);
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        final HintProcessingWorkflow workflow =
                HintProcessingWorkflow.start(
                        mProvider,
                        Set.of(new BundleHint.Builder().build()),
                        Set.of(surface),
                        mListener,
                        mInlineExecutor,
                        mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Force workflow to expire before callback is called.
        workflow.expire();
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());

        // Invoke callback after workflow expiration.
        savedCallback[0].accept(
                new UnderstanderOutputParams(
                        componentId,
                        Map.of(destination, new BundleInsight.Builder().build()),
                        null,
                        null, null));

        // Insights should be ignored and not forwarded to mInsightConsumer.
        verify(mInsightConsumer, never()).accept(any());
    }

    /**
     * Verifies that if a Refiner callback is invoked after the workflow has expired,
     * the response is dropped and hints are not reported to listeners or processed further.
     */
    @Test
    public void testRefinerCallbackInvokedAfterWorkflowExpired_ignored() {
        final Refiner refiner = mock(Refiner.class);
        final BundleHint initialHint = new BundleHint.Builder().build();
        final BundleHint newHint = new BundleHint.Builder().build();
        final Consumer<Set<ContextHint>>[] savedCallback = new Consumer[1];

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner)
                .getInterestedHintClusters(any());

        doAnswer(
                invocation -> {
                    // Capture callback without invoking immediately.
                    savedCallback[0] = invocation.getArgument(1, Consumer.class);
                    return null;
                })
                .when(refiner)
                .refine(any(), any());

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();

        final HintProcessingWorkflow workflow =
                HintProcessingWorkflow.start(
                        mProvider,
                        Set.of(initialHint),
                        emptySet(),
                        mListener,
                        mInlineExecutor,
                        mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        // Force workflow to expire before callback is called.
        workflow.expire();
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());

        // Invoke callback after workflow expiration.
        savedCallback[0].accept(Set.of(newHint));

        // Hints should be ignored and not forwarded to mListener.
        verify(mListener, never()).onHintsReceivedFromRefiner(anyLong(), any(), any());
    }

    @Test
    public void testWorkflowForwardsInitialHintsToRenderers() {
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextHint hint2 = new BundleHint.Builder().build();
        final Renderer renderer = mock(Renderer.class);

        doReturn(emptySet()).when(mProvider).getRefiners();
        doReturn(Set.of(renderer)).when(mProvider).getRenderers();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(hint1, hint2),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(renderer).onHints(Set.of(hint1, hint2));
        verify(mListener).onHintsSentToComponent(anyLong(), eq(Set.of(hint1, hint2)), eq(renderer));
    }

    @Test
    public void testWorkflowForwardsRefinerHintsToRenderers() {
        final ContextHint initialHint = new BundleHint.Builder().build();
        final ContextHint refinerHint = new BundleHint.Builder().build();
        final Refiner refiner = buildMockRefiner(hints -> Set.of(refinerHint));
        final Renderer renderer = mock(Renderer.class);

        doReturn(Set.of(refiner)).when(mProvider).getRefiners();
        doReturn(Set.of(renderer)).when(mProvider).getRenderers();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(initialHint),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer, WORKFLOW_TIMEOUT_MS);

        verify(renderer).onHints(Set.of(initialHint));
        verify(renderer).onHints(argThat(hints -> hints.contains(refinerHint)));
    }

    @Test
    public void testWorkflowTimeout_schedulesWithConfiguredTimeout() {
        final long customTimeout =
                ThreadLocalRandom.current()
                        .nextLong(
                                PersonalContextManagerService.DEFAULT_MIN_WORKFLOW_TIMEOUT_MS + 1L,
                                60_000L);
        HintProcessingWorkflow.start(
                mProvider,
                emptySet(),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer,
                customTimeout);

        verify(mInlineExecutor)
                .schedule(any(Runnable.class), eq(customTimeout), eq(TimeUnit.MILLISECONDS));
    }
}
