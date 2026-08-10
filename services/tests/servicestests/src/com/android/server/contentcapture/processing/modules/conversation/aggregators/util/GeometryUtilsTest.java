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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.util;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.graphics.RectF;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.ViewRule.ParentNodeRectangleOverrideRule;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class GeometryUtilsTest {

    @Test
    public void normalizeBoundingBox_validSourceAndMagnitude_normalizesCorrectly() {
        RectF source = new RectF(100, 200, 300, 400);
        RectF magnitude = new RectF(0, 0, 1000, 2000);

        RectF normalized = GeometryUtils.normalizeBoundingBox(source, magnitude);

        assertThat(normalized.left).isWithin(0.001f).of(0.1f);
        assertThat(normalized.top).isWithin(0.001f).of(0.1f);
        assertThat(normalized.right).isWithin(0.001f).of(0.3f);
        assertThat(normalized.bottom).isWithin(0.001f).of(0.2f);
    }

    @Test
    public void normalizeBoundingBox_zeroMagnitude_returnsEmptyRect() {
        RectF source = new RectF(100, 200, 300, 400);
        RectF zeroMagnitude = new RectF(0, 0, 0, 0);

        RectF normalized = GeometryUtils.normalizeBoundingBox(source, zeroMagnitude);

        assertThat(normalized.isEmpty()).isTrue();
    }

    @Test
    public void scaleRectangle_validNormalizedRect_scalesToPixelCoords() {
        RectF normalized = new RectF(0.1f, 0.2f, 0.5f, 0.8f);
        int width = 1080;
        int height = 2400;

        RectF scaled = GeometryUtils.scaleRectangle(normalized, width, height);

        assertThat(scaled.left).isWithin(1.0f).of(108.0f);
        assertThat(scaled.top).isWithin(1.0f).of(480.0f);
        assertThat(scaled.right).isWithin(1.0f).of(540.0f);
        assertThat(scaled.bottom).isWithin(1.0f).of(1920.0f);
    }

    @Test
    public void windowBoundingBox_returnsCorrectDimensions() {
        android.content.Context mockContext = mock(android.content.Context.class);
        android.content.res.Resources mockResources = mock(android.content.res.Resources.class);
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        metrics.widthPixels = 1080;
        metrics.heightPixels = 2400;
        when(mockContext.getResources()).thenReturn(mockResources);
        when(mockResources.getDisplayMetrics()).thenReturn(metrics);

        com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata metadata =
                new com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata(1, null);
        ConversationSessionState state =
                ConversationSessionState.create(metadata, null, mockContext);

        RectF windowRect = GeometryUtils.windowBoundingBox(state);
        assertThat(windowRect.left).isEqualTo(0f);
        assertThat(windowRect.top).isEqualTo(0f);
        assertThat(windowRect.right).isEqualTo(1080f);
        assertThat(windowRect.bottom).isEqualTo(2400f);
    }

    @Test
    public void generateRectangle_nullOverrideRule_returnsBoundingBox() {
        VisualNode mockNode = mock(VisualNode.class);
        VisualHierarchyWrapper mockWrapper = mock(VisualHierarchyWrapper.class);

        RectF rect = GeometryUtils.generateRectangle(mockNode, mockWrapper, null);
        assertThat(rect).isNotNull();
    }
}
