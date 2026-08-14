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
        final Understander understander = mock(Understander.class);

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
                                    UUID.randomUUID(),
                                    impl.apply(new Pair<>(hints, destinations)),
                                    null,
                                    null));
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
                mInsightConsumer);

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
                mInsightConsumer);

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
                mInsightConsumer);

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
                mInsightConsumer);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowInvalidInsight() {
        final ContextSurface surface = mock(ContextSurface.class);
        final ContextDestination destination = mock(ContextDestination.class);
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final Understander understander = mock(Understander.class);

        // Set up surface and destination.
        doReturn(destination).when(surface).getDestination();
        doReturn(destinationSpec).when(destination).getDestinationSpec();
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
                                            null));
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
                mInsightConsumer);

        verify(mListener).onHintProcessingWorkflowStarted(
                anyLong(), any(), eq(Set.of(destination)));
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mListener).onHintProcessingWorkflowError(anyLong(), any());
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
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
                mProvider, Set.of(hint1), emptySet(), mListener, mInlineExecutor, mInsightConsumer);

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
                        mInsightConsumer);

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
                mInsightConsumer);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));

        // Verify that no error is thrown and the insight is simply ignored
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
        verify(mInsightConsumer).accept(any(), eq(emptyMap()));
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
                mInsightConsumer);

        verify(mListener).onHintProcessingWorkflowStarted(anyLong(), any(), any());
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderOutputParamsAndVisualizerBinder() {
        final Understander understander = mock(Understander.class);
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final ContextSurface surface = mock(ContextSurface.class);
        final ContextDestination destination = mock(ContextDestination.class);
        final DestinationSpec destinationSpec = mock(EmbeddedDestinationSpec.class);
        final UUID componentId = UUID.randomUUID();

        doReturn(destination).when(surface).getDestination();
        doReturn(destinationSpec).when(destination).getDestinationSpec();
        doReturn(true).when(destinationSpec).validate(any());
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
                                            Map.of(
                                                    destination,
                                                    new BundleInsight.Builder().build()),
                                            null,
                                            visualizer));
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
                mInsightConsumer);

        verify(mListener).onHintProcessingWorkflowStarted(
                anyLong(), any(), eq(Set.of(destination)));
        verify(mListener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(mInsightConsumer)
                .accept(
                        eq(componentId),
                        argThat(
                                map -> {
                                    final InsightRenderParams params = map.get(surface);
                                    return params != null
                                            && params.getVisualizerBinder() == visualizer
                                            && componentId.equals(
                                            params.getUnderstanderComponentId());
                                }));
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());
        verify(mListener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    /**
     * Verifies that if an Understander calls its callback multiple times, the second callback
     * invocation is ignored due to the single-use mUsed guard in ComponentCallback.
     */
    @Test
    public void testUnderstanderCallbackInvokedTwice_secondInvocationIgnored() {
        final Understander understander = mock(Understander.class);
        final UUID componentId1 = UUID.randomUUID();
        final UUID componentId2 = UUID.randomUUID();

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
                                    componentId1, emptyMap(), null, null));
                    callback.accept(
                            new UnderstanderOutputParams(
                                    componentId2, emptyMap(), null, null));
                    return null;
                })
                .when(understander)
                .understand(any(), any(), any());

        doReturn(Set.of(understander)).when(mProvider).getUnderstanders();

        HintProcessingWorkflow.start(
                mProvider,
                Set.of(new BundleHint.Builder().build()),
                emptySet(),
                mListener,
                mInlineExecutor,
                mInsightConsumer);

        // Verify insightConsumer received results only for the first callback execution.
        verify(mInsightConsumer, times(1)).accept(eq(componentId1), any());
        verify(mInsightConsumer, never()).accept(eq(componentId2), any());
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
                mInsightConsumer);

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
        final Understander understander = mock(Understander.class);
        final UUID componentId = UUID.randomUUID();
        final Understander.UnderstandCallback[] savedCallback =
                new Understander.UnderstandCallback[1];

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
                        emptySet(),
                        mListener,
                        mInlineExecutor,
                        mInsightConsumer);

        // Force workflow to expire before callback is called.
        workflow.expire();
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());

        // Invoke callback after workflow expiration.
        savedCallback[0].accept(
                new UnderstanderOutputParams(componentId, emptyMap(), null, null));

        // Insights should be ignored and not forwarded to mInsightConsumer.
        verify(mInsightConsumer, never()).accept(any(), any());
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
                        mInsightConsumer);

        // Force workflow to expire before callback is called.
        workflow.expire();
        verify(mListener).onHintProcessingWorkflowFinished(anyLong());

        // Invoke callback after workflow expiration.
        savedCallback[0].accept(Set.of(newHint));

        // Hints should be ignored and not forwarded to mListener.
        verify(mListener, never()).onHintsReceivedFromRefiner(anyLong(), any(), any());
    }
}
