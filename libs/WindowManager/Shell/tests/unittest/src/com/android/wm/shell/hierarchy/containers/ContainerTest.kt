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
package com.android.wm.shell.hierarchy.containers

import android.app.ActivityManager
import android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.window.TransitionInfo
import android.window.WindowContainerToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.PresentationState
import com.android.wm.shell.hierarchy.modes.StubMode
import com.android.wm.shell.hierarchy.properties.ContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [Container].
 *
 * Build/Install/Run: atest WMShellUnitTests:ContainerTest
 */
@EnableFlags(FLAG_ENABLE_SHELL_MODES)
@SmallTest
@RunWith(AndroidJUnit4::class)
class ContainerTest : ShellTestCase() {

    private val hierarchy = ContainerHierarchy()

    @Test
    fun testSetParent_addsToParentChildren() {
        val parent = createParentContainer()
        val child = StubContainer()
        child.parent = parent
        assertThat(parent.children).contains(child)
    }

    @Test
    fun testSetParent_null_removesFromParentChildren() {
        val parent = createParentContainer()
        val child = StubContainer()
        child.parent = parent
        child.parent = null
        assertThat(parent.children).doesNotContain(child)
    }

    @Test
    fun testReorderChild() {
        val parent = createParentContainer()
        val child1 = StubContainer()
        val child2 = StubContainer()
        val child3 = StubContainer()
        child1.parent = parent
        child2.parent = parent
        child3.parent = parent

        // Initially 1, 2, 3
        assertThat(parent.children).containsExactly(child1, child2, child3).inOrder()

        // Move 1 to top
        parent.reorderChild(child1, true /* toTop */)
        assertThat(parent.children).containsExactly(child2, child3, child1).inOrder()

        // Move 3 to bottom
        parent.reorderChild(child3, false /* toTop */)
        assertThat(parent.children).containsExactly(child3, child2, child1).inOrder()
    }

    @Test
    fun testReorderChild_notAChild_throwsException() {
        val parent = createParentContainer()
        val child = StubContainer()

        assertThrows(IllegalArgumentException::class.java) {
            parent.reorderChild(child, true /* toTop */)
        }
    }

    private fun createParentContainer(): Container {
        val parent = StubContainer()
        parent.parent = hierarchy.root
        return parent
    }

    @Test
    fun testReorderChild_mixedNormalAndAlwaysOnTopContainers() {
        val parent = createParentContainer()
        val normal1 = StubContainer(WindowContainerToken.createProxy("normal1"))
        val normal2 = StubContainer(WindowContainerToken.createProxy("normal2"))
        val alwaysOnTop1 =
            StubContainer(
                WindowContainerToken.createProxy("alwaysOnTop1"),
                ContainerProperties().apply {
                    // Always on top is only supported for multi-window containers
                    config.windowConfiguration.windowingMode = WINDOWING_MODE_MULTI_WINDOW
                    config.windowConfiguration.isAlwaysOnTop = true
                },
            )
        val alwaysOnTop2 =
            StubContainer(
                WindowContainerToken.createProxy("alwaysOnTop2"),
                ContainerProperties().apply {
                    // Always on top is only supported for multi-window containers
                    config.windowConfiguration.windowingMode = WINDOWING_MODE_MULTI_WINDOW
                    config.windowConfiguration.isAlwaysOnTop = true
                },
            )

        // Initial order: normal1, alwaysOnTop1, normal2
        normal1.parent = parent
        alwaysOnTop1.parent = parent
        normal2.parent = parent

        // Reorder normal container to top (should stay below always-on-top containers)
        parent.reorderChild(normal2, true)
        assertThat(parent.children).containsExactly(normal1, normal2, alwaysOnTop1).inOrder()

        // Add second always-on-top container and move the first one to top
        alwaysOnTop2.parent = parent
        parent.reorderChild(alwaysOnTop1, true)
        assertThat(parent.children)
            .containsExactly(normal1, normal2, alwaysOnTop2, alwaysOnTop1)
            .inOrder()

        // Reorder always-on-top container to bottom (should stay above normal containers)
        parent.reorderChild(alwaysOnTop1, false)
        assertThat(parent.children)
            .containsExactly(normal1, normal2, alwaysOnTop1, alwaysOnTop2)
            .inOrder()

        // Reorder normal container to bottom
        parent.reorderChild(normal2, false)
        assertThat(parent.children)
            .containsExactly(normal2, normal1, alwaysOnTop1, alwaysOnTop2)
            .inOrder()
    }

    @Test
    fun testReorderChild_onlyNormalContainers() {
        val parent = createParentContainer()
        val normal1 = StubContainer()
        val normal2 = StubContainer()

        // Reorder when there is only a single normal child
        normal1.parent = parent
        parent.reorderChild(normal1, true)
        assertThat(parent.children).containsExactly(normal1).inOrder()

        // Reorder when children list consists of only normal containers
        normal2.parent = parent
        parent.reorderChild(normal1, true)
        assertThat(parent.children).containsExactly(normal2, normal1).inOrder()
        parent.reorderChild(normal1, false)
        assertThat(parent.children).containsExactly(normal1, normal2).inOrder()
    }

    @Test
    fun testReorderChild_onlyAlwaysOnTopContainers() {
        val parent = createParentContainer()
        val alwaysOnTop1 =
            StubContainer(
                window =
                    ContainerProperties().apply { config.windowConfiguration.isAlwaysOnTop = true }
            )
        val alwaysOnTop2 =
            StubContainer(
                window =
                    ContainerProperties().apply { config.windowConfiguration.isAlwaysOnTop = true }
            )

        // Initial order: alwaysOnTop1, alwaysOnTop2
        alwaysOnTop1.parent = parent
        alwaysOnTop2.parent = parent

        // Reorder when children list consists of only always-on-top containers
        parent.reorderChild(alwaysOnTop1, true)
        assertThat(parent.children).containsExactly(alwaysOnTop2, alwaysOnTop1).inOrder()
        parent.reorderChild(alwaysOnTop1, false)
        assertThat(parent.children).containsExactly(alwaysOnTop1, alwaysOnTop2).inOrder()
    }

    @Test
    fun testReorderChild_reordersAncestors() {
        val grandparent = createParentContainer()
        val parent1 = StubContainer(WindowContainerToken.createProxy("parent1"))
        val parent2 = StubContainer(WindowContainerToken.createProxy("parent2"))
        val child1 = StubContainer(WindowContainerToken.createProxy("child1"))
        val child2 = StubContainer(WindowContainerToken.createProxy("child2"))

        parent1.parent = grandparent
        parent2.parent = grandparent
        child1.parent = parent1
        child2.parent = parent2

        // Initial order of grandparent children: parent1, parent2
        assertThat(grandparent.children).containsExactly(parent1, parent2).inOrder()

        // Reorder child1 to top and verify ancestor is reordered
        parent1.reorderChild(child1, true)
        assertThat(grandparent.children).containsExactly(parent2, parent1).inOrder()

        // Reorder child1 to bottom and verify ancestor is reorderd
        parent1.reorderChild(child1, false)
        assertThat(grandparent.children).containsExactly(parent1, parent2).inOrder()
    }

    @Test
    fun testUpdateFromWindowChange_copiesLeashAndReleasesOld() {
        val root = createParentContainer()
        val container = StubContainer()
        container.parent = root

        // Set up an initial leash to verify it gets released
        val oldLeash = SurfaceControl()
        container.leash = oldLeash

        // Create a Transition Change with a new leash
        val changeLeash = SurfaceControl()
        val change = TransitionInfo.Change(container.token, changeLeash)

        container.updateFromWindowChange(root, change)

        // Verify the old leash was released to prevent resource leaks
        assertThat(oldLeash.isValid).isFalse()

        // Verify the new leash is a copy (different instance) of the transition leash
        assertThat(container.leash).isNotSameInstanceAs(changeLeash)
    }

    @Test
    fun testGetState() {
        val container = StubContainer()
        val mockState =
            object : PresentationState {
                override fun getId() = "MockState"
            }

        // Case 1: Setting a non-null state returns that state
        container.state = mockState
        assertThat(container.state).isEqualTo(mockState)

        // Case 2: Null state returns default mode state if set
        container.state = null
        val defaultState =
            object : PresentationState {
                override fun getId() = "DefaultState"
            }
        val modeWithDefault =
            object : StubMode() {
                override fun getDefaultState() = defaultState
            }
        container.mode = modeWithDefault
        assertThat(container.state).isEqualTo(defaultState)

        // Case 3: Null state returns null if mode has no specified default state
        container.mode = object : Mode {}
        assertThat(container.state).isNull()

        // Case 4: Null state returns null if mode is null
        container.mode = null
        assertThat(container.state).isNull()
    }

    @Test
    fun testToList_singleContainer_returnsSelf() {
        val container = Container(name = "container")
        assertThat(container.toList()).containsExactly(container)
    }

    @Test
    fun testToList_withChildren_returnsParentAndChildren() {
        val parent = Container(name = "parent")
        val child1 = Container(name = "child1").apply { this.parent = parent }
        val child2 = Container(name = "child2").apply { this.parent = parent }

        assertThat(parent.toList()).containsExactly(parent, child1, child2).inOrder()
        assertThat(child1.toList()).containsExactly(child1)
        assertThat(child2.toList()).containsExactly(child2)
    }

    @Test
    fun testToList_nestedHierarchy_returnsBfsOrder() {
        val parent = Container(name = "parent")
        val child1 = Container(name = "child1").apply { this.parent = parent }
        val child2 = Container(name = "child2").apply { this.parent = parent }
        val grandchild1 = Container(name = "grandchild1").apply { this.parent = child1 }
        val grandchild2 = Container(name = "grandchild2").apply { this.parent = child1 }
        val grandchild3 = Container(name = "grandchild3").apply { this.parent = child2 }

        assertThat(parent.toList())
            .containsExactly(parent, child1, child2, grandchild1, grandchild2, grandchild3)
            .inOrder()
    }

    @Test
    fun testFindContainer_matchesRoot() {
        val container = Container()
        val actual = container.findContainer { it == container }
        assertThat(actual).isEqualTo(container)
    }

    @Test
    fun testFindContainer_matchesChild() {
        val parent = Container()
        val child = Container()
        child.parent = parent
        val actual = parent.findContainer { it == child }
        assertThat(actual).isEqualTo(child)
    }

    @Test
    fun testFindContainer_matchesGrandchild() {
        val parent = Container()
        val child = Container()
        val grandchild = Container()
        child.parent = parent
        grandchild.parent = child
        val actual = parent.findContainer { it == grandchild }
        assertThat(actual).isEqualTo(grandchild)
    }

    @Test
    fun testFindContainer_noMatch_returnsNull() {
        val container = Container()
        val actual = container.findContainer { false }
        assertThat(actual).isNull()
    }

    @Test
    fun testFindContainer_returnsFirstMatch_bfsOrder() {
        val parent = Container(name = "parent")
        val child1 = Container(name = "child1").apply { this.parent = parent }
        val child2 = Container(name = "child2").apply { this.parent = parent }
        val grandchild = Container(name = "grandchild").apply { this.parent = child1 }

        // Predicate matches child2 and grandchild
        val predicate: (Container) -> Boolean = {
            it.name.startsWith("child2") || it.name.startsWith("grandchild")
        }

        // BFS should find child2 (depth 1) before grandchild (depth 2)
        val actual = parent.findContainer(predicate)
        assertThat(actual).isEqualTo(child2)
    }

    @Test
    fun testFindParent_matchesSelf() {
        val container = Container()
        val actual = container.findParent { it == container }
        assertThat(actual).isEqualTo(container)
    }

    @Test
    fun testFindParent_matchesParent() {
        val parent = Container()
        val child = Container()
        child.parent = parent
        val actual = child.findParent { it == parent }
        assertThat(actual).isEqualTo(parent)
    }

    @Test
    fun testFindParent_matchesGrandparent() {
        val grandparent = Container()
        val parent = Container()
        val child = Container()
        parent.parent = grandparent
        child.parent = parent
        val actual = child.findParent { it == grandparent }
        assertThat(actual).isEqualTo(grandparent)
    }

    @Test
    fun testFindParent_noMatch_returnsNull() {
        val grandparent = Container()
        val parent = Container()
        val child = Container()
        parent.parent = grandparent
        child.parent = parent
        val actual = child.findParent { false }
        assertThat(actual).isNull()
    }

    @Test
    fun testFindParent_returnsClosestMatch() {
        val grandparent = Container(name = "grandparent")
        val parent = Container(name = "parent")
        val child = Container(name = "child")
        parent.parent = grandparent
        child.parent = parent

        // Predicate matches both parent and grandparent
        val predicate: (Container) -> Boolean = { it.name.contains("parent") }

        // Should return "parent" as it is closer than "grandparent"
        val actual = child.findParent(predicate)
        assertThat(actual).isEqualTo(parent)
    }

    @Test
    fun testHasMode_default_returnsFalse() {
        val container = Container()
        assertThat(container.hasMode()).isFalse()
    }

    @Test
    fun testHasMode_withMode_returnsTrue() {
        val container = Container()
        container.mode = object : Mode {}
        assertThat(container.hasMode()).isTrue()
    }

    @Test
    fun testSameTokenPredicate_matchesCorrectToken() {
        val token = WindowContainerToken.createProxy("token")
        val container = Container(token = token)
        val predicate = Container.byToken(token)
        assertThat(predicate(container)).isTrue()
    }

    @Test
    fun testSameTokenPredicate_doesNotMatchDifferentToken() {
        val token1 = WindowContainerToken.createProxy("token1")
        val token2 = WindowContainerToken.createProxy("token2")
        val container = Container(token = token1)
        val predicate = Container.byToken(token2)
        assertThat(predicate(container)).isFalse()
    }

    @Test
    fun testSameDisplayIdPredicate_matchesCorrectDisplayId() {
        val displayId = 1
        val displayContainer = Container(props = DisplayContainerProperties(displayId))
        val predicate = Container.byDisplayId(displayId)
        assertThat(predicate(displayContainer)).isTrue()
    }

    @Test
    fun testSameDisplayIdPredicate_doesNotMatchDifferentDisplayId() {
        val displayId1 = 1
        val displayId2 = 2
        val displayContainer = Container(props = DisplayContainerProperties(displayId1))
        val predicate = Container.byDisplayId(displayId2)
        assertThat(predicate(displayContainer)).isFalse()
    }

    @Test
    fun testSameDisplayIdPredicate_doesNotMatchNonDisplayContainer() {
        val displayId = 1
        val nonDisplayContainer = Container()
        val predicate = Container.byDisplayId(displayId)
        assertThat(predicate(nonDisplayContainer)).isFalse()
    }

    @Test
    fun testByTaskIdPredicate_matchesCorrectTaskId() {
        val taskId = 1
        val taskInfo = ActivityManager.RunningTaskInfo()
        taskInfo.taskId = taskId
        val taskContainer = Container(props = TaskContainerProperties(taskInfo))
        val predicate = Container.byTaskId(taskId)
        assertThat(predicate(taskContainer)).isTrue()
    }

    @Test
    fun testByTaskIdPredicate_doesNotMatchDifferentTaskId() {
        val taskId1 = 1
        val taskId2 = 2
        val taskInfo = ActivityManager.RunningTaskInfo()
        taskInfo.taskId = taskId1
        val taskContainer = Container(props = TaskContainerProperties(taskInfo))
        val predicate = Container.byTaskId(taskId2)
        assertThat(predicate(taskContainer)).isFalse()
    }

    @Test
    fun testByTaskIdPredicate_doesNotMatchNonTaskContainer() {
        val taskId = 1
        val nonTaskContainer = Container()
        val predicate = Container.byTaskId(taskId)
        assertThat(predicate(nonTaskContainer)).isFalse()
    }
}
