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

package com.android.server.dataleakprevention.policymatcher;

import static com.google.common.truth.Truth.assertThat;

import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.PortableStorageMatcher;
import android.app.admin.dataleakprevention.SharedStorageMatcher;
import android.app.admin.dataleakprevention.StorageDestinationMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class FastRuleTest {

    private static final String TEST_RULE_ID = "test_rule";
    private static final EnforcementAction DUMMY_ACTION =
            new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ true);

    @Test
    public void testMatches_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatches_specificSource_matchesOnlyThatSource() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        assertThat(
                        rule.matches(
                                "com.wrong.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_specificDestination_matchesOnlyThatDestination() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.wrong.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_specificUserAffiliatedState_matchesOnlyThatState() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        new AppMatcher(Collections.emptyList())))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_multipleUserAffiliatedState_matchesAnyOfThoseState() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {
                                            DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                            DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                        },
                                        new AppMatcher(Collections.emptyList())))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_specificActionType_matchesOnlyThatAction() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction
                                                                .ACTION_TYPE_SCREEN_CAPTURE))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_allConstraintsProvided_matchesOnlyExactIntersection() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Wrong Source
        assertThat(
                        rule.matches(
                                "com.wrong.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Dest Pkg
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.wrong.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Dest Level
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Action
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatchesWithExplicitDestination_wildcardDest_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithExplicitDestination(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_wildcardDest_returnsTrue() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesWithExplicitDestination_specificDest_matchesSpecificDest() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithExplicitDestination(
                                "com.any.source",
                                "com.org.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesWithExplicitDestination_specificDest_doesNotMatchWrongDest() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithExplicitDestination(
                                "com.any.source",
                                "com.wrong.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesSourceAndActionType_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesSourceAndActionType_specificSource_matchesOnlyThatSource() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.org.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.wrong.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesSourceAndActionType_specificAction_matchesOnlyThatAction() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction
                                                                .ACTION_TYPE_SCREEN_CAPTURE))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isTrue();
        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesSourceAndActionType_ignoresDestination() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // MatchesSourceAndActionType should return true regardless of destination constraints
        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesDestination_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isTrue();
    }

    @Test
    public void testMatchesDestination_specificDestination_matchesOnlyThatDestination() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesAppDestination(
                                "com.org.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isTrue();
        assertThat(
                        rule.matchesAppDestination(
                                "com.wrong.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isFalse();
    }

    @Test
    public void testMatchesDestination_specificUserAffiliatedState_matchesOnlyThatState() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                                        new AppMatcher(Collections.emptyList())))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_SELF))
                .isTrue();
        assertThat(
                        rule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isFalse();
    }

    @Test
    public void testMatchesDestination_ignoresSourceAndAction() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // MatchesDestination should return true regardless of source and action constraints
        assertThat(
                        rule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_SELF))
                .isTrue();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_sharedStorage_matchesState() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(
                                        new SharedStorageMatcher(
                                                new int[] {
                                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                                })))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Mismatched user affiliated state
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_portableStorage_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(new PortableStorageMatcher()))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_portableStorage_matches() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(new PortableStorageMatcher()))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_sharedStorage_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(
                                        new SharedStorageMatcher(
                                                new int[] {
                                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                                })))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_appDestination_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_appDestination_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new AppDestinationMatcher(
                                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER},
                                        new AppMatcher(Arrays.asList("com.org.dest"))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_sourceOrActionMismatch_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(
                                        new SharedStorageMatcher(
                                                new int[] {
                                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                                })))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // Matching all criteria
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.org.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Mismatched source
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.wrong.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Mismatched action
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.org.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_sourceOrActionMismatch_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(new PortableStorageMatcher()))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // Matching all criteria
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.org.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Mismatched source
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.wrong.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Mismatched action
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.org.source", TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_anyDestination_matchesSharedStorage() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.any.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_anyDestination_matchesPortableStorage() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesWithSharedStorageDestination_anyDest_mismatch_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // Matching source and action
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.org.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Mismatched source
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.wrong.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Mismatched action
        assertThat(
                        rule.matchesWithSharedStorageDestination(
                                "com.org.source",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatchesWithPortableStorageDestination_anyDest_mismatch_returnsFalse() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setSourceMatcher(
                                new AppSourceMatcher(
                                        new AppMatcher(Arrays.asList("com.org.source"))))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new TransferAction(
                                                        TransferAction.ACTION_TYPE_DATA_TRANSFER))))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        // Matching source and action
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.org.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Mismatched source
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.wrong.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Mismatched action
        assertThat(
                        rule.matchesWithPortableStorageDestination(
                                "com.org.source", TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatches_storageDestination_returnsFalse() {
        DataLeakPreventionRule sharedStorageRule =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(
                                        new SharedStorageMatcher(
                                                new int[] {
                                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                                })))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, sharedStorageRule);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        DataLeakPreventionRule portableStorageRule =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(new PortableStorageMatcher()))
                        .build();

        FastRule portableRule = new FastRule(/* order= */ 0, portableStorageRule);

        assertThat(
                        portableRule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.USER_AFFILIATED_STATE_OTHER,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatchesDestination_storageDestination_returnsFalse() {
        DataLeakPreventionRule sharedStorageRule =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(
                                        new SharedStorageMatcher(
                                                new int[] {
                                                    DestinationMatcher.USER_AFFILIATED_STATE_OTHER
                                                })))
                        .build();

        FastRule rule = new FastRule(/* order= */ 0, sharedStorageRule);

        assertThat(
                        rule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isFalse();

        DataLeakPreventionRule portableStorageRule =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION)
                        .setDestinationMatcher(
                                new StorageDestinationMatcher(new PortableStorageMatcher()))
                        .build();

        FastRule portableRule = new FastRule(/* order= */ 0, portableStorageRule);

        assertThat(
                        portableRule.matchesAppDestination(
                                "com.any.dest", DestinationMatcher.USER_AFFILIATED_STATE_OTHER))
                .isFalse();
    }

    @Test
    public void testGetOriginalRule_returnsOriginalRule() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(rule.getOriginalRule()).isEqualTo(dlpr);
    }

    @Test
    public void testIsIneffective_allowedVerdictWithoutReporting_returnsTrue() {
        EnforcementAction action =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false);
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, action).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(rule.isIneffective).isTrue();
    }

    @Test
    public void testIsIneffective_allowedVerdictWithReporting_returnsFalse() {
        EnforcementAction action =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ true);
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, action).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(rule.isIneffective).isFalse();
    }

    @Test
    public void testIsIneffective_blockedVerdict_returnsFalse() {
        EnforcementAction action =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false);
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, action).build();

        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(rule.isIneffective).isFalse();
    }

    @Test
    public void testResolveHigherPriority_bothNull_returnsNull() {
        assertThat(FastRule.resolveHigherPriority(null, null)).isNull();
    }

    @Test
    public void testResolveHigherPriority_firstNull_returnsSecond() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();
        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(FastRule.resolveHigherPriority(null, rule)).isSameInstanceAs(rule);
    }

    @Test
    public void testResolveHigherPriority_secondNull_returnsFirst() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();
        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(FastRule.resolveHigherPriority(rule, null)).isSameInstanceAs(rule);
    }

    @Test
    public void testResolveHigherPriority_firstHigherPriority_returnsFirst() {
        DataLeakPreventionRule dlpr1 =
                new DataLeakPreventionRule.Builder("rule1", DUMMY_ACTION).build();
        DataLeakPreventionRule dlpr2 =
                new DataLeakPreventionRule.Builder("rule2", DUMMY_ACTION).build();
        FastRule rule1 = new FastRule(/* order= */ 0, dlpr1);
        FastRule rule2 = new FastRule(/* order= */ 1, dlpr2);

        assertThat(FastRule.resolveHigherPriority(rule1, rule2)).isSameInstanceAs(rule1);
    }

    @Test
    public void testResolveHigherPriority_secondHigherPriority_returnsSecond() {
        DataLeakPreventionRule dlpr1 =
                new DataLeakPreventionRule.Builder("rule1", DUMMY_ACTION).build();
        DataLeakPreventionRule dlpr2 =
                new DataLeakPreventionRule.Builder("rule2", DUMMY_ACTION).build();
        FastRule rule1 = new FastRule(/* order= */ 1, dlpr1);
        FastRule rule2 = new FastRule(/* order= */ 0, dlpr2);

        assertThat(FastRule.resolveHigherPriority(rule1, rule2)).isSameInstanceAs(rule2);
    }

    @Test
    public void testResolveMostRestrictive_bothNull_returnsNull() {
        assertThat(FastRule.resolveMostRestrictive(null, null)).isNull();
    }

    @Test
    public void testResolveMostRestrictive_firstNull_returnsSecond() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();
        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(FastRule.resolveMostRestrictive(null, rule)).isSameInstanceAs(rule);
    }

    @Test
    public void testResolveMostRestrictive_secondNull_returnsFirst() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule.Builder(TEST_RULE_ID, DUMMY_ACTION).build();
        FastRule rule = new FastRule(/* order= */ 0, dlpr);

        assertThat(FastRule.resolveMostRestrictive(rule, null)).isSameInstanceAs(rule);
    }

    @Test
    public void testResolveMostRestrictive_differentVerdicts_returnsMostRestrictive() {
        EnforcementAction blockedAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED, /* reportingEnabled= */ false);
        EnforcementAction allowedAction =
                new EnforcementAction(
                        EnforcementAction.VERDICT_ALLOWED, /* reportingEnabled= */ false);
        DataLeakPreventionRule blockedDlpr =
                new DataLeakPreventionRule.Builder("blocked", blockedAction).build();
        DataLeakPreventionRule allowedDlpr =
                new DataLeakPreventionRule.Builder("allowed", allowedAction).build();
        FastRule blockedRule = new FastRule(/* order= */ 1, blockedDlpr);
        FastRule allowedRule = new FastRule(/* order= */ 0, allowedDlpr);

        assertThat(FastRule.resolveMostRestrictive(blockedRule, allowedRule))
                .isSameInstanceAs(blockedRule);
        assertThat(FastRule.resolveMostRestrictive(allowedRule, blockedRule))
                .isSameInstanceAs(blockedRule);
    }
}
