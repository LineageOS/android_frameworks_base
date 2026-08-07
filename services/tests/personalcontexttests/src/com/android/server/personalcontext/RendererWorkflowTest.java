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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import static java.util.Collections.emptyList;

import android.app.PendingIntent;
import android.app.personalcontext.destination.UnknownDestinationSpec;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHintTestUtils;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.component.Renderer;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

import javax.crypto.spec.SecretKeySpec;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class RendererWorkflowTest {
    private static final ScheduledExecutorService INLINE_EXECUTOR;

    static {
        INLINE_EXECUTOR = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(INLINE_EXECUTOR).execute(any());
    }

    private static ContextInsight buildInsight(List<RenderToken> renderTokens, SecretKeySpec key)
            throws GeneralSecurityException {
        return new BundleInsight.Builder()
                .addOriginHint(
                        new PublishedContextHint.Builder(new BundleHint.Builder().build(), key)
                                .addRenderTokens(renderTokens)
                                .build())
                .build();
    }

    @Test
    public void testWorkflowWithNoSurfaceNoRenderers() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextInsight insight = buildInsight(emptyList(), key);

        doReturn(Collections.emptySet()).when(provider).getRenderers();

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);
        RendererWorkflow.start(
                provider,
                params,
                null,
                listener,
                INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), eq(insight));
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(listener, never()).onRendererWorkflowError(anyLong(), any());
        verify(provider, never()).getRendererById(any());
    }

    @Test
    public void testWorkflowWithSurfaceMissingRenderer() throws GeneralSecurityException {
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextInsight insight = buildInsight(List.of(), key);

        doReturn(null).when(provider).getRendererById(any());

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);
        RendererWorkflow.start(
                provider,
                params,
                new ContextSurface(UUID.randomUUID(), UnknownDestinationSpec.INSTANCE),
                listener,
                INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), eq(insight));
        verify(listener).onRendererWorkflowError(anyLong(), any());
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(provider, never()).getRenderers();
    }

    @Test
    public void testWorkflowWithRenderTokenAndRenderer() throws GeneralSecurityException {
        final UUID componentId = UUID.randomUUID();
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final Renderer renderer = mock(Renderer.class);
        final RenderToken renderToken = new RenderToken(componentId, null);
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextInsight insight = buildInsight(
                List.of(renderToken),
                key);

        doReturn(componentId).when(renderer).getComponentId();
        doReturn(renderer).when(provider).getRendererById(eq(componentId));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);
        RendererWorkflow.start(
                provider,
                List.of(params),
                listener,
                INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), eq(insight));
        verify(listener).onInsightSentToRenderer(anyLong(), eq(insight),
                eq(renderer));
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(listener, never()).onRendererWorkflowError(anyLong(), any());
        verify(renderer).render(eq(params), argThat(cs -> renderToken.equals(
                ((ContextSurface.RenderTokenContextSurface) cs).getRenderToken())));
        verify(renderer, never()).isInterestedInInsight(any());
        verify(provider, never()).getRenderers();
    }

    @Test
    public void testWorkflowWithSurfaceAndRenderer() throws GeneralSecurityException {
        final UUID componentId = UUID.randomUUID();
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final Renderer renderer = mock(Renderer.class);
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextInsight insight = buildInsight(List.of(), key);
        final ContextSurface surface =
                new ContextSurface(componentId, UnknownDestinationSpec.INSTANCE);

        doReturn(componentId).when(renderer).getComponentId();
        doReturn(renderer).when(provider).getRendererById(eq(componentId));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);
        RendererWorkflow.start(
                provider,
                params,
                surface,
                listener,
                INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), eq(insight));
        verify(listener).onInsightSentToRenderer(anyLong(), eq(insight),
                eq(renderer));
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(listener, never()).onRendererWorkflowError(anyLong(), any());
        verify(renderer).render(eq(params), eq(surface));
        verify(renderer, never()).isInterestedInInsight(any());
        verify(provider, never()).getRenderers();
    }

    @Test
    public void testWorkflowWithFeedbackActivityPassedToRenderer() throws GeneralSecurityException {
        final UUID componentId = UUID.randomUUID();
        final SecretKeySpec key = ContextHintTestUtils.generateSignedHintKey();
        final Renderer renderer = mock(Renderer.class);
        final PendingIntent feedbackActivity = mock(PendingIntent.class);
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextInsight insight = buildInsight(List.of(), key);
        final ContextSurface surface =
                new ContextSurface(componentId, UnknownDestinationSpec.INSTANCE);

        doReturn(componentId).when(renderer).getComponentId();
        doReturn(renderer).when(provider).getRendererById(eq(componentId));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, feedbackActivity);
        RendererWorkflow.start(
                provider,
                params,
                surface,
                listener,
                INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), eq(insight));
        verify(listener).onInsightSentToRenderer(anyLong(), eq(insight),
                eq(renderer));
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(listener, never()).onRendererWorkflowError(anyLong(), any());
        verify(renderer).render(eq(params), eq(surface));
        verify(renderer, never()).isInterestedInInsight(any());
        verify(provider, never()).getRenderers();
    }

    @Test
    public void testWorkflowWithVisualizerBinderPassedToRenderer() {
        final UUID componentId = UUID.randomUUID();
        final Renderer renderer = mock(Renderer.class);
        final IInsightVisualizer visualizer = mock(IInsightVisualizer.class);
        final UUID understanderId = UUID.randomUUID();
        final RendererWorkflow.EventListener listener = mock(RendererWorkflow.EventListener.class);
        final RendererWorkflow.ComponentProvider provider =
                mock(RendererWorkflow.ComponentProvider.class);
        final ContextSurface surface =
                new ContextSurface(componentId, UnknownDestinationSpec.INSTANCE);

        doReturn(componentId).when(renderer).getComponentId();
        doReturn(renderer).when(provider).getRendererById(eq(componentId));

        final InsightRenderParams params =
                new InsightRenderParams(understanderId, null, null, visualizer);
        RendererWorkflow.start(provider, params, surface, listener, INLINE_EXECUTOR);

        verify(listener).onRendererWorkflowStarted(anyLong(), isNull());
        verify(listener).onInsightSentToRenderer(anyLong(), isNull(), eq(renderer));
        verify(listener).onRendererWorkflowFinished(anyLong());
        verify(listener, never()).onRendererWorkflowError(anyLong(), any());
        verify(renderer).render(eq(params), eq(surface));
        verify(renderer, never()).isInterestedInInsight(any());
        verify(provider, never()).getRenderers();
    }
}
