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
import android.view.ViewTreeObserver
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
        `when`(
                mockClassificationManager.createTextClassificationSession(
                    any(android.view.textclassifier.TextClassificationContext::class.java)
                )
            )
            .thenReturn(mockTextClassifier)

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
        val requestCaptor =
            org.mockito.ArgumentCaptor.forClass(
                android.view.textclassifier.TextClassification.Request::class.java
            )
        verify(mockTextClassifier).classifyText(requestCaptor.capture())
        assertThat(
                requestCaptor.value.extras.getLong(
                    android.view.textclassifier.TextClassifier.EXTRA_CLASSIFICATION_TIMEOUT_MS,
                    -1L,
                )
            )
            .isEqualTo(android.view.textclassifier.TextClassifier.TIMEOUT_NO_TIMEOUT)
    }

    @Test
    fun testSelectionTextClassifier_createsAndReusesSession() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        `when`(
                mockClassificationManager.createTextClassificationSession(
                    any(android.view.textclassifier.TextClassificationContext::class.java)
                )
            )
            .thenReturn(mockTextClassifier)
        `when`(mockTextClassifier.isDestroyed).thenReturn(false)

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())

        val classification = android.view.textclassifier.TextClassification.Builder().build()
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(classification)

        val testableLooper = TestableLooper.get(this)
        val handler = Handler(testableLooper.looper)

        val classifier = SelectionTextClassifier(spyContext, 1000, handler) {}

        // Act - Call classify twice
        classifier.classify("first test", 0, 5, LocaleList.getDefault())
        waitForLooper(testableLooper) { false } // process queue
        classifier.classify("second test", 0, 6, LocaleList.getDefault())
        waitForLooper(testableLooper) { false } // process queue

        // Assert - verify createTextClassificationSession was called exactly once (session is
        // reused)
        verify(mockClassificationManager, times(1))
            .createTextClassificationSession(
                any(android.view.textclassifier.TextClassificationContext::class.java)
            )
        verify(mockTextClassifier, times(2))
            .classifyText(any(android.view.textclassifier.TextClassification.Request::class.java))

        // Act - destroy
        classifier.destroy()

        // Assert - verify session.destroy() was called
        verify(mockTextClassifier).destroy()
    }

    @Test
    fun testSelectionTextClassifier_usesHostUidPackageName() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        val captor =
            org.mockito.ArgumentCaptor.forClass(
                android.view.textclassifier.TextClassificationContext::class.java
            )
        `when`(mockClassificationManager.createTextClassificationSession(captor.capture()))
            .thenReturn(mockTextClassifier)

        val mockPackageManager = mock(android.content.pm.PackageManager::class.java)
        `when`(mockPackageManager.getNameForUid(1000)).thenReturn("com.host.package")

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)
        `when`(mockUserContext.packageManager).thenReturn(mockPackageManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())

        val testableLooper = TestableLooper.get(this)
        val handler = Handler(testableLooper.looper)

        val classifier = SelectionTextClassifier(spyContext, 1000, handler) {}

        classifier.classify("test", 0, 4, LocaleList.getDefault())
        waitForLooper(testableLooper) { false }

        assertThat(captor.value.packageName).isEqualTo("com.host.package")
    }

    @Test
    fun testSelectionTextClassifier_fallbackToEmptyPackageName() {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        val captor =
            org.mockito.ArgumentCaptor.forClass(
                android.view.textclassifier.TextClassificationContext::class.java
            )
        `when`(mockClassificationManager.createTextClassificationSession(captor.capture()))
            .thenReturn(mockTextClassifier)

        val mockPackageManager = mock(android.content.pm.PackageManager::class.java)
        `when`(mockPackageManager.getNameForUid(1000)).thenReturn(null)

        val mockUserContext = mock(Context::class.java)
        `when`(
                mockUserContext.getSystemService(
                    android.view.textclassifier.TextClassificationManager::class.java
                )
            )
            .thenReturn(mockClassificationManager)
        `when`(mockUserContext.packageManager).thenReturn(mockPackageManager)

        val spyContext = spy(mContext)
        doReturn(mockUserContext).`when`(spyContext).createContextAsUser(any(), anyInt())

        val testableLooper = TestableLooper.get(this)
        val handler = Handler(testableLooper.looper)

        val classifier = SelectionTextClassifier(spyContext, 1000, handler) {}

        classifier.classify("test", 0, 4, LocaleList.getDefault())
        waitForLooper(testableLooper) { false }

        assertThat(captor.value.packageName).isEqualTo("")
    }

    private fun createShowInfo(context: Context): ShowInfo {
        return ShowInfo().apply {
            sequenceNumber = 1
            layoutRequired = true
            menuItems = emptyList()
            contentRect = Rect(0, 0, 100, 50)
            suggestedWidth = 0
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
        `when`(
                mockClassificationManager.createTextClassificationSession(
                    any(android.view.textclassifier.TextClassificationContext::class.java)
                )
            )
            .thenReturn(mockTextClassifier)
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
        `when`(
                mockClassificationManager.createTextClassificationSession(
                    any(android.view.textclassifier.TextClassificationContext::class.java)
                )
            )
            .thenReturn(mockTextClassifier)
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
        val initialTouchableHeight = toolbar.getTouchableRegionHeight()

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

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        val testableLooper = TestableLooper.get(this)
        // Wait for classification to finish and populate assistMenuItem
        waitForLooper(testableLooper) { toolbar.assistMenuItem != null }

        val touchableHeightWithAssist = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightWithAssist).isGreaterThan(initialTouchableHeight)

        toolbar.clearTextSelection()

        // Wait for clearTextSelection to clear assistMenuItem
        waitForLooper(testableLooper) { toolbar.assistMenuItem == null }

        val touchableHeightAfterClear = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightAfterClear).isEqualTo(initialTouchableHeight)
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

    @Test
    fun testShow_thenSelectText_asyncAssistItemAppears() {
        val (toolbar, testCallback, spyContext, mockTextClassifier) =
            createToolbarForClassificationTest()

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo = createShowInfo(spyContext).apply { menuItems = listOf(menuItem) }

        toolbar.show(showInfo)
        assertThat(testCallback.shownWidgetInfo).isNotNull()
        assertThat(toolbar.assistMenuItem).isNull()
        val touchableHeightWithoutAssist = toolbar.getTouchableRegionHeight()

        val action = createRemoteAction("Action Title")
        val classification =
            android.view.textclassifier.TextClassification.Builder().addAction(action).build()
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(classification)

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        val testableLooper = TestableLooper.get(this)
        waitForLooper(testableLooper) { toolbar.assistMenuItem != null }

        assertThat(testCallback.updatedWidgetInfo).isNotNull()
        assertThat(toolbar.assistMenuItem).isNotNull()
        assertThat(toolbar.assistMenuItem!!.title).isEqualTo("Action Title")
        val touchableHeightWithAssist = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightWithAssist).isGreaterThan(touchableHeightWithoutAssist)
    }

    @Test
    fun testSelectText_thenShow_showsWithAssistItem() {
        val (toolbar, testCallback, spyContext, mockTextClassifier) =
            createToolbarForClassificationTest()

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo = createShowInfo(spyContext).apply { menuItems = listOf(menuItem) }

        toolbar.show(showInfo)
        val touchableHeightWithoutAssist = toolbar.getTouchableRegionHeight()

        val action = createRemoteAction("Action Title")
        val classification =
            android.view.textclassifier.TextClassification.Builder().addAction(action).build()
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(classification)

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        val testableLooper = TestableLooper.get(this)
        waitForLooper(testableLooper) { toolbar.assistMenuItem != null }

        assertThat(toolbar.assistMenuItem).isNotNull()
        assertThat(toolbar.assistMenuItem!!.title).isEqualTo("Action Title")
        val touchableHeightWithAssist = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightWithAssist).isGreaterThan(touchableHeightWithoutAssist)

        // Hide and re-show toolbar after classification completed
        toolbar.hide(1000)
        testCallback.shownWidgetInfo = null

        val reshowInfo =
            createShowInfo(spyContext).apply {
                menuItems = listOf(menuItem)
                contentRect = Rect(0, 100, 100, 150)
                layoutRequired = true
            }
        toolbar.show(reshowInfo)

        assertThat(testCallback.shownWidgetInfo).isNotNull()
        assertThat(toolbar.assistMenuItem).isNotNull()
        assertThat(toolbar.assistMenuItem!!.title).isEqualTo("Action Title")
        val touchableHeightAfterReshow = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightAfterReshow).isEqualTo(touchableHeightWithAssist)
    }

    @Test
    fun testSelectText_show_selectText_clearsCachedResult() {
        val (toolbar, testCallback, spyContext, mockTextClassifier) =
            createToolbarForClassificationTest()

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo = createShowInfo(spyContext).apply { menuItems = listOf(menuItem) }

        toolbar.show(showInfo)
        val touchableHeightWithoutAssist = toolbar.getTouchableRegionHeight()

        val action = createRemoteAction("Action Title")
        val classification =
            android.view.textclassifier.TextClassification.Builder().addAction(action).build()
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(classification)

        toolbar.selectText("hello email@google.com", 6, 22, LocaleList.getDefault())

        val testableLooper = TestableLooper.get(this)
        waitForLooper(testableLooper) { toolbar.assistMenuItem != null }

        assertThat(toolbar.assistMenuItem).isNotNull()
        assertThat(toolbar.assistMenuItem!!.title).isEqualTo("Action Title")
        val touchableHeightWithAssist = toolbar.getTouchableRegionHeight()
        assertThat(touchableHeightWithAssist).isGreaterThan(touchableHeightWithoutAssist)

        // Reshow toolbar, confirming cached assist item is present
        toolbar.hide(1000)
        testCallback.shownWidgetInfo = null
        val reshowInfo =
            createShowInfo(spyContext).apply {
                menuItems = listOf(menuItem)
                contentRect = Rect(0, 100, 100, 150)
                layoutRequired = true
            }
        toolbar.show(reshowInfo)
        assertThat(toolbar.assistMenuItem).isNotNull()
        assertThat(toolbar.assistMenuItem!!.title).isEqualTo("Action Title")
        assertThat(toolbar.getTouchableRegionHeight()).isEqualTo(touchableHeightWithAssist)

        // Now call selectText for a new range where classifyText returns empty
        `when`(
                mockTextClassifier.classifyText(
                    any(android.view.textclassifier.TextClassification.Request::class.java)
                )
            )
            .thenReturn(android.view.textclassifier.TextClassification.EMPTY)

        testCallback.updatedCalls.clear()
        toolbar.selectText("hello", 0, 5, LocaleList.getDefault())

        // Verify calling selectText immediately cleared the cached assist item
        assertThat(toolbar.assistMenuItem).isNull()
        assertThat(toolbar.getTouchableRegionHeight()).isEqualTo(touchableHeightWithoutAssist)
    }

    @Test
    fun testInsetsComputer_positionedAboveSelection_touchableRegionMatchesMainPanel() {
        val (toolbar, _, spyContext, _) = createToolbarForClassificationTest()

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo =
            createShowInfo(spyContext).apply {
                menuItems = listOf(menuItem)
                contentRect = Rect(100, 500, 200, 550)
                viewPortOnScreen = Rect(0, 0, 500, 1000)
            }

        toolbar.show(showInfo)

        val insetsInfo = ViewTreeObserver.InternalInsetsInfo()
        toolbar.insetsComputer.onComputeInternalInsets(insetsInfo)

        val marginVertical =
            spyContext.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.floating_toolbar_vertical_margin
            )
        val lineHeight =
            spyContext.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.floating_toolbar_height
            )

        val expectedMainPanelTop = marginVertical + lineHeight + marginVertical
        val touchableBounds = insetsInfo.touchableRegion.bounds
        assertThat(touchableBounds.top).isEqualTo(expectedMainPanelTop)
        assertThat(touchableBounds.bottom).isGreaterThan(expectedMainPanelTop)
    }

    @Test
    fun testInsetsComputer_positionedBelowSelection_touchableRegionMatchesMainPanel() {
        val (toolbar, _, spyContext, _) = createToolbarForClassificationTest()

        val menuItem =
            ToolbarMenuItem().apply {
                itemId = 1
                title = "Item 1"
            }
        val showInfo =
            createShowInfo(spyContext).apply {
                menuItems = listOf(menuItem)
                contentRect = Rect(100, 0, 200, 50)
                viewPortOnScreen = Rect(0, 0, 500, 1000)
            }

        toolbar.show(showInfo)

        val insetsInfo = ViewTreeObserver.InternalInsetsInfo()
        toolbar.insetsComputer.onComputeInternalInsets(insetsInfo)

        val marginVertical =
            spyContext.resources.getDimensionPixelSize(
                com.android.internal.R.dimen.floating_toolbar_vertical_margin
            )

        val touchableBounds = insetsInfo.touchableRegion.bounds
        assertThat(touchableBounds.top).isEqualTo(marginVertical)
        assertThat(touchableBounds.bottom).isGreaterThan(marginVertical)
    }

    private data class ToolbarTestEnvironment(
        val toolbar: RemoteSelectionToolbar,
        val testCallback: TestCallback,
        val spyContext: Context,
        val mockTextClassifier: android.view.textclassifier.TextClassifier,
    )

    private fun createToolbarForClassificationTest(): ToolbarTestEnvironment {
        val mockTextClassifier = mock(android.view.textclassifier.TextClassifier::class.java)
        val mockClassificationManager =
            mock(android.view.textclassifier.TextClassificationManager::class.java)
        `when`(
                mockClassificationManager.createTextClassificationSession(
                    any(android.view.textclassifier.TextClassificationContext::class.java)
                )
            )
            .thenReturn(mockTextClassifier)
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

        val showInfo = createShowInfo(spyContext)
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
        return ToolbarTestEnvironment(toolbar, testCallback, spyContext, mockTextClassifier)
    }

    private fun createRemoteAction(title: String): android.app.RemoteAction {
        return android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(
                mContext,
                android.R.drawable.btn_star,
            ),
            title,
            "Action Description",
            mock(android.app.PendingIntent::class.java),
        )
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
            isPositionedBelowToolbar: Boolean,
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

    private fun RemoteSelectionToolbar.getTouchableRegionHeight(): Int {
        val insetsInfo = ViewTreeObserver.InternalInsetsInfo()
        insetsComputer.onComputeInternalInsets(insetsInfo)
        return insetsInfo.touchableRegion.bounds.height()
    }
}
