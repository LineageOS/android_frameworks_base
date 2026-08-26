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

package com.android.server.devicepolicy.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class BipartiteGraphTest {

    private lateinit var graph: BipartiteGraph<String, Int, String>

    @Before
    fun setUp() {
        graph = BipartiteGraph()
    }

    @Test
    fun addLeftNode_new_success() {
        assertThat(graph.addLeftNode("A")).isTrue()
        assertThat(graph.containsLeftNode("A")).isTrue()
    }

    @Test
    fun addLeftNode_existing_noEffect() {
        assertThat(graph.addLeftNode("A")).isTrue()
        assertThat(graph.addLeftNode("A")).isFalse()
        assertThat(graph.containsLeftNode("A")).isTrue()
    }

    @Test
    fun removeLeftNode_nonExistent_returnsFalse() {
        assertThat(graph.removeLeftNode("A")).isFalse()
    }

    @Test
    fun removeRightNode_nonExistent_returnsFalse() {
        assertThat(graph.removeRightNode(1)).isFalse()
    }

    @Test
    fun removeLeftNode_withEdges_removesEdgesAndReturnsThem() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        assertThat(graph.removeLeftNode("A")).isTrue()

        assertThat(graph.containsLeftNode("A")).isFalse()
        assertThat(graph.getLeftNodes(1, "rule1")).isEmpty()
    }

    @Test
    fun addRightNode_new_success() {
        assertThat(graph.addRightNode(1)).isTrue()
        assertThat(graph.containsRightNode(1)).isTrue()
    }

    @Test
    fun addRightNode_existing_noEffect() {
        assertThat(graph.addRightNode(1)).isTrue()
        assertThat(graph.addRightNode(1)).isFalse()
        assertThat(graph.containsRightNode(1)).isTrue()
    }

    @Test
    fun removeRightNode_withEdges_removesEdgesAndReturnsThem() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        assertThat(graph.removeRightNode(1)).isTrue()

        assertThat(graph.containsRightNode(1)).isFalse()
        assertThat(graph.getRightNodes("A", "rule1")).isEmpty()
    }

    @Test
    fun addEdge_success() {
        graph.addLeftNode("A")
        graph.addRightNode(1)

        assertThat(graph.addEdge("A", "rule1", 1)).isTrue()
        assertThat(graph.getRightNodes("A", "rule1")).containsExactly(1)
        assertThat(graph.getLeftNodes(1, "rule1")).containsExactly("A")
    }

    @Test
    fun addEdge_missingNodes_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.addEdge("A", "rule1", 1)
        }
    }

    @Test
    fun addEdge_existingEdge_returnsFalse() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        assertThat(graph.addEdge("A", "rule1", 1)).isFalse()
    }

    @Test
    fun removeEdge_success() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        assertThat(graph.removeEdge("A", "rule1", 1)).isTrue()
        assertThat(graph.getRightNodes("A", "rule1")).isEmpty()
    }

    @Test
    fun removeEdge_missingEdge_returnsFalse() {
        graph.addLeftNode("A")
        graph.addRightNode(1)

        assertThat(graph.removeEdge("A", "rule1", 1)).isFalse()
        assertThat(graph.getLeftEdgeValues("A")).isEmpty()
    }

    @Test
    fun getLeftEdgeValues_afterRemoveEdge_isEmpty() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        graph.removeEdge("A", "rule1", 1)

        assertThat(graph.getLeftEdgeValues("A")).isEmpty()
    }

    @Test
    fun getRightEdgeValues_afterRemoveEdge_isEmpty() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        graph.removeEdge("A", "rule1", 1)

        assertThat(graph.getRightEdgeValues(1)).isEmpty()
    }

    @Test
    fun getRightEdgeValues_afterRemoveLeftNode_prunesEmpty() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        graph.removeLeftNode("A")

        assertThat(graph.getRightEdgeValues(1)).isEmpty()
    }

    @Test
    fun getLeftEdgeValues_afterRemoveRightNode_prunesEmpty() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)

        graph.removeRightNode(1)

        assertThat(graph.getLeftEdgeValues("A")).isEmpty()
    }

    @Test
    fun getLeftEdgeValues_afterRemoveEdge_retainsValueIfOtherNodesConnected() {
        graph.addLeftNode("A")
        graph.addRightNode(1)
        graph.addRightNode(2)
        graph.addEdge("A", "rule1", 1)
        graph.addEdge("A", "rule1", 2)

        graph.removeEdge("A", "rule1", 1)

        assertThat(graph.getLeftEdgeValues("A")).containsExactly("rule1")
    }

    @Test
    fun getRightEdgeValues_afterRemoveEdge_retainsValueIfOtherNodesConnected() {
        graph.addLeftNode("A")
        graph.addLeftNode("B")
        graph.addRightNode(1)
        graph.addEdge("A", "rule1", 1)
        graph.addEdge("B", "rule1", 1)

        graph.removeEdge("A", "rule1", 1)

        assertThat(graph.getRightEdgeValues(1)).containsExactly("rule1")
    }

    @Test
    fun addEdge_missingLeftNode_throws() {
        graph.addRightNode(1)
        assertThrows(IllegalArgumentException::class.java) {
            graph.addEdge("A", "rule1", 1)
        }
    }

    @Test
    fun addEdge_missingRightNode_throws() {
        graph.addLeftNode("A")
        assertThrows(IllegalArgumentException::class.java) {
            graph.addEdge("A", "rule1", 1)
        }
    }

    @Test
    fun removeEdge_missingNodes_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.removeEdge("A", "rule1", 1)
        }
    }

    @Test
    fun removeEdge_missingLeftNode_throws() {
        graph.addRightNode(1)
        assertThrows(IllegalArgumentException::class.java) {
            graph.removeEdge("A", "rule1", 1)
        }
    }

    @Test
    fun removeEdge_missingRightNode_throws() {
        graph.addLeftNode("A")
        assertThrows(IllegalArgumentException::class.java) {
            graph.removeEdge("A", "rule1", 1)
        }
    }

    @Test
    fun getLeftNodes_missingNode_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.getLeftNodes(1, "rule1")
        }
    }

    @Test
    fun getRightNodes_missingNode_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.getRightNodes("A", "rule1")
        }
    }

    @Test
    fun getLeftEdgeValues_missingNode_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.getLeftEdgeValues("A")
        }
    }

    @Test
    fun getRightEdgeValues_missingNode_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            graph.getRightEdgeValues(1)
        }
    }

    @Test
    fun getLeftNodes_returnsAllLeftNodes() {
        assertThat(graph.leftNodes).isEmpty()

        graph.addLeftNode("A")
        graph.addLeftNode("B")

        assertThat(graph.leftNodes).containsExactly("A", "B")

        graph.removeLeftNode("A")
        assertThat(graph.leftNodes).containsExactly("B")
    }

    @Test
    fun getRightNodes_returnsAllRightNodes() {
        assertThat(graph.rightNodes).isEmpty()

        graph.addRightNode(1)
        graph.addRightNode(2)

        assertThat(graph.rightNodes).containsExactly(1, 2)

        graph.removeRightNode(1)
        assertThat(graph.rightNodes).containsExactly(2)
    }

}
