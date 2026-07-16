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
package com.android.wm.shell.hierarchy

import android.window.WindowContainerToken
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.properties.RootContainerProperties

/**
 * The hierarchy of containers being managed by Shell. This hierarchy should only be modified from
 * requests on the HierarchyUpdateRequester.
 */
class ContainerHierarchy {
    /**
     * The ordering of the hierarchy closely matches the WindowManager & SurfaceFlinger hierarchy,
     * children are listed in z-order from bottom to top.
     */
    var root: Container =
        Container(WindowContainerToken.createProxy(":root"), RootContainerProperties())

    //
    // Hierarchy convenience methods
    //

    /** Returns a container with the given token. */
    fun getContainer(token: WindowContainerToken): Container? =
        root.findContainer(Container.byToken(token))

    /** Returns the display container with the given displayId. */
    fun getDisplay(displayId: Int): Container? =
        root.findContainer(Container.byDisplayId(displayId))

    /** Returns the display area container with the given displayId. */
    fun getTaskDisplayArea(displayId: Int): Container? {
        val displayAreas = mutableListOf<Container>()
        forEachContainer(
            root,
            {},
            { c ->
                if (!c.isDisplayArea()) {
                    return@forEachContainer false
                }
                val display = c.findParent(Container::isDisplay)!!
                return@forEachContainer display.displayProps().displayId == displayId
            },
            displayAreas,
        )
        return displayAreas.firstOrNull()
    }

    /** Returns the task container with the given taskId. */
    fun getTask(taskId: Int): Container? {
        return root.findContainer(Container.byTaskId(taskId))
    }

    /** Returns a list of containers in top-down breadth-first traversal order. */
    fun toContainerList(): List<Container> = root.toList()

    /**
     * Breadth-first traversal of container hierarchy starting at the given container as the root,
     * applying the test function to each container. If the test function returns true, then it will
     * be added to the collector list, and the consumer function will be called with that container.
     * If no test function is specified, then every container will be added to the collector list
     * and called on the consumer function.
     *
     * This can be used for things like:
     * - Applying logic to all containers (ie. test fn always returns true, consumer applies it)
     * - Finding containers satisfying some heuristic (ie. in the test fn)
     * - or any combination of the above
     *
     * The provided consumer must NOT manipulate the hierarchy, otherwise it can lead to a
     * concurrent modification exception since we are actively iterating the hierarchy as well.
     */
    private fun forEachContainer(
        root: Container,
        consumer: (Container) -> Unit,
        test: ((Container) -> Boolean)? = null,
        collector: MutableCollection<Container>? = null,
    ) {
        var index = 0
        val containers = mutableListOf(root)
        while (index < containers.size) {
            val candidate = containers[index]
            if (test == null || test(candidate)) {
                consumer(candidate)
                collector?.add(candidate)
            }
            containers.addAll(candidate.children)
            index++
        }
    }
}
