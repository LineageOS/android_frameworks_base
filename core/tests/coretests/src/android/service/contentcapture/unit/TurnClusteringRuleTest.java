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

import android.os.Parcel;
import android.service.contentcapture.conversation.TurnClusteringRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link TurnClusteringRule}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TurnClusteringRuleTest {

    @Test
    public void testBuilder_defaultValues() {
        TurnClusteringRule rule = new TurnClusteringRule.Builder().build();

        assertThat(rule.getInitialBurstMessageThreshold())
                .isEqualTo(TurnClusteringRule.DEFAULT_FEW_MESSAGES_THRESHOLD);
        assertThat(rule.isTopToBottomOrder()).isFalse();
        assertThat(rule.isTurnAlignmentRevisionEnabled()).isFalse();
        assertThat(rule.isZeroStateTitleHeaderOnly()).isFalse();
        assertThat(rule.getAncestorDepth()).isEqualTo(0);
        assertThat(rule.isApplyRtlAdjustments()).isFalse();
        assertThat(rule.isSortingByLayoutIndexEnabled()).isFalse();
        assertThat(rule.getContentCheckStrategy())
                .isEqualTo(TurnClusteringRule.ContentCheckStrategy.MATCH_DEFAULT);
        assertThat(rule.isInputBoxStatusDetectionEnabled()).isFalse();
        assertThat(rule.getAggregationStrategies()).isEmpty();
    }

    @Test
    public void testBuilder_customValues() {
        TurnClusteringRule rule =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(10)
                        .setTopToBottomOrder(true)
                        .setTurnAlignmentRevisionEnabled(true)
                        .setZeroStateTitleHeaderOnly(true)
                        .setAncestorDepth(3)
                        .setApplyRtlAdjustments(true)
                        .setSortingByLayoutIndexEnabled(true)
                        .setContentCheckStrategy(
                                TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT)
                        .setInputBoxStatusDetectionEnabled(true)
                        .build();

        assertThat(rule.getInitialBurstMessageThreshold()).isEqualTo(10);
        assertThat(rule.isTopToBottomOrder()).isTrue();
        assertThat(rule.isTurnAlignmentRevisionEnabled()).isTrue();
        assertThat(rule.isZeroStateTitleHeaderOnly()).isTrue();
        assertThat(rule.getAncestorDepth()).isEqualTo(3);
        assertThat(rule.isApplyRtlAdjustments()).isTrue();
        assertThat(rule.isSortingByLayoutIndexEnabled()).isTrue();
        assertThat(rule.getContentCheckStrategy())
                .isEqualTo(TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT);
        assertThat(rule.isInputBoxStatusDetectionEnabled()).isTrue();
    }

    @Test
    public void testCopyBuilder() {
        TurnClusteringRule original =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(8)
                        .setTopToBottomOrder(true)
                        .setTurnAlignmentRevisionEnabled(true)
                        .setZeroStateTitleHeaderOnly(true)
                        .setAncestorDepth(2)
                        .build();

        TurnClusteringRule copy = new TurnClusteringRule.Builder(original).build();

        assertThat(copy).isEqualTo(original);
        assertThat(copy.getInitialBurstMessageThreshold()).isEqualTo(8);
        assertThat(copy.isTopToBottomOrder()).isTrue();
        assertThat(copy.isTurnAlignmentRevisionEnabled()).isTrue();
        assertThat(copy.isZeroStateTitleHeaderOnly()).isTrue();
        assertThat(copy.getAncestorDepth()).isEqualTo(2);
    }

    @Test
    public void testEqualsAndHashCode() {
        TurnClusteringRule rule1 =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(5)
                        .setTopToBottomOrder(true)
                        .build();
        TurnClusteringRule rule2 =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(5)
                        .setTopToBottomOrder(true)
                        .build();
        TurnClusteringRule ruleDifferent =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(5)
                        .setTopToBottomOrder(false)
                        .build();

        assertThat(rule1).isEqualTo(rule2);
        assertThat(rule1.hashCode()).isEqualTo(rule2.hashCode());
        assertThat(rule1).isNotEqualTo(ruleDifferent);
    }

    @Test
    public void testParcelUnparcel() {
        TurnClusteringRule original =
                new TurnClusteringRule.Builder()
                        .setInitialBurstMessageThreshold(8)
                        .setTopToBottomOrder(true)
                        .setTurnAlignmentRevisionEnabled(true)
                        .setZeroStateTitleHeaderOnly(true)
                        .setAncestorDepth(2)
                        .setApplyRtlAdjustments(true)
                        .setSortingByLayoutIndexEnabled(true)
                        .setContentCheckStrategy(
                                TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_ONLY)
                        .setInputBoxStatusDetectionEnabled(true)
                        .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TurnClusteringRule unparceled = TurnClusteringRule.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getInitialBurstMessageThreshold()).isEqualTo(8);
        assertThat(unparceled.isTopToBottomOrder()).isTrue();
        assertThat(unparceled.isTurnAlignmentRevisionEnabled()).isTrue();
        assertThat(unparceled.isZeroStateTitleHeaderOnly()).isTrue();
        assertThat(unparceled.getAncestorDepth()).isEqualTo(2);
        assertThat(unparceled.isApplyRtlAdjustments()).isTrue();
        assertThat(unparceled.isSortingByLayoutIndexEnabled()).isTrue();
        assertThat(unparceled.getContentCheckStrategy())
                .isEqualTo(TurnClusteringRule.ContentCheckStrategy.MATCH_TEXT_ONLY);
        assertThat(unparceled.isInputBoxStatusDetectionEnabled()).isTrue();
    }

    @Test
    public void testAggregationStrategy_parcelingAndEquals() {
        int stratType =
                TurnClusteringRule.AggregationStrategy
                        .AGGREGATION_STRATEGY_SIMPLE_LOWEST_COMMON_ANCESTOR;
        TurnClusteringRule.AggregationStrategy strategy =
                new TurnClusteringRule.AggregationStrategy.Builder()
                        .setStrategy(stratType)
                        .setSourceViewType(1)
                        .setAssociatedViewTypes(java.util.List.of(2, 3))
                        .build();

        assertThat(strategy.getStrategy()).isEqualTo(stratType);
        assertThat(strategy.getSourceViewType()).isEqualTo(1);
        assertThat(strategy.getAssociatedViewTypes()).containsExactly(2, 3).inOrder();
        assertThat(strategy.describeContents()).isEqualTo(0);

        Parcel parcel = Parcel.obtain();
        strategy.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TurnClusteringRule.AggregationStrategy unparceled =
                TurnClusteringRule.AggregationStrategy.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(strategy);
        assertThat(unparceled.hashCode()).isEqualTo(strategy.hashCode());

        TurnClusteringRule.AggregationStrategy[] array =
                TurnClusteringRule.AggregationStrategy.CREATOR.newArray(3);
        assertThat(array.length).isEqualTo(3);
    }
}
