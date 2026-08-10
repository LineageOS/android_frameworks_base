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

import android.annotation.Nullable;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/** Utility class for extracting common MessageElements from the element map. */
class MessageElementExtractor {
    private static final String TAG = "MsgElementExtractor";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("h:mm a", Locale.US);

    static MessageElement getTitleElement(Map<Integer, MessageElement> messageElements) {
        return messageElements.getOrDefault(ViewType.VIEW_TYPE_TITLE, MessageElement.UNKNOWN);
    }

    static MessageElement getSubTitleElement(Map<Integer, MessageElement> messageElements) {
        return messageElements.getOrDefault(ViewType.VIEW_TYPE_SUBTITLE, MessageElement.UNKNOWN);
    }

    static MessageElement getMessageTimeElement(Map<Integer, MessageElement> messageElements) {
        MessageElement time = messageElements.get(ViewType.VIEW_TYPE_DATE_TIME);
        if (time == null) {
            time = messageElements.get(ViewType.VIEW_TYPE_TIME);
        }
        if (time == null) {
            time = messageElements.get(ViewType.VIEW_TYPE_DATE);
        }
        if (time == null) {
            // Fallback to current time
            ZoneId zoneId = ZoneId.systemDefault();
            LocalDateTime now = LocalDateTime.now(zoneId);
            String formattedDateTime = now.format(DATE_TIME_FORMATTER);
            if (DEBUG) {
                Log.d(TAG, "getMessageTimeElement: Fallback time evaluated: " + formattedDateTime);
            }
            return MessageElement.create(formattedDateTime);
        }
        return time;
    }

    static MessageElement getDateElement(
            Map<Integer, MessageElement> messageElements, @Nullable ConversationRule ruleSet) {
        boolean parseDate = (ruleSet != null);
        if (!parseDate) {
            return MessageElement.UNKNOWN;
        }
        MessageElement date = messageElements.get(ViewType.VIEW_TYPE_DATE);
        return date == null ? MessageElement.UNKNOWN : date;
    }

    private MessageElementExtractor() {}
}
