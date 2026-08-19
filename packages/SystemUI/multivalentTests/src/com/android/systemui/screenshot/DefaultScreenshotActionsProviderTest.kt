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

package com.android.systemui.screenshot

import android.app.assist.AssistContent
import android.content.Intent
import android.content.packageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.internal.logging.InstanceId
import com.android.internal.logging.uiEventLoggerFake
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.data.repository.display
import com.android.systemui.display.data.repository.displayRepository
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.screencapture.data.repository.fakeScreenCaptureDeviceStateRepository
import com.android.systemui.screencapture.record.smallscreen.ui.PostRecordSnackbarDialogs
import com.android.systemui.screencapture.ui.ConfirmDeletionDialogsFactory
import com.android.systemui.screenshot.ui.viewmodel.ActionButton
import com.android.systemui.screenshot.ui.viewmodel.PreviewAction
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.util.UUID
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
class DefaultScreenshotActionsProviderTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val actionExecutor = mock<ActionExecutor>()
    private val actionsCallback = mock<ScreenshotActionsController.ActionsCallback>()
    private val viewProxy = mock<ScreenshotShelfViewProxy>()
    private val sessionId = InstanceId.fakeInstanceId(19)

    private val request =
        ScreenshotData.forTesting(userHandle = UserHandle.OWNER, sessionId = sessionId)
    private val validResult =
        ScreenshotSavedResult(Uri.parse("test://uri"), Process.myUserHandle(), 0)

    private lateinit var actionsProvider: ScreenshotActionsProvider

    @Before
    fun setUp() {
        kosmos.uiEventLoggerFake.logs.clear()
        // Default to small screen.
        kosmos.fakeScreenCaptureDeviceStateRepository.setLargeScreen(false)
        whenever(actionExecutor.viewProxy) doReturn viewProxy
    }

    @Test
    fun previewActionAccessed_beforeScreenshotCompleted_doesNothing() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val previewActionCaptor = argumentCaptor<PreviewAction>()
            verify(actionsCallback).providePreviewAction(previewActionCaptor.capture())
            previewActionCaptor.firstValue.onClick.invoke()
            verifyNoMoreInteractions(actionExecutor)
        }
    }

    @Test
    fun actionButtonsAccessed_beforeScreenshotCompleted_doesNothing() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(2)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.allValues.forEach { it.onClick.invoke() }

            verifyNoMoreInteractions(actionExecutor)
        }
    }

    @Test
    fun actionLog_includesSessionId() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(2)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.firstValue.onClick.invoke()

            assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(sessionId)
        }
    }

    @Test
    fun previewActionLog_includesSessionId() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val previewActionCaptor = argumentCaptor<PreviewAction>()
            verify(actionsCallback).providePreviewAction(previewActionCaptor.capture())
            actionsProvider.setCompletedScreenshot(validResult)
            previewActionCaptor.firstValue.onClick.invoke()

            assertThat(uiEventLoggerFake.eventId(0))
                .isEqualTo(ScreenshotEvent.SCREENSHOT_PREVIEW_TAPPED.id)
            assertThat(uiEventLoggerFake.get(0).instanceId).isEqualTo(sessionId)
        }
    }

    @Test
    fun actionAccessed_withResult_launchesIntent() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(2)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.firstValue.onClick.invoke()

            assertThat(uiEventLoggerFake.eventId(0))
                .isEqualTo(ScreenshotEvent.SCREENSHOT_SHARE_TAPPED.id)
            val intentCaptor = argumentCaptor<Intent>()
            verify(actionExecutor)
                .startSharedTransition(intentCaptor.capture(), eq(Process.myUserHandle()))
            assertThat(intentCaptor.firstValue.action).isEqualTo(Intent.ACTION_CHOOSER)
        }
    }

    @Test
    fun shareAction_includesAssistContentUri() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)

            val resolveInfo = mock<ResolveInfo>()
            whenever(
                packageManager.resolveActivity(
                    argThat { intent ->
                        intent.action == Intent.ACTION_VIEW &&
                            intent.type == DocumentsContract.Document.MIME_TYPE_DIR
                    },
                    anyInt(),
                )
            ) doReturn resolveInfo

            actionsProvider = createActionsProvider()
            actionsProvider.setCompletedScreenshot(validResult)

            val uri = Uri.parse("http://www.android.com")
            val assistContent = mock<AssistContent>() { on { webUri } doReturn uri }

            actionsProvider.onAssistContent(assistContent)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(4)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.firstValue.onClick.invoke()

            val intentCaptor = argumentCaptor<Intent>()
            verify(actionExecutor)
                .startSharedTransition(intentCaptor.capture(), eq(Process.myUserHandle()))
            val innerIntent =
                intentCaptor.lastValue.extras?.getParcelable(
                    Intent.EXTRA_INTENT,
                    Intent::class.java,
                )
            assertThat(innerIntent?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo(uri.toString())
        }
    }

    @Test
    fun openInFilesAction_launchesIntent() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)

            val resolveInfo = mock<ResolveInfo>()
            whenever(
                packageManager.resolveActivity(
                    argThat { intent ->
                        intent.action == Intent.ACTION_VIEW &&
                            intent.type == DocumentsContract.Document.MIME_TYPE_DIR
                    },
                    anyInt(),
                )
            ) doReturn resolveInfo

            actionsProvider = createActionsProvider()
            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            // Share, Copy, Open, Delete
            verify(actionsCallback, times(4)).provideActionButton(actionButtonCaptor.capture())
            // Third button is Open
            actionButtonCaptor.thirdValue.onClick.invoke()

            assertThat(uiEventLoggerFake.eventId(0))
                .isEqualTo(ScreenshotEvent.SCREENSHOT_OPEN_TAPPED.id)
            val intentCaptor = argumentCaptor<Intent>()
            verify(actionExecutor)
                .startSharedTransition(intentCaptor.capture(), eq(Process.myUserHandle()))
            assertThat(intentCaptor.firstValue.action).isEqualTo(Intent.ACTION_VIEW)
        }
    }

    @Test
    fun actionAccessed_whilePending_launchesMostRecentAction() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val previewActionCaptor = argumentCaptor<PreviewAction>()
            verify(actionsCallback).providePreviewAction(previewActionCaptor.capture())
            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(2)).provideActionButton(actionButtonCaptor.capture())

            actionButtonCaptor.firstValue.onClick.invoke()
            previewActionCaptor.firstValue.onClick.invoke()
            actionButtonCaptor.secondValue.onClick.invoke()
            actionsProvider.setCompletedScreenshot(validResult)

            assertThat(uiEventLoggerFake.eventId(2))
                .isEqualTo(ScreenshotEvent.SCREENSHOT_EDIT_TAPPED.id)
            val intentCaptor = argumentCaptor<Intent>()
            verify(actionExecutor)
                .startSharedTransition(intentCaptor.capture(), eq(Process.myUserHandle()))
            assertThat(intentCaptor.firstValue.action).isEqualTo(Intent.ACTION_EDIT)
        }
    }

    @Test
    fun scrollChipClicked_callsOnClick() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val onScrollClick = mock<ScrollClickCallback>()
            actionsProvider.onScrollChipReady(onScrollClick)
            actionsProvider.setCompletedScreenshot(validResult)
            val actionButtonCaptor = argumentCaptor<ActionButton>()
            // share, edit, scroll
            verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.thirdValue.onClick.invoke()

            verify(onScrollClick).invoke(validResult.uri)
        }
    }

    @Test
    fun scrollChipClicked_afterInvalidate_doesNothing() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val onScrollClick = mock<ScrollClickCallback>()
            actionsProvider.onScrollChipReady(onScrollClick)
            val actionButtonCaptor = argumentCaptor<ActionButton>()
            actionsProvider.onScrollChipInvalidated()
            // share, edit, scroll
            verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.thirdValue.onClick.invoke()

            verify(onScrollClick, never()).invoke(any())
        }
    }

    @Test
    fun scrollChipClicked_afterUpdate_runsNewAction() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val onScrollClick = mock<ScrollClickCallback>()
            val onScrollClick2 = mock<ScrollClickCallback>()

            actionsProvider.onScrollChipReady(onScrollClick)
            actionsProvider.onScrollChipInvalidated()
            actionsProvider.onScrollChipReady(onScrollClick2)
            actionsProvider.setCompletedScreenshot(validResult)
            val actionButtonCaptor = argumentCaptor<ActionButton>()
            // share, edit, scroll
            verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())
            actionButtonCaptor.thirdValue.onClick.invoke()

            verify(onScrollClick2).invoke(validResult.uri)
            verify(onScrollClick, never()).invoke(any())
        }
    }

    @Test
    fun scrollChipRemoved_beforeAdding_doesNothing() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            actionsProvider.onScrollChipInvalidated(true)
            verify(actionsCallback, never()).updateActionButtonVisibility(anyInt(), eq(false))
        }
    }

    @Test
    fun scrollChipRemoved_afterAdding_removesScrollChip() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            actionsProvider.onScrollChipReady(mock<ScrollClickCallback>())
            actionsProvider.onScrollChipInvalidated(true)
            verify(actionsCallback).updateActionButtonVisibility(anyInt(), eq(false))
        }
    }

    @Test
    fun editAction_whenFeatureFlagEnabled_andSmallScreen_includesButton() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())

            val buttonDescriptions = actionButtonCaptor.allValues.map { it.appearance.description }
            assertThat(buttonDescriptions)
                .contains(context.getString(R.string.screenshot_edit_description))
        }
    }

    @Test
    fun editAction_whenFeatureFlagEnabled_andLargeScreen_doesNotIncludeButton() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())

            val buttonDescriptions = actionButtonCaptor.allValues.map { it.appearance.description }
            assertThat(buttonDescriptions)
                .doesNotContain(context.getString(R.string.screenshot_edit_description))
        }
    }

    @Test
    fun copyToClipboardAction_whenFeatureFlagEnabled_andNotLargeScreen_doesNotIncludeButton() {
        kosmos.runTest {
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())

            val buttonDescriptions = actionButtonCaptor.allValues.map { it.appearance.description }
            assertThat(buttonDescriptions)
                .doesNotContain(context.getString(R.string.screenshot_copy_description))
        }
    }

    @Test
    fun copyToClipboardAction_whenFeatureFlagEnabled_andIsLargeScreen_includesButton() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())

            val buttonDescriptions = actionButtonCaptor.allValues.map { it.appearance.description }
            assertThat(buttonDescriptions)
                .contains(context.getString(R.string.screenshot_copy_description))
        }
    }

    @Test
    fun copyToClipboardAction_copiesToClipboard() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
            actionsProvider = createActionsProvider()
            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            // share, copy, delete
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())
            val copyAction = actionButtonCaptor.allValues[1]
            copyAction.onClick.invoke()

            val uriCaptor = argumentCaptor<Uri>()
            verify(actionExecutor).copyScreenshotToClipboard(uriCaptor.capture())
            assertThat(uriCaptor.firstValue).isEqualTo(validResult.uri)
        }
    }

    @Test
    fun deleteAction_whenFeatureFlagEnabled_andIsLargeScreen_logsDeleteTappedUiEvent() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
            actionsProvider = createActionsProvider()
            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())

            // Delete is the last button.
            withContext(Dispatchers.Main) { actionButtonCaptor.lastValue.onClick.invoke() }

            assertThat(uiEventLoggerFake.eventId(0))
                .isEqualTo(ScreenshotEvent.SCREENSHOT_DELETE_TAPPED.id)
            verify(viewProxy).requestDismissal(null)
        }
    }

    @Test
    fun deleteAction_whenFeatureFlagEnabled_andIsLargeScreen_includesButton() {
        kosmos.runTest {
            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)
            actionsProvider = createActionsProvider()

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, atLeastOnce()).provideActionButton(actionButtonCaptor.capture())

            val buttonDescriptions = actionButtonCaptor.allValues.map { it.appearance.description }
            assertThat(buttonDescriptions)
                .contains(context.getString(R.string.screenshot_delete_description))
        }
    }

    @Test
    fun deleteAction_showsDialogOnCorrectDisplay_andShowsSnackbarOnCorrectDisplay() =
        kosmos.runTest {
            val targetDisplayId = 2
            val targetDisplay = display(id = targetDisplayId)
            kosmos.displayRepository.addDisplays(targetDisplay)

            val mockDeletionDialogFactory =
                mock<ConfirmDeletionDialogsFactory> {
                    onBlocking { confirmScreenshotDelete(any(), eq(targetDisplay)) } doReturn true
                }
            val mockSnackbarDialogs = mock<PostRecordSnackbarDialogs>()

            kosmos.set("confirmDeletionDialogsFactory", mockDeletionDialogFactory)
            kosmos.set("postRecordSnackbarDialogs", mockSnackbarDialogs)

            fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)

            val requestWithDisplay = request.copy(displayId = targetDisplayId)
            actionsProvider =
                kosmos.screenshotActionsProviderFactory.create(
                    UUID.randomUUID(),
                    requestWithDisplay,
                    actionExecutor,
                    actionsCallback,
                )
            actionsProvider.setCompletedScreenshot(validResult)

            val actionButtonCaptor = argumentCaptor<ActionButton>()
            verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())

            withContext(Dispatchers.Main) { actionButtonCaptor.lastValue.onClick.invoke() }
            runCurrent()

            verify(mockDeletionDialogFactory).confirmScreenshotDelete(any(), eq(targetDisplay))
            verify(mockSnackbarDialogs)
                .showScreenshotDeleted(eq(validResult.uri), eq(targetDisplay))
        }

    @Test
    fun deleteAction_dialogCancelled_doesNotShowSnackbar() = kosmos.runTest {
        val targetDisplayId = 2
        val targetDisplay = display(id = targetDisplayId)
        kosmos.displayRepository.addDisplays(targetDisplay)

        val mockDeletionDialogFactory =
            mock<ConfirmDeletionDialogsFactory> {
                onBlocking { confirmScreenshotDelete(any(), eq(targetDisplay)) } doReturn false
            }
        val mockSnackbarDialogs = mock<PostRecordSnackbarDialogs>()

        kosmos.set("confirmDeletionDialogsFactory", mockDeletionDialogFactory)
        kosmos.set("postRecordSnackbarDialogs", mockSnackbarDialogs)

        fakeScreenCaptureDeviceStateRepository.setLargeScreen(true)

        val requestWithDisplay = request.copy(displayId = targetDisplayId)
        actionsProvider =
            kosmos.screenshotActionsProviderFactory.create(
                UUID.randomUUID(),
                requestWithDisplay,
                actionExecutor,
                actionsCallback,
            )
        actionsProvider.setCompletedScreenshot(validResult)

        val actionButtonCaptor = argumentCaptor<ActionButton>()
        verify(actionsCallback, times(3)).provideActionButton(actionButtonCaptor.capture())

        withContext(Dispatchers.Main) { actionButtonCaptor.lastValue.onClick.invoke() }
        runCurrent()

        verify(mockDeletionDialogFactory).confirmScreenshotDelete(any(), eq(targetDisplay))
        verify(mockSnackbarDialogs, never()).showScreenshotDeleted(any(), any())
    }

    private fun createActionsProvider(): ScreenshotActionsProvider {
        return kosmos.screenshotActionsProviderFactory.create(
            UUID.randomUUID(),
            request,
            actionExecutor,
            actionsCallback,
        )
    }
}
