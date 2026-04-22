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
import android.content.Intent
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

    private lateinit var intentA: Intent
    private lateinit var intentB: Intent
    private lateinit var intentC: Intent
    private lateinit var pendingIntentA: PendingIntent

    @Before
    fun setUp() {
        intentA = mock(Intent::class.java)
        intentB = mock(Intent::class.java)
        intentC = mock(Intent::class.java)
        pendingIntentA = mock(PendingIntent::class.java)
    }

    @Test
    fun testBuilder_addLeafByIntent() {
        val request = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByIntent(0.5f, intentA)
            .build() as SplitLaunchRequest.Branch

        assertEquals(1, request.children.size)
        val leaf = request.children[0] as SplitLaunchRequest.Leaf.ByIntent
        assertEquals(0.5f, leaf.weight, 0.01f)
        assertEquals(intentA, leaf.intent)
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
            .addLeafByIntent(1.0f, intentB)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByIntent(0.3f, intentA)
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
            .addLeafByIntent(0.5f, intentA)
            .addLeafByIntent(1.5f, intentB)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, request.children.size)
        assertEquals(0.25f, request.children[0].weight, 0.01f)
        assertEquals(0.75f, request.children[1].weight, 0.01f)
    }

    @Test
    fun testBuilder_nestedTwoByOneLayout() {
        val innerRequest = SplitLaunchRequest.Builder(ORIENTATION_VERTICAL)
            .addLeafByIntent(0.5f, intentB)
            .addLeafByIntent(0.5f, intentC)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addLeafByIntent(0.5f, intentA)
            .addNode(0.5f, innerRequest)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, outerRequest.children.size)
        // Verify intent A
        val leafA = outerRequest.children[0] as SplitLaunchRequest.Leaf.ByIntent
        assertEquals(intentA, leafA.intent)
        // Verify inner layout
        val inner = outerRequest.children[1] as SplitLaunchRequest.Branch
        assertEquals(2, inner.children.size)
        val leafB = inner.children[0] as SplitLaunchRequest.Leaf.ByIntent
        val leafC = inner.children[1] as SplitLaunchRequest.Leaf.ByIntent
        assertEquals(intentB, leafB.intent)
        assertEquals(intentC, leafC.intent)
    }

    @Test
    fun testBuilder_nestedOneByTwoLayout() {
        val innerRequest = SplitLaunchRequest.Builder(ORIENTATION_VERTICAL)
            .addLeafByIntent(0.5f, intentA)
            .addLeafByIntent(0.5f, intentB)
            .build()

        val outerRequest = SplitLaunchRequest.Builder(ORIENTATION_HORIZONTAL)
            .addNode(0.5f, innerRequest)
            .addLeafByIntent(0.5f, intentC)
            .build() as SplitLaunchRequest.Branch

        assertEquals(2, outerRequest.children.size)
        // Verify inner layout
        val inner = outerRequest.children[0] as SplitLaunchRequest.Branch
        assertEquals(2, inner.children.size)
        val leafA = inner.children[0] as SplitLaunchRequest.Leaf.ByIntent
        val leafB = inner.children[1] as SplitLaunchRequest.Leaf.ByIntent
        assertEquals(intentA, leafA.intent)
        assertEquals(intentB, leafB.intent)
        // Verify intent C
        val leafC = outerRequest.children[1] as SplitLaunchRequest.Leaf.ByIntent
        assertEquals(intentC, leafC.intent)
    }
}
