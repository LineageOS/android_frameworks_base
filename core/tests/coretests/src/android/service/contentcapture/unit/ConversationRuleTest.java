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

import android.os.Parcel;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.ContentCaptureProcessingRule;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.NodeExtraMetadataSpec;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.TextRule.TitleModifier;
import android.service.contentcapture.conversation.TurnClusteringRule;
import android.service.contentcapture.conversation.TurnClusteringRule.AggregationStrategy;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class ConversationRuleTest {

    // Helper to create a minimal ActivityMappingStrategy
    private ActivityMappingStrategy createDummyActivityMappingStrategy() {
        return new ActivityMappingStrategy(
                Collections.singletonList("dummyActivity"), Collections.emptyList(), 0);
    }

    // Helper to create a minimal AggregationStrategy
    private AggregationStrategy createDummyAggregationStrategy() {
        return new AggregationStrategy.Builder().setStrategy(0).setSourceViewType(0).build();
    }

    @Test
    public void build_defaultValues() {
        ConversationRule ruleSet = new ConversationRule.Builder().build();
        assertThat(ruleSet.getScreenRule().getActivityMappingStrategies()).isEmpty();
        assertThat(ruleSet.getAppScope().getPackageName()).isEmpty();
        assertThat(ruleSet.getAppScope().getMinPackageVersionCode()).isEqualTo(-1L);
        assertThat(ruleSet.getAppScope().getMaxPackageVersionCode()).isEqualTo(-1L);
        assertThat(ruleSet.getAppScope().getMinSdkVersion()).isEqualTo(0);
        assertThat(ruleSet.getTurnClusteringRule().getAggregationStrategies()).isEmpty();
        assertThat(ruleSet.getNodeExtraMetadataSpec().getExitLocusId()).isNull();
        assertThat(ruleSet.getTurnClusteringRule().isTurnAlignmentRevisionEnabled()).isFalse();
        assertThat(ruleSet.getTurnClusteringRule().isZeroStateTitleHeaderOnly()).isFalse();
        assertThat(ruleSet.getTextRule().getTitleModifier()).isNull();
        assertThat(ruleSet.getTextRule().getQuotedSelfContactName()).isNull();
        assertThat(ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey()).isNull();
        assertThat(ruleSet.getTextRule().getSelfRepresentation()).isNull();
        assertThat(ruleSet.getTurnClusteringRule().isTopToBottomOrder()).isFalse();
        assertThat(ruleSet.getTextRule().getDeletionPrefixes()).isEmpty();
        assertThat(ruleSet.getTurnClusteringRule().getAncestorDepth()).isEqualTo(0);
        assertThat(ruleSet.getTurnClusteringRule().isApplyRtlAdjustments()).isFalse();
        assertThat(ruleSet.getTurnClusteringRule().isSortingByLayoutIndexEnabled()).isFalse();
        assertThat(ruleSet.getTurnClusteringRule().getContentCheckStrategy())
                .isEqualTo(TurnClusteringRule.ContentCheckStrategy.MATCH_DEFAULT);
        assertThat(ruleSet.getTurnClusteringRule().getInitialBurstMessageThreshold())
                .isEqualTo(TurnClusteringRule.DEFAULT_FEW_MESSAGES_THRESHOLD);
    }

    @Test
    public void build_allFields_success() {
        List<ActivityMappingStrategy> activityMappingStrategies =
                Collections.singletonList(createDummyActivityMappingStrategy());
        String packageName = "com.example";
        List<AggregationStrategy> strategies =
                Collections.singletonList(createDummyAggregationStrategy());
        TextRule.TitleModifier titleModifier = new TextRule.TitleModifier(Collections.emptyList());
        List<String> deletionTexts = Collections.singletonList("Deleted");

        AppScope appScope = new AppScope(packageName, 1, 10, 30, Integer.MAX_VALUE);
        ScreenRule screenRule =
                new ScreenRule.Builder()
                        .setActivityMappingStrategies(activityMappingStrategies)
                        .build();
        TextRule textRule =
                new TextRule.Builder()
                        .setTitleModifier(titleModifier)
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(deletionTexts)
                        .build();
        TurnClusteringRule turnClusteringRule =
                new TurnClusteringRule.Builder()
                        .setAggregationStrategies(strategies)
                        .setTurnAlignmentRevisionEnabled(true)
                        .setZeroStateTitleHeaderOnly(true)
                        .setTopToBottomOrder(true)
                        .setAncestorDepth(2)
                        .setApplyRtlAdjustments(true)
                        .setSortingByLayoutIndexEnabled(true)
                        .setContentCheckStrategy(
                                TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT)
                        .setInitialBurstMessageThreshold(5)
                        .build();
        NodeExtraMetadataSpec spec =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("exit123")
                        .setResourceIdExtrasKey("extra_key")
                        .build();

        ConversationRule ruleSet =
                new ConversationRule.Builder()
                        .setAppScope(appScope)
                        .setScreenRule(screenRule)
                        .setTextRule(textRule)
                        .setTurnClusteringRule(turnClusteringRule)
                        .setNodeExtraMetadataSpec(spec)
                        .build();

        assertThat(ruleSet.getScreenRule().getActivityMappingStrategies())
                .containsExactlyElementsIn(activityMappingStrategies);
        assertThat(ruleSet.getAppScope().getPackageName()).isEqualTo(packageName);
        assertThat(ruleSet.getAppScope().getMinPackageVersionCode()).isEqualTo(1);
        assertThat(ruleSet.getAppScope().getMaxPackageVersionCode()).isEqualTo(10);
        assertThat(ruleSet.getAppScope().getMinSdkVersion()).isEqualTo(30);
        assertThat(ruleSet.getTurnClusteringRule().getAggregationStrategies())
                .containsExactlyElementsIn(strategies);
        assertThat(ruleSet.getNodeExtraMetadataSpec().getExitLocusId()).isEqualTo("exit123");
        assertThat(ruleSet.getTurnClusteringRule().isTurnAlignmentRevisionEnabled()).isTrue();
        assertThat(ruleSet.getTurnClusteringRule().isZeroStateTitleHeaderOnly()).isTrue();
        assertThat(ruleSet.getTextRule().getTitleModifier()).isEqualTo(titleModifier);
        assertThat(ruleSet.getTextRule().getQuotedSelfContactName()).isEqualTo("You");
        assertThat(ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey())
                .isEqualTo("extra_key");
        assertThat(ruleSet.getTextRule().getSelfRepresentation()).isEqualTo("Me");
        assertThat(ruleSet.getTurnClusteringRule().isTopToBottomOrder()).isTrue();
        assertThat(ruleSet.getTextRule().getDeletionPrefixes())
                .containsExactlyElementsIn(deletionTexts);
        assertThat(ruleSet.getTurnClusteringRule().getAncestorDepth()).isEqualTo(2);
        assertThat(ruleSet.getTurnClusteringRule().isApplyRtlAdjustments()).isTrue();
        assertThat(ruleSet.getTurnClusteringRule().isSortingByLayoutIndexEnabled()).isTrue();
        assertThat(ruleSet.getTurnClusteringRule().getContentCheckStrategy())
                .isEqualTo(TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT);
        assertThat(ruleSet.getTurnClusteringRule().getInitialBurstMessageThreshold()).isEqualTo(5);
    }

    @Test
    public void ruleSet_extendsContentCaptureProcessingRule() {
        ConversationRule ruleSet = new ConversationRule.Builder().build();
        assertThat(ruleSet).isInstanceOf(ContentCaptureProcessingRule.class);
    }

    @Test
    public void testParceling() {
        List<ActivityMappingStrategy> activityRules =
                Collections.singletonList(createDummyActivityMappingStrategy());
        String packageName = "com.example";
        List<AggregationStrategy> strategies =
                Collections.singletonList(createDummyAggregationStrategy());
        TitleModifier titleModifier = new TitleModifier(List.of("suffix1"));
        List<String> deletionTexts = Collections.singletonList("Deleted");

        AppScope appScope = new AppScope(packageName, 1, 10, 30, Integer.MAX_VALUE);
        ScreenRule screenRule =
                new ScreenRule.Builder().setActivityMappingStrategies(activityRules).build();
        TextRule textRule =
                new TextRule.Builder()
                        .setTitleModifier(titleModifier)
                        .setQuotedSelfContactName("You")
                        .setSelfRepresentation("Me")
                        .setDeletionPrefixes(deletionTexts)
                        .build();
        TurnClusteringRule turnClusteringRule =
                new TurnClusteringRule.Builder()
                        .setAggregationStrategies(strategies)
                        .setTurnAlignmentRevisionEnabled(true)
                        .setZeroStateTitleHeaderOnly(true)
                        .setTopToBottomOrder(true)
                        .setAncestorDepth(2)
                        .setApplyRtlAdjustments(true)
                        .setSortingByLayoutIndexEnabled(true)
                        .setContentCheckStrategy(
                                TurnClusteringRule.ContentCheckStrategy.MATCH_EXACT)
                        .setInitialBurstMessageThreshold(5)
                        .build();
        NodeExtraMetadataSpec spec =
                new NodeExtraMetadataSpec.Builder()
                        .setExitLocusId("exit123")
                        .setResourceIdExtrasKey("extra_key")
                        .build();

        ConversationRule original =
                new ConversationRule.Builder()
                        .setAppScope(appScope)
                        .setScreenRule(screenRule)
                        .setTextRule(textRule)
                        .setTurnClusteringRule(turnClusteringRule)
                        .setNodeExtraMetadataSpec(spec)
                        .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ContentCaptureProcessingRule unparceledGeneric =
                ContentCaptureProcessingRule.CREATOR.createFromParcel(parcel);
        assertThat(unparceledGeneric).isInstanceOf(ConversationRule.class);

        ConversationRule unparceled = (ConversationRule) unparceledGeneric;

        assertThat(unparceled.getScreenRule().getActivityMappingStrategies())
                .isEqualTo(original.getScreenRule().getActivityMappingStrategies());
        assertThat(unparceled.getAppScope().getPackageName())
                .isEqualTo(original.getAppScope().getPackageName());
        assertThat(unparceled.getAppScope().getMinPackageVersionCode())
                .isEqualTo(original.getAppScope().getMinPackageVersionCode());
        assertThat(unparceled.getAppScope().getMaxPackageVersionCode())
                .isEqualTo(original.getAppScope().getMaxPackageVersionCode());
        assertThat(unparceled.getAppScope().getMinSdkVersion())
                .isEqualTo(original.getAppScope().getMinSdkVersion());
        assertThat(unparceled.getTurnClusteringRule().getAggregationStrategies())
                .isEqualTo(original.getTurnClusteringRule().getAggregationStrategies());
        assertThat(unparceled.getNodeExtraMetadataSpec().getExitLocusId())
                .isEqualTo(original.getNodeExtraMetadataSpec().getExitLocusId());
        assertThat(unparceled.getTurnClusteringRule().isTurnAlignmentRevisionEnabled())
                .isEqualTo(original.getTurnClusteringRule().isTurnAlignmentRevisionEnabled());
        assertThat(unparceled.getTurnClusteringRule().isZeroStateTitleHeaderOnly())
                .isEqualTo(original.getTurnClusteringRule().isZeroStateTitleHeaderOnly());
        assertThat(unparceled.getTextRule().getTitleModifier())
                .isEqualTo(original.getTextRule().getTitleModifier());
        assertThat(unparceled.getTextRule().getQuotedSelfContactName())
                .isEqualTo(original.getTextRule().getQuotedSelfContactName());
        assertThat(unparceled.getNodeExtraMetadataSpec().getResourceIdExtrasKey())
                .isEqualTo(original.getNodeExtraMetadataSpec().getResourceIdExtrasKey());
        assertThat(unparceled.getTextRule().getSelfRepresentation())
                .isEqualTo(original.getTextRule().getSelfRepresentation());
        assertThat(unparceled.getTurnClusteringRule().isTopToBottomOrder())
                .isEqualTo(original.getTurnClusteringRule().isTopToBottomOrder());
        assertThat(unparceled.getTextRule().getDeletionPrefixes())
                .isEqualTo(original.getTextRule().getDeletionPrefixes());
        assertThat(unparceled.getTurnClusteringRule().getAncestorDepth())
                .isEqualTo(original.getTurnClusteringRule().getAncestorDepth());
        assertThat(unparceled.getTurnClusteringRule().isApplyRtlAdjustments())
                .isEqualTo(original.getTurnClusteringRule().isApplyRtlAdjustments());
        assertThat(unparceled.getTurnClusteringRule().isSortingByLayoutIndexEnabled())
                .isEqualTo(original.getTurnClusteringRule().isSortingByLayoutIndexEnabled());
        assertThat(unparceled.getTurnClusteringRule().getContentCheckStrategy())
                .isEqualTo(original.getTurnClusteringRule().getContentCheckStrategy());

        assertThat(unparceled.getTurnClusteringRule().getInitialBurstMessageThreshold())
                .isEqualTo(original.getTurnClusteringRule().getInitialBurstMessageThreshold());

        assertThat(unparceled).isEqualTo(original);

        assertThrows(
                UnsupportedOperationException.class,
                () ->
                        unparceled
                                .getScreenRule()
                                .getActivityMappingStrategies()
                                .add(createDummyActivityMappingStrategy()));
        assertThrows(
                UnsupportedOperationException.class,
                () ->
                        unparceled
                                .getTurnClusteringRule()
                                .getAggregationStrategies()
                                .add(createDummyAggregationStrategy()));
        assertThrows(
                UnsupportedOperationException.class,
                () -> unparceled.getTextRule().getDeletionPrefixes().add("newText"));

        parcel.recycle();
    }

    @Test
    public void testDirectCreatorMethods() {
        ConversationRule rule = new ConversationRule.Builder().build();
        Parcel parcel = Parcel.obtain();
        rule.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ConversationRule unparceled = ConversationRule.CREATOR.createFromParcel(parcel);
        assertThat(unparceled).isEqualTo(rule);
        assertThat(rule.describeContents()).isEqualTo(0);

        ConversationRule[] array = ConversationRule.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
        parcel.recycle();
    }
}
