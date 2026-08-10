/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.display

import android.hardware.display.DisplayTopology
import android.hardware.display.DisplayTopology.POSITION_LEFT
import android.hardware.display.DisplayTopology.POSITION_RIGHT
import android.hardware.display.DisplayTopologyGraph
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.util.SparseArray
import android.view.Display
import android.view.DisplayInfo
import com.android.server.display.DisplayDeviceInfo.FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
import com.android.server.display.feature.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class DisplayTopologyCoordinatorTest {
    private lateinit var coordinator: DisplayTopologyCoordinator
    private lateinit var displayInfos: List<DisplayInfo>
    private lateinit var displayDeviceInfos: MutableList<DisplayDeviceInfo?>
    private val topologyChangeExecutor = Runnable::run

    private lateinit var uniqueIdToDisplayIdMapping: Map<String, Int>
    private lateinit var displayIdToUniqueIdMapping: SparseArray<String>

    private val mockTopologyStoreManager = mock<DisplayTopologyStoreManager>()
    private val mockTopology = mock<DisplayTopology>()
    private val mockTopologyCopy = mock<DisplayTopology>()
    private val mockTopologyGraph = mock<DisplayTopologyGraph>()
    private val mockIsExtendedDisplayAllowed = mock<() -> Boolean>()
    private val mockShouldIncludeDefaultDisplayInTopology = mock<() -> Boolean>()
    private val mockTopologySavedCallback = mock<() -> Unit>()
    private val mockTopologyChangedCallback =
        mock<(android.util.Pair<DisplayTopology, DisplayTopologyGraph>) -> Unit>()

    @get:Rule val setFlagsRule = SetFlagsRule()

    private var defaultPosition = POSITION_RIGHT

    @Before
    fun setUp() {
        displayInfos = (0..<10).map { i ->
            DisplayInfo().apply {
                displayId = i
                uniqueId = "uniqueId$i"
                displayGroupId = Display.DEFAULT_DISPLAY_GROUP
                logicalWidth = i * 300
                logicalHeight = i * 200
                logicalDensityDpi = i * 100
                type = Display.TYPE_EXTERNAL
            }
        }
        displayDeviceInfos = displayInfos.mapTo(mutableListOf()) {
            DisplayDeviceInfo().apply {
                uniqueId = it.uniqueId
                type = it.type
            }
        }

        val injector = object : DisplayTopologyCoordinator.Injector() {
            override fun getTopology() = mockTopology
            override fun createTopologyStoreManager(
                displayIdToUniqueId: SparseArray<String>,
                uniqueIdToDisplayId: MutableMap<String, Int>
            ): DisplayTopologyStoreManager {
                uniqueIdToDisplayIdMapping = uniqueIdToDisplayId
                displayIdToUniqueIdMapping = displayIdToUniqueId
                return mockTopologyStoreManager
            }
        }
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(true)
        whenever(mockShouldIncludeDefaultDisplayInTopology()).thenReturn(true)
        whenever(mockTopology.copy()).thenReturn(mockTopologyCopy)
        whenever(mockTopologyCopy.graph).thenReturn(mockTopologyGraph)
        coordinator = DisplayTopologyCoordinator(injector, mockIsExtendedDisplayAllowed,
            { defaultPosition },
            mockShouldIncludeDefaultDisplayInTopology, mockTopologyChangedCallback,
            topologyChangeExecutor, DisplayManagerService.SyncRoot(), mockTopologySavedCallback,
            displayInfos::get, displayDeviceInfos::get)
    }

    @Test
    fun addDisplay() {
        whenever(mockTopologyStoreManager.saveTopology(mockTopology)).thenReturn(true)
        displayInfos.forEachIndexed { i, displayInfo ->
            // When adding the first two displays, there is a topology to restore.
            whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(
                if (i < 2) mockTopology else null)
            coordinator.onDisplayAdded(displayInfo)

            verify(mockTopology).addDisplay(displayInfo.displayId, displayInfo.logicalWidth,
                    displayInfo.logicalHeight, displayInfo.logicalDensityDpi)
            assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId))
                .isEqualTo(displayInfo.uniqueId)
            assertThat(uniqueIdToDisplayIdMapping[displayInfo.uniqueId])
                .isEqualTo(displayInfo.displayId)
        }

        verify(mockTopologyCopy, times(displayInfos.size)).graph

        verify(mockTopologyChangedCallback, times(displayInfos.size)).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager, times(displayInfos.size)).restoreTopology(mockTopology)
        // For all displays apart from the first 2, there was no topology to restore, so it was
        // saved for future use.
        verify(mockTopologyStoreManager, times(displayInfos.size - 2)).saveTopology(mockTopology)
        verify(mockTopologySavedCallback, times(displayInfos.size - 2)).invoke()

        // Clear invocations for other tests that call this method
        clearInvocations(
            mockTopologyCopy,
            mockTopologyChangedCallback,
            mockTopologyStoreManager,
            mockTopologySavedCallback
        )
    }

    @Test
    fun addDisplay_internal() {
        val displayInfo = displayInfos[0]
        displayInfo.displayId = Display.DEFAULT_DISPLAY
        displayInfo.type = Display.TYPE_INTERNAL
        coordinator.onDisplayAdded(displayInfo)

        verify(mockTopology).addDisplay(displayInfo.displayId, displayInfo.logicalWidth,
                displayInfo.logicalHeight, displayInfo.logicalDensityDpi)
        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId)).isEqualTo("internal")
        assertThat(uniqueIdToDisplayIdMapping["internal"]).isEqualTo(displayInfo.displayId)
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
    }

    @Test
    fun addDisplay_overlay() {
        val displayInfo = displayInfos[0]
        displayInfo.type = Display.TYPE_OVERLAY
        coordinator.onDisplayAdded(displayInfo)

        verify(mockTopology).addDisplay(displayInfo.displayId, displayInfo.logicalWidth,
                displayInfo.logicalHeight, displayInfo.logicalDensityDpi)
        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId))
            .isEqualTo(displayInfo.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo.uniqueId])
            .isEqualTo(displayInfo.displayId)
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
    }

    @Test
    fun addDisplay_typeUnknown() {
        displayInfos[0].type = Display.TYPE_UNKNOWN

        coordinator.onDisplayAdded(displayInfos[0])

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun addDisplay_wifi() {
        displayInfos[0].type = Display.TYPE_WIFI

        coordinator.onDisplayAdded(displayInfos[0])

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    @DisableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    fun addDisplay_virtual() {
        displayInfos[0].type = Display.TYPE_VIRTUAL

        coordinator.onDisplayAdded(displayInfos[0])

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    fun addDisplay_virtual_virtualConnectedDisplays() {
        val displayInfo = displayInfos[0]
        displayInfo.type = Display.TYPE_VIRTUAL
        coordinator.onDisplayAdded(displayInfo)

        verify(mockTopology).addDisplay(displayInfo.displayId, displayInfo.logicalWidth,
            displayInfo.logicalHeight, displayInfo.logicalDensityDpi)
        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId))
            .isEqualTo(displayInfo.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo.uniqueId])
            .isEqualTo(displayInfo.displayId)
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
    }

    @Test
    fun addDisplay_internal_nonDefault() {
        displayInfos[0].displayId = 2
        displayInfos[0].type = Display.TYPE_INTERNAL

        coordinator.onDisplayAdded(displayInfos[0])

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun addDisplay_external_extendedDisplaysDisabled() {
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(false)

        for (displayInfo in displayInfos) {
            coordinator.onDisplayAdded(displayInfo)
        }

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun addDisplay_overlay_extendedDisplaysDisabled() {
        displayInfos[0].type = Display.TYPE_OVERLAY
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(false)

        for (displayInfo in displayInfos) {
            coordinator.onDisplayAdded(displayInfo)
        }

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).restoreTopology(any())
    }

    @Test
    fun addNonDefaultDisplay_defaultDisplayInTopologySwitchDisabled() {
        whenever(mockShouldIncludeDefaultDisplayInTopology()).thenReturn(false)

        // Add default display and a non-default display into the topology
        whenever(mockTopology.hasMultipleDisplays()).thenReturn(true)
        displayInfos[0].displayId = Display.DEFAULT_DISPLAY
        displayInfos[0].type = Display.TYPE_INTERNAL
        coordinator.onDisplayAdded(displayInfos[0])
        displayInfos[1].displayId = Display.DEFAULT_DISPLAY + 1
        whenever(mockTopology.containsDisplay(Display.DEFAULT_DISPLAY))
            .thenReturn(true)
        whenever(mockTopology.removeDisplay(Display.DEFAULT_DISPLAY)).thenReturn(true)
        displayInfos[1].type = Display.TYPE_EXTERNAL
        coordinator.onDisplayAdded(displayInfos[1])

        verify(mockTopology).removeDisplay(displayInfos[0].displayId)
        verify(mockTopologyChangedCallback, times(2)).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager, times(2)).restoreTopology(mockTopology)
    }

    @Test
    fun addNonDefaultDisplay_secondExternalDisplay_verifiesSaveAndBroadcast() {
        addNonDefaultDisplay_defaultDisplayInTopologySwitchDisabled()

        // Clear invocations to isolate the second external display event
        clearInvocations(mockTopologyStoreManager, mockTopologyChangedCallback)

        // Add second non-default display
        whenever(mockTopology.containsDisplay(Display.DEFAULT_DISPLAY))
                .thenReturn(false)
        whenever(mockTopology.removeDisplay(Display.DEFAULT_DISPLAY))
                .thenReturn(false)
        displayInfos[2].displayId = Display.DEFAULT_DISPLAY + 2
        displayInfos[2].type = Display.TYPE_EXTERNAL
        coordinator.onDisplayAdded(displayInfos[2])

        // Verify that both saving to the store and topology updates are triggered
        verify(mockTopologyStoreManager).saveTopology(mockTopology)
        verify(mockTopologyChangedCallback).invoke(any())
    }

    @Test
    fun removeNonDefaultDisplay_anotherDisplayRemoved_verifiesSaveAndBroadcast() {
        addNonDefaultDisplay_secondExternalDisplay_verifiesSaveAndBroadcast()

        // Clear invocations to isolate the removal event
        clearInvocations(mockTopologyStoreManager, mockTopologyChangedCallback)

        whenever(mockTopology.isEmpty()).thenReturn(false)

        // Remove second non-default display
        whenever(mockTopology.removeDisplay(displayInfos[2].displayId))
            .thenReturn(true)
        coordinator.onDisplayRemoved(displayInfos[2].displayId)

        // Verify that both saving to the store and topology updates are triggered
        verify(mockTopologyStoreManager).saveTopology(mockTopology)
        verify(mockTopologyChangedCallback).invoke(any())
    }

    @Test
    fun addNonDefaultDisplay_defaultDisplayInTopologySwitchEnabled() {
        whenever(mockShouldIncludeDefaultDisplayInTopology()).thenReturn(true)

        // Add default display and a non-default display into the topology
        whenever(mockTopology.hasMultipleDisplays()).thenReturn(true)
        displayInfos[0].displayId = Display.DEFAULT_DISPLAY
        displayInfos[0].type = Display.TYPE_INTERNAL
        coordinator.onDisplayAdded(displayInfos[0])
        displayInfos[1].displayId = Display.DEFAULT_DISPLAY + 1
        displayInfos[1].type = Display.TYPE_EXTERNAL
        coordinator.onDisplayAdded(displayInfos[1])

        verify(mockTopology, never()).removeDisplay(anyInt())
        verify(mockTopologyChangedCallback, times(2)).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager, times(2)).restoreTopology(mockTopology)
    }

    @Test
    fun updateDisplay() {
        val displayInfo = displayInfos[0]
        whenever(
            mockTopology.updateDisplay(
                eq(displayInfo.displayId),
                anyInt(),
                anyInt(),
                anyInt()
            )
        ).thenReturn(true)
        addDisplay()

        displayInfo.logicalWidth += 100
        displayInfo.logicalHeight += 100
        coordinator.onDisplayChanged(displayInfo)

        verify(mockTopology).updateDisplay(
            displayInfo.displayId, displayInfo.logicalWidth,
            displayInfo.logicalHeight, displayInfo.logicalDensityDpi
        )

        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId))
            .isEqualTo(displayInfo.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo.uniqueId])
            .isEqualTo(displayInfo.displayId)

        verify(mockTopologyCopy).graph
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        // The topology wasn't restored, so it should be saved for future use.
        verify(mockTopologyStoreManager).saveTopology(mockTopology)
        verify(mockTopologySavedCallback).invoke()
    }

    @Test
    fun updateDisplay_type_uniqueIdUpdated() {
        val displayInfo = displayInfos[0]
        displayInfo.displayId = Display.DEFAULT_DISPLAY
        addDisplay()
        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.copy()).thenReturn(restoredTopology)
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(restoredTopology)

        // Change to internal
        displayInfo.type = Display.TYPE_INTERNAL
        coordinator.onDisplayChanged(displayInfo)

        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId)).isEqualTo("internal")
        assertThat(uniqueIdToDisplayIdMapping["internal"]).isEqualTo(displayInfo.displayId)
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
        // The topology was restored, so an update was sent.
        verify(restoredTopology).graph
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                restoredTopology,
                restoredTopology.graph
            )
        )
        // The topology was restored, so save was not called.
        verify(mockTopologyStoreManager, never()).saveTopology(any())

        clearInvocations(mockTopologyStoreManager, restoredTopology, mockTopologyChangedCallback)

        // Back to external
        displayInfo.type = Display.TYPE_EXTERNAL
        whenever(mockTopologyStoreManager.saveTopology(restoredTopology)).thenReturn(true)
        coordinator.onDisplayChanged(displayInfo)

        assertThat(displayIdToUniqueIdMapping.get(displayInfo.displayId))
            .isEqualTo(displayInfo.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo.uniqueId])
            .isEqualTo(displayInfo.displayId)
        verify(mockTopologyStoreManager).restoreTopology(restoredTopology)
        // This time, restoreTopology() returned null, and the topology itself hasn't changed, only
        // the unique ID mapping, so no update was sent.
        verify(mockTopologyChangedCallback, never()).invoke(any())
        // This time, restoreTopology() returned null, so the topology was saved for future use.
        verify(mockTopologyStoreManager).saveTopology(restoredTopology)
        verify(mockTopologySavedCallback).invoke()
    }

    @Test
    fun updateDisplay_swapUniqueIds() {
        val displayInfo1 = displayInfos[0]
        val displayInfo2 = displayInfos[1]
        addDisplay()
        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.copy()).thenReturn(mock<DisplayTopology>())
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(restoredTopology)

        displayInfo1.uniqueId = displayInfo2.uniqueId
        coordinator.onDisplayChanged(displayInfo1)

        assertThat(displayIdToUniqueIdMapping.get(displayInfo1.displayId))
            .isEqualTo(displayInfo1.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo1.uniqueId])
            .isEqualTo(displayInfo1.displayId)
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)

        // Now temporarily two logical display IDs map to the same unique ID. Make sure that
        // the following does not remove the mapping for the first display.
        displayInfo2.uniqueId = "newUniqueId"
        coordinator.onDisplayChanged(displayInfo2)

        assertThat(displayIdToUniqueIdMapping.get(displayInfo2.displayId))
            .isEqualTo(displayInfo2.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo2.uniqueId])
            .isEqualTo(displayInfo2.displayId)
        // This mapping should still be there
        assertThat(displayIdToUniqueIdMapping.get(displayInfo1.displayId))
            .isEqualTo(displayInfo1.uniqueId)
        assertThat(uniqueIdToDisplayIdMapping[displayInfo1.uniqueId])
            .isEqualTo(displayInfo1.displayId)
        verify(mockTopologyStoreManager).restoreTopology(restoredTopology)
    }

    @Test
    fun updateDisplay_notChanged() {
        for (displayInfo in displayInfos) {
            coordinator.onDisplayChanged(displayInfo)
        }

        // Try to update a display that does not exist
        val info = DisplayInfo()
        info.displayId = 100
        info.uniqueId = "someUniqueId"
        coordinator.onDisplayChanged(info)

        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).restoreTopology(any())
        verify(mockTopologyStoreManager, never()).saveTopology(any())
        verify(mockTopologySavedCallback, never()).invoke()
    }

    @Test
    fun updateDisplay_typeUnknown() {
        displayInfos[0].type = Display.TYPE_UNKNOWN

        coordinator.onDisplayChanged(displayInfos[0])

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun updateDisplay_wifi() {
        displayInfos[0].type = Display.TYPE_WIFI

        coordinator.onDisplayChanged(displayInfos[0])

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    @DisableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    fun updateDisplay_virtual() {
        displayInfos[0].type = Display.TYPE_VIRTUAL

        coordinator.onDisplayChanged(displayInfos[0])

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_SECONDARY_DISPLAYS)
    fun updateDisplay_virtual_virtualConnectedDisplays() {
        displayInfos[0].type = Display.TYPE_VIRTUAL
        updateDisplay()
    }

    @Test
    fun updateDisplay_internal_nonDefault() {
        displayInfos[0].displayId = 2
        displayInfos[0].type = Display.TYPE_INTERNAL

        coordinator.onDisplayChanged(displayInfos[0])

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun updateDisplay_external_extendedDisplaysDisabled() {
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(false)

        for (displayInfo in displayInfos) {
            coordinator.onDisplayChanged(displayInfo)
        }

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyCopy, never()).graph
        verify(mockTopologyChangedCallback, never()).invoke(any())
    }

    @Test
    fun updateDisplay_overlay_extendedDisplaysDisabled() {
        displayInfos[0].type = Display.TYPE_OVERLAY
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(false)

        coordinator.onDisplayChanged(displayInfos[0])

        verify(mockTopology, never()).updateDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).restoreTopology(any())
    }

    @Test
    fun removeDisplay() {
        whenever(mockTopologyStoreManager.saveTopology(mockTopology)).thenReturn(true)
        val displaysToRemove = listOf(0, 2, 3).map { displayInfos[it] }
        for (displayInfo in displaysToRemove) {
            whenever(mockTopology.removeDisplay(displayInfo.displayId)).thenReturn(true)

            // When removing the first display, there is a topology to restore.
            whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(
                if (displayInfo == displayInfos[0]) mockTopology else null)

            coordinator.onDisplayRemoved(displayInfo.displayId)
        }

        verify(mockTopologyCopy, times(displaysToRemove.size)).graph

        verify(mockTopologyChangedCallback, times(displaysToRemove.size)).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager, times(displaysToRemove.size)).restoreTopology(mockTopology)
        // Called twice (out of 3 displays), when there was no topology to restore.
        verify(mockTopologyStoreManager, times(2)).saveTopology(mockTopology)
        verify(mockTopologySavedCallback, times(2)).invoke()
    }

    @Test
    fun removeDisplay_notChanged() {
        coordinator.onDisplayRemoved(100)

        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).restoreTopology(any())
    }

    @Test
    fun removeNonDefaultDisplay_defaultDisplayInTopologySwitchDisabled() {
        whenever(mockShouldIncludeDefaultDisplayInTopology()).thenReturn(false)

        // Set up the default display
        displayInfos[0].displayId = Display.DEFAULT_DISPLAY
        displayInfos[0].type = Display.TYPE_INTERNAL

        // Remove a non-default display from the topology
        displayInfos[1].displayId = Display.DEFAULT_DISPLAY + 1
        displayInfos[1].type = Display.TYPE_EXTERNAL
        whenever(mockTopology.removeDisplay(displayInfos[1].displayId)).thenReturn(true)
        whenever(mockTopology.isEmpty).thenReturn(true)
        coordinator.onDisplayRemoved(displayInfos[1].displayId)

        verify(mockTopology).addDisplay(displayInfos[0].displayId, displayInfos[0].logicalWidth,
            displayInfos[0].logicalHeight, displayInfos[0].logicalDensityDpi)
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
    }

    @Test
    fun removeNonDefaultDisplay_defaultDisplayInTopologySwitchEnabled() {
        whenever(mockShouldIncludeDefaultDisplayInTopology()).thenReturn(true)

        // Set up the default display
        displayInfos[0].displayId = Display.DEFAULT_DISPLAY
        displayInfos[0].type = Display.TYPE_INTERNAL

        // Remove a non-default display from the topology
        displayInfos[1].displayId = Display.DEFAULT_DISPLAY + 1
        displayInfos[1].type = Display.TYPE_EXTERNAL
        whenever(mockTopology.removeDisplay(displayInfos[1].displayId)).thenReturn(true)
        coordinator.onDisplayRemoved(displayInfos[1].displayId)

        verify(mockTopology, never()).addDisplay(anyInt(), anyInt(), anyInt(), anyInt())
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
    }

    @Test
    fun getTopology_copy() {
        assertThat(coordinator.topology).isEqualTo(mockTopologyCopy)
    }

    @Test
    fun setTopology_normalize() {
        val topology = mock<DisplayTopology>()
        val topologyCopy = mock<DisplayTopology>()
        val topologyGraph = mock<DisplayTopologyGraph>()
        whenever(topology.copy()).thenReturn(topologyCopy)
        whenever(topologyCopy.graph).thenReturn(topologyGraph)
        whenever(mockTopologyStoreManager.saveTopology(topology)).thenReturn(true)

        coordinator.topology = topology

        verify(topology).normalize()
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                topologyCopy,
                topologyGraph
            )
        )
        verify(mockTopologyStoreManager).saveTopology(topology)
        verify(mockTopologySavedCallback).invoke()
    }

    @Test
    fun setTopology_null_throwsException() {
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.topology = null
        }
    }

    @Test
    fun setTopology_addDisplays_throwsException() {
        val newTopology = mock<DisplayTopology>()
        whenever(newTopology.allNodesIdMap()).thenReturn(mapOf(1 to mock(), 2 to mock()))
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.topology = newTopology
        }
    }

    @Test
    fun setTopology_removeDisplays_throwsException() {
        whenever(mockTopology.allNodesIdMap()).thenReturn(mapOf(1 to mock(), 2 to mock()))
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.topology = mock()
        }
    }

    @Test
    fun setTopology_changeDensity_throwsException() {
        whenever(mockTopology.allNodesIdMap()).thenReturn(
            mapOf(
                1 to DisplayTopology.TreeNode(
                    /* displayId= */ 1,
                    /* logicalWidth= */ 100,
                    /* logicalHeight= */ 100,
                    /* logicalDensity= */ 100,
                    /* position= */ POSITION_RIGHT,
                    /* offset= */ 0f
                )
            )
        )
        val newTopology = mock<DisplayTopology>()
        whenever(newTopology.allNodesIdMap()).thenReturn(
            mapOf(
                1 to DisplayTopology.TreeNode(
                    /* displayId= */ 1,
                    /* logicalWidth= */ 100,
                    /* logicalHeight= */ 100,
                    /* logicalDensity= */ 150,
                    /* position= */ POSITION_RIGHT,
                    /* offset= */ 0f
                )
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.topology = newTopology
        }
    }

    @Test
    fun setTopology_resizeDisplay_throwsException() {
        whenever(mockTopology.allNodesIdMap()).thenReturn(
            mapOf(
                1 to DisplayTopology.TreeNode(
                    /* displayId= */ 1,
                    /* logicalWidth= */ 100,
                    /* logicalHeight= */ 100,
                    /* logicalDensity= */ 100,
                    /* position= */ POSITION_RIGHT,
                    /* offset= */ 0f
                )
            )
        )
        val newTopology = mock<DisplayTopology>()
        whenever(newTopology.allNodesIdMap()).thenReturn(
            mapOf(
                1 to DisplayTopology.TreeNode(
                    /* displayId= */ 1,
                    /* logicalWidth= */ 150,
                    /* logicalHeight= */ 150,
                    /* logicalDensity= */ 100,
                    /* position= */ POSITION_RIGHT,
                    /* offset= */ 0f
                )
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            coordinator.topology = newTopology
        }
    }

    @Test
    fun testDynamicDefaultPosition() {
        // Verify setDefaultPosition is called during constructor initialization (in setUp)
        verify(mockTopology).setDefaultPosition(POSITION_RIGHT)

        // Change default position value in our setUp supplier dynamically to top
        defaultPosition = DisplayTopology.POSITION_TOP

        // Verify setTopology() explicitly calls setDefaultPosition with the updated position
        // (POSITION_TOP)
        val newTopology = mock<DisplayTopology>()
        val newTopologyCopy = mock<DisplayTopology>()
        whenever(newTopology.copy()).thenReturn(newTopologyCopy)
        whenever(newTopologyCopy.graph).thenReturn(mockTopologyGraph)

        coordinator.setTopology(newTopology)
        verify(newTopology).setDefaultPosition(DisplayTopology.POSITION_TOP)

        // Change default position value dynamically to LEFT
        defaultPosition = DisplayTopology.POSITION_LEFT

        val displayInfo = displayInfos[0]
        whenever(mockIsExtendedDisplayAllowed()).thenReturn(true)
        coordinator.onDisplayAdded(displayInfo)

        // Verify that newTopology.setDefaultPosition was called with the new position
        // (POSITION_LEFT) (cumulative count: 1 time for this position, while POSITION_RIGHT was
        // called once in constructor)
        verify(newTopology).setDefaultPosition(DisplayTopology.POSITION_LEFT)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_usingRestoredTopology() {
        val displaysToAdd = listOf(displayInfos[0], displayInfos[1])
        val displaysToRemove = listOf(displayInfos[2], displayInfos[3])

        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.primaryDisplayId).thenReturn(displayInfos[1].displayId)
        displayDeviceInfos[1]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(
            restoredTopology
        )

        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                displaysToAdd,
                displaysToRemove
            )
        ).isEqualTo(displayInfos[1].displayId)

        verify(mockTopologyCopy).addDisplay(
            displayInfos[0].displayId, displayInfos[0].logicalWidth,
            displayInfos[0].logicalHeight, displayInfos[0].logicalDensityDpi
        )
        verify(mockTopologyCopy).addDisplay(
            displayInfos[1].displayId, displayInfos[1].logicalWidth,
            displayInfos[1].logicalHeight, displayInfos[1].logicalDensityDpi
        )
        verify(mockTopologyCopy).removeDisplay(displayInfos[2].displayId)
        verify(mockTopologyCopy).removeDisplay(displayInfos[3].displayId)
        verify(mockTopologyStoreManager).restoreTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_restoredTopologyNull() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        lookUpIdOfDefaultSecondaryDisplay_usingComputedTopology_noDefaultDisplayChange()
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_restoredTopologyInvalidPrimaryDisplayId() {
        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.primaryDisplayId).thenReturn(Display.INVALID_DISPLAY)
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(
            restoredTopology
        )
        lookUpIdOfDefaultSecondaryDisplay_usingComputedTopology_noDefaultDisplayChange()
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_restoredTopologyDeviceInfoNull() {
        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.primaryDisplayId).thenReturn(displayInfos[1].displayId)
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(
            restoredTopology
        )
        displayDeviceInfos[1] = null
        lookUpIdOfDefaultSecondaryDisplay_usingComputedTopology_noDefaultDisplayChange()
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_restoredTopologyDisplayNotAllowed() {
        val restoredTopology = mock<DisplayTopology> {
            on { primaryDisplayId } doReturn displayInfos[1].displayId
        }
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(
            restoredTopology
        )
        displayDeviceInfos[1]!!.apply {
            flags = flags and FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY.inv()
        }
        lookUpIdOfDefaultSecondaryDisplay_usingComputedTopology_noDefaultDisplayChange()
    }

    private fun lookUpIdOfDefaultSecondaryDisplay_usingComputedTopology_noDefaultDisplayChange() {
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(Display.DEFAULT_DISPLAY)

        // Case 1: empty lists
        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(Display.DEFAULT_DISPLAY)

        // Case 2: add displays
        val displaysToAdd = listOf(displayInfos[1], displayInfos[2])
        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                displaysToAdd,
                emptyList()
            )
        ).isEqualTo(Display.DEFAULT_DISPLAY)
        verify(mockTopologyCopy).addDisplay(
            displayInfos[1].displayId, displayInfos[1].logicalWidth,
            displayInfos[1].logicalHeight, displayInfos[1].logicalDensityDpi
        )
        verify(mockTopologyCopy).addDisplay(
            displayInfos[2].displayId, displayInfos[2].logicalWidth,
            displayInfos[2].logicalHeight, displayInfos[2].logicalDensityDpi
        )

        // Case 3: remove displays
        whenever(mockTopology.root).thenReturn(
            DisplayTopology.TreeNode(
                displayInfos[1].displayId,
                displayInfos[1].logicalWidth,
                displayInfos[1].logicalHeight,
                displayInfos[1].logicalDensityDpi,
                POSITION_LEFT,
                /* offset= */ 0f
            )
        )
        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                listOf(displayInfos[0])
            )
        ).isEqualTo(Display.DEFAULT_DISPLAY)
        verify(mockTopologyCopy).removeDisplay(displayInfos[0].displayId)

        verify(mockTopologyStoreManager, times(3)).restoreTopology(mockTopologyCopy)
        verify(mockTopologyStoreManager, times(3)).saveTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_computedTopologyNoRoot() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(1)
        whenever(mockTopologyCopy.root).thenReturn(null)
        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(Display.INVALID_DISPLAY)
        verify(mockTopologyStoreManager, never()).saveTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_computedTopology_findDisplay_firstChild() {
        displayDeviceInfos[1]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        displayDeviceInfos[2]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        displayDeviceInfos[3]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(1)
        whenever(mockTopologyCopy.root).thenReturn(generateTopology())

        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(displayInfos[1].displayId)
        verify(mockTopologyStoreManager).saveTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_computedTopology_findDisplay_secondChild() {
        displayDeviceInfos[2]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        displayDeviceInfos[3]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(1)
        whenever(mockTopologyCopy.root).thenReturn(generateTopology())

        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(displayInfos[2].displayId)
        verify(mockTopologyStoreManager).saveTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_computedTopology_findDisplay_grandChild() {
        displayDeviceInfos[3]!!.apply {
            flags = flags or FLAG_ALLOWED_TO_BE_DEFAULT_DISPLAY
        }
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(1)
        whenever(mockTopologyCopy.root).thenReturn(generateTopology())

        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(displayInfos[3].displayId)
        verify(mockTopologyStoreManager).saveTopology(mockTopologyCopy)
    }

    @Test
    fun lookUpIdOfDefaultSecondaryDisplay_computedTopology_noDisplayAvailable() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopologyCopy)).thenReturn(null)
        whenever(mockTopologyCopy.primaryDisplayId).thenReturn(1)
        whenever(mockTopologyCopy.root).thenReturn(generateTopology())

        assertThat(
            coordinator.lookUpIdOfDefaultSecondaryDisplay(
                emptyList(),
                emptyList()
            )
        ).isEqualTo(Display.INVALID_DISPLAY)
        verify(mockTopologyStoreManager, never()).saveTopology(mockTopologyCopy)
    }

    @Test
    fun reloadUserTopologies_topologyRestored() {
        val restoredTopology = mock<DisplayTopology>()
        whenever(restoredTopology.copy()).thenReturn(mockTopologyCopy)
        whenever(mockTopologyStoreManager.reloadUserTopologies(/* userId= */ 10)).thenReturn(true)
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(restoredTopology)

        coordinator.reloadUserTopologies(/* userId= */ 10, /* isUserSwitching= */ false)

        verify(mockTopologyStoreManager).reloadUserTopologies(10)
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
        verify(restoredTopology).setDefaultPosition(defaultPosition)
        verify(restoredTopology).normalize()
        verify(mockTopologyChangedCallback).invoke(
            android.util.Pair(
                mockTopologyCopy,
                mockTopologyGraph
            )
        )
        verify(mockTopologyStoreManager, never()).saveTopology(any())
        verify(mockTopologySavedCallback, never()).invoke()
    }

    @Test
    fun reloadUserTopologies_topologyNotRestored_userSwitching() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(null)
        whenever(mockTopologyStoreManager.saveTopology(mockTopology)).thenReturn(true)
        whenever(mockTopologyStoreManager.reloadUserTopologies(/* userId= */ 10)).thenReturn(true)

        coordinator.reloadUserTopologies(10, /* isUserSwitching= */ true)

        verify(mockTopologyStoreManager).reloadUserTopologies(10)
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager).saveTopology(mockTopology)
        verify(mockTopologySavedCallback).invoke()
    }

    @Test
    fun reloadUserTopologies_topologyNotRestored_userNotSwitching() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(null)
        whenever(mockTopologyStoreManager.reloadUserTopologies(/* userId= */ 10)).thenReturn(true)

        coordinator.reloadUserTopologies(10, /* isUserSwitching= */ false)

        verify(mockTopologyStoreManager).reloadUserTopologies(10)
        verify(mockTopologyStoreManager).restoreTopology(mockTopology)
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).saveTopology(any())
        verify(mockTopologySavedCallback, never()).invoke()
    }

    @Test
    fun reloadUserTopologies_notReloaded() {
        whenever(mockTopologyStoreManager.restoreTopology(mockTopology)).thenReturn(null)
        whenever(mockTopologyStoreManager.reloadUserTopologies(/* userId= */ 10)).thenReturn(false)

        coordinator.reloadUserTopologies(10, /* isUserSwitching= */ false)

        verify(mockTopologyStoreManager).reloadUserTopologies(10)
        verify(mockTopologyStoreManager, never()).restoreTopology(mockTopology)
        verify(mockTopologyChangedCallback, never()).invoke(any())
        verify(mockTopologyStoreManager, never()).saveTopology(any())
        verify(mockTopologySavedCallback, never()).invoke()
    }

    private fun generateTopology(): DisplayTopology.TreeNode {
        val root = DisplayTopology.TreeNode(
            displayInfos[0].displayId,
            displayInfos[0].logicalWidth,
            displayInfos[0].logicalHeight,
            displayInfos[0].logicalDensityDpi,
            POSITION_LEFT,
            /* offset= */ 0f
        )

        val node1 = DisplayTopology.TreeNode(
            displayInfos[1].displayId,
            displayInfos[1].logicalWidth,
            displayInfos[1].logicalHeight,
            displayInfos[1].logicalDensityDpi,
            POSITION_LEFT,
            /* offset= */ 100f
        )
        root.addChild(node1)

        val node2 = DisplayTopology.TreeNode(
            displayInfos[2].displayId,
            displayInfos[2].logicalWidth,
            displayInfos[2].logicalHeight,
            displayInfos[2].logicalDensityDpi,
            POSITION_RIGHT,
            /* offset= */ 200f
        )
        root.addChild(node2)

        val node3 = DisplayTopology.TreeNode(
            displayInfos[3].displayId,
            displayInfos[3].logicalWidth,
            displayInfos[3].logicalHeight,
            displayInfos[3].logicalDensityDpi,
            POSITION_RIGHT,
            /* offset= */ 200f
        )
        node1.addChild(node3)

        return root
    }
}
