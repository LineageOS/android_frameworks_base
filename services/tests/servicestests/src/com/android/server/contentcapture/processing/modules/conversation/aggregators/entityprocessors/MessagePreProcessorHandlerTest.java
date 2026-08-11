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

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class MessagePreProcessorHandlerTest {

    @Test
    public void testApply_ruleSetNull_returnsEmptyResult() {
        MessageElement text = MessageElement.create("Alice, hello world");
        MessagePreProcessorHandler.Result result = MessagePreProcessorHandler.apply(text, null);

        assertThat(result.getText()).isEqualTo(text);
        assertThat(result.getOutgoingOverride().isPresent()).isFalse();
        assertThat(result.getContactNameOverride().isPresent()).isFalse();
    }

    @Test
    public void testApply_unconfiguredTextRule_returnsEmptyResult() {
        MessageElement text = MessageElement.create("Alice, hello world");
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(new TextRule.Builder().build())
                        .build();

        MessagePreProcessorHandler.Result result = MessagePreProcessorHandler.apply(text, rule);

        assertThat(result.getText()).isEqualTo(text);
        assertThat(result.getOutgoingOverride().isPresent()).isFalse();
        assertThat(result.getContactNameOverride().isPresent()).isFalse();
    }

    @Test
    public void testApply_splitContactNameAndText_appliesProcessor() {
        MessageElement text = MessageElement.create("Alice, hello world");
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setContactNameDelimiter(",")
                                        .build())
                        .build();

        MessagePreProcessorHandler.Result result = MessagePreProcessorHandler.apply(text, rule);

        assertThat(result.getText().value()).isEqualTo("hello world");
        assertThat(result.getOutgoingOverride().isPresent()).isFalse();
        assertThat(result.getContactNameOverride().isPresent()).isTrue();
        assertThat(result.getContactNameOverride().get().value()).isEqualTo("Alice");
    }

    @Test
    public void testApply_stripStatusSuffixAndDetermineDirection_appliesProcessor() {
        MessageElement text = MessageElement.create("hello world Sent");
        ConversationRule rule =
                new ConversationRule.Builder()
                        .setTextRule(
                                new TextRule.Builder()
                                        .setSelfRepresentation("Sent")
                                        .build())
                        .build();

        MessagePreProcessorHandler.Result result = MessagePreProcessorHandler.apply(text, rule);

        assertThat(result.getText().value()).isEqualTo("hello world");
        assertThat(result.getOutgoingOverride().get()).isTrue();
        assertThat(result.getContactNameOverride().isPresent()).isFalse();
    }
}
