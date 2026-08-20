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

package android.service.contentcapture.unit;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.TurnClusteringRule;


import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class AggregationStrategyTest {

    @Test
    public void builder_setKeys_null_throwsNPE() {
        TurnClusteringRule.AggregationStrategy.Builder builder =
                new TurnClusteringRule.AggregationStrategy.Builder();
        assertThrows(NullPointerException.class, () -> builder.setAssociatedViewTypes(null));
    }

    @Test
    public void build_defaultFields_success() {
        TurnClusteringRule.AggregationStrategy strategy =
                new TurnClusteringRule.AggregationStrategy.Builder().build();

        assertThat(strategy.getStrategy()).isEqualTo(0);
        assertThat(strategy.getSourceViewType()).isEqualTo(0);
        assertThat(strategy.getAssociatedViewTypes()).isEmpty();
    }

    @Test
    public void build_validRequiredFields_success() {
        int type = 1;
        int source = 1;

        TurnClusteringRule.AggregationStrategy strategy =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type)
                        .setSourceViewType(source)
                        .build();

        assertThat(strategy.getStrategy()).isEqualTo(type);
        assertThat(strategy.getSourceViewType()).isEqualTo(source);
        assertThat(strategy.getAssociatedViewTypes()).isEmpty(); // Default
    }

    @Test
    public void build_allFields_success() {
        int type = 2;
        int source = 2;
        List<Integer> keys = Arrays.asList(4, 5);

        TurnClusteringRule.AggregationStrategy strategy =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type)
                        .setSourceViewType(source)
                        .setAssociatedViewTypes(keys)
                        .build();

        assertThat(strategy.getStrategy()).isEqualTo(type);
        assertThat(strategy.getSourceViewType()).isEqualTo(source);
        assertThat(strategy.getAssociatedViewTypes()).containsExactlyElementsIn(keys);
    }

    @Test
    public void testEquals() {
        int type1 = 1;
        int source1 = 3;
        List<Integer> keys1 = Collections.singletonList(4);

        TurnClusteringRule.AggregationStrategy base =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();
        TurnClusteringRule.AggregationStrategy same =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
    }

    @Test
    public void testParceling() {
        int type1 = 1;
        int source1 = 3;
        List<Integer> keys1 = Collections.singletonList(4);

        TurnClusteringRule.AggregationStrategy original =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();

        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        TurnClusteringRule.AggregationStrategy cloned =
                TurnClusteringRule.AggregationStrategy.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        int type1 = 1;
        int source1 = 3;
        List<Integer> keys1 = Collections.singletonList(4);

        TurnClusteringRule.AggregationStrategy original =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();
        TurnClusteringRule.AggregationStrategy same =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();

        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        int type1 = 1;
        int source1 = 3;
        List<Integer> keys1 = Collections.singletonList(4);

        TurnClusteringRule.AggregationStrategy original =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(type1)
                        .setSourceViewType(source1)
                        .setAssociatedViewTypes(keys1)
                        .build();

        assertThat(original.toString()).contains("AggregationStrategy");
    }
}
