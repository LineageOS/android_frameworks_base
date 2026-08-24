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

package com.android.server.personalcontext.textclassifier;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.PendingIntent;
import android.app.RemoteAction;
import android.app.personalcontext.destination.TextClassificationDestinationSpec;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.service.personalcontext.insight.ActionableInsight;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.InsightActionDetails;
import android.service.personalcontext.insight.InsightCollection;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.TextClassificationInsight;
import android.view.textclassifier.TextClassification;

import androidx.test.InstrumentationRegistry;

import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.textclassifier.personalcontext.PersonalContextBridge;
import com.android.server.textclassifier.personalcontext.PersonalContextBridge.TextClassificationKey;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

public class TextClassificationActionRendererTest {

    private static final Icon TEST_ICON = Icon.createWithResource("pkg", 123);

    private static final TextClassification.Request REQUEST =
            new TextClassification.Request.Builder("test-text", 0, 4).build();

    @Mock
    PersonalContextBridge mPersonalContextBridge;

    private TextClassificationActionRenderer mRenderer;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mRenderer = new TextClassificationActionRenderer(mPersonalContextBridge);
    }

    @Test
    public void testRender_notTextClassificationInsight_noMerge() {
        ContextInsight insight = new BundleInsight.Builder().build();
        final ContextSurface surface = mRenderer.mintSurface("123456", REQUEST);
        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mPersonalContextBridge, never()).merge(any(), any());
    }

    @Test
    public void testRender_textClassificationInsight_merge() {
        final String title = "title";
        final RemoteAction remoteAction =
                new RemoteAction(
                        TEST_ICON,
                        title,
                        "content-description",
                        PendingIntent.getBroadcast(
                                InstrumentationRegistry.getTargetContext(),
                                0,
                                new Intent(),
                                PendingIntent.FLAG_IMMUTABLE));
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAction(remoteAction)
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title, TEST_ICON).build();
        final TextClassificationInsight insight =
                new TextClassificationInsight(actionDetails, displayDetails);
        final ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        final ArgumentCaptor<TextClassificationKey> keyCaptor =
                ArgumentCaptor.forClass(TextClassificationKey.class);
        final ArgumentCaptor<TextClassification> responseCaptor =
                ArgumentCaptor.forClass(TextClassification.class);
        verify(mPersonalContextBridge, times(1))
                .merge(keyCaptor.capture(), responseCaptor.capture());

        final TextClassificationKey key = keyCaptor.getValue();
        assertThat(key.sessionId()).isEqualTo("sessionId");
        assertThat(key).isEqualTo(new TextClassificationKey("sessionId", REQUEST));

        final TextClassification response = responseCaptor.getValue();
        assertThat(response.getActions()).hasSize(1);

        final RemoteAction action = response.getActions().getFirst();
        assertThat(action.getTitle().toString()).isEqualTo(title);
        assertThat(action.getIcon()).isEqualTo(TEST_ICON);
    }

    @Test
    public void testRender_actionableInsight_merge() {
        final String title = "title";
        final RemoteAction remoteAction =
                new RemoteAction(
                        TEST_ICON,
                        title,
                        "content-description",
                        PendingIntent.getBroadcast(
                                InstrumentationRegistry.getTargetContext(),
                                0,
                                new Intent(),
                                PendingIntent.FLAG_IMMUTABLE));
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAction(remoteAction)
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title, TEST_ICON).build();
        final ActionableInsight insight =
                new ActionableInsight(actionDetails, displayDetails, null);
        final ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        final ArgumentCaptor<TextClassificationKey> keyCaptor =
                ArgumentCaptor.forClass(TextClassificationKey.class);
        final ArgumentCaptor<TextClassification> responseCaptor =
                ArgumentCaptor.forClass(TextClassification.class);
        verify(mPersonalContextBridge, times(1))
                .merge(keyCaptor.capture(), responseCaptor.capture());

        final TextClassificationKey key = keyCaptor.getValue();
        assertThat(key.sessionId()).isEqualTo("sessionId");
        assertThat(key).isEqualTo(new TextClassificationKey("sessionId", REQUEST));

        final TextClassification response = responseCaptor.getValue();
        assertThat(response.getActions()).hasSize(1);

        final RemoteAction action = response.getActions().getFirst();
        assertThat(action.getTitle().toString()).isEqualTo(title);
        assertThat(action.getIcon()).isEqualTo(TEST_ICON);
    }

    @Test
    public void testRender_insightCollection_merge() {
        final String title = "title";
        final RemoteAction remoteAction =
                new RemoteAction(
                        TEST_ICON,
                        title,
                        "content-description",
                        PendingIntent.getBroadcast(
                                InstrumentationRegistry.getTargetContext(),
                                0,
                                new Intent(),
                                PendingIntent.FLAG_IMMUTABLE));
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAction(remoteAction)
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title, TEST_ICON).build();
        final InsightCollection insight =
                new InsightCollection.Builder()
                        .addInsight(new ActionableInsight(actionDetails, displayDetails, null))
                        .build();
        final ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        final ArgumentCaptor<TextClassificationKey> keyCaptor =
                ArgumentCaptor.forClass(TextClassificationKey.class);
        final ArgumentCaptor<TextClassification> responseCaptor =
                ArgumentCaptor.forClass(TextClassification.class);
        verify(mPersonalContextBridge, times(1))
                .merge(keyCaptor.capture(), responseCaptor.capture());

        final TextClassificationKey key = keyCaptor.getValue();
        assertThat(key.sessionId()).isEqualTo("sessionId");
        assertThat(key).isEqualTo(new TextClassificationKey("sessionId", REQUEST));

        final TextClassification response = responseCaptor.getValue();
        assertThat(response.getActions()).hasSize(1);

        final RemoteAction action = response.getActions().getFirst();
        assertThat(action.getTitle().toString()).isEqualTo(title);
        assertThat(action.getIcon()).isEqualTo(TEST_ICON);
    }

    @Test
    public void testRender_textClassificationInsight_noRemoteAction_noMerge() {
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mock(PendingIntent.class))
                        .build();
        InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title", TEST_ICON).build();
        TextClassificationInsight insight =
                new TextClassificationInsight(actionDetails, displayDetails);
        final ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mPersonalContextBridge, never()).merge(any(), any());
    }

    @Test
    public void testRender_actionableInsight_noRemoteAction_noMerge() {
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mock(PendingIntent.class))
                        .build();
        InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title", TEST_ICON).build();
        ActionableInsight insight =
                new ActionableInsight(actionDetails, displayDetails, null);
        final ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mPersonalContextBridge, never()).merge(any(), any());
    }

    @Test
    public void testRender_incorrectSurfaceType_noMerge() {
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAction(
                                new RemoteAction(
                                        TEST_ICON,
                                        "title",
                                        "content-description",
                                        PendingIntent.getBroadcast(
                                                InstrumentationRegistry.getTargetContext(),
                                                0,
                                                new Intent(),
                                                PendingIntent.FLAG_IMMUTABLE)))
                        .build();
        InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title", TEST_ICON).build();
        TextClassificationInsight insight =
                new TextClassificationInsight(actionDetails, displayDetails);
        ContextSurface invalidSurface = mock(ContextSurface.class);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), invalidSurface);

        verify(mPersonalContextBridge, never()).merge(any(), any());
    }

    @Test
    public void testMintSurface_createsTextClassificationSurface() {
        ContextSurface surface = mRenderer.mintSurface("sessionId", REQUEST);

        assertThat(surface.getComponentId()).isEqualTo(mRenderer.getComponentId());
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(TextClassificationDestinationSpec.INSTANCE);
    }
}
