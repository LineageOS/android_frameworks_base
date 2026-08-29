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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.app.PendingIntent;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.insight.ContextInsight;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

/** Tests covering the functionality of {@link InsightRenderParams}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightRenderParamsTest {

    @Test
    public void testWithInsight_preservesAllFields() {
        final ContextInsight initialInsight = mock(ContextInsight.class);
        final ContextInsight newInsight = mock(ContextInsight.class);
        final PendingIntent feedbackActivity = mock(PendingIntent.class);
        final IInsightVisualizer visualizerBinder = mock(IInsightVisualizer.class);
        final UUID componentId = UUID.randomUUID();

        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final InsightRenderParams params =
                new InsightRenderParams(
                        componentId,
                        initialInsight,
                        feedbackActivity,
                        visualizerBinder,
                        clientId -> mockLease);
        final InsightRenderParams copy = params.withInsight(newInsight);

        assertThat(copy.getInsight()).isEqualTo(newInsight);
        assertThat(copy.getFeedbackActivity()).isEqualTo(feedbackActivity);
        assertThat(copy.getVisualizerBinder()).isEqualTo(visualizerBinder);
        assertThat(copy.getUnderstanderComponentId()).isEqualTo(componentId);
        assertThat(copy.acquireKeepAlive(UUID.randomUUID())).isEqualTo(mockLease);
    }

    @Test
    public void testBuilder_staticInsight_hasNullVisualizerFields() {
        final ContextInsight insight = mock(ContextInsight.class);
        final PendingIntent feedbackActivity = mock(PendingIntent.class);

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, feedbackActivity);

        assertThat(params.getInsight()).isEqualTo(insight);
        assertThat(params.getFeedbackActivity()).isEqualTo(feedbackActivity);
        assertThat(params.getVisualizerBinder()).isNull();
        assertThat(params.getUnderstanderComponentId()).isNotNull();
        assertThat(params.acquireKeepAlive(UUID.randomUUID())).isNull();
    }

    @Test
    public void testBuilder_visualizerSession_hasNullInsight() {
        final IInsightVisualizer visualizerBinder = mock(IInsightVisualizer.class);
        final UUID componentId = UUID.randomUUID();
        final PendingIntent feedbackActivity = mock(PendingIntent.class);

        final InsightRenderParams params =
                new InsightRenderParams(componentId, null, feedbackActivity, visualizerBinder);

        assertThat(params.getInsight()).isNull();
        assertThat(params.getFeedbackActivity()).isEqualTo(feedbackActivity);
        assertThat(params.getVisualizerBinder()).isEqualTo(visualizerBinder);
        assertThat(params.getUnderstanderComponentId()).isEqualTo(componentId);
        assertThat(params.acquireKeepAlive(UUID.randomUUID())).isNull();
    }

    @Test
    public void testAcquireKeepAlive_whenSupplierPresent_returnsLease() {
        final AutoCloseable mockLease = mock(AutoCloseable.class);
        final InsightRenderParams params =
                new InsightRenderParams(
                        UUID.randomUUID(),
                        null,
                        null,
                        mock(IInsightVisualizer.class),
                        id -> mockLease);

        assertThat(params.acquireKeepAlive(UUID.randomUUID())).isEqualTo(mockLease);
    }

    @Test
    public void testAcquireKeepAlive_whenSupplierNull_returnsNull() {
        final InsightRenderParams params =
                new InsightRenderParams(
                        UUID.randomUUID(), null, null, mock(IInsightVisualizer.class));

        assertThat(params.acquireKeepAlive(UUID.randomUUID())).isNull();
    }
}
