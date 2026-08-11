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

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class StripStatusPreProcessorTest {

    @Test
    public void testProcessStatusStrip_emptyContent_returnsOriginal() {
        MessageElement text = MessageElement.create("");
        MessagePreProcessor.StatusStripResult result =
                MessagePreProcessor.processSentStatus(text, null);

        assertThat(result.text).isEqualTo(text);
        assertThat(result.outgoingOverride.isPresent()).isFalse();
    }

    @Test
    public void testProcessStatusStrip_noStatusKeyword_returnsOriginal() {
        ConversationRule ruleSet = new ConversationRule.Builder().build();

        MessageElement text = MessageElement.create("Hello world");
        MessagePreProcessor.StatusStripResult result =
                MessagePreProcessor.processSentStatus(text, ruleSet);

        assertThat(result.text).isEqualTo(text);
        assertThat(result.outgoingOverride.isPresent()).isFalse();
    }
}
