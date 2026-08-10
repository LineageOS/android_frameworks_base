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
import android.service.contentcapture.conversation.ViewRule.ViewType;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.HashMap;
import java.util.Map;

@RunWith(JUnit4.class)
public final class MessageElementExtractorTest {

    @Test
    public void testGetTitleElement_present_returnsTitle() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement title = MessageElement.create("Chat Title");
        elements.put(ViewType.VIEW_TYPE_TITLE, title);

        assertThat(MessageElementExtractor.getTitleElement(elements)).isEqualTo(title);
    }

    @Test
    public void testGetTitleElement_absent_returnsUnknown() {
        assertThat(MessageElementExtractor.getTitleElement(new HashMap<>()))
                .isEqualTo(MessageElement.UNKNOWN);
    }

    @Test
    public void testGetSubTitleElement_present_returnsSubTitle() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement subTitle = MessageElement.create("Contact Subtitle");
        elements.put(ViewType.VIEW_TYPE_SUBTITLE, subTitle);

        assertThat(MessageElementExtractor.getSubTitleElement(elements)).isEqualTo(subTitle);
    }

    @Test
    public void testGetSubTitleElement_absent_returnsUnknown() {
        assertThat(MessageElementExtractor.getSubTitleElement(new HashMap<>()))
                .isEqualTo(MessageElement.UNKNOWN);
    }

    @Test
    public void testGetMessageTimeElement_dateTimePresent_returnsDateTime() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement dateTime = MessageElement.create("2026-05-21 12:00:00");
        elements.put(ViewType.VIEW_TYPE_DATE_TIME, dateTime);
        elements.put(ViewType.VIEW_TYPE_TIME, MessageElement.create("12:00 PM"));

        assertThat(MessageElementExtractor.getMessageTimeElement(elements)).isEqualTo(dateTime);
    }

    @Test
    public void testGetMessageTimeElement_timePresent_returnsTime() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement time = MessageElement.create("12:00 PM");
        elements.put(ViewType.VIEW_TYPE_TIME, time);
        elements.put(ViewType.VIEW_TYPE_DATE, MessageElement.create("May 21"));

        assertThat(MessageElementExtractor.getMessageTimeElement(elements)).isEqualTo(time);
    }

    @Test
    public void testGetMessageTimeElement_datePresent_returnsDate() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement date = MessageElement.create("May 21");
        elements.put(ViewType.VIEW_TYPE_DATE, date);

        assertThat(MessageElementExtractor.getMessageTimeElement(elements)).isEqualTo(date);
    }

    @Test
    public void testGetMessageTimeElement_allAbsent_returnsFallbackTime() {
        MessageElement result = MessageElementExtractor.getMessageTimeElement(new HashMap<>());
        assertThat(result).isNotEqualTo(MessageElement.UNKNOWN);
        assertThat(result.value()).isNotEmpty();
    }

    @Test
    public void testGetDateElement_ruleNull_returnsUnknown() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        elements.put(ViewType.VIEW_TYPE_DATE, MessageElement.create("May 21"));

        assertThat(MessageElementExtractor.getDateElement(elements, null))
                .isEqualTo(MessageElement.UNKNOWN);
    }

    @Test
    public void testGetDateElement_ruleNotNull_datePresent_returnsDate() {
        Map<Integer, MessageElement> elements = new HashMap<>();
        MessageElement date = MessageElement.create("May 21");
        elements.put(ViewType.VIEW_TYPE_DATE, date);

        ConversationRule rule = new ConversationRule.Builder().build();

        assertThat(MessageElementExtractor.getDateElement(elements, rule)).isEqualTo(date);
    }

    @Test
    public void testGetDateElement_ruleNotNull_dateAbsent_returnsUnknown() {
        Map<Integer, MessageElement> elements = new HashMap<>();

        ConversationRule rule = new ConversationRule.Builder().build();

        assertThat(MessageElementExtractor.getDateElement(elements, rule))
                .isEqualTo(MessageElement.UNKNOWN);
    }
}
