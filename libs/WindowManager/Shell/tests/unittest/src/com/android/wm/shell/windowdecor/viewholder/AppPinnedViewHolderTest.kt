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

package com.android.wm.shell.windowdecor.viewholder

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.testing.AndroidTestingRunner
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.WindowDecorationTestHelper
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [AppPinnedViewHolder]
 *
 * atest WMShellUnitTests:AppPinnedViewHolderTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class AppPinnedViewHolderTest : ShellTestCase() {

    private val mockView = mock<View>()
    private val mockCloseButton = mock<ImageButton>()
    private val mockSettingsButton = mock<ImageButton>()
    private val mockCaptionView = mock<WindowDecorLinearLayout>()
    private val mockGestureInterceptor = mock<WindowDecorLinearLayout.GestureInterceptor>()
    private val mockTouchListener = mock<View.OnTouchListener>()
    private val mockMotionListener = mock<View.OnGenericMotionListener>()
    private val mockDecorationActions = mock<WindowDecorationActions>()
    private val decorThemeUtilFactory = DecorThemeUtil.Factory()

    private fun createViewHolder() =
        AppPinnedViewHolder(
            mockView,
            mockDecorationActions,
            mockGestureInterceptor,
            mockTouchListener,
            mockMotionListener,
            decorThemeUtilFactory,
        )

    private val taskInfo =
        ActivityManager.RunningTaskInfo().apply {
            taskId = 1
            baseActivity = ComponentName("com.android.test", "TestActivity")
        }

    @Before
    fun setup() {
        whenever(mockView.context).thenReturn(mContext)
        whenever(mockView.requireViewById<WindowDecorLinearLayout>(R.id.pinned_caption))
            .thenReturn(mockCaptionView)
        whenever(mockView.requireViewById<View>(R.id.caption_handle)).thenReturn(mockView)
        whenever(mockView.requireViewById<ImageButton>(R.id.settings_button))
            .thenReturn(mockSettingsButton)
        whenever(mockView.requireViewById<ImageButton>(R.id.close_window))
            .thenReturn(mockCloseButton)
    }

    @Test
    fun testSettingsButton_onClick_launchesSettingsIntent() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, true))

        val clickListenerCaptor = argumentCaptor<View.OnClickListener>()
        verify(mockSettingsButton).setOnClickListener(clickListenerCaptor.capture())

        clickListenerCaptor.firstValue.onClick(mockSettingsButton)

        val intentCaptor = argumentCaptor<Intent>()
        verify(mockDecorationActions).onOpenIntent(eq(taskInfo.taskId), intentCaptor.capture())

        val intent = intentCaptor.firstValue
        assertEquals(Settings.ACTION_PICTURE_IN_PICTURE_SETTINGS, intent.action)
        assertEquals(Uri.fromParts("package", "com.android.test", null), intent.data)
    }

    @Test
    fun testCloseButton_onClick_closesWindow() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, true))

        val clickListenerCaptor = argumentCaptor<View.OnClickListener>()
        verify(mockCloseButton).setOnClickListener(clickListenerCaptor.capture())

        clickListenerCaptor.firstValue.onClick(mockCloseButton)

        verify(mockDecorationActions).onClose(taskInfo)
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_GESTURE_INTERCEPTOR_FOR_PINNED_WINDOWS)
    fun testSettingsButton_onTouch_actionDown_reportsInteraction() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, true))

        val touchListenerCaptor = argumentCaptor<View.OnTouchListener>()
        verify(mockSettingsButton).setOnTouchListener(touchListenerCaptor.capture())

        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        val result = touchListenerCaptor.firstValue.onTouch(mockSettingsButton, event)

        assertEquals(false, result)
        verify(mockDecorationActions).onCaptionViewReceivedInteraction(taskInfo)
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_GESTURE_INTERCEPTOR_FOR_PINNED_WINDOWS)
    fun testCloseButton_onTouch_actionDown_reportsInteraction() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, true))

        val touchListenerCaptor = argumentCaptor<View.OnTouchListener>()
        verify(mockCloseButton).setOnTouchListener(touchListenerCaptor.capture())

        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        val result = touchListenerCaptor.firstValue.onTouch(mockCloseButton, event)

        assertEquals(false, result)
        verify(mockDecorationActions).onCaptionViewReceivedInteraction(taskInfo)
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_GESTURE_INTERCEPTOR_FOR_PINNED_WINDOWS)
    fun testButtons_onTouch_actionUp_doesNotReportInteraction() {
        val viewHolder = createViewHolder()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, true))

        val touchListenerCaptor = argumentCaptor<View.OnTouchListener>()
        verify(mockSettingsButton).setOnTouchListener(touchListenerCaptor.capture())

        val event = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_UP, 0f, 0f, 0)
        val result = touchListenerCaptor.firstValue.onTouch(mockSettingsButton, event)

        assertEquals(false, result)
        verify(mockDecorationActions, org.mockito.Mockito.never())
            .onCaptionViewReceivedInteraction(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_GESTURE_INTERCEPTOR_FOR_PINNED_WINDOWS)
    fun testGestureInterceptor_attachedWhenFlagEnabled() {
        createViewHolder()

        verify(mockCaptionView).setGestureInterceptor(mockGestureInterceptor)
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_GESTURE_INTERCEPTOR_FOR_PINNED_WINDOWS)
    fun testLegacyListeners_attachedWhenFlagDisabled() {
        createViewHolder()

        verify(mockCaptionView).setOnTouchListener(mockTouchListener)
        verify(mockCaptionView).setOnGenericMotionListener(mockMotionListener)
    }

    @Test
    fun darkBackground() {
        val viewHolder = spy(createViewHolder())
        val taskInfo = WindowDecorationTestHelper.createOpaqueAppHeaderTask()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, /* hasGlobalFocus= */ true))

        val darkColor = dynamicDarkColorScheme(mContext).surfaceContainerHigh.toArgb()

        verify(mockCaptionView).setBackgroundColor(darkColor)
    }

    @Test
    fun transparentBackground() {
        val viewHolder = spy(createViewHolder())
        val taskInfo = WindowDecorationTestHelper.createCustomAppHeaderTask()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, /* hasGlobalFocus= */ true))

        verify(mockCaptionView).setBackgroundColor(Color.TRANSPARENT)
    }

    @Test
    fun bindsAppName() {
        val appName = "Test App"
        val viewHolder = createViewHolder()
        val taskInfo = WindowDecorationTestHelper.createCustomAppHeaderTask()
        viewHolder.bindData(AppPinnedViewHolder.AppPinnedData(taskInfo, /* hasGlobalFocus= */ true))
        viewHolder.setAppName(appName)

        verify(mockCloseButton).contentDescription =
            mContext.getString(R.string.close_button_text, appName)
    }
}
