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

import static android.text.TextUtils.isEmpty;

import android.annotation.Nullable;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.util.Locale;
import java.util.Map;

/** Determines if a message is sent or received based on the source key and other elements. */
class SentStatusResolver {
    private static final String TAG = "SentStatusResolver";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    static boolean isSentMessage(
            int sourceKey,
            Map<Integer, MessageElement> messageElements,
            @Nullable ConversationRule ruleSet,
            MessageElement title) {

        MessageElement quotedcontactName =
                messageElements.get(ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME);
        MessageElement contactName = messageElements.get(ViewType.VIEW_TYPE_CONTACT_NAME);

        String quotedReplyContactStr =
                (ruleSet != null) ? ruleSet.getTextRule().getQuotedSelfContactName() : null;
        String qContactName = (quotedcontactName != null) ? quotedcontactName.value() : null;

        switch (sourceKey) {
            case ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT:
                if (ruleSet != null && ruleSet.getTextRule().getSelfRepresentation() != null) {
                    String selfRepresentation = ruleSet.getTextRule().getSelfRepresentation();
                    return contactName != null && contactName.value().equals(selfRepresentation);
                }
                return contactName == null
                        || title.equals(MessageElement.UNKNOWN)
                        || !contactName
                                .value()
                                .toLowerCase(Locale.ROOT)
                                .equals(title.value().toLowerCase(Locale.ROOT));
            case ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT:
                return isEmpty(quotedReplyContactStr)
                        || (qContactName != null && qContactName.equals(quotedReplyContactStr));
            case ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT:
                MessageElement statusElement =
                        messageElements.get(ViewType.VIEW_TYPE_STATUS_TEXT);
                MessageElement profileElement =
                        messageElements.get(ViewType.VIEW_TYPE_PROFILE_IMAGE);
                if (profileElement != null) {
                    if (DEBUG) {
                        Log.d(TAG, "[isSentMessage] Correcting Sent Text into Received Message");
                    }
                    return false;
                }
                if (statusElement != null) {
                    if (DEBUG) {
                        Log.d(TAG, "[isSentMessage] Correcting Received Text into Sent Message");
                    }
                    return true;
                }
                return true;
            case ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT:
                return !isEmpty(quotedReplyContactStr)
                        && (qContactName == null || !qContactName.equals(quotedReplyContactStr));
            case ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT:
                return true;
            default:
                return false;
        }
    }

    private SentStatusResolver() {}
}
