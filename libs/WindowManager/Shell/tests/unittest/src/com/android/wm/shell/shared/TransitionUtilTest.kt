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

package com.android.wm.shell.shared

import android.app.WindowConfiguration.ACTIVITY_TYPE_HOME
import android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD
import android.app.WindowConfiguration.ROTATION_UNDEFINED
import android.graphics.Rect
import android.view.SurfaceControl
import android.view.SurfaceControl.Transaction
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_CHANGED_INTERACTIVE
import android.window.TransitionInfo.FLAG_IS_DISPLAY
import android.window.TransitionInfo.FLAG_IS_WALLPAPER
import android.window.TransitionInfo.FLAG_MOVED_TO_TOP
import android.window.TransitionInfo.FLAG_NO_ANIMATION
import android.window.TransitionInfo.FLAG_SHOW_WALLPAPER
import android.window.TransitionInfo.FLAG_TRANSLUCENT
import android.window.WindowContainerToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.testing.wm.util.TransitionInfoBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

/**
 * Tests for the transition leash manager that sets up and tears down inner and handler-specific
 * leashes.
 *
 * Build/Install/Run: atest WMShellUnitTests:TransitionUtilTest
 */
@SmallTest
@RunWith(AndroidJUnit4::class)
class TransitionUtilTest {

    @Test
    fun testCalculateAnimLayer() {
        val change = TransitionInfo.Change(mock<WindowContainerToken>(), mock<SurfaceControl>())

        // Opening transition type, opening mode.
        change.mode = TRANSIT_OPEN
        var result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_OPEN,
            )
        assertEquals(expected = 10, result)

        // Opening transition type, closing mode.
        change.mode = TRANSIT_CLOSE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_OPEN,
            )
        assertEquals(expected = 4, result)

        // Opening transition type, other mode.
        change.mode = TRANSIT_CHANGE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_OPEN,
            )
        assertEquals(expected = 10, result)

        // Closing transition type, opening mode.
        change.mode = TRANSIT_OPEN
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CLOSE,
            )
        assertEquals(expected = 4, result)

        // Closing transition type, closing mode.
        change.mode = TRANSIT_CLOSE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CLOSE,
            )
        assertEquals(expected = 10, result)

        // Closing transition type, other mode.
        change.mode = TRANSIT_CHANGE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CLOSE,
            )
        assertEquals(expected = 4, result)

        // Other transition type, opening mode.
        change.mode = TRANSIT_CLOSE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CHANGE,
            )
        assertEquals(expected = 10, result)

        // Other transition type, closing mode.
        change.mode = TRANSIT_CLOSE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CHANGE,
            )
        assertEquals(expected = 10, result)

        // Other transition type, other mode.
        change.mode = TRANSIT_CHANGE
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CHANGE,
            )
        assertEquals(expected = 10, result)

        // Other transition type, closing wallpaper.
        change.mode = TRANSIT_CLOSE
        change.flags = change.flags or FLAG_IS_WALLPAPER
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CHANGE,
            )
        assertEquals(expected = 4, result)

        change.flags = change.flags and FLAG_IS_WALLPAPER.inv()
        change.flags = change.flags or FLAG_SHOW_WALLPAPER
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_CHANGE,
            )
        assertEquals(expected = 4, result)

        // Opening transition type, other mode (order only).
        change.flags = change.flags or FLAG_MOVED_TO_TOP
        result =
            TransitionUtil.calculateAnimLayer(
                change,
                3 /* order */,
                6 /* numChanges */,
                TRANSIT_OPEN,
            )
        assertEquals(expected = 4, result)
    }

    @Test
    fun testSetUpLeashes() {
        val info =
            TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_CHANGE)
                .addChange(TRANSIT_CHANGE)
                .addChange(TRANSIT_OPEN)
                .addChange(TRANSIT_OPEN)
                .build()

        val displayChange = info.changes[0]
        val displayChangeSurface = displayChange.leash
        displayChange.flags = displayChange.flags or FLAG_IS_DISPLAY or FLAG_MOVED_TO_TOP

        val dependentChange = info.changes[1]
        val dependentChangeSurface = dependentChange.leash
        dependentChange.parent = mock<WindowContainerToken>()

        val independentChangeWithoutParent = info.changes[2]
        val independentChangeWithoutParentSurface = independentChangeWithoutParent.leash

        val independentChangeWithParent = info.changes[3]
        val independentChangeWithParentSurface = independentChangeWithParent.leash
        independentChangeWithParent.parent = mock<WindowContainerToken>()
        independentChangeWithParent.lastParent = mock<WindowContainerToken>()

        val transaction = mock<Transaction>()

        TransitionUtil.setUpSurface(dependentChange, info, 0 /* order */, transaction)
        // Dependent change is skipped.
        verify(transaction, never()).reparent(eq(dependentChangeSurface), any())
        verify(transaction, never()).setPosition(eq(dependentChangeSurface), any(), any())
        verify(transaction, never()).setLayer(eq(dependentChangeSurface), any())

        TransitionUtil.setUpSurface(displayChange, info, 0 /* order */, transaction)
        // Order-only display-level change is skipped.
        verify(transaction, never()).reparent(eq(displayChangeSurface), any())
        verify(transaction, never()).setPosition(eq(displayChangeSurface), any(), any())
        verify(transaction, never()).setLayer(eq(dependentChangeSurface), any())

        TransitionUtil.setUpSurface(
            independentChangeWithoutParent,
            info,
            0 /* order */,
            transaction,
        )
        // Independent change without parent is fully set up.
        verify(transaction)
            .reparent(eq(independentChangeWithoutParentSurface), eq(info.getRoot(0).leash))
        verify(transaction).setPosition(eq(independentChangeWithoutParentSurface), any(), any())
        verify(transaction).setLayer(eq(independentChangeWithoutParentSurface), any())

        TransitionUtil.setUpSurface(independentChangeWithParent, info, 0 /* order */, transaction)
        // Independent change with parent only has its layer.
        verify(transaction, never()).reparent(eq(independentChangeWithParentSurface), any())
        verify(transaction, never())
            .setPosition(eq(independentChangeWithParentSurface), any(), any())
        verify(transaction).setLayer(eq(independentChangeWithParentSurface), any())
    }

    @Test
    fun testIsHomeOrRecentsTransitionEndingOnDisplay() {
        val displayId = 0
        val recentsActivityType = 3 // WindowConfiguration.ACTIVITY_TYPE_RECENTS

        // Home task ending on the display
        assertTrue(
            TransitionUtil.isHomeOrRecentsTransitionEndingOnDisplay(
                createTransitionInfoWithTask(ACTIVITY_TYPE_HOME, displayId),
                displayId,
            )
        )

        // Recents task ending on the display
        assertTrue(
            TransitionUtil.isHomeOrRecentsTransitionEndingOnDisplay(
                createTransitionInfoWithTask(recentsActivityType, displayId),
                displayId,
            )
        )

        // Home task ending on a different display
        assertFalse(
            TransitionUtil.isHomeOrRecentsTransitionEndingOnDisplay(
                createTransitionInfoWithTask(ACTIVITY_TYPE_HOME, displayId + 1),
                displayId,
            )
        )

        // Standard task ending on the display
        assertFalse(
            TransitionUtil.isHomeOrRecentsTransitionEndingOnDisplay(
                createTransitionInfoWithTask(ACTIVITY_TYPE_STANDARD, displayId),
                displayId,
            )
        )

        // null TransitionInfo
        assertFalse(
            TransitionUtil.isHomeOrRecentsTransitionEndingOnDisplay(null /* info */, displayId)
        )
    }

    @Test
    fun testIsAllNoAnimation_noAnimationAndInteractivityChanged_noAnimation() {
        val info =
            TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_CHANGE, FLAG_NO_ANIMATION)
                .addChange(TRANSIT_CHANGE, FLAG_CHANGED_INTERACTIVE)
                .build()

        assertTrue(TransitionUtil.isAllNoAnimation(info))
    }

    @Test
    fun testIsAllNoAnimation_translucentChangeWithInteractivity_skipNoAnimation() {
        val info =
            TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_CHANGE, FLAG_NO_ANIMATION)
                .addChange(TRANSIT_CHANGE, FLAG_TRANSLUCENT and FLAG_CHANGED_INTERACTIVE)
                .build()

        assertFalse(TransitionUtil.isAllNoAnimation(info))
    }

    @Test
    fun testIsStationary_movedToTop_returnsTrue() {
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.flags = FLAG_MOVED_TO_TOP
        assertTrue(TransitionUtil.isStationary(change))
    }

    @Test
    fun testIsStationary_interactivityChanged_returnsTrue() {
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.flags = FLAG_CHANGED_INTERACTIVE
        assertTrue(TransitionUtil.isStationary(change))
    }

    @Test
    fun testIsStationary_changedBounds_returnsFalse() {
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.flags = FLAG_CHANGED_INTERACTIVE
        change.setEndAbsBounds(Rect(10, 10, 10, 10))
        assertFalse(TransitionUtil.isStationary(change))
    }

    @Test
    fun testIsAllStationary() {
        val info =
            TransitionInfoBuilder(TRANSIT_OPEN)
                .addChange(TRANSIT_CHANGE, FLAG_MOVED_TO_TOP)
                .addChange(TRANSIT_CHANGE, FLAG_CHANGED_INTERACTIVE)
                .build()
        assertTrue(TransitionUtil.isAllStationary(info))
    }

    @Test
    fun testIsDisplayResized_sameBounds() {
        val change = TransitionInfo.Change(mock(), mock())
        change.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        change.setEndAbsBounds(Rect(0, 0, 1000, 2000))
        assertFalse(TransitionUtil.isDisplayResized(change))
    }

    @Test
    fun testIsDisplayResized_swappedBounds() {
        val change = TransitionInfo.Change(mock(), mock())
        change.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        change.setEndAbsBounds(Rect(0, 0, 2000, 1000))
        assertFalse(TransitionUtil.isDisplayResized(change))
    }

    @Test
    fun testIsDisplayResized_resizedBounds() {
        val change = TransitionInfo.Change(mock(), mock())
        change.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        change.setEndAbsBounds(Rect(0, 0, 1200, 2000))
        assertTrue(TransitionUtil.isDisplayResized(change))
    }

    @Test
    fun testHasDisplayRotation() {
        val change = TransitionInfo.Change(mock(), mock())
        change.flags = FLAG_IS_DISPLAY
        change.setRotation(0, 1)
        assertTrue(TransitionUtil.hasDisplayRotation(change))
    }

    @Test
    fun testHasDisplayRotation_false_notDisplay() {
        val change = TransitionInfo.Change(mock(), mock())
        change.setRotation(0, 1)
        assertFalse(TransitionUtil.hasDisplayRotation(change))
    }

    @Test
    fun testHasDisplayRotation_false_sameRotation() {
        val change = TransitionInfo.Change(mock(), mock())
        change.flags = FLAG_IS_DISPLAY
        change.setRotation(1, 1)
        assertFalse(TransitionUtil.hasDisplayRotation(change))
    }

    @Test
    fun testHasDisplayRotation_false_undefinedRotation() {
        val change = TransitionInfo.Change(mock(), mock())
        change.flags = FLAG_IS_DISPLAY
        change.setRotation(ROTATION_UNDEFINED, 1)
        assertFalse(TransitionUtil.hasDisplayRotation(change))
    }

    @Test
    fun testHasDensityChange_noTasks() {
        val info = TransitionInfoBuilder(TRANSIT_OPEN).build()
        assertFalse(TransitionUtil.hasDensityChange(info, 120))
    }

    @Test
    fun testHasDensityChange_sameDensity() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val change = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 120
        change.taskInfo = taskInfo
        change.mode = TRANSIT_OPEN
        info.addChange(change)
        assertFalse(TransitionUtil.hasDensityChange(info, 120))
    }

    @Test
    fun testHasDensityChange_openingTaskChanged() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val change = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 240
        change.taskInfo = taskInfo
        change.mode = TRANSIT_OPEN
        info.addChange(change)
        assertTrue(TransitionUtil.hasDensityChange(info, 120))
    }

    @Test
    fun testHasDensityChange_changingTaskChanged() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val change = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 240
        change.taskInfo = taskInfo
        change.mode = TRANSIT_CHANGE
        info.addChange(change)
        assertTrue(TransitionUtil.hasDensityChange(info, 120))
    }

    @Test
    fun testHasDensityChange_closingTaskChanged() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val change = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 240
        change.taskInfo = taskInfo
        change.mode = TRANSIT_CLOSE
        info.addChange(change)
        assertFalse(TransitionUtil.hasDensityChange(info, 120))
    }

    @Test
    fun testHasDisplayPropertyChanges_noDisplay() {
        val info = TransitionInfoBuilder(TRANSIT_OPEN).build()
        assertFalse(TransitionUtil.hasDisplayPropertyChange(info, 120))
    }

    @Test
    fun testHasDisplayPropertyChange_onlyRotation() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 1)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 2000, 1000))
        info.addChange(displayChange)
        assertTrue(TransitionUtil.hasDisplayPropertyChange(info, 120))
    }

    @Test
    fun testHasDisplayPropertyChange_onlyResize() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 0)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 1200, 2000))
        info.addChange(displayChange)
        assertTrue(TransitionUtil.hasDisplayPropertyChange(info, 120))
    }

    @Test
    fun testHasDisplayPropertyChange_onlyDensity() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 0)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 1000, 2000))
        info.addChange(displayChange)
        val taskChange = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 240
        taskChange.taskInfo = taskInfo
        taskChange.mode = TRANSIT_CHANGE
        info.addChange(taskChange)
        assertTrue(TransitionUtil.hasDisplayPropertyChange(info, 120))
    }

    @Test
    fun testHasDisplayPropertyChanges_noChange() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 0)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 1000, 2000))
        info.addChange(displayChange)
        assertFalse(TransitionUtil.hasDisplayPropertyChange(info, 120))
    }

    @Test
    fun testHasPureDisplayRotation() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 1)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 2000, 1000))
        info.addChange(displayChange)
        assertTrue(TransitionUtil.hasPureDisplayRotation(info, 120))
    }

    @Test
    fun testHasPureDisplayRotation_withResize() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 1)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 2200, 1100))
        info.addChange(displayChange)
        assertFalse(TransitionUtil.hasPureDisplayRotation(info, 120))
    }

    @Test
    fun testHasPureDisplayRotation_withDensityChange() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val displayChange = TransitionInfo.Change(mock(), mock())
        displayChange.flags = FLAG_IS_DISPLAY
        displayChange.mode = TRANSIT_CHANGE
        displayChange.setRotation(0, 1)
        displayChange.setStartAbsBounds(Rect(0, 0, 1000, 2000))
        displayChange.setEndAbsBounds(Rect(0, 0, 2000, 1000))
        info.addChange(displayChange)
        val taskChange = TransitionInfo.Change(mock(), mock())
        val taskInfo = android.app.ActivityManager.RunningTaskInfo()
        taskInfo.configuration.densityDpi = 240
        taskChange.taskInfo = taskInfo
        taskChange.mode = TRANSIT_CHANGE
        info.addChange(taskChange)
        assertFalse(TransitionUtil.hasPureDisplayRotation(info, 120))
    }

    private fun createTransitionInfoWithTask(activityType: Int, endDisplayId: Int): TransitionInfo {
        val change = TransitionInfo.Change(mock(), mock())
        val taskInfo = mock<android.app.ActivityManager.RunningTaskInfo>()
        `when`(taskInfo.activityType).thenReturn(activityType)
        change.taskInfo = taskInfo
        change.setDisplayId(endDisplayId, endDisplayId)
        return TransitionInfo(TRANSIT_OPEN, 0).apply { addChange(change) }
    }

    @Test
    fun testIsFocusOnlyTransition_valid() {
        val info = TransitionInfo(android.view.WindowManager.TRANSIT_TO_FRONT, 0)
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.taskInfo = android.app.ActivityManager.RunningTaskInfo()
        change.setStartAbsBounds(Rect(0, 0, 100, 100))
        change.setEndAbsBounds(Rect(0, 0, 100, 100))
        change.setRotation(0, 0)
        info.addChange(change)

        assertTrue(TransitionUtil.isFocusOnlyTransition(info))
    }

    @Test
    fun testIsFocusOnlyTransition_wrongType() {
        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.taskInfo = android.app.ActivityManager.RunningTaskInfo()
        change.setStartAbsBounds(Rect(0, 0, 100, 100))
        change.setEndAbsBounds(Rect(0, 0, 100, 100))
        change.setRotation(0, 0)
        info.addChange(change)

        assertFalse(TransitionUtil.isFocusOnlyTransition(info))
    }

    @Test
    fun testIsFocusOnlyTransition_multipleChanges() {
        val info = TransitionInfo(android.view.WindowManager.TRANSIT_TO_FRONT, 0)

        val change1 = TransitionInfo.Change(mock(), mock())
        change1.mode = TRANSIT_CHANGE
        change1.taskInfo = android.app.ActivityManager.RunningTaskInfo()
        change1.setStartAbsBounds(Rect(0, 0, 100, 100))
        change1.setEndAbsBounds(Rect(0, 0, 100, 100))
        change1.setRotation(0, 0)
        info.addChange(change1)

        val change2 = TransitionInfo.Change(mock(), mock())
        change2.mode = TRANSIT_CHANGE
        change2.taskInfo = android.app.ActivityManager.RunningTaskInfo()
        change2.setStartAbsBounds(Rect(0, 0, 100, 100))
        change2.setEndAbsBounds(Rect(0, 0, 100, 100))
        change2.setRotation(0, 0)
        info.addChange(change2)

        assertFalse(TransitionUtil.isFocusOnlyTransition(info))
    }

    @Test
    fun testIsFocusOnlyTransition_emptyChanges() {
        val info = TransitionInfo(android.view.WindowManager.TRANSIT_TO_FRONT, 0)
        assertFalse(TransitionUtil.isFocusOnlyTransition(info))
    }

    @Test
    fun testIsFocusOnlyTransition_nonTaskChange() {
        val info = TransitionInfo(android.view.WindowManager.TRANSIT_TO_FRONT, 0)
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        // taskInfo is null
        change.setStartAbsBounds(Rect(0, 0, 100, 100))
        change.setEndAbsBounds(Rect(0, 0, 100, 100))
        change.setRotation(0, 0)
        info.addChange(change)

        assertFalse(TransitionUtil.isFocusOnlyTransition(info))
    }

    @Test
    fun testIsFocusOnlyTransition_notStationary() {
        val info = TransitionInfo(android.view.WindowManager.TRANSIT_TO_FRONT, 0)
        val change = TransitionInfo.Change(mock(), mock())
        change.mode = TRANSIT_CHANGE
        change.taskInfo = android.app.ActivityManager.RunningTaskInfo()
        change.setStartAbsBounds(Rect(0, 0, 100, 100))
        change.setEndAbsBounds(Rect(0, 0, 200, 200)) // bounds changed
        change.setRotation(0, 0)
        info.addChange(change)

        assertFalse(TransitionUtil.isFocusOnlyTransition(info))
    }
}
