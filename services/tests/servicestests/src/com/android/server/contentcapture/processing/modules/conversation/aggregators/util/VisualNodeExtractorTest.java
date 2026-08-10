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

import android.platform.test.annotations.AppModeFull;

import com.android.server.contentcapture.processing.VisualNode;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Optional;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class VisualNodeExtractorTest {

    @Test
    public void text_nullNode_returnsEmptyOptional() {
        Optional<String> text = VisualNodeExtractor.text(null);
        assertThat(text.isPresent()).isFalse();
    }

    @Test
    public void textOrContentDescription_nullNode_returnsEmptyOptional() {
        Optional<String> result = VisualNodeExtractor.textOrContentDescription(null);
        assertThat(result.isPresent()).isFalse();
    }

    @Test
    public void contentDescription_nullNode_returnsEmptyOptional() {
        Optional<CharSequence> desc = VisualNodeExtractor.contentDescription(null);
        assertThat(desc.isPresent()).isFalse();
    }

    @Test
    public void className_nullNode_returnsEmptyOptional() {
        Optional<String> className = VisualNodeExtractor.className((VisualNode) null);
        assertThat(className.isPresent()).isFalse();
    }

    @Test
    public void resourceId_nullNode_returnsEmptyOptional() {
        Optional<String> resId = VisualNodeExtractor.resourceId(null);
        assertThat(resId.isPresent()).isFalse();
    }
}
