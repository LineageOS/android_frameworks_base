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

package com.android.systemui.selectiontoolbar.app.ui

import android.content.Context
import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.LocaleList
import android.platform.test.annotations.DisabledOnRavenwood
import android.service.selectiontoolbar.SelectionToolbarRenderCallback
import android.service.selectiontoolbar.SelectionToolbarRenderService.OnPasteActionCallback
import android.testing.TestableLooper
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.WindowManager
import android.view.selectiontoolbar.ShowInfo
import android.view.selectiontoolbar.ToolbarMenuItem
import android.view.selectiontoolbar.WidgetInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.timeout
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@DisabledOnRavenwood(
    reason = "Unsupported API: android.view.SurfaceControlViewHost\$LayoutParams#<init>"
)
@RunWith(AndroidJUnit4::class)
@SmallTest
@TestableLooper.RunWithLooper
class RemoteSelectionToolbarTest : SysuiTestCase() {

    @Test
    fun getWindowLayoutParams_hasPrivateFlagTrustedOverlay() {
        val params = RemoteSelectionToolbar.getWindowLayoutParams(100, 200)

        assertThat(params.privateFlags and WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
            .isEqualTo(WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY)
    }

    @Test
    fun testSelectionTextClassifier_classifiesCorrectly() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        `when`(mockClassificationManager.textClassifier).thenReturn(mockTextClassifier)

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())

        // Setup mock classification result
        val action =
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(
                    mContext,
                    android.R.drawable.btn_star,
                ),
                "Action Title",
                "Action Description",
                mock(android.app.PendingIntent::class.java),
            )
        val classification =
            android.view.textclassifier.TextClassification.Builder().addAction(action).build()
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(classification)

        val testableLooper = TestableLooper.get(this)
        val handler = Handler(testableLooper.looper)
        var result: SelectionTextClassifier.ClassificationResult? = null

        val classifier = SelectionTextClassifier(spyContext, 1000, handler) { res -> result = res }

        // Act
        classifier.classify("hello email@google.com", 6, 22, LocaleList.getDefault())

        // Wait for handler callback (async execution)
        waitForLooper(testableLooper) { result != null }

        // Assert
        assertThat(result).isNotNull()
        assertThat(result!!.assistItem.title).isEqualTo("Action Title")
        verify(spyContext)
            .createContextAsUser(eq(android.os.UserHandle.getUserHandleForUid(1000)), eq(0))
    }

    private fun createShowInfo(context: Context): ShowInfo {
        return ShowInfo().apply {
            sequenceNumber = 1
            layoutRequired = true
            menuItems = emptyList()
            contentRect = Rect(0, 0, 100, 50)
            suggestedWidth = 100
            viewPortOnScreen = Rect(0, 0, 500, 1000)
            configuration = context.resources.configuration
            hostInputToken = Binder()
        }
    }

    @Test
    fun testSelectText_callsTextClassifier() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        `when`(mockClassificationManager.textClassifier).thenReturn(mockTextClassifier)

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())
        doReturn(spyContext).`when`(spyContext).createConfigurationContext(any())

        val showInfo = createShowInfo(spyContext)
        val mockCallback = mock(SelectionToolbarRenderCallback::class.java)
        val mockPasteCallback = mock(OnPasteActionCallback::class.java)
        val mockInflater = SelectionToolbarActionInflaterImpl()

        val toolbar =
            RemoteSelectionToolbar(
                1000,
                spyContext,
                showInfo,
                mockCallback,
                mockPasteCallback,
                mockInflater,
            )

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        // Verify createContextAsUser is called (on background thread)
        verify(spyContext, timeout(5000)).createContextAsUser(any(), anyInt())
        // Verify classifyText is called (on background thread)
        verify(mockTextClassifier, timeout(5000)).classifyText(any())
    }

    @Test
    fun testClearTextSelection_clearsAssistItem() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        `when`(mockClassificationManager.textClassifier).thenReturn(mockTextClassifier)

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())
        doReturn(spyContext).`when`(spyContext).createConfigurationContext(any())

        val mockSurfaceControlViewHost = mock(SurfaceControlViewHost::class.java)
        val mockSurfacePackage = mock(SurfaceControlViewHost.SurfacePackage::class.java)
        `when`(mockSurfaceControlViewHost.surfacePackage).thenReturn(mockSurfacePackage)

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo = createShowInfo(spyContext).apply { menuItems = listOf(menuItem) }

        val testCallback = TestCallback()
        val mockPasteCallback = mock(OnPasteActionCallback::class.java)
        val mockInflater = SelectionToolbarActionInflaterImpl()

        val toolbar =
            RemoteSelectionToolbar(
                1000,
                spyContext,
                showInfo,
                testCallback,
                mockPasteCallback,
                mockInflater,
            )
        toolbar.surfaceControlViewHost = mockSurfaceControlViewHost

        toolbar.show(showInfo)

        assertThat(testCallback.shownWidgetInfo).isNotNull()
        val initialHeight = testCallback.shownWidgetInfo!!.contentRect.height()

        val action =
            android.app.RemoteAction(
                android.graphics.drawable.Icon.createWithResource(
                    mContext,
                    android.R.drawable.btn_star,
                ),
                "Action Title",
                "Action Description",
                mock(android.app.PendingIntent::class.java),
            )
        val classification =
            android.view.textclassifier.TextClassification.Builder().addAction(action).build()
        `when`(mockTextClassifier.classifyText(any())).thenReturn(classification)

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        val testableLooper = TestableLooper.get(this)
        // Wait for onUpdated to be called
        waitForLooper(testableLooper) { testCallback.updatedCalls.size == 1 }

        val heightWithAssist = testCallback.updatedWidgetInfo!!.contentRect.height()
        assertThat(heightWithAssist).isGreaterThan(initialHeight)

        toolbar.clearTextSelection()

        // Wait for onUpdated to be called again
        waitForLooper(testableLooper) { testCallback.updatedCalls.size == 2 }

        val heightAfterClear = testCallback.updatedWidgetInfo!!.contentRect.height()
        assertThat(heightAfterClear).isEqualTo(initialHeight)
    }

    @Test
    fun testDelegatesToActionInflater() {
        val spyContext = spy(mContext)
        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo = createShowInfo(spyContext).apply { menuItems = listOf(menuItem) }

        val testCallback = TestCallback()
        val mockPasteCallback = mock(OnPasteActionCallback::class.java)

        val fakeInflater = FakeSelectionToolbarActionInflater(mContext)

        val mockSurfaceControlViewHost = mock(SurfaceControlViewHost::class.java)
        val mockSurfacePackage = mock(SurfaceControlViewHost.SurfacePackage::class.java)
        `when`(mockSurfaceControlViewHost.surfacePackage).thenReturn(mockSurfacePackage)

        val toolbar =
            RemoteSelectionToolbar(
                1000,
                spyContext,
                showInfo,
                testCallback,
                mockPasteCallback,
                fakeInflater,
            )
        toolbar.surfaceControlViewHost = mockSurfaceControlViewHost

        toolbar.show(showInfo)

        // Verify methods were called
        assertThat(fakeInflater.createMenuItemButtonCalled).isTrue()
    }

    private class FakeSelectionToolbarActionInflater(private val context: Context) :
        SelectionToolbarActionInflater {
        var createMenuItemButtonCalled = false
        var updateMenuItemButtonCalled = false

        override fun createMenuItemButton(
            context: Context,
            menuItem: ToolbarMenuItem?,
            iconTextSpacing: Int,
            showIcon: Boolean,
        ): View {
            createMenuItemButtonCalled = true
            return View(context)
        }

        override fun updateMenuItemButton(
            menuItemButton: View,
            menuItem: ToolbarMenuItem,
            iconTextSpacing: Int,
            showIcon: Boolean,
        ) {
            updateMenuItemButtonCalled = true
        }
    }

    private class TestCallback : SelectionToolbarRenderCallback {
        var shownWidgetInfo: WidgetInfo? = null
        var updatedWidgetInfo: WidgetInfo? = null
        val updatedCalls = mutableListOf<WidgetInfo>()

        override fun onShown(widgetInfo: WidgetInfo) {
            shownWidgetInfo = widgetInfo
        }

        override fun onInvisible() {}

        override fun onUpdated(info: WidgetInfo) {
            updatedWidgetInfo = info
            updatedCalls.add(info)
        }

        override fun onMenuItemClicked(itemIndex: Int) {}
    }

    private fun waitForLooper(testableLooper: TestableLooper, condition: () -> Boolean) {
        val startTime = System.currentTimeMillis()
        while (!condition() && System.currentTimeMillis() - startTime < 5000) {
            testableLooper.processAllMessages()
            Thread.sleep(10)
        }
    }
}
