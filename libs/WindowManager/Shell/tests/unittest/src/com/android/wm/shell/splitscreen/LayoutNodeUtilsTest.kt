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

package com.android.wm.shell.splitscreen

import android.content.pm.ShortcutInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.shared.split.SplitLaunchRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
class LayoutNodeUtilsTest {

    private val stageOrderOperator = mock<StageOrderOperator>()
    private val stage1 = mock<StageTaskListener>()
    private val stage2 = mock<StageTaskListener>()
    private val shortcutA = mock<ShortcutInfo>()
    private val shortcutB = mock<ShortcutInfo>()
    private val layoutNodeUtils = LayoutNodeUtils()

    @Test
    fun testConvertToProvisionalLayoutNode_simpleBranch() {
        val request = SplitLaunchRequest.Builder(BranchNode.ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.5f, shortcutA)
            .addLeafByShortcut(0.5f, shortcutB)
            .build()

        stageOrderOperator.stub {
            on { allStages }.thenReturn(mutableListOf(stage1, stage2))
        }

        val result = layoutNodeUtils.convertToProvisionalLayoutNode(request, stageOrderOperator)

        assertTrue(result is BranchNode)
        val branch = result as BranchNode
        assertEquals(2, branch.children.size)
        assertTrue(branch.children[0] is LeafNode)
        assertTrue(branch.children[1] is LeafNode)
        assertEquals(stage1, (branch.children[0] as LeafNode).stageTaskListener)
        assertEquals(stage2, (branch.children[1] as LeafNode).stageTaskListener)
    }

    @Test
    fun testConvertToProvisionalLayoutNode_rootIsLeaf_throwsException() {
        val request = SplitLaunchRequest.Leaf.ByShortcut(shortcutA)

        assertThrows(IllegalArgumentException::class.java) {
            layoutNodeUtils.convertToProvisionalLayoutNode(request, stageOrderOperator)
        }
    }

    @Test
    fun testConvertToProvisionalLayoutNode_nestedBranch_throwsException() {
        val innerRequest = SplitLaunchRequest.Builder(BranchNode.ORIENTATION_VERTICAL)
            .addLeafByShortcut(0.5f, shortcutB)
            .build()
        val request = SplitLaunchRequest.Builder(BranchNode.ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.5f, shortcutA)
            .addNode(0.5f, innerRequest)
            .build()

        stageOrderOperator.stub {
            on { allStages }.thenReturn(mutableListOf(stage1, stage2))
        }

        assertThrows(IllegalArgumentException::class.java) {
            layoutNodeUtils.convertToProvisionalLayoutNode(request, stageOrderOperator)
        }
    }
}
