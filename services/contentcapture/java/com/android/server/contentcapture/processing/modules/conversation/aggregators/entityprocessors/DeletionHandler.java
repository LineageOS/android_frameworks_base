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

import com.android.server.contentcapture.processing.modules.conversation.data.MessageElement;

import java.util.List;
import java.util.Map;

/** Checks if a message deletion has been requested based on the presence of specific text. */
class DeletionHandler {

    static boolean isMessageDeletionRequested(
            Map<Integer, MessageElement> messageElements, @Nullable ConversationRule ruleSet) {
        if (ruleSet == null) {
            return false;
        }
        MessageElement deletionRequested =
                messageElements.get(ViewType.VIEW_TYPE_DELETION_REQUESTED);
        List<String> deletionPrefixes = ruleSet.getTextRule().getDeletionPrefixes();
        return (deletionRequested != null
                && deletionRequested.value() != null
                && !deletionPrefixes.isEmpty()
                && deletionPrefixes.stream()
                        .anyMatch(
                                deletionPrefix ->
                                        deletionRequested.value().startsWith(deletionPrefix)));
    }

    private DeletionHandler() {}
}
