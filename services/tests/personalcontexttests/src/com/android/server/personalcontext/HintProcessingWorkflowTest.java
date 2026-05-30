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

import static java.util.Collections.emptySet;

import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintTestUtils;
import android.service.personalcontext.hint.PublishedContextHint;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.component.Refiner;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;

import javax.crypto.spec.SecretKeySpec;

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

    private static Refiner buildMockRefiner() {
        Refiner refiner = mock(Refiner.class);

        doAnswer(invocation ->  invocation.getArgument(0, Set.class))
                .when(refiner).getInterestedHintClusters(any());

        return refiner;
    }

    @Test
    public void testWorkflowWithNoRefiners() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);

        doReturn(emptySet()).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build(),
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build()),
                /* renderToken= */ emptySet(),
                /* surfaces= */ emptySet(),
                key,
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithSingleRefinerHintsInParallel() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Refiner refiner = buildMockRefiner();

        doReturn(Set.of(refiner)).when(provider).getRefiners();
        doAnswer(invocation -> {
            invocation.getArgument(1, Consumer.class).accept(emptySet());
            return null;
        })
                .when(refiner).refine(any(), any());

        HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build(),
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build()),
                /* renderToken= */ emptySet(),
                /* surfaces= */ emptySet(),
                key,
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testWorkflowWithSeriesRefiners() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final BundleHint hint1 = new BundleHint.Builder().build();
        final BundleHint hint2 = new BundleHint.Builder().build();

        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);

        final Refiner refiner1 = buildMockRefiner();
        final Refiner refiner2 = buildMockRefiner();

        doAnswer(invocation -> {
            final Set<ContextHint> hints = PublishedContextHint.unwrapInto(
                    invocation.getArgument(0, Set.class), new HashSet<>());
            final Consumer<Set<ContextHint>> callback = invocation.getArgument(1, Consumer.class);
            if (hints.contains(hint2)) {
                callback.accept(emptySet());
            } else if (hints.contains(hint1)) {
                callback.accept(Set.of(hint2));
            } else {
                throw new RuntimeException("Unexpected situation: " + hints);
            }
            return null;
        })
                .when(refiner1).refine(any(), any());

        doAnswer(invocation -> {
            final Consumer<Set<ContextHint>> callback = invocation.getArgument(1, Consumer.class);
            callback.accept(emptySet());
            return null;
        })
                .when(refiner2).refine(any(), any());

        doReturn(Set.of(refiner1, refiner2)).when(provider).getRefiners();

        HintProcessingWorkflow.start(
                provider,
                Set.of(new PublishedContextHint.Builder(hint1, key).build()),
                /* renderToken= */ emptySet(),
                /* surfaces= */ emptySet(),
                ContextHintTestUtils.generateSignedHintKey(),
                listener,
                INLINE_EXECUTOR,
                mock(HintProcessingWorkflow.InsightConsumer.class));

        verify(listener).onHintProcessingWorkflowStarted(anyLong(), any());
        verify(listener).onHintsSentToComponent(anyLong(), any(), eq(refiner1));
        verify(listener, times(2)).onHintsSentToComponent(anyLong(), any(), eq(refiner2));
        verify(listener).onHintsReceivedFromRefiner(anyLong(), any(), eq(refiner1));
        verify(listener).onHintProcessingWorkflowFinished(anyLong());
        verify(listener, never()).onHintProcessingWorkflowError(anyLong(), any());
    }

    @Test
    public void testNoWorkExpireWaitsForSlowRefiner() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final HintProcessingWorkflow.EventListener listener =
                mock(HintProcessingWorkflow.EventListener.class);
        final HintProcessingWorkflow.ComponentProvider provider =
                mock(HintProcessingWorkflow.ComponentProvider.class);
        final Refiner refiner = buildMockRefiner();

        doReturn(Set.of(refiner)).when(provider).getRefiners();

        // Refiner does not do anything in render() call to simulate a badly written refiner.

        final HintProcessingWorkflow workflow = HintProcessingWorkflow.start(
                provider,
                Set.of(
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build(),
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .build()),
                /* renderToken= */ emptySet(),
                /* surfaces= */ emptySet(),
                key,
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
}
