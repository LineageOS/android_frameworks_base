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

package com.android.wm.shell.pip2.phone

import android.app.PendingIntent
import android.app.RemoteAction
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.testing.AndroidTestingRunner
import android.testing.TestableLooper
import android.view.InsetsState
import android.view.View
import androidx.test.filters.SmallTest
import com.android.wm.shell.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.android.wm.shell.common.DisplayController.OnDisplaysChangedListener
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.DisplayInsetsController.OnInsetsChangedListener
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.common.SystemWindows
import com.android.wm.shell.common.pip.PipBoundsState
import com.android.wm.shell.common.pip.PipDisplayLayoutState
import com.android.wm.shell.common.pip.PipMediaController
import com.android.wm.shell.common.pip.PipUiEventLogger
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit test against [PhonePipMenuController].
 *
 * atest WMShellUnitTests:com.android.wm.shell.pip2.phone.PhonePipMenuControllerTest
 */
@SmallTest
@TestableLooper.RunWithLooper
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_PIP2)
@RunWith(AndroidTestingRunner::class)
class PhonePipMenuControllerTest : ShellTestCase() {

    private val pipBoundsState = mock<PipBoundsState>()
    private val pipMediaController = mock<PipMediaController>()
    private val systemWindows = mock<SystemWindows>()
    private val pipUiEventLogger = mock<PipUiEventLogger>()
    private val pipTaskListener = mock<PipTaskListener>()
    private val pipTransitionState = mock<PipTransitionState>()
    private val displayController = mock<DisplayController>()
    private val displayInsetsController = mock<DisplayInsetsController>()
    private val pipDisplayLayoutState = mock<PipDisplayLayoutState>()
    private val mainExecutor = mock<ShellExecutor>()
    private val mainHandler = mock<Handler>()

    private lateinit var phonePipMenuController: PhonePipMenuController

    @Before
    fun setUp() {
        whenever(pipDisplayLayoutState.currentUiContext).thenReturn(mContext)
        whenever(pipBoundsState.bounds).thenReturn(Rect(0, 0, 100, 100))
        whenever(pipTaskListener.pictureInPictureParams)
            .thenReturn(android.app.PictureInPictureParams.Builder().build())
        phonePipMenuController =
            PhonePipMenuController(
                mContext,
                pipBoundsState,
                pipMediaController,
                systemWindows,
                pipUiEventLogger,
                pipTaskListener,
                pipTransitionState,
                displayController,
                displayInsetsController,
                pipDisplayLayoutState,
                mainExecutor,
                mainHandler,
            )
    }

    @Test
    fun instantiatePhonePipMenuController_addsDisplayWindowListener() {
        verify(displayController).addDisplayWindowListener(any())
    }

    @Test
    fun onInsetsChanged_addsImeListenerForDisplay() {
        changeInsetsOnDisplayId(123)

        assertNotNull(phonePipMenuController.mImeListenersPerDisplay.get(123))
    }

    @Test
    fun onDisplayRemoved_removesImeListenerForDisplay() {
        changeInsetsOnDisplayId(123)

        removeDisplayWithId(123)

        assertNull(phonePipMenuController.mImeListenersPerDisplay.get(123))
    }

    @Test
    @RequiresFlagsDisabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
    fun attachPipMenuView_umoFlagDisabled_attachesStandardMenu() {
        phonePipMenuController.attach(mock())

        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows).addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        assertTrue(viewCaptor.value is StandardPipMenuView)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
    fun attachPipMenuView_umoFlagEnabledNoPrimaryAction_attachesStandardMenu() {
        // mPrimaryAction is null by default
        phonePipMenuController.attach(mock())

        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows).addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        assertTrue(viewCaptor.value is StandardPipMenuView)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
    fun attachPipMenuView_umoFlagEnabledWithPrimaryAction_attachesUmoMenu() {
        val primaryAction = createRemoteAction("Primary")
        phonePipMenuController.setAppActions(emptyList(), null, primaryAction)
        phonePipMenuController.attach(mock())

        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        assertTrue(viewCaptor.value is PipUmoMenuView)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
    fun updateMenuActions_primaryActionAdded_swapsToUmoMenu() {
        // Start with standard menu (no primary action)
        phonePipMenuController.attach(mock())

        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows).addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        assertTrue(viewCaptor.value is StandardPipMenuView)

        // Add primary action
        val primaryAction = createRemoteAction("Primary")
        phonePipMenuController.setAppActions(emptyList(), null, primaryAction)

        // Verify view is swapped (detach + attach)
        verify(systemWindows).removeView(any())
        // addView should be called a second time
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        assertTrue(viewCaptor.allValues.last() is PipUmoMenuView)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun setOverlayActions_flagEnabled_doesNotCrashWithNullViews() {
        val overlayActions = listOf(createRemoteAction("Overlay1"))
        val primaryOverlayAction = createRemoteAction("Overlay1")
        phonePipMenuController.setOverlayActions(overlayActions, primaryOverlayAction)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun setOverlayActions_withActions_hidesSettingsButton() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        val settingsButton = pipMenuView.findViewById<View>(R.id.settings)
        assertNotNull(settingsButton)

        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        assertTrue(settingsButton.visibility == View.GONE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun setOverlayActions_withoutActions_restoresSettingsButton() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        val settingsButton = pipMenuView.findViewById<View>(R.id.settings)
        assertNotNull(settingsButton)

        // Set then clear overlay actions
        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)
        assertTrue(settingsButton.visibility == View.GONE)

        phonePipMenuController.setOverlayActions(null, null)
        assertTrue(settingsButton.visibility == View.VISIBLE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun setOverlayActions_withActions_synchronizesWindowBounds() {
        val bounds = Rect(10, 10, 210, 110)
        whenever(pipBoundsState.bounds).thenReturn(bounds)

        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())

        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        // updateViewLayout should have been called to apply pip bounds
        verify(systemWindows, atLeastOnce()).updateViewLayout(any(), any())
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun onPipTransitionStateChanged_changedBounds_resizesAndFadesInOverlay() {
        val bounds = Rect(10, 10, 210, 110)
        whenever(pipBoundsState.bounds).thenReturn(bounds)

        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        // Set overlay actions
        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        // Transition completes
        phonePipMenuController.onPipTransitionStateChanged(
            PipTransitionState.CHANGING_PIP_BOUNDS,
            PipTransitionState.CHANGED_PIP_BOUNDS,
            Bundle(),
        )

        val overlayMenuView = pipMenuView.findViewById<View>(R.id.pip_overlay_menu)
        assertTrue(overlayMenuView.visibility == View.VISIBLE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun onPipTransitionStateChanged_changingBounds_hidesOverlayMenu() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        // Set overlay actions
        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        // Changing bounds triggers with a valid resize transition bounds bundle
        val bundle =
            Bundle().apply {
                putParcelable(PipTransition.PIP_DESTINATION_BOUNDS, Rect(0, 0, 200, 200))
            }
        phonePipMenuController.onPipTransitionStateChanged(
            PipTransitionState.ENTERED_PIP,
            PipTransitionState.CHANGING_PIP_BOUNDS,
            bundle,
        )

        val overlayMenuView = pipMenuView.findViewById<View>(R.id.pip_overlay_menu)
        assertTrue(overlayMenuView.visibility == View.GONE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun testOverlayMenu_primaryAndSecondaryActions_rendering() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        val overlayMenuView = pipMenuView.findViewById<PipOverlayMenuView>(R.id.pip_overlay_menu)
        assertNotNull(overlayMenuView)

        // Create 3 actions (1 primary, 2 secondary)
        val action1 = createRemoteAction("Action1")
        val action2 = createRemoteAction("Action2")
        val action3 = createRemoteAction("Action3")
        val actionsList = listOf(action1, action2, action3)

        // Set the overlay actions with action1 as primary
        overlayMenuView.setOverlayActions(actionsList, action1)
        assertTrue(overlayMenuView.hasOverlayActions())

        // Test Scenario A: PiP Width > 284dp (e.g., 300dp)
        // Measure and layout the view with a width of 300dp
        val width300Px = (300 * mContext.resources.displayMetrics.density).toInt()
        val heightPx = (100 * mContext.resources.displayMetrics.density).toInt()
        overlayMenuView.measure(
            View.MeasureSpec.makeMeasureSpec(width300Px, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        overlayMenuView.layout(0, 0, width300Px, heightPx)

        // The primary button should be in Text (Pill) mode without drop shadow
        val primaryBtn =
            overlayMenuView.findViewById<android.widget.Button>(R.id.primary_overlay_action)
        assertTrue(primaryBtn.visibility == View.VISIBLE)
        assertTrue(primaryBtn.text == "Action1")
        assertTrue(primaryBtn.elevation == 0f)
        assertNull(primaryBtn.stateListAnimator)

        // Test Scenario B: PiP Width <= 284dp (e.g., 200dp)
        // Measure and layout the view with a width of 200dp
        val width200Px = (200 * mContext.resources.displayMetrics.density).toInt()
        overlayMenuView.measure(
            View.MeasureSpec.makeMeasureSpec(width200Px, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        overlayMenuView.layout(0, 0, width200Px, heightPx)

        // The primary button should now be in Icon (Circle) mode (empty text)
        assertTrue(primaryBtn.visibility == View.VISIBLE)
        assertTrue(primaryBtn.text.isEmpty())

        // Verify secondary actions container contains the 2 secondary actions
        val secondaryGroup =
            overlayMenuView.findViewById<android.widget.LinearLayout>(
                R.id.secondary_overlay_actions
            )
        assertTrue(secondaryGroup.visibility == View.VISIBLE)
        assertTrue(secondaryGroup.childCount == 2)

        // Verify size and spacing of secondary actions conform to the spec
        val child1 = secondaryGroup.getChildAt(0)
        val child2 = secondaryGroup.getChildAt(1)
        val expectedSizePx = mContext.resources.getDimensionPixelSize(R.dimen.pip_action_size)

        assertTrue(child1.layoutParams.width == expectedSizePx)
        assertTrue(child1.layoutParams.height == expectedSizePx)
        assertTrue(
            (child1.layoutParams as android.widget.LinearLayout.LayoutParams).leftMargin == 0
        )

        assertTrue(child2.layoutParams.width == expectedSizePx)
        assertTrue(child2.layoutParams.height == expectedSizePx)
        assertTrue(
            (child2.layoutParams as android.widget.LinearLayout.LayoutParams).leftMargin == 0
        )

        // Verify that the circular background is VISIBLE
        val bg1 = child1.findViewById<View>(R.id.custom_close_bg)
        val bg2 = child2.findViewById<View>(R.id.custom_close_bg)
        assertNotNull(bg1)
        assertNotNull(bg2)
        assertTrue(bg1.visibility == View.VISIBLE)
        assertTrue(bg2.visibility == View.VISIBLE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun onPipTransitionStateChanged_scheduledBoundsChangeWithDisplayChange_hidesOverlayMenu() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        // Set overlay actions so it is visible
        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        // Scheduled bounds change triggers with a display change extra bundle
        val bundle = Bundle().apply { putBoolean(PipTransition.PIP_IS_DISPLAY_CHANGE, true) }
        phonePipMenuController.onPipTransitionStateChanged(
            PipTransitionState.ENTERED_PIP,
            PipTransitionState.SCHEDULED_BOUNDS_CHANGE,
            bundle,
        )

        val overlayMenuView = pipMenuView.findViewById<View>(R.id.pip_overlay_menu)
        assertTrue(overlayMenuView.visibility == View.GONE)
    }

    @Test
    @RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_OVERLAY_ACTIONS)
    fun onPipTransitionStateChanged_scheduledBoundsChangeWithoutDisplayChangeOrResize_doesNotHideOverlayMenu() {
        phonePipMenuController.attach(mock())
        val viewCaptor = ArgumentCaptor.forClass(View::class.java)
        verify(systemWindows, atLeastOnce())
            .addView(viewCaptor.capture(), any(), any(), any(), anyOrNull())
        val pipMenuView = viewCaptor.value as StandardPipMenuView

        // Set overlay actions so it is visible
        val overlayActions = listOf(createRemoteAction("Action1"))
        phonePipMenuController.setOverlayActions(overlayActions, null)

        // Scheduled bounds change triggers with an empty bundle (no resize/display-change info)
        val bundle = Bundle()
        phonePipMenuController.onPipTransitionStateChanged(
            PipTransitionState.ENTERED_PIP,
            PipTransitionState.SCHEDULED_BOUNDS_CHANGE,
            bundle,
        )

        val overlayMenuView = pipMenuView.findViewById<View>(R.id.pip_overlay_menu)
        assertTrue(overlayMenuView.visibility == View.VISIBLE)
    }

    private fun createRemoteAction(title: String): RemoteAction {
        return RemoteAction(
            Icon.createWithResource(mContext, R.drawable.pip_expand),
            title,
            title,
            mock<PendingIntent>(),
        )
    }

    private fun changeInsetsOnDisplayId(displayId: Int) {
        val insetsListener = captureGlobalInsetsChangedListener()
        insetsListener.insetsChanged(displayId, InsetsState())
    }

    private fun removeDisplayWithId(displayId: Int) {
        val displayListener = captureOnDisplaysChangedListener()
        displayListener.onDisplayRemoved(displayId)
    }

    private fun captureGlobalInsetsChangedListener(): OnInsetsChangedListener {
        val captor = ArgumentCaptor.forClass(OnInsetsChangedListener::class.java)
        verify(displayInsetsController).addGlobalInsetsChangedListener(captor.capture())
        return captor.value
    }

    private fun captureOnDisplaysChangedListener(): OnDisplaysChangedListener {
        val displayCaptor = ArgumentCaptor.forClass(OnDisplaysChangedListener::class.java)
        verify(displayController).addDisplayWindowListener(displayCaptor.capture())
        return displayCaptor.value
    }
}
