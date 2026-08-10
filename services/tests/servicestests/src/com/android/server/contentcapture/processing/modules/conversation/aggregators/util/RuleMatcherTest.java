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

import android.service.contentcapture.conversation.ViewRule.RectangleRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Unit tests for {@link RuleMatcher}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RuleMatcherTest {

    @Test
    public void testMatchRuleToResourceIds_nullRule_returnsFalse() {
        assertThat(RuleMatcher.matchRuleToResourceIds(
                null, "com.example/id:view", "Text")).isFalse();
    }

    @Test
    public void testMatchRuleToResourceIds_matchAny_returnsTrue() {
        RectangleRule rule =
                new RectangleRule.Builder()
                        .setResourceIdMatchRule(RectangleRule.RESOURCE_ID_MATCH_RULE_ANY)
                        .build();

        assertThat(RuleMatcher.matchRuleToResourceIds(
                rule, "com.example/id:view", "Text")).isTrue();
    }

    @Test
    public void testMatchRuleToResourceIds_containsMatch() {
        RectangleRule rule =
                new RectangleRule.Builder()
                        .setResourceIdMatchRule(RectangleRule.RESOURCE_ID_MATCH_RULE_CONTAINS)
                        .setResourceIds(List.of("message_text"))
                        .build();

        assertThat(RuleMatcher.matchRuleToResourceIds(
                rule, "com.example/id:message_text_bubble", "Hi"))
                .isTrue();
        assertThat(RuleMatcher.matchRuleToResourceIds(rule, "com.example/id:other_view", "Hi"))
                .isFalse();
    }

    @Test
    public void testMatchRuleToResourceIds_equalsMatch() {
        RectangleRule rule =
                new RectangleRule.Builder()
                        .setResourceIdMatchRule(RectangleRule.RESOURCE_ID_MATCH_RULE_EQUALS)
                        .setResourceIds(List.of("com.example/id:message_text"))
                        .build();

        assertThat(RuleMatcher.matchRuleToResourceIds(rule, "com.example/id:message_text", "Hi"))
                .isTrue();
        assertThat(RuleMatcher.matchRuleToResourceIds(
                rule, "com.example/id:message_text_bubble", "Hi"))
                .isFalse();
    }
}
