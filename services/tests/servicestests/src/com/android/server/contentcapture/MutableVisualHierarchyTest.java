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

package com.android.server.contentcapture;

import static com.google.common.truth.Truth.assertThat;

import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.contentcapture.processing.MutableVisualHierarchy;
import com.android.server.contentcapture.processing.MutableVisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class MutableVisualHierarchyTest {

    @Test
    public void testCreateNode_upToLimit() {
        MutableVisualHierarchy hierarchy = new MutableVisualHierarchy();

        // Create 20,000 nodes
        for (int i = 1; i <= 20000; i++) {
            AutofillId id = new AutofillId(i);
            MutableVisualNode node = hierarchy.createNode(
                    id, null, VisualPropertySet.UNKNOWN_PROPERTIES, null, 12345L);
            assertThat(node).isNotNull();
            assertThat(hierarchy.getNode(id)).isEqualTo(node);
        }

        assertThat(hierarchy.getAllNodes()).hasSize(20000);

        // Try to create 20,001st node
        AutofillId id20001 = new AutofillId(20001);
        MutableVisualNode node20001 = hierarchy.createNode(
                id20001, null, VisualPropertySet.UNKNOWN_PROPERTIES, null, 12345L);

        // The node object is returned but not added to the hierarchy
        assertThat(node20001).isNotNull();
        assertThat(hierarchy.getNode(id20001)).isNull();
        assertThat(hierarchy.getAllNodes()).hasSize(20000);
    }

    @Test
    public void testCreateNode_updateExistingNodeWorksEvenAtLimit() {
        MutableVisualHierarchy hierarchy = new MutableVisualHierarchy();

        // Fill up to the limit
        for (int i = 1; i <= 20000; i++) {
            hierarchy.createNode(
                    new AutofillId(i), null, VisualPropertySet.UNKNOWN_PROPERTIES, null, 12345L);
        }

        // Updating an existing node (e.g., node 5) should still work and not be discarded
        AutofillId existingId = new AutofillId(5);
        MutableVisualNode updatedNode = hierarchy.createNode(
                existingId, null, VisualPropertySet.UNKNOWN_PROPERTIES, "new text", 54321L);

        assertThat(updatedNode).isNotNull();
        assertThat(hierarchy.getNode(existingId)).isEqualTo(updatedNode);
        assertThat(hierarchy.getAllNodes()).hasSize(20000);
        assertThat(updatedNode.getText()).isEqualTo("new text");
    }
}
