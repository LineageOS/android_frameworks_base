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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entityprocessors;

import static com.google.common.truth.Truth.assertThat;

import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.TextRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RunWith(JUnit4.class)
public final class DeletionHandlerTest {

    @Test
    public void testIsMessageDeletionRequested_matchingText() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(
                ViewType.VIEW_TYPE_DELETION_REQUESTED,
                MessageElement.create("This message was deleted"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setDeletionPrefixes(
                                                List.of(
                                                        "This message was deleted",
                                                        "Deleted"))
                                        .build())
                        .build();

        assertThat(DeletionHandler.isMessageDeletionRequested(elements, rule)).isTrue();
    }

    @Test
    public void testIsMessageDeletionRequested_noMatch() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_DELETION_REQUESTED, MessageElement.create("Hello world"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setDeletionPrefixes(List.of("Deleted"))
                                        .build())
                        .build();

        assertThat(DeletionHandler.isMessageDeletionRequested(elements, rule)).isFalse();
    }

    @Test
    public void testIsMessageDeletionRequested_nullRuleSet() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_DELETION_REQUESTED, MessageElement.create("Deleted"));

        assertThat(DeletionHandler.isMessageDeletionRequested(elements, null)).isFalse();
    }

    @Test
    public void testIsMessageDeletionRequested_missingElement() {
        Map<Integer, MessageElement> elements = new HashMap<>();

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setDeletionPrefixes(List.of("Deleted"))
                                        .build())
                        .build();

        assertThat(DeletionHandler.isMessageDeletionRequested(elements, rule)).isFalse();
    }

    @Test
    public void testIsMessageDeletionRequested_emptyDeletionTexts_returnsFalse() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(
                ViewType.VIEW_TYPE_DELETION_REQUESTED,
                MessageElement.create("This message was deleted"));

        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setDeletionPrefixes(Collections.emptyList())
                                        .build())
                        .build();

        assertThat(DeletionHandler.isMessageDeletionRequested(elements, rule)).isFalse();
    }
}
