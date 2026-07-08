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

import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.SourceMatcher;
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
            new EnforcementAction(
                    EnforcementAction.ACCESS_CONTROL_BLOCKED, EnforcementAction.REPORTING_ENABLED);

    @Test
    public void testMatches_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null, // Any Source
                        null, // Any Destination
                        null, // Any Action
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatches_specificSource_matchesOnlyThatSource() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        new SourceMatcher(new AppMatcher(Arrays.asList("com.org.source"))),
                        null,
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        assertThat(
                        rule.matches(
                                "com.wrong.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_specificDestination_matchesOnlyThatDestination() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED},
                                new AppMatcher(Arrays.asList("com.org.dest"))),
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.org.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.wrong.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_specificDestTrustedLevel_matchesOnlyThatLevel() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF},
                                new AppMatcher(
                                        Collections
                                                .emptyList())), // Empty list acts as wildcard for
                        // pkgs inside matcher
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_multipleDestTrustedLevels_matchesAnyOfThoseLevels() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {
                                    DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                    DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED
                                },
                                new AppMatcher(Collections.emptyList())),
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatches_specificActionType_matchesOnlyThatAction() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        null,
                        new TransferActionMatcher(
                                Arrays.asList(
                                        new TransferAction(
                                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))),
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isTrue();
        assertThat(
                        rule.matches(
                                "com.any.source",
                                "com.any.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();
    }

    @Test
    public void testMatches_allConstraintsProvided_matchesOnlyExactIntersection() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        new SourceMatcher(new AppMatcher(Arrays.asList("com.org.source"))),
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF},
                                new AppMatcher(Arrays.asList("com.org.dest"))),
                        new TransferActionMatcher(
                                Arrays.asList(
                                        new TransferAction(
                                                TransferAction.ACTION_TYPE_DATA_TRANSFER))),
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();

        // Wrong Source
        assertThat(
                        rule.matches(
                                "com.wrong.source",
                                "com.org.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Dest Pkg
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.wrong.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Dest Level
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED,
                                TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isFalse();

        // Wrong Action
        assertThat(
                        rule.matches(
                                "com.org.source",
                                "com.org.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF,
                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))
                .isFalse();
    }

    @Test
    public void testMatchesSourceAndActionType_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null, // Any Source
                        null, // Any Destination
                        null, // Any Action
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesSourceAndActionType_specificSource_matchesOnlyThatSource() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        new SourceMatcher(new AppMatcher(Arrays.asList("com.org.source"))),
                        null,
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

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
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        null,
                        new TransferActionMatcher(
                                Arrays.asList(
                                        new TransferAction(
                                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))),
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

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
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF},
                                new AppMatcher(Arrays.asList("com.org.dest"))),
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        // MatchesSourceAndActionType should return true regardless of destination constraints
        assertThat(
                        rule.matchesSourceAndActionType(
                                "com.any.source", TransferAction.ACTION_TYPE_DATA_TRANSFER))
                .isTrue();
    }

    @Test
    public void testMatchesDestination_allWildcards_matchesAnyEvent() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null, // Any Source
                        null, // Any Destination
                        null, // Any Action
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matchesDestination(
                                "com.any.dest", DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED))
                .isTrue();
    }

    @Test
    public void testMatchesDestination_specificDestination_matchesOnlyThatDestination() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED},
                                new AppMatcher(Arrays.asList("com.org.dest"))),
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matchesDestination(
                                "com.org.dest", DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED))
                .isTrue();
        assertThat(
                        rule.matchesDestination(
                                "com.wrong.dest",
                                DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED))
                .isFalse();
    }

    @Test
    public void testMatchesDestination_specificDestTrustedLevel_matchesOnlyThatLevel() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        null,
                        new DestinationMatcher(
                                new int[] {DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF},
                                new AppMatcher(Collections.emptyList())),
                        null,
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        assertThat(
                        rule.matchesDestination(
                                "com.any.dest", DestinationMatcher.TRUSTED_MANAGED_LEVEL_SELF))
                .isTrue();
        assertThat(
                        rule.matchesDestination(
                                "com.any.dest", DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED))
                .isFalse();
    }

    @Test
    public void testMatchesDestination_ignoresSourceAndAction() {
        DataLeakPreventionRule dlpr =
                new DataLeakPreventionRule(
                        TEST_RULE_ID,
                        new SourceMatcher(new AppMatcher(Arrays.asList("com.org.source"))),
                        null,
                        new TransferActionMatcher(
                                Arrays.asList(
                                        new TransferAction(
                                                TransferAction.ACTION_TYPE_SCREEN_CAPTURE))),
                        DUMMY_ACTION);

        FastRule rule = new FastRule(dlpr);

        // MatchesDestination should return true regardless of source and action constraints
        assertThat(
                        rule.matchesDestination(
                                "com.any.dest", DestinationMatcher.TRUSTED_MANAGED_LEVEL_UNTRUSTED))
                .isTrue();
    }
}
