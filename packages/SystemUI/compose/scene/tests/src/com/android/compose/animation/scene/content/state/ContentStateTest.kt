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

package com.android.compose.animation.scene.content.state

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.animation.scene.MutableSceneTransitionLayoutStateForTests
import com.android.compose.animation.scene.TestElements
import com.android.compose.animation.scene.TestScenes.SceneA
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContentStateTest {

    @Test
    fun nestedElementToState__nestedElementRefCount_prevents_remove_after_added_twice() = runTest {
        val contentState = ContentState()
        val elementKey = TestElements.Foo
        val childState = MutableSceneTransitionLayoutStateForTests(SceneA)

        // Add once
        contentState.addNestedElement(elementKey, childState)
        assertThat(contentState.nestedElementToState[elementKey]).isEqualTo(childState)

        // Add twice
        contentState.addNestedElement(elementKey, childState)
        assertThat(contentState.nestedElementToState[elementKey]).isEqualTo(childState)

        // Remove once
        contentState.removeNestedElement(elementKey)
        assertThat(contentState.nestedElementToState[elementKey]).isEqualTo(childState)

        // Remove twice
        contentState.removeNestedElement(elementKey)
        assertThat(contentState.nestedElementToState[elementKey]).isNull()
    }
}
