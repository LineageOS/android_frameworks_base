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

package com.android.server.contentcapture.processing.modules.conversation.state;

import static com.google.common.truth.Truth.assertThat;

import android.graphics.RectF;

import com.google.common.testing.EqualsTester;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class NodeAttributesTest {

    @Test
    public void testConstructor_initializesFields() {
        RectF rect = new RectF(1, 2, 3, 4);
        NodeAttributes.ViewLabelData labelData = new NodeAttributes.ViewLabelData(3, true);
        NodeAttributes nodeAttributes = new NodeAttributes(rect, labelData);

        assertThat(nodeAttributes.boundingBox()).isEqualTo(rect);
        assertThat(nodeAttributes.viewLabelData()).isEqualTo(labelData);
    }

    @Test
    public void testGettersSetters() {
        NodeAttributes nodeAttributes = new NodeAttributes(null, null);
        RectF rect = new RectF(5, 6, 7, 8);
        NodeAttributes.ViewLabelData labelData = new NodeAttributes.ViewLabelData(10, false);

        nodeAttributes.setBoundingBox(rect);
        nodeAttributes.setViewLabelData(labelData);

        assertThat(nodeAttributes.boundingBox()).isEqualTo(rect);
        assertThat(nodeAttributes.viewLabelData()).isEqualTo(labelData);
    }

    @Test
    public void testIsEmpty() {
        NodeAttributes nodeAttributes = new NodeAttributes(null, null);
        assertThat(nodeAttributes.isEmpty()).isTrue();

        nodeAttributes.setBoundingBox(new RectF());
        assertThat(nodeAttributes.isEmpty()).isFalse();

        nodeAttributes.setBoundingBox(null);
        nodeAttributes.setViewLabelData(new NodeAttributes.ViewLabelData(23, true));
        assertThat(nodeAttributes.isEmpty()).isFalse();
    }

    @Test
    public void testEqualsAndHashCode() {
        RectF r1 = new RectF(1, 1, 1, 1);
        RectF r2 = new RectF(2, 2, 2, 2);
        NodeAttributes.ViewLabelData l1 = new NodeAttributes.ViewLabelData(3, true);
        NodeAttributes.ViewLabelData l2 = new NodeAttributes.ViewLabelData(3, false);

        new EqualsTester()
                .addEqualityGroup(new NodeAttributes(null, null), new NodeAttributes(null, null))
                .addEqualityGroup(
                        new NodeAttributes(
                                new RectF(1, 1, 1, 1),
                                new NodeAttributes.ViewLabelData(3, true)))
                .addEqualityGroup(new NodeAttributes(r2, l1))
                .addEqualityGroup(new NodeAttributes(r1, l2))
                .testEquals();
    }

    @Test
    public void testViewLabelData_gettersSetters() {
        NodeAttributes.ViewLabelData labelData = new NodeAttributes.ViewLabelData(3, true);
        assertThat(labelData.viewType()).isEqualTo(3);
        assertThat(labelData.isNew()).isTrue();

        labelData.setViewType(10);
        labelData.setIsNew(false);

        assertThat(labelData.viewType()).isEqualTo(10);
        assertThat(labelData.isNew()).isFalse();
    }

    @Test
    public void testViewLabelData_equalsAndHashCode() {
        new EqualsTester()
                .addEqualityGroup(
                        new NodeAttributes.ViewLabelData(3, true),
                        new NodeAttributes.ViewLabelData(3, true))
                .addEqualityGroup(new NodeAttributes.ViewLabelData(10, true))
                .addEqualityGroup(new NodeAttributes.ViewLabelData(3, false))
                .testEquals();
    }
}
