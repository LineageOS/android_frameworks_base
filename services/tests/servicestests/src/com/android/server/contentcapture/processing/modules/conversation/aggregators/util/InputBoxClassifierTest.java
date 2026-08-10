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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.NodeAttributeStore;
import com.android.server.contentcapture.processing.modules.conversation.state.UIState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class InputBoxClassifierTest {

    private ConversationSessionState mSessionState;
    private NodeAttributeStore mNodeAttributeStore;

    @Before
    public void setUp() {
        Context context = mock(Context.class);
        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(1, null);
        mSessionState = ConversationSessionState.create(metadata, hierarchy, context);
        mNodeAttributeStore = mSessionState.getNodeAttributeStore();
    }

    private VisualNode mockNodeWithAutofillId(int id) {
        VisualNode node = mock(VisualNode.class);
        when(node.getAutofillId()).thenReturn(new AutofillId(id));
        return node;
    }

    @Test
    public void isInputBoxNode_withNullNode_returnsFalse() {
        assertThat(InputBoxClassifier.isInputBoxNode(null, mSessionState)).isFalse();
    }

    @Test
    public void isInputBoxNode_withNullState_returnsFalse() {
        VisualNode node = mock(VisualNode.class);
        assertThat(InputBoxClassifier.isInputBoxNode(node, null)).isFalse();
    }

    @Test
    public void isInputBoxNode_whenNodeIsMarkedAsInputBox_returnsTrue() {
        VisualNode node = mockNodeWithAutofillId(1);
        mNodeAttributeStore.updateNodeViewLabelData(node, 23, true); // VIEW_TYPE_INPUT_BOX

        assertThat(InputBoxClassifier.isInputBoxNode(node, mSessionState)).isTrue();
    }

    @Test
    public void isInputBoxNode_whenNodeIsNotMarkedAsInputBox_returnsFalse() {
        VisualNode node = mockNodeWithAutofillId(1);
        mNodeAttributeStore.updateNodeViewLabelData(node, 1, true); // Some other view type

        assertThat(InputBoxClassifier.isInputBoxNode(node, mSessionState)).isFalse();
    }

    @Test
    public void checkAndLabelInputBoxNode_whenAlreadyLabeled_returnsTrue() {
        VisualNode node = mockNodeWithAutofillId(1);
        mNodeAttributeStore.updateNodeViewLabelData(node, 23, true); // VIEW_TYPE_INPUT_BOX

        assertThat(InputBoxClassifier.checkAndLabelInputBoxNode(node, null, null, mSessionState)).isTrue();
    }

    @Test
    public void checkAndLabelInputBoxNode_withEditTextClassName_labelsAndReturnsTrue() {
        VisualNode node = mockNodeWithAutofillId(1);
        VisualPropertySet props = mock(VisualPropertySet.class);
        when(node.getVisualPropertySet()).thenReturn(props);
        when(props.getClassName()).thenReturn("android.widget.EditText");

        assertThat(InputBoxClassifier.checkAndLabelInputBoxNode(node, null, null, mSessionState)).isTrue();
    }

    @Test
    public void checkAndLabelInputBoxNode_nullInputs_returnsFalse() {
        VisualNode node = mockNodeWithAutofillId(1);
        assertThat(InputBoxClassifier.checkAndLabelInputBoxNode(null, null, null, mSessionState)).isFalse();
        assertThat(InputBoxClassifier.checkAndLabelInputBoxNode(node, null, null, null)).isFalse();
    }

    @Test
    public void checkAndLabelInputBoxNode_nonEditTextClassName_returnsFalse() {
        VisualNode node = mockNodeWithAutofillId(1);
        VisualPropertySet props = mock(VisualPropertySet.class);
        when(node.getVisualPropertySet()).thenReturn(props);
        when(props.getClassName()).thenReturn("android.widget.TextView");

        assertThat(InputBoxClassifier.checkAndLabelInputBoxNode(node, null, null, mSessionState)).isFalse();
    }
}
