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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entities;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Optional;

@RunWith(JUnit4.class)
public final class AlignedPairTest {

    @Test
    public void testOf() {
        Optional<String> left = Optional.of("left");
        Optional<String> right = Optional.of("right");
        AlignedPair<String> pair = AlignedPair.of(left, right);

        assertThat(pair.getLeft()).isEqualTo(left);
        assertThat(pair.getRight()).isEqualTo(right);
    }

    @Test
    public void testCreate() {
        String left = "left";
        String right = "right";
        AlignedPair<String> pair = AlignedPair.create(left, right);

        assertThat(pair.getLeft()).isEqualTo(Optional.of(left));
        assertThat(pair.getRight()).isEqualTo(Optional.of(right));
    }

    @Test
    public void testCreate_nullable() {
        AlignedPair<String> pair = AlignedPair.create(null, null);

        assertThat(pair.getLeft()).isEqualTo(Optional.empty());
        assertThat(pair.getRight()).isEqualTo(Optional.empty());
    }

    @Test
    public void testEmpty() {
        AlignedPair<String> pair = AlignedPair.empty();

        assertThat(pair.getLeft()).isEqualTo(Optional.empty());
        assertThat(pair.getRight()).isEqualTo(Optional.empty());
    }

    @Test
    public void testEquals() {
        AlignedPair<String> pair1 = AlignedPair.create("a", "b");
        AlignedPair<String> pair2 = AlignedPair.create("a", "b");
        AlignedPair<String> pair3 = AlignedPair.create("c", "d");
        AlignedPair<String> pair4 = AlignedPair.create("a", null);

        assertThat(pair1).isEqualTo(pair2);
        assertThat(pair1).isNotEqualTo(pair3);
        assertThat(pair1).isNotEqualTo(pair4);
        assertThat(pair1).isNotEqualTo(null);
        assertThat(pair1).isNotEqualTo("string");
    }
}
