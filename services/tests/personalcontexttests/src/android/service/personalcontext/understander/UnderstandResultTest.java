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

package android.service.personalcontext.understander;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.PendingIntent;
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.insight.DisplayInsight;
import android.app.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.InsightVisualizerSession;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class UnderstandResultTest {
    @Mock InsightVisualizerSession mVisualizerSession;

    @Mock PendingIntent mPendingIntent;
    ContextInsight mInsight;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mInsight = new DisplayInsight(new InsightDisplayDetails.Builder("title").build(), null);
    }

    @Test
    public void testBuilderAndGetters() {
        final int destination = PersonalContextManager.DESTINATION_EMBEDDED;
        final UnderstandRequest request =
                new UnderstandRequest(Collections.emptySet(), destination, null);

        final UnderstandResult result =
                new UnderstandResult.Builder(request)
                        .setFeedbackActivity(mPendingIntent)
                        .setResponseForDestination(destination, mInsight)
                        .setVisualizerSession(mVisualizerSession)
                        .build();

        assertThat(result.getFeedbackActivity()).isEqualTo(mPendingIntent);
        assertThat(result.getResponseForDestination(destination)).isEqualTo(mInsight);
        assertThat(result.getVisualizerSession()).isEqualTo(mVisualizerSession);
    }

    @Test
    public void testSetVisualizerSession_destinationRequested_setsSessionSuccessfully() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(), PersonalContextManager.DESTINATION_EMBEDDED, null);

        final UnderstandResult result =
                new UnderstandResult.Builder(request)
                        .setVisualizerSession(mVisualizerSession)
                        .build();

        assertThat(result.getVisualizerSession()).isSameInstanceAs(mVisualizerSession);
    }

    @Test
    public void testSetVisualizerSession_destinationNotRequested_throwsException() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(),
                        PersonalContextManager.DESTINATION_NOTIFICATION,
                        null);

        final UnderstandResult.Builder builder = new UnderstandResult.Builder(request);
        assertThrows(
                IllegalArgumentException.class,
                () -> builder.setVisualizerSession(mVisualizerSession));
    }

    @Test
    public void testSetFeedbackActivity_setsActivitySuccessfully() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(), PersonalContextManager.DESTINATION_EMBEDDED, null);

        final UnderstandResult result =
                new UnderstandResult.Builder(request).setFeedbackActivity(mPendingIntent).build();

        assertThat(result.getFeedbackActivity()).isSameInstanceAs(mPendingIntent);
    }

    @Test
    public void testSetResponseForDestination_destinationRequested_setsInsightSuccessfully() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(),
                        PersonalContextManager.DESTINATION_NOTIFICATION,
                        null);

        final UnderstandResult result =
                new UnderstandResult.Builder(request)
                        .setResponseForDestination(
                                PersonalContextManager.DESTINATION_NOTIFICATION, mInsight)
                        .build();

        assertThat(
                        result.getResponseForDestination(
                                PersonalContextManager.DESTINATION_NOTIFICATION))
                .isSameInstanceAs(mInsight);
    }

    @Test
    public void testSetResponseForDestination_destinationNotRequested_throwsException() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(),
                        PersonalContextManager.DESTINATION_NOTIFICATION,
                        null);

        final UnderstandResult.Builder builder = new UnderstandResult.Builder(request);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        builder.setResponseForDestination(
                                PersonalContextManager.DESTINATION_EMBEDDED, mInsight));
    }

    @Test
    public void testSetResponseForDestination_multipleDestinations_throwsException() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(),
                        PersonalContextManager.DESTINATION_NOTIFICATION,
                        null);

        final UnderstandResult.Builder builder = new UnderstandResult.Builder(request);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        builder.setResponseForDestination(
                                PersonalContextManager.DESTINATION_NOTIFICATION
                                        | PersonalContextManager.DESTINATION_LEGACY_CATCH_ALL,
                                mInsight));
    }
}
