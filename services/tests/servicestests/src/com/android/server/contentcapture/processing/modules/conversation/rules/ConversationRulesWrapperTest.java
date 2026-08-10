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

package com.android.server.contentcapture.processing.modules.conversation.rules;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;

import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

@RunWith(JUnit4.class)
public final class ConversationRulesWrapperTest {

    private static final String PKG_1 = "com.example.app1";
    private static final String PKG_2 = "com.example.app2";
    private static final String ACTIVITY_1A = "com.example.app1.ActivityA";
    private static final String ACTIVITY_1B = "com.example.app1.ActivityB";
    private static final String ACTIVITY_2A = "com.example.app2.ActivityA";
    private static final String ACTIVITY_2B = "com.example.app2.ActivityB";

    private Context mMockContext;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
    }

    // Helper to create ActivityMappingStrategy
    private ActivityMappingStrategy createActivityRule(List<String> activities) {
        return new ActivityMappingStrategy(activities, 1);
    }

    // Helper to create RuleSet
    private ConversationRule createRuleSet(
            String packageName, List<ActivityMappingStrategy> activityRules) {
        return new ConversationRule.Builder()
                .setAppScope(new AppScope(packageName != null ? packageName : ""))
                .setScreenRule(new ScreenRule(activityRules))
                .build();
    }

    @Test
    public void constructor_withNullInput_initializesEmpty() {
        ConversationRulesWrapper reader = new ConversationRulesWrapper(null, mMockContext);
        assertThat(reader.getRuleSets()).isEmpty();
        assertThat(reader.getSupportedPackages()).isEmpty();
    }

    @Test
    public void constructor_withEmptyInput_initializesEmpty() {
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.emptyList(), mMockContext);
        assertThat(reader.getRuleSets()).isEmpty();
        assertThat(reader.getSupportedPackages()).isEmpty();
    }

    @Test
    public void constructor_withValidInput_initializesCorrectly() {
        ActivityMappingStrategy rule1 =
                createActivityRule(Arrays.asList(ACTIVITY_1A, ACTIVITY_1B));
        ConversationRule ruleSet1 = createRuleSet(PKG_1, Collections.singletonList(rule1));

        ActivityMappingStrategy rule2 =
                createActivityRule(Collections.singletonList(ACTIVITY_2A));
        ConversationRule ruleSet2 = createRuleSet(PKG_2, Collections.singletonList(rule2));

        List<ConversationRule> initialRuleSets = Arrays.asList(ruleSet1, ruleSet2);
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(initialRuleSets, mMockContext);

        assertThat(reader.getRuleSets()).containsExactlyElementsIn(initialRuleSets);
        assertThat(reader.getSupportedPackages()).containsExactly(PKG_1, PKG_2);
    }

    @Test
    public void constructor_ignoresRuleSetWithNullPackageName() {
        ConversationRule validRuleSet =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRule nullPkgRuleSet =
                new ConversationRule.Builder().setAppScope(new AppScope("")).build();

        List<ConversationRule> initialRuleSets = Arrays.asList(validRuleSet, nullPkgRuleSet);
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(initialRuleSets, mMockContext);

        assertThat(reader.getRuleSets()).containsExactlyElementsIn(initialRuleSets);
        assertThat(reader.getSupportedPackages()).containsExactly(PKG_1);
    }

    @Test
    public void constructor_ignoresRuleSetWithEmptyPackageName() {
        ConversationRule validRuleSet =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRule emptyPkgRuleSet =
                new ConversationRule.Builder().setAppScope(new AppScope("")).build();

        List<ConversationRule> initialRuleSets = Arrays.asList(validRuleSet, emptyPkgRuleSet);
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(initialRuleSets, mMockContext);

        assertThat(reader.getRuleSets()).containsExactlyElementsIn(initialRuleSets);
        assertThat(reader.getSupportedPackages()).containsExactly(PKG_1);
    }

    @Test
    public void constructor_handlesActivityRuleWithEmptyActivities() {
        ActivityMappingStrategy ruleWithEmptyActivities =
                new ActivityMappingStrategy(Collections.emptyList(), 1);
        ConversationRule ruleSet =
                createRuleSet(PKG_1, Collections.singletonList(ruleWithEmptyActivities));

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet), mMockContext);
        assertThat(reader.getSupportedPackages()).containsExactly(PKG_1);
        assertThat(reader.getMatchedRuleSet(PKG_1, "SomeActivity")).isNull();
    }

    @Test
    public void getRuleSets_returnsUnmodifiableList() {
        ActivityMappingStrategy rule1 =
                createActivityRule(Arrays.asList(ACTIVITY_1A, ACTIVITY_1B));
        ConversationRule ruleSet1 = createRuleSet(PKG_1, Collections.singletonList(rule1));
        List<ConversationRule> initialRuleSets = new ArrayList<>();
        initialRuleSets.add(ruleSet1);

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(initialRuleSets, mMockContext);
        List<ConversationRule> retrievedRuleSets = reader.getRuleSets();
        assertThat(retrievedRuleSets).containsExactly(ruleSet1);

        try {
            retrievedRuleSets.add(createRuleSet(PKG_2, Collections.emptyList()));
            throw new AssertionError("getRuleSets should return an unmodifiable list");
        } catch (UnsupportedOperationException expected) {
            // Expected
        }
    }

    @Test
    public void getPackages_returnsUnmodifiableSet() {
        ConversationRule ruleSet1 =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet1), mMockContext);

        Set<String> packages = reader.getSupportedPackages();
        assertThat(packages).containsExactly(PKG_1);

        try {
            packages.add(PKG_2);
            throw new AssertionError("getPackages should return an unmodifiable set");
        } catch (UnsupportedOperationException expected) {
            // Expected
        }
    }

    @Test
    public void getMatchedRuleSet_nullPackage_returnsEmpty() {
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.emptyList(), mMockContext);
        assertThat(reader.getMatchedRuleSet(null, ACTIVITY_1A)).isNull();
    }

    @Test
    public void getMatchedRuleSet_emptyPackage_returnsEmpty() {
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.emptyList(), mMockContext);
        assertThat(reader.getMatchedRuleSet("", ACTIVITY_1A)).isNull();
    }

    @Test
    public void getMatchedRuleSet_nullActivity_returnsEmpty() {
        ConversationRule ruleSet1 =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet1), mMockContext);
        assertThat(reader.getMatchedRuleSet(PKG_1, null)).isNull();
    }

    @Test
    public void getMatchedRuleSet_emptyActivity_returnsEmpty() {
        ConversationRule ruleSet1 =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet1), mMockContext);
        assertThat(reader.getMatchedRuleSet(PKG_1, "")).isNull();
    }

    @Test
    public void getMatchedRuleSet_packageNotFound_returnsEmpty() {
        ConversationRule ruleSet1 =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet1), mMockContext);
        assertThat(reader.getMatchedRuleSet("com.other.package", ACTIVITY_1A)).isNull();
    }

    @Test
    public void getMatchedRuleSet_activityNotFoundInPackage_returnsEmpty() {
        ConversationRule ruleSet1 =
                createRuleSet(
                        PKG_1,
                        Collections.singletonList(
                                createActivityRule(Collections.singletonList(ACTIVITY_1A))));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet1), mMockContext);
        assertThat(reader.getMatchedRuleSet(PKG_1, "com.example.app1.OtherActivity")).isNull();
    }

    @Test
    public void getMatchedRuleSet_singleRuleSet_matchFound() {
        ActivityMappingStrategy activityRule =
                createActivityRule(Arrays.asList(ACTIVITY_1A, ACTIVITY_1B));
        ConversationRule ruleSet = createRuleSet(PKG_1, Collections.singletonList(activityRule));
        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Collections.singletonList(ruleSet), mMockContext);

        ConversationRule matchedA = reader.getMatchedRuleSet(PKG_1, ACTIVITY_1A);
        assertThat(matchedA).isNotNull();
        assertThat(matchedA).isSameInstanceAs(ruleSet);

        ConversationRule matchedB = reader.getMatchedRuleSet(PKG_1, ACTIVITY_1B);
        assertThat(matchedB).isNotNull();
        assertThat(matchedB).isSameInstanceAs(ruleSet);
    }

    @Test
    public void getMatchedRuleSet_multipleRuleSetsAndActivities_variousMatches() {
        // RuleSet 1
        ActivityMappingStrategy pkg1_ar1 =
                createActivityRule(Collections.singletonList(ACTIVITY_1A));
        ActivityMappingStrategy pkg1_ar2 =
                createActivityRule(Collections.singletonList(ACTIVITY_1B));
        ConversationRule ruleSet1 = createRuleSet(PKG_1, Arrays.asList(pkg1_ar1, pkg1_ar2));

        // RuleSet 2
        ActivityMappingStrategy pkg2_ar1 =
                createActivityRule(Arrays.asList(ACTIVITY_2A, ACTIVITY_2B));
        ConversationRule ruleSet2 = createRuleSet(PKG_2, Collections.singletonList(pkg2_ar1));

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(Arrays.asList(ruleSet1, ruleSet2), mMockContext);

        // Matches for PKG_1
        ConversationRule matched1A = reader.getMatchedRuleSet(PKG_1, ACTIVITY_1A);
        assertThat(matched1A).isNotNull();
        assertThat(matched1A).isSameInstanceAs(ruleSet1);

        ConversationRule matched1B = reader.getMatchedRuleSet(PKG_1, ACTIVITY_1B);
        assertThat(matched1B).isNotNull();
        assertThat(matched1B).isSameInstanceAs(ruleSet1);

        // Matches for PKG_2
        ConversationRule matched2A = reader.getMatchedRuleSet(PKG_2, ACTIVITY_2A);
        assertThat(matched2A).isNotNull();
        assertThat(matched2A).isSameInstanceAs(ruleSet2);

        ConversationRule matched2B = reader.getMatchedRuleSet(PKG_2, ACTIVITY_2B);
        assertThat(matched2B).isNotNull();
        assertThat(matched2B).isSameInstanceAs(ruleSet2);

        // Non-matches
        assertThat(reader.getMatchedRuleSet(PKG_1, ACTIVITY_2A)).isNull();
        assertThat(reader.getMatchedRuleSet(PKG_2, ACTIVITY_1A)).isNull();
        assertThat(reader.getMatchedRuleSet(PKG_1, "NonExistentActivity")).isNull();
    }

    @Test
    public void constructor_sdkVersionBounds_filtersUnmatchedRules() {
        // Rule with max SDK level lower than current SDK
        ConversationRule ruleMaxSdkLow = new ConversationRule.Builder()
                .setAppScope(new AppScope(
                        PKG_1, AppScope.VERSION_CODE_UNSET, AppScope.VERSION_CODE_UNSET, 0, 1))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(List.of(ruleMaxSdkLow), mMockContext);
        assertThat(reader.getSupportedPackages()).doesNotContain(PKG_1);
    }

    @Test
    public void constructor_duplicatePackageRules_overwritesFirstRule() {
        ActivityMappingStrategy rule1 = createActivityRule(List.of(ACTIVITY_1A));
        ConversationRule ruleSet1 = createRuleSet(PKG_1, List.of(rule1));

        ActivityMappingStrategy rule2 = createActivityRule(List.of(ACTIVITY_1B));
        ConversationRule ruleSet2 = createRuleSet(PKG_1, List.of(rule2));

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(List.of(ruleSet1, ruleSet2), mMockContext);
        assertThat(reader.getSupportedPackages()).containsExactly(PKG_1);
        assertThat(reader.getMatchedRuleSet(PKG_1, ACTIVITY_1B)).isSameInstanceAs(ruleSet2);
    }

    @Test
    public void constructor_sdkVersionBounds_minSdkTooHigh_filtersRule() {
        ConversationRule ruleMinSdkHigh = new ConversationRule.Builder()
                .setAppScope(new AppScope(
                        PKG_1, AppScope.VERSION_CODE_UNSET,
                        AppScope.VERSION_CODE_UNSET, Integer.MAX_VALUE, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(List.of(ruleMinSdkHigh), mMockContext);
        assertThat(reader.getSupportedPackages()).doesNotContain(PKG_1);
    }

    @Test
    public void constructor_packageVersionBounds_minVersionCode_filtersOrMatches()
            throws Exception {
        PackageManager mockPm = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mockPm);

        PackageInfo pi = new PackageInfo();
        pi.setLongVersionCode(10L);
        when(mockPm.getPackageInfo(eq(PKG_1), anyInt())).thenReturn(pi);

        // Rule requiring minVersion 20 (higher than installed 10) -> filtered
        ConversationRule ruleHighMin = new ConversationRule.Builder()
                .setAppScope(new AppScope(PKG_1, 20L, AppScope.VERSION_CODE_UNSET, 0, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader1 =
                new ConversationRulesWrapper(List.of(ruleHighMin), mMockContext);
        assertThat(reader1.getSupportedPackages()).doesNotContain(PKG_1);

        // Rule requiring minVersion 5 (lower than installed 10) -> matched
        ConversationRule ruleValidMin = new ConversationRule.Builder()
                .setAppScope(new AppScope(PKG_1, 5L, AppScope.VERSION_CODE_UNSET, 0, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader2 =
                new ConversationRulesWrapper(List.of(ruleValidMin), mMockContext);
        assertThat(reader2.getSupportedPackages()).containsExactly(PKG_1);
    }

    @Test
    public void constructor_packageVersionBounds_maxVersionCode_filtersOrMatches()
            throws Exception {
        PackageManager mockPm = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mockPm);

        PackageInfo pi = new PackageInfo();
        pi.setLongVersionCode(100L);
        when(mockPm.getPackageInfo(eq(PKG_1), anyInt())).thenReturn(pi);

        // Rule specifying maxVersion 50 (lower than installed 100) -> filtered
        ConversationRule ruleLowMax = new ConversationRule.Builder()
                .setAppScope(new AppScope(PKG_1, AppScope.VERSION_CODE_UNSET, 50L, 0, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader1 =
                new ConversationRulesWrapper(List.of(ruleLowMax), mMockContext);
        assertThat(reader1.getSupportedPackages()).doesNotContain(PKG_1);

        // Rule specifying maxVersion 200 (higher than installed 100) -> matched
        ConversationRule ruleValidMax = new ConversationRule.Builder()
                .setAppScope(new AppScope(PKG_1, AppScope.VERSION_CODE_UNSET, 200L, 0, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader2 =
                new ConversationRulesWrapper(List.of(ruleValidMax), mMockContext);
        assertThat(reader2.getSupportedPackages()).containsExactly(PKG_1);
    }

    @Test
    public void constructor_packageVersionBounds_packageNotFound_filtersRule()
            throws Exception {
        PackageManager mockPm = mock(PackageManager.class);
        when(mMockContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.getPackageInfo(eq(PKG_1), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        ConversationRule ruleWithBounds = new ConversationRule.Builder()
                .setAppScope(new AppScope(PKG_1, 1L, 100L, 0, 0))
                .setScreenRule(new ScreenRule(List.of(createActivityRule(List.of(ACTIVITY_1A)))))
                .build();

        ConversationRulesWrapper reader =
                new ConversationRulesWrapper(List.of(ruleWithBounds), mMockContext);
        assertThat(reader.getSupportedPackages()).doesNotContain(PKG_1);
    }
}
