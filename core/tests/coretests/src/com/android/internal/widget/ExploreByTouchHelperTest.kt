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

package com.android.internal.widget

import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.util.IntArray
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.widget.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [ExploreByTouchHelper].
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4::class)
class ExploreByTouchHelperTest {
    @get:Rule val rule = SetFlagsRule()
    val context: Context = InstrumentationRegistry.getInstrumentation().getContext()

    @Test
    @EnableFlags(Flags.FLAG_EXPLORE_BY_TOUCH_STOP_OVERWRITING_CLIENT_PARENT)
    fun testGetNode_parentMatchesOverride() {
        val view = View(context)
        val parentOverride = View(context)
        val helper = TestExploreByTouchHelper(view, parentOverride)

        val node: AccessibilityNodeInfo? = helper.getAccessibilityNodeProvider(view)!!
            .createAccessibilityNodeInfo(TestExploreByTouchHelper.VIRTUAL_VIEW_ID)

        val expectedId = AccessibilityNodeInfo.makeNodeId(parentOverride.accessibilityViewId,
            AccessibilityNodeProvider.HOST_VIEW_ID)
        assertThat(node!!.parentNodeId).isEqualTo(expectedId)
    }

    @Test
    @DisableFlags(Flags.FLAG_EXPLORE_BY_TOUCH_STOP_OVERWRITING_CLIENT_PARENT)
    fun testGetNode_parentDoesNotMatchOverride() {
        val view = View(context)
        val parentOverride = View(context)
        val helper = TestExploreByTouchHelper(view, parentOverride)

        val node: AccessibilityNodeInfo? = helper.getAccessibilityNodeProvider(view)!!
            .createAccessibilityNodeInfo(TestExploreByTouchHelper.VIRTUAL_VIEW_ID)

        val expectedId = AccessibilityNodeInfo.makeNodeId(view.accessibilityViewId,
            AccessibilityNodeProvider.HOST_VIEW_ID)
        assertThat(node!!.parentNodeId).isEqualTo(expectedId)
    }
}

private class TestExploreByTouchHelper(forView: View, val parentOverride: View) : ExploreByTouchHelper(forView) {
    override fun getVirtualViewAt(x: Float, y: Float): Int {
        return VIRTUAL_VIEW_ID
    }

    override fun getVisibleVirtualViews(virtualViewIds: IntArray?) {
        virtualViewIds?.clear()
        virtualViewIds?.add(VIRTUAL_VIEW_ID)
    }

    override fun onPopulateEventForVirtualView(
        virtualViewId: Int,
        event: AccessibilityEvent?
    ) {}

    override fun onPopulateNodeForVirtualView(
        virtualViewId: Int,
        node: AccessibilityNodeInfo?
    ) {
        node!!.setParent(parentOverride)
        node.setBoundsInParent(PARENT_BOUNDS)
        node.text = NODE_TEXT
    }

    override fun onPerformActionForVirtualView(
        virtualViewId: Int,
        action: Int,
        arguments: Bundle?
    ): Boolean {
        return false
    }

    companion object {
        val VIRTUAL_VIEW_ID: Int = 1
        val NODE_TEXT: String = "TEXT"
        val PARENT_BOUNDS = Rect(0, 0, 1, 1)
    }
}