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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import static java.util.Collections.emptyMap;
import static java.util.Collections.emptySet;

import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.destination.ContextDestination;
import android.service.personalcontext.insight.destination.DestinationSpec;
import android.util.Pair;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Understander;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.GeneralSecurityException;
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
    private static final ScheduledExecutorService INLINE_EXECUTOR;

    static {
        final Executor executor = MoreExecutors.newSequentialExecutor(Runnable::run);

        INLINE_EXECUTOR = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            executor.execute(invocation.getArgument(0, Runnable.class));
            return null;
        }).when(INLINE_EXECUTOR).execute(any());
    }

    private static Refiner buildMockRefiner(Function<Set<ContextHint>, Set<ContextHint>> impl) {
        final Refiner refiner = mock(Refiner.class);

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner).getInterestedHintClusters(any());
        doAnswer(invocation -> {
            final Set<ContextHint> hints = invocation.getArgument(0, Set.class);
            final Consumer<Set<ContextHint>> callback = invocation.getArgument(1, Consumer.class);
            callback.accept(impl.apply(hints));
            return null;
        }).when(refiner).refine(any(), any());

        return refiner;
    }

    private static Understander buildMockUnderstander(Function<
            Pair<Set<ContextHint>, Set<ContextDestination>>,
            Map<ContextDestination, ContextInsight>> impl) {
        final Understander understander = mock(Understander.class);

        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander).getInterestedHintClusters(any());
        doAnswer(invocation -> {
            final Set<ContextHint> hints = invocation.getArgument(0, Set.class);
            final Set<ContextDestination> destinations = invocation.getArgument(1, Set.class);
            final Understander.UnderstandCallback callback =
                    invocation.getArgument(2, Understander.UnderstandCallback.class);
            callback.accept(UUID.randomUUID(), impl.apply(new Pair<>(hints, destinations)));
            return null;
        }).when(understander).understand(any(), any(), any());

        return understander;
    }

    @Test
    public void testWorkflowWithNoRefiners() throws GeneralSecurityException {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);

        doReturn(emptySet()).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderAndRefiner() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Refiner refiner = buildMockRefiner(hints -> emptySet());
        final Understander understander = buildMockUnderstander(hints -> emptyMap());

        doReturn(Set.of(refiner)).when(provider).getRefiners();
        doReturn(Set.of(understander)).when(provider).getUnderstanders();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        // Understanders run before refiners.
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithRefiner() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Refiner refiner = buildMockRefiner(hints -> emptySet());

        doReturn(Set.of(refiner)).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstander() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Understander understander = buildMockUnderstander(hints -> emptyMap());

        doReturn(Set.of(understander)).when(provider).getUnderstanders();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowInvalidInsight() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final ContextSurface surface = mock(ContextSurface.class);
        final ContextDestination destination = mock(ContextDestination.class);
        final DestinationSpec destinationSpec = mock(DestinationSpec.class);
        final Understander understander = mock(Understander.class);

        // Set up surface and destination.
        doReturn(destination).when(surface).getDestination();
        doReturn(destinationSpec).when(destination).getDestinationSpec();
        doReturn(false).when(destinationSpec).validate(any());

        // Set up understander and provider.
        doReturn(Set.of(understander)).when(provider).getUnderstanders();
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(understander).getInterestedHintClusters(any());
        doAnswer(invocation -> {
            invocation.getArgument(2, Understander.UnderstandCallback.class).accept(
                    UUID.randomUUID(), Map.of(destination, new BundleInsight.Builder().build()));
            return null;
        }).when(understander).understand(any(), any(), any());

        HintProcessingWorkflow.start(
                provider,
                Set.of(new BundleHint.Builder().build()),
                Set.of(surface),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(understander));
        verify(listener).onHintProcessingWorkflowError(anyLong(), any());
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
    }

    @Test
    public void testWorkflowWithSeriesRefiners() throws GeneralSecurityException {
        final BundleHint hint1 = new BundleHint.Builder().build();
        final BundleHint hint2 = new BundleHint.Builder().build();

        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);

        final Refiner refiner1 = buildMockRefiner(hints -> {
            if (hints.contains(hint2)) {
                return emptySet();
            } else if (hints.contains(hint1)) {
                return Set.of(hint2);
            } else {
                throw new RuntimeException("Unexpected situation: " + hints);
            }
        });

        final Refiner refiner2 = buildMockRefiner(hints -> emptySet());

        doReturn(Set.of(refiner1, refiner2)).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(hint1),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner1));
        verify(listener).onHintsReceivedFromRefiner(anyLong(), any(), eq(refiner1));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, times(2)).onHintsSentToComponent(anyLong(), any(), eq(refiner2));
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testNoWorkExpireWaitsForSlowRefiner() throws GeneralSecurityException {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Refiner refiner = mock(Refiner.class);

        // Refiner does not do anything in render() call to simulate a badly written refiner.
        doAnswer(invocation -> invocation.getArgument(0, Set.class))
                .when(refiner).getInterestedHintClusters(any());

        doReturn(Set.of(refiner)).when(provider).getRefiners();

        final HintProcessingWorkflow workflow = HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(listener, never()).onHintsReceivedFromRefiner(anyLong(), any(), eq(refiner));
        verify(listener, never()).onHintProcessingWorkflowFinished(anyLong());

        // Now expire the workflow and make sure it's been marked as finished.
        workflow.expire();
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithUnderstanderMissingSurface() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final HintProcessingWorkflow.InsightConsumer insightConsumer =
                mock(HintProcessingWorkflow.InsightConsumer.class);
        final ContextDestination destination = mock(ContextDestination.class);

        final Understander understander = buildMockUnderstander(
                pair -> Map.of(destination, new BundleInsight.Builder().build()));

        // Set up provider.
        doReturn(Set.of(understander)).when(provider).getUnderstanders();

        HintProcessingWorkflow.start(
                provider,
                Set.of(new BundleHint.Builder().build()),
                emptySet(), // No surfaces provided, so mSurfaces will not contain the destination
                listener,
                INLINE_EXECUTOR,
                insightConsumer);

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(understander));

        // Verify that no error is thrown and the insight is simply ignored
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
        verify(insightConsumer).accept(any(), eq(emptyMap()));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
    }

    @Test
    public void testWorkflowWithRefinerReturningNullHints() {
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);

        // Refiner returns null instead of an empty set
        final Refiner refiner = buildMockRefiner(hints -> null);

        doReturn(Set.of(refiner)).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new BundleHint.Builder().build(),
                        new BundleHint.Builder().build()),
                emptySet(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }
}
