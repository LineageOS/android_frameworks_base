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

package com.android.server.contentcapture.processing.modules.conversation.state;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.graphics.RectF;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualNode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class NodeAttributeStoreTest {

    private NodeAttributeStore mHandler;
    private VisualNode mMockNode;
    private AutofillId mNodeId;

    @Before
    public void setUp() {
        mHandler = new NodeAttributeStore();
        mMockNode = mock(VisualNode.class);
        mNodeId = new AutofillId(1);
        when(mMockNode.getAutofillId()).thenReturn(mNodeId);
    }

    @Test
    public void testUpdateNodeBoundingBox_newEntry() {
        RectF rect = new RectF(1, 2, 3, 4);
        mHandler.updateNodeBoundingBox(mMockNode, rect);

        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isEqualTo(rect);
    }

    @Test
    public void testUpdateNodeBoundingBox_updateEntry() {
        RectF rect1 = new RectF(1, 2, 3, 4);
        RectF rect2 = new RectF(5, 6, 7, 8);

        mHandler.updateNodeBoundingBox(mMockNode, rect1);
        mHandler.updateNodeBoundingBox(mMockNode, rect2);

        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isEqualTo(rect2);
    }

    @Test
    public void testUpdateNodeBoundingBox_removeEmptyEntry() {
        RectF rect = new RectF(1, 2, 3, 4);
        mHandler.updateNodeBoundingBox(mMockNode, rect);
        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isNotNull();

        mHandler.updateNodeBoundingBox(mMockNode, null);
        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isNull();
        // Since it's null and was the only data, the entry should be removed.
        // We check this via availability of view type data which should also be null.
        assertThat(mHandler.isViewTypeDataForNodeAvailable(mMockNode)).isFalse();
    }

    @Test
    public void testUpdateNodeViewLabelData_newEntry() {
        mHandler.updateNodeViewLabelData(mMockNode, 3, true);

        assertThat(mHandler.isViewTypeDataForNodeAvailable(mMockNode)).isTrue();
        assertThat(mHandler.getNodeViewType(mMockNode)).isEqualTo(3);
        assertThat(mHandler.isNodeNew(mMockNode)).isTrue();
    }

    @Test
    public void testUpdateNodeViewLabelData_updateEntry() {
        mHandler.updateNodeViewLabelData(mMockNode, 3, true);
        mHandler.updateNodeViewLabelData(mMockNode, 10, false);

        assertThat(mHandler.getNodeViewType(mMockNode)).isEqualTo(10);
        assertThat(mHandler.isNodeNew(mMockNode)).isFalse();
    }

    @Test
    public void testClear_removesAllEntries() {
        mHandler.updateNodeBoundingBox(mMockNode, new RectF());
        mHandler.updateNodeViewLabelData(mMockNode, 3, true);

        mHandler.clear();

        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isNull();
        assertThat(mHandler.isViewTypeDataForNodeAvailable(mMockNode)).isFalse();
    }

    @Test
    public void testNodeAttributeRetrieval_correctness() {
        // Initial state
        assertThat(mHandler.getNodeViewType(mMockNode)).isEqualTo(0);
        assertThat(mHandler.isNodeNew(mMockNode)).isFalse();
        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isNull();

        // After adding data
        mHandler.updateNodeViewLabelData(mMockNode, 23, true);
        assertThat(mHandler.getNodeViewType(mMockNode)).isEqualTo(23);
        assertThat(mHandler.isNodeNew(mMockNode)).isTrue();

        mHandler.updateNodeBoundingBox(mMockNode, new RectF(0, 0, 10, 10));
        assertThat(mHandler.getNodeBoundingBox(mMockNode)).isEqualTo(new RectF(0, 0, 10, 10));
    }

    @Test
    public void testClearNodeAttributes_removesSpecificNode() {
        VisualNode otherNode = mock(VisualNode.class);
        AutofillId otherId = new AutofillId(2);
        when(otherNode.getAutofillId()).thenReturn(otherId);

        mHandler.updateNodeViewLabelData(mMockNode, 3, true);
        mHandler.updateNodeViewLabelData(otherNode, 10, false);

        mHandler.clearNodeData(mMockNode);

        assertThat(mHandler.isViewTypeDataForNodeAvailable(mMockNode)).isFalse();
        assertThat(mHandler.isViewTypeDataForNodeAvailable(otherNode)).isTrue();
    }
}
