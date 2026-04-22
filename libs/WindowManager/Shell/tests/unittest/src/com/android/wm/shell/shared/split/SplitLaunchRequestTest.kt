/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.shared.split

import android.app.PendingIntent
import android.content.pm.ShortcutInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.wm.shell.shared.split.SplitLaunchRequest.Builder.Companion.ORIENTATION_HORIZONTAL
import com.android.wm.shell.shared.split.SplitLaunchRequest.Builder.Companion.ORIENTATION_VERTICAL
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock

@RunWith(AndroidJUnit4::class)
class SplitLaunchRequestTest {

    private lateinit var shortcutInfoA: ShortcutInfo
    private lateinit var shortcutInfoB: ShortcutInfo
    private lateinit var shortcutInfoC: ShortcutInfo
    private lateinit var pendingIntentA: PendingIntent

    @Before
    fun setUp() {
        shortcutInfoA = mock(ShortcutInfo::class.java)
        shortcutInfoB = mock(ShortcutInfo::class.java)
        shortcutInfoC = mock(ShortcutInfo::class.java)
        pendingIntentA = mock(PendingIntent::class.java)
    }

    @Test
    fun testBuilder_addLeafByShortcut() {
        val request = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.5f, shortcutInfoA)
            .build() as SplitLaunchRequest.Branch

        assertEquals(1, request.children.size)
        val leaf = request.children[0] as SplitLaunchRequest.Leaf.ByShortcut
        assertEquals(0.5f, leaf.weight, 0.01f)
        assertEquals(shortcutInfoA, leaf.shortcutInfo)
    }

    @Test
    fun testBuilder_addLeafByTaskId() {
        val request = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByTaskId(0.5f, 123)
            .build() as SplitLaunchRequest.Branch

        assertEquals(1, request.children.size)
        val leaf = request.children[0] as SplitLaunchRequest.Leaf.ByTaskId
        assertEquals(0.5f, leaf.weight, 0.01f)
        assertEquals(123, leaf.taskId)
    }

    @Test
    fun testBuilder_addLeafByPendingIntent() {
        val request = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByPendingIntent(0.5f, pendingIntentA)
            .build() as SplitLaunchRequest.Branch

        assertEquals(1, request.children.size)
        val leaf = request.children[0] as SplitLaunchRequest.Leaf.ByPendingIntent
        assertEquals(0.5f, leaf.weight, 0.01f)
        assertEquals(pendingIntentA, leaf.pendingIntent)
    }

    @Test
    fun testBuilder_addNode() {
        val innerRequest = SplitLaunchRequest.Builder(ORIENTATION_VERTICAL)
            .addLeafByShortcut(1.0f, shortcutInfoB)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.3f, shortcutInfoA)
            .addNode(0.7f, innerRequest)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, outerRequest.children.size)
        assertEquals(0.7f, outerRequest.children[1].weight, 0.01f)
        assertEquals(innerRequest.copyWithWeight(0.7f), outerRequest.children[1])
    }

    @Test
    fun testBuilder_normalizesWeights() {
        // Weights add up to 2.0f, should be normalized to 0.25f and 0.75f
        val request = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.5f, shortcutInfoA)
            .addLeafByShortcut(1.5f, shortcutInfoB)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, request.children.size)
        assertEquals(0.25f, request.children[0].weight, 0.01f)
        assertEquals(0.75f, request.children[1].weight, 0.01f)
    }

    @Test
    fun testBuilder_nestedTwoByOneLayout() {
        val innerRequest = SplitLaunchRequest.Builder(ORIENTATION_VERTICAL)
            .addLeafByShortcut(0.5f, shortcutInfoB)
            .addLeafByShortcut(0.5f, shortcutInfoC)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByShortcut(0.5f, shortcutInfoA)
            .addNode(0.5f, innerRequest)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, outerRequest.children.size)
        // Verify shortcut A
        val leafA = outerRequest.children[0] as SplitLaunchRequest.Leaf.ByShortcut
        assertEquals(shortcutInfoA, leafA.shortcutInfo)
        // Verify inner layout
        val inner = outerRequest.children[1] as SplitLaunchRequest.Branch
        assertEquals(2, inner.children.size)
        val leafB = inner.children[0] as SplitLaunchRequest.Leaf.ByShortcut
        val leafC = inner.children[1] as SplitLaunchRequest.Leaf.ByShortcut
        assertEquals(shortcutInfoB, leafB.shortcutInfo)
        assertEquals(shortcutInfoC, leafC.shortcutInfo)
    }

    @Test
    fun testBuilder_nestedOneByTwoLayout() {
        val innerRequest = SplitLaunchRequest.Builder(ORIENTATION_VERTICAL)
            .addLeafByShortcut(0.5f, shortcutInfoA)
            .addLeafByShortcut(0.5f, shortcutInfoB)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addNode(0.5f, innerRequest)
            .addLeafByShortcut(0.5f, shortcutInfoC)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, outerRequest.children.size)
        // Verify inner layout
        val inner = outerRequest.children[0] as SplitLaunchRequest.Branch
        assertEquals(2, inner.children.size)
        val leafA = inner.children[0] as SplitLaunchRequest.Leaf.ByShortcut
        val leafB = inner.children[1] as SplitLaunchRequest.Leaf.ByShortcut
        assertEquals(shortcutInfoA, leafA.shortcutInfo)
        assertEquals(shortcutInfoB, leafB.shortcutInfo)
        // Verify shortcut C
        val leafC = outerRequest.children[1] as SplitLaunchRequest.Leaf.ByShortcut
        assertEquals(shortcutInfoC, leafC.shortcutInfo)
    }
}
