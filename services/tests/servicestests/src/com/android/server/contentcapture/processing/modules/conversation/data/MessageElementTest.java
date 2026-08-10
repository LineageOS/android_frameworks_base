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

package com.android.server.contentcapture.processing.modules.conversation.data;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.graphics.RectF;

import com.android.server.contentcapture.processing.VisualNode;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class MessageElementTest {

    @Test
    public void create_withAllFields() {
        VisualNode node = mock(VisualNode.class);
        RectF rect = new RectF(0, 0, 10, 10);
        String value = "Hello";
        int index = 2;

        MessageElement element = MessageElement.create(node, value, rect, index);

        assertThat(element.node().get()).isEqualTo(node);
        assertThat(element.value()).isEqualTo(value);
        assertThat(element.normalizedBoundingBox().get()).isEqualTo(rect);
        assertThat(element.index()).isEqualTo(index);
    }

    @Test
    public void create_withoutIndex() {
        VisualNode node = mock(VisualNode.class);
        RectF rect = new RectF(0, 0, 10, 10);
        String value = "Hello";

        MessageElement element = MessageElement.create(node, value, rect);

        assertThat(element.node().get()).isEqualTo(node);
        assertThat(element.value()).isEqualTo(value);
        assertThat(element.normalizedBoundingBox().get()).isEqualTo(rect);
        assertThat(element.index()).isEqualTo(-1);
    }

    @Test
    public void create_withOnlyValue() {
        String value = "Hello";

        MessageElement element = MessageElement.create(value);

        assertThat(element.node().isPresent()).isFalse();
        assertThat(element.value()).isEqualTo(value);
        assertThat(element.normalizedBoundingBox().isPresent()).isFalse();
        assertThat(element.index()).isEqualTo(-1);
    }

    @Test
    public void updateValue_returnsNewInstanceWithUpdatedValue() {
        MessageElement element = MessageElement.create("Hello");
        MessageElement updatedElement = element.updateValue("World");

        assertThat(updatedElement.value()).isEqualTo("World");
        assertThat(updatedElement.index()).isEqualTo(element.index());
    }

    @Test
    public void testEqualsAndHashCode() {
        MessageElement element1 = MessageElement.create("Hello");
        MessageElement element2 = MessageElement.create("Hello");
        MessageElement element3 = MessageElement.create("World");

        assertThat(element1.equals(element2)).isTrue();
        assertThat(element1.hashCode()).isEqualTo(element2.hashCode());
        assertThat(element1.equals(element3)).isFalse();
        assertThat(element1.equals(null)).isFalse();
    }

    @Test
    public void testToString() {
        MessageElement element = MessageElement.create("Hello");
        assertThat(element.toString()).contains("MessageElement");
    }
}
