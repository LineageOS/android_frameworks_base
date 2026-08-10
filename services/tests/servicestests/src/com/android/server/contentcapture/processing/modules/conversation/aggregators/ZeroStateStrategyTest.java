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

package com.android.server.contentcapture.processing.modules.conversation.aggregators;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.data.MessageTurn;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;
import java.util.List;

@RunWith(JUnit4.class)
public final class ZeroStateStrategyTest {

    private ConversationSessionState mSessionState;
    private VisualHierarchy mVisualHierarchy;
    private List<VisualNode> mAllNodes;
    private ZeroStateStrategy mStrategy;

    @Before
    public void setUp() {
        mVisualHierarchy = mock(VisualHierarchy.class);
        mAllNodes = new ArrayList<>();
        when(mVisualHierarchy.getAllNodes()).thenAnswer(invocation -> mAllNodes);

        Context context = mock(Context.class);
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(1, null);
        mSessionState = ConversationSessionState.create(metadata, mVisualHierarchy, context);
        mStrategy = ZeroStateStrategy.create(false);
    }

    private VisualNode mockNodeWithAutofillId(int id, String text) {
        VisualNode node = mock(VisualNode.class);
        when(node.getAutofillId()).thenReturn(new AutofillId(id));
        when(node.getText()).thenReturn(text);
        mAllNodes.add(node);
        return node;
    }

    @Test
    public void onView_withGroupInfoStatus_returnsEmpty() {
        VisualNode statusNode = mockNodeWithAutofillId(1, "tap here for group info");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(
                statusNode, ViewType.VIEW_TYPE_CONVERSATION_STATUS, true);

        List<MessageTurn> result = mStrategy.onView(mSessionState);
        assertThat(result).isEmpty();
    }

    @Test
    public void onView_withEmptyTitle_returnsEmpty() {
        List<MessageTurn> result = mStrategy.onView(mSessionState);
        assertThat(result).isEmpty();
    }

    @Test
    public void onView_withTitleAndContacts_returnsTurns() {
        VisualNode titleNode = mockNodeWithAutofillId(1, "My Chat");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(
                titleNode, ViewType.VIEW_TYPE_TITLE, true);

        VisualNode contactNode = mockNodeWithAutofillId(2, "Alice");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(
                contactNode, ViewType.VIEW_TYPE_CONTACT_NAME, true);

        List<MessageTurn> result = mStrategy.onView(mSessionState);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).contactName().value()).isEqualTo("Alice");
        assertThat(result.get(0).conversationTitle().value()).isEqualTo("My Chat");
    }

    @Test
    public void onView_withTitleOnlyAndTitleOnlyFlagTrue_usesTitleAsContact() {
        ZeroStateStrategy titleOnlyStrategy = ZeroStateStrategy.create(true);

        VisualNode titleNode = mockNodeWithAutofillId(1, "Bob");
        mSessionState.getNodeAttributeStore().updateNodeViewLabelData(
                titleNode, ViewType.VIEW_TYPE_TITLE, true);

        List<MessageTurn> result = titleOnlyStrategy.onView(mSessionState);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).contactName().value()).isEqualTo("Bob");
    }
}
