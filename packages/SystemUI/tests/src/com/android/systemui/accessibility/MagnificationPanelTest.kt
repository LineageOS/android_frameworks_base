/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.accessibility

import android.annotation.IdRes
import android.content.Context
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.graphics.Insets
import android.graphics.Rect
import android.provider.Settings
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
import android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
import android.testing.TestableLooper
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsets.Type.systemBars
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.accessibility.common.MagnificationConstants.SCALE_MAX_VALUE
import com.android.internal.accessibility.common.MagnificationConstants.SCALE_MIN_VALUE
import com.android.internal.accessibility.util.AccessibilityUtils
import com.android.internal.graphics.SfVsyncFrameCallbackProvider
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.AccessibilityLogger.MagnificationSettingsEvent
import com.android.systemui.accessibility.MagnificationPanel.MagnificationSize
import com.android.systemui.common.ui.view.SeekBarWithIconButtonsView
import com.android.systemui.common.ui.view.SeekBarWithIconButtonsView.OnSeekBarWithIconButtonsChangeListener
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.SecureSettings
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.common.truth.Truth.assertThat
import junit.framework.Assert.assertEquals
import junit.framework.Assert.assertNotNull
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.AdditionalAnswers.returnsSecondArg
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class MagnificationPanelTest : SysuiTestCase() {

    private lateinit var panelView: ViewGroup
    private lateinit var zoomSeekbar: SeekBarWithIconButtonsView
    private lateinit var magnifyTypingSwitch: MaterialSwitch
    private lateinit var magnifyKeyboardSwitch: MaterialSwitch

    @Mock private lateinit var accessibilityManager: AccessibilityManager

    @Mock private lateinit var sfVsyncFrameProvider: SfVsyncFrameCallbackProvider

    @Mock private lateinit var secureSettings: SecureSettings
    @Mock private lateinit var userTracker: UserTracker

    @Mock private lateinit var magnificationPanelCallback: MagnificationPanelCallback

    private lateinit var windowManager: TestableWindowManager

    @Mock private lateinit var a11yLogger: AccessibilityLogger

    private lateinit var magnificationPanel: MagnificationPanel
    private val motionEventHelper = MotionEventHelper()
    private lateinit var callbackMagnifierScaleCaptor: ArgumentCaptor<Float>

    @Before
    @Throws(Exception::class)
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        context.setTheme(android.R.style.Theme_DeviceDefault_DayNight)
        val wm = context.getSystemService(WindowManager::class.java)
        windowManager = spy(TestableWindowManager(wm))
        context.addMockSystemService(Context.WINDOW_SERVICE, windowManager)

        context.addMockSystemService(Context.ACCESSIBILITY_SERVICE, accessibilityManager)

        whenever(userTracker.userId).thenReturn(context.userId)
        whenever(secureSettings.getIntForUser(any(), any(), any())).then(returnsSecondArg<Int>())
        whenever(secureSettings.getFloatForUser(any(), any(), any()))
            .then(returnsSecondArg<Float>())

        magnificationPanel =
            MagnificationPanel(
                context,
                magnificationPanelCallback,
                sfVsyncFrameProvider,
                secureSettings,
                userTracker,
                windowManager,
                a11yLogger,
            )

        panelView = magnificationPanel.panelView
        zoomSeekbar = panelView.findViewById(R.id.magnifier_zoom_slider)
        magnifyTypingSwitch = panelView.findViewById(R.id.magnifier_typing_switch)
        magnifyKeyboardSwitch = panelView.findViewById(R.id.magnifier_keyboard_switch)
        callbackMagnifierScaleCaptor = ArgumentCaptor.forClass(Float::class.java)
    }

    @After
    fun tearDown() {
        motionEventHelper.recycleEvents()
        magnificationPanel.hidePanel()
    }

    @Test
    fun initPanel_checkAllowDiagonalScrollingWithSecureSettings() {
        verify(secureSettings)
            .getIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_ALLOW_DIAGONAL_SCROLLING),
                /* def = */ eq(1),
                /* userHandle = */ eq(context.userId),
            )
        assertThat(magnificationPanel.isDiagonalScrollingEnabled).isTrue()
    }

    @Test
    fun initPanel_checkAllowMagnifyTypingWithSecureSettings() {
        verify(secureSettings)
            .getIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED),
                /* def = */ eq(1),
                /* userHandle = */ eq(context.userId),
            )
        assertThat(magnificationPanel.isMagnifyTypingEnabled).isTrue()
    }

    @Test
    fun initPanel_checkAllowMagnifyKeyboardWithSecureSettings() {
        val defaultValue = AccessibilityUtils.getMagnificationMagnifyKeyboardDefaultValue(context)
        verify(secureSettings)
            .getIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME),
                /* def = */ eq(defaultValue),
                /* userHandle = */ eq(context.userId),
            )
        assertThat(magnificationPanel.isMagnifyKeyboardEnabled).isEqualTo(defaultValue == 1)
    }

    @Test
    fun showPanel_hasAccessibilityWindowTitle() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        val layoutParams = windowManager.layoutParamsFromAttachedView
        assertNotNull(layoutParams)
        assertEquals(
            context.resources.getString(com.android.internal.R.string.android_system_label),
            layoutParams.accessibilityTitle.toString(),
        )
    }

    @Test
    fun showPanel_windowMode_windowOnlyCapability_hasCorrectViewVisibilities() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        assertThat(getInternalView<View>(R.id.magnifier_size_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_size_button_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_full_button).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<Button>(R.id.magnifier_edit_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<LinearLayout>(R.id.magnifier_horizontal_lock_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_keyboard_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<View>(R.id.magnifier_typing_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun showPanel_fullScreenMode_allCapability_hasCorrectViewVisibilities() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )
        magnificationPanel.showPanel()

        assertThat(getInternalView<View>(R.id.magnifier_size_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_size_button_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_full_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<Button>(R.id.magnifier_edit_button).visibility)
            .isEqualTo(View.INVISIBLE)
        assertThat(getInternalView<LinearLayout>(R.id.magnifier_horizontal_lock_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<View>(R.id.magnifier_keyboard_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_typing_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun showPanel_windowMode_allCapability_hasCorrectViewVisibilities() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        assertThat(getInternalView<View>(R.id.magnifier_size_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_size_button_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_full_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<Button>(R.id.magnifier_edit_button).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<LinearLayout>(R.id.magnifier_horizontal_lock_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_keyboard_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<View>(R.id.magnifier_typing_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun showPanel_fullScreenMode_fullscreenOnlyCapability_hasCorrectViewVisibilities() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )
        magnificationPanel.showPanel()

        assertThat(getInternalView<View>(R.id.magnifier_size_view).visibility).isEqualTo(View.GONE)
        assertThat(getInternalView<View>(R.id.magnifier_size_button_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<LinearLayout>(R.id.magnifier_horizontal_lock_view).visibility)
            .isEqualTo(View.GONE)
        assertThat(getInternalView<View>(R.id.magnifier_keyboard_view).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(getInternalView<View>(R.id.magnifier_typing_view).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun showPanel_fullScreenMode_fullScreenButtonIsSelected() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )
        magnificationPanel.updateSelectedButton(MagnificationSize.MEDIUM)
        magnificationPanel.showPanel()
        assertThat(getInternalView<View>(R.id.magnifier_full_button).isSelected).isTrue()
    }

    @Test
    fun performClick_smallSizeButton_changeMagnifierSizeSmallAndSwitchToWindowMode() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        verifyOnSetMagnifierSizeAndOnModeSwitch(
            R.id.magnifier_small_button,
            MagnificationSize.SMALL,
        )
    }

    @Test
    fun performClick_mediumSizeButton_changeMagnifierSizeMediumAndSwitchToWindowMode() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        verifyOnSetMagnifierSizeAndOnModeSwitch(
            R.id.magnifier_medium_button,
            MagnificationSize.MEDIUM,
        )
    }

    @Test
    fun performClick_largeSizeButton_changeMagnifierSizeLargeAndSwitchToWindowMode() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        verifyOnSetMagnifierSizeAndOnModeSwitch(
            R.id.magnifier_large_button,
            MagnificationSize.LARGE,
        )
    }

    private fun verifyOnSetMagnifierSizeAndOnModeSwitch(
        @IdRes viewId: Int,
        expectedSizeIndex: Int,
    ) {
        val changeSizeButton: View = getInternalView(viewId)

        // Perform click
        changeSizeButton.performClick()

        verify(magnificationPanelCallback).onSetMagnifierSize(expectedSizeIndex)
        verify(magnificationPanelCallback).onModeSwitch(ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW)
        verify(a11yLogger)
            .logWithPosition(
                eq(MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_WINDOW_SIZE_SELECTED),
                eq(expectedSizeIndex),
            )
    }

    @Test
    fun performClick_fullScreenModeButton_switchToFullScreenMode() {
        val fullScreenModeButton: View = getInternalView(R.id.magnifier_full_button)
        getInternalView<View>(R.id.magnifier_panel_view)

        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Perform click
        fullScreenModeButton.performClick()

        verify(magnificationPanelCallback).onModeSwitch(ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN)
        verify(a11yLogger)
            .logWithPosition(
                eq(MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_WINDOW_SIZE_SELECTED),
                eq(MagnificationSize.FULLSCREEN),
            )
    }

    @Test
    fun performClick_editButton_setEditMagnifierSizeMode() {
        val editButton: View = getInternalView(R.id.magnifier_edit_button)

        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Perform click
        editButton.performClick()

        verify(magnificationPanelCallback).onEditMagnifierSizeMode(true)
        verify(windowManager).removeView(panelView)
        verify(a11yLogger)
            .logWithPosition(
                eq(MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_WINDOW_SIZE_SELECTED),
                eq(MagnificationSize.CUSTOM),
            )
    }

    @Test
    fun performClick_setDiagonalScrollingSwitch_toggleDiagonalScrollingSwitchMode() {
        val diagonalScrollingSwitch: CompoundButton =
            getInternalView(R.id.magnifier_horizontal_lock_switch)
        val currentCheckedState = diagonalScrollingSwitch.isChecked

        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Perform click
        diagonalScrollingSwitch.performClick()

        val isAllowed = !currentCheckedState
        verify(secureSettings)
            .putIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_ALLOW_DIAGONAL_SCROLLING),
                /* value = */ eq(if (isAllowed) 1 else 0),
                /* userHandle = */ eq(context.userId),
            )
    }

    @Test
    fun performClick_setMagnifyTypingSwitch_toggleMagnifyTypingSwitchMode() {
        val magnifyTypingSwitch: CompoundButton = getInternalView(R.id.magnifier_typing_switch)
        val currentCheckedState = magnifyTypingSwitch.isChecked

        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Perform click
        magnifyTypingSwitch.performClick()

        val isAllowed = !currentCheckedState
        verify(secureSettings)
            .putIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED),
                /* value = */ eq(if (isAllowed) 1 else 0),
                /* userHandle = */ eq(context.userId),
            )
        val expectedEvent =
            if (isAllowed) {
                MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_PANEL_FOLLOW_TYPING_ENABLED
            } else {
                MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_PANEL_FOLLOW_TYPING_DISABLED
            }
        verify(a11yLogger).log(eq(expectedEvent))
    }

    @Test
    fun performClick_setMagnifyKeyboardSwitch_toggleMagnifyKeyboardSwitchMode() {
        val magnifyKeyboardSwitch: CompoundButton = getInternalView(R.id.magnifier_keyboard_switch)
        val currentCheckedState = magnifyKeyboardSwitch.isChecked

        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Perform click
        magnifyKeyboardSwitch.performClick()

        val isAllowed = !currentCheckedState
        verify(secureSettings)
            .putIntForUser(
                eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME),
                /* value = */ eq(if (isAllowed) 1 else 0),
                /* userHandle = */ eq(context.userId),
            )
        val expectedEvent =
            if (isAllowed) {
                MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_PANEL_MAGNIFY_IME_ENABLED
            } else {
                MagnificationSettingsEvent.MAGNIFICATION_SETTINGS_PANEL_MAGNIFY_IME_DISABLED
            }
        verify(a11yLogger).log(eq(expectedEvent))
    }

    @Test
    fun onConfigurationChanged_selectedButtonIsStillSelected() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()
        var magnifierMediumButton: View = getInternalView(R.id.magnifier_medium_button)
        magnifierMediumButton.performClick()

        magnificationPanel.onConfigurationChanged(ActivityInfo.CONFIG_UI_MODE)

        // Since the view is re-inflated after onConfigurationChanged,
        // we need to get the view again.
        panelView = magnificationPanel.panelView
        magnifierMediumButton = getInternalView(R.id.magnifier_medium_button)
        assertThat(magnifierMediumButton.isSelected).isTrue()
    }

    @Test
    fun onWindowBoundsChanged_updateDraggableWindowBounds() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        val testWindowBounds = Rect(10, 20, 1010, 2020)
        val testWindowInsets =
            WindowInsets.Builder()
                .setInsetsIgnoringVisibility(systemBars(), Insets.of(100, 200, 100, 200))
                .build()
        windowManager.setWindowBounds(testWindowBounds)
        windowManager.setWindowInsets(testWindowInsets)

        magnificationPanel.onConfigurationChanged(ActivityInfo.CONFIG_SCREEN_SIZE)

        // get the measured panel view frame size after configuration change re-measuring
        panelView = magnificationPanel.panelView
        val panelWidth = panelView.measuredWidth
        val panelHeight = panelView.measuredHeight

        // the draggable window bounds left/top should be only related to the insets,
        // and the bounds right/bottom should consider the panel frame size
        val expectedLeft = 100
        val expectedTop = 200
        val expectedRight = 900 - panelWidth
        val expectedBottom = 1800 - panelHeight
        val expectedBounds = Rect(expectedLeft, expectedTop, expectedRight, expectedBottom)
        assertThat(magnificationPanel.mDraggableWindowBounds).isEqualTo(expectedBounds)
    }

    @Test
    fun onScreenSizeChanged_resetPositionToRightBottomCorner() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // move the panel to the center of draggable window bounds
        magnificationPanel.mParams.x = magnificationPanel.mDraggableWindowBounds.centerX()
        magnificationPanel.mParams.y = magnificationPanel.mDraggableWindowBounds.centerY()
        magnificationPanel.updateButtonViewLayoutIfNeeded()

        val testWindowBounds = Rect(windowManager.currentWindowMetrics.bounds)
        testWindowBounds.set(
            testWindowBounds.left,
            testWindowBounds.top,
            testWindowBounds.right + 200,
            testWindowBounds.bottom + 50,
        )
        windowManager.setWindowBounds(testWindowBounds)

        magnificationPanel.onConfigurationChanged(ActivityInfo.CONFIG_SCREEN_SIZE)

        // the panel position should be reset to the bottom-right corner
        assertEquals(magnificationPanel.mParams.x, magnificationPanel.mDraggableWindowBounds.right)
        assertEquals(magnificationPanel.mParams.y, magnificationPanel.mDraggableWindowBounds.bottom)
    }

    @Test
    fun showPanel_magnificationCapabilityObserverRegistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        verify(secureSettings)
            .registerContentObserverForUserSync(
                eq(ACCESSIBILITY_MAGNIFICATION_CAPABILITY),
                any<ContentObserver>(),
                eq(context.userId),
            )
    }

    @Test
    fun showPanel_MagnifyTypingObserverRegistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        verify(secureSettings)
            .registerContentObserverForUserSync(
                eq(ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED),
                any<ContentObserver>(),
                eq(context.userId),
            )
    }

    @Test
    fun showPanel_MagnifyKeyboardObserverRegistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        verify(secureSettings)
            .registerContentObserverForUserSync(
                eq(ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME),
                any<ContentObserver>(),
                eq(context.userId),
            )
    }

    @Test
    fun hidePanel_MagnificationCapabilityObserverUnregistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()
        magnificationPanel.hidePanel()

        verify(secureSettings)
            .unregisterContentObserverSync(magnificationPanel.mMagnificationCapabilityObserver)
    }

    @Test
    fun hidePanel_magnifyTypingObserverUnregistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()
        magnificationPanel.hidePanel()

        verify(secureSettings)
            .unregisterContentObserverSync(magnificationPanel.mMagnifyTypingObserver)
    }

    @Test
    fun hidePanel_magnifyKeyboardObserverUnregistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()
        magnificationPanel.hidePanel()

        verify(secureSettings)
            .unregisterContentObserverSync(magnificationPanel.mMagnifyKeyboardObserver)
    }

    @Test
    fun showPanel_diagonalScrollingObserverRegistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        verify(secureSettings)
            .registerContentObserverForUserSync(
                eq(Settings.Secure.ACCESSIBILITY_ALLOW_DIAGONAL_SCROLLING),
                any<ContentObserver>(),
                eq(context.userId),
            )
    }

    @Test
    fun hidePanel_diagonalScrollingObserverUnregistered() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()
        magnificationPanel.hidePanel()

        verify(secureSettings)
            .unregisterContentObserverSync(magnificationPanel.mDiagonalScrollingObserver)
    }

    @Test
    fun diagonalScrollingSwitch_settingsValueIsTrue_switchIsChecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(Settings.Secure.ACCESSIBILITY_ALLOW_DIAGONAL_SCROLLING),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(1)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        val diagonalScrollingSwitch: CompoundButton =
            getInternalView(R.id.magnifier_horizontal_lock_switch)
        assertThat(diagonalScrollingSwitch.isChecked).isEqualTo(true)
    }

    @Test
    fun diagonalScrollingSwitch_settingsValueIsFalse_switchIsUnchecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(Settings.Secure.ACCESSIBILITY_ALLOW_DIAGONAL_SCROLLING),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(0)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        val diagonalScrollingSwitch: CompoundButton =
            getInternalView(R.id.magnifier_horizontal_lock_switch)
        assertThat(diagonalScrollingSwitch.isChecked).isEqualTo(false)
    }

    @Test
    fun magnifyTypingSwitch_settingsValueIsTrue_switchIsChecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(1)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        assertThat(magnifyTypingSwitch.isChecked).isEqualTo(true)
    }

    @Test
    fun magnifyTypingSwitch_settingsValueIsFalse_switchIsUnchecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(0)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        assertThat(magnifyTypingSwitch.isChecked).isEqualTo(false)
    }

    @Test
    fun magnifyKeyboardSwitch_settingsValueIsTrue_switchIsChecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(1)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )

        magnificationPanel.showPanel()

        assertThat(magnifyKeyboardSwitch.isChecked).isEqualTo(true)
    }

    @Test
    fun magnifyKeyboardSwitch_settingsValueIsFalse_switchIsUnchecked() {
        whenever(
                secureSettings.getIntForUser(
                    eq(ACCESSIBILITY_MAGNIFICATION_MAGNIFY_NAV_AND_IME),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(0)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
        )

        magnificationPanel.showPanel()

        assertThat(magnifyKeyboardSwitch.isChecked).isEqualTo(false)
    }

    @Test
    fun seekbarProgress_justInflated_maxValueAndProgressSetCorrectly() {
        magnificationPanel.setMagnificationScale(2f)
        magnificationPanel.inflateView()

        // inflateView() would create new settingsView in MagnificationPanel so we
        // need to retrieve the new zoomSeekbar
        panelView = magnificationPanel.panelView
        zoomSeekbar = panelView.findViewById(R.id.magnifier_zoom_slider)
        assertThat(zoomSeekbar.progress).isEqualTo(10)
        assertThat(zoomSeekbar.max).isEqualTo(seekBarMax)
    }

    @Test
    fun seekbarProgress_minMagnification_seekbarProgressIsCorrect() {
        magnificationPanel.setMagnificationScale(1f)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        // Seekbar index from 0 to 70. 1.0f scale (A11Y_SCALE_MIN_VALUE) would correspond to 0.
        assertThat(zoomSeekbar.progress).isEqualTo(0)
    }

    @Test
    fun seekbarProgress_belowMinMagnification_seekbarProgressIsZero() {
        magnificationPanel.setMagnificationScale(0f)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        assertThat(zoomSeekbar.progress).isEqualTo(0)
    }

    @Test
    fun seekbarProgress_magnificationBefore_seekbarProgressIsHalf() {
        magnificationPanel.setMagnificationScale(4f)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        // float scale : from 1.0f to 8.0f, seekbar index from 0 to 70.
        // 4.0f would correspond to 30.
        assertThat(zoomSeekbar.progress).isEqualTo(30)
    }

    @Test
    fun seekbarProgress_maxMagnificationBefore_seekbarProgressIsMax() {
        magnificationPanel.setMagnificationScale(SCALE_MAX_VALUE)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        assertThat(zoomSeekbar.progress).isEqualTo(seekBarMax)
    }

    @Test
    fun seekbarProgress_aboveMaxMagnificationBefore_seekbarProgressIsMax() {
        magnificationPanel.setMagnificationScale(SCALE_MAX_VALUE + 1f)
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )

        magnificationPanel.showPanel()

        assertThat(zoomSeekbar.progress).isEqualTo(seekBarMax)
    }

    @Test
    fun onSeekBarProgressChanged_fromUserFalse_callbackNotTriggered() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener
        onChangeListener!!.onProgressChanged(
            zoomSeekbar.seekbar,
            /* progress = */ 30,
            /* fromUser = */ false,
        )

        verify(magnificationPanelCallback, never())
            .onMagnifierScale(/* scale= */ any(), /* updatePersistence= */ eq(false))
    }

    @Test
    fun onSeekBarProgressChangedToRoughlyHalf_fromUserTrue_callbackUpdated() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener
        onChangeListener!!.onProgressChanged(
            zoomSeekbar.seekbar,
            /* progress = */ 30,
            /* fromUser = */ true,
        )

        verifyCallbackOnMagnifierScale(4f)
    }

    @Test
    fun onSeekBarProgressChangedToMin_fromUserTrue_callbackUpdated() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener
        onChangeListener!!.onProgressChanged(
            zoomSeekbar.seekbar,
            /* progress = */ 0,
            /* fromUser = */ true,
        )

        verifyCallbackOnMagnifierScale(1f)
    }

    @Test
    fun onSeekBarProgressChangedToMax_fromUserTrue_callbackUpdated() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener
        onChangeListener!!.onProgressChanged(
            zoomSeekbar.seekbar,
            /* progress = */ 70,
            /* fromUser = */ true,
        )

        verifyCallbackOnMagnifierScale(8f)
    }

    @Test
    fun onSeekbarUserInteractionFinalized_persistedScaleUpdated() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener

        val mockSeekBar: SeekBar = mock()
        whenever(mockSeekBar.progress).thenReturn(30)
        onChangeListener!!.onUserInteractionFinalized(
            mockSeekBar,
            OnSeekBarWithIconButtonsChangeListener.ControlUnitType.SLIDER,
        )

        // Should trigger callback to update magnifier scale and persist the scale.
        verify(magnificationPanelCallback)
            .onMagnifierScale(/* scale= */ eq(4f), /* updatePersistence= */ eq(true))
    }

    @Test
    fun onSeekbarUserInteractionFinalized_notFromUser_persistedScaleNotUpdated() {
        val onChangeListener = zoomSeekbar.onSeekBarWithIconButtonsChangeListener
        onChangeListener!!.onProgressChanged(zoomSeekbar.seekbar, 30, false)

        // Should not trigger callback to update magnifier scale and persist the scale.
        verify(magnificationPanelCallback, never())
            .onMagnifierScale(/* scale= */ any(), /* updatePersistence= */ eq(true))
    }

    @Test
    fun seekbarProgress_scaleUpdatedAfterPanelOpened_progressAlsoUpdated() {
        setupMagnificationCapabilityAndMode(
            /* capability = */ ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
            /* mode = */ ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
        )
        magnificationPanel.showPanel()

        // Simulate outside changes.
        magnificationPanel.setMagnificationScale(4f)

        assertThat(zoomSeekbar.progress).isEqualTo(30)
    }

    private fun verifyCallbackOnMagnifierScale(scale: Float) {
        verify(magnificationPanelCallback)
            .onMagnifierScale(callbackMagnifierScaleCaptor.capture(), any())
        assertThat(callbackMagnifierScaleCaptor.value).isWithin(0.01f).of(scale)
    }

    private fun <T : View> getInternalView(@IdRes idRes: Int): T {
        val view: T? = panelView.findViewById(idRes)
        assertNotNull(view)
        return view!!
    }

    private fun setupMagnificationCapabilityAndMode(capability: Int, mode: Int) {
        whenever(
                secureSettings.getIntForUser(
                    eq(ACCESSIBILITY_MAGNIFICATION_CAPABILITY),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(capability)
        whenever(
                secureSettings.getIntForUser(
                    eq(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE),
                    any(),
                    eq(context.userId),
                )
            )
            .thenReturn(mode)
    }

    private val seekBarMax: Int
        get() = ((SCALE_MAX_VALUE - SCALE_MIN_VALUE) * zoomSeekbar.changeMagnitude).toInt()
}
