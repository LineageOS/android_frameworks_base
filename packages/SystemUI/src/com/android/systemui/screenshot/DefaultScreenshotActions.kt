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

package com.android.systemui.screenshot

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.appcompat.content.res.AppCompatResources
import com.android.internal.logging.UiEventLogger
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.log.DebugLogger.debugLog
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.smallscreen.ui.PostRecordSnackbarDialogs
import com.android.systemui.screencapture.ui.ConfirmDeletionDialogsFactory
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_COPY_TAPPED
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_EDIT_TAPPED
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_OPEN_TAPPED
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_PREVIEW_TAPPED
import com.android.systemui.screenshot.ScreenshotEvent.SCREENSHOT_SHARE_TAPPED
import com.android.systemui.screenshot.ui.viewmodel.ActionButton
import com.android.systemui.screenshot.ui.viewmodel.ActionButtonAppearance
import com.android.systemui.screenshot.ui.viewmodel.PreviewAction
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class DefaultScreenshotActions
@AssistedInject
constructor(
    private val context: Context,
    private val packageManager: PackageManager,
    private val uiEventLogger: UiEventLogger,
    private val actionIntentCreator: ActionIntentCreator,
    private val confirmDeletionDialogsFactory: ConfirmDeletionDialogsFactory,
    private val postRecordSnackbarDialogs: PostRecordSnackbarDialogs,
    private val displayRepository: DisplayRepository,
    @Assisted val actionExecutor: ActionExecutor,
    @Assisted val request: ScreenshotData,
    @Assisted val defer: (suspend (ScreenshotSavedResult) -> Unit) -> Unit,
) {

    var webUri: Uri? = null

    private val copyAppearance =
        resolveIds(R.drawable.ic_content_copy, null, R.string.screenshot_copy_description)
    private val deleteAppearance =
        resolveIds(R.drawable.ic_screenshot_delete, null, R.string.screenshot_delete_description)
    private val editAppearance =
        resolveIds(R.drawable.ic_screenshot_edit, null, R.string.screenshot_edit_description)
    private val openAppearance =
        resolveIds(
            R.drawable.ic_screen_capture_folder,
            null,
            R.string.screenshot_open_in_folder_description,
        )
    private val shareAppearance =
        resolveIds(R.drawable.ic_screenshot_share, null, R.string.screenshot_share_description)

    private val previewDescription =
        context.resources.getString(R.string.screenshot_edit_description)

    fun previewAction() =
        PreviewAction(previewDescription) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Preview tapped" }
            uiEventLogger.log(SCREENSHOT_PREVIEW_TAPPED, 0, request.packageNameString)
            defer { result ->
                actionExecutor.startSharedTransition(
                    actionIntentCreator.createEdit(result.uri),
                    result.user,
                )
            }
        }

    fun copyButton() =
        ActionButton(copyAppearance) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Copy tapped" }
            uiEventLogger.log(SCREENSHOT_COPY_TAPPED, 0, request.packageNameString)
            defer { result -> actionExecutor.copyScreenshotToClipboard(result.uri) }
        }

    fun deleteButton(applicationScope: CoroutineScope) =
        ActionButton(deleteAppearance) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Delete tapped" }
            uiEventLogger.log(ScreenshotEvent.SCREENSHOT_DELETE_TAPPED)
            defer { result ->
                actionExecutor.viewProxy.requestDismissal(null)
                launchPostScreenshotDeleteFlow(applicationScope, uri = result.uri)
            }
        }

    fun editButton() =
        ActionButton(editAppearance) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Edit tapped" }
            uiEventLogger.log(SCREENSHOT_EDIT_TAPPED, 0, request.packageNameString)
            defer { result ->
                actionExecutor.startSharedTransition(
                    actionIntentCreator.createEdit(result.uri),
                    result.user,
                )
            }
        }

    fun openButton() =
        ActionButton(openAppearance) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Open tapped" }
            uiEventLogger.log(SCREENSHOT_OPEN_TAPPED, 0, request.packageNameString)
            defer { result ->
                val intent = actionIntentCreator.createOpenInFiles(result.uri)
                if (intent != null) {
                    actionExecutor.startSharedTransition(intent, result.user)
                } else {
                    Log.e(TAG, "Failed to create Intent for mediaStoreUri: ${result.uri} ")
                }
            }
        }

    fun shareButton() =
        ActionButton(shareAppearance) {
            debugLog(LogConfig.DEBUG_ACTIONS) { "Share tapped" }
            uiEventLogger.log(SCREENSHOT_SHARE_TAPPED, 0, request.packageNameString)
            defer { result ->
                val uri = webUri
                val shareIntent =
                    if (uri != null) {
                        actionIntentCreator.createShareWithText(
                            result.uri,
                            extraText = uri.toString(),
                        )
                    } else {
                        actionIntentCreator.createShareWithSubject(result.uri, result.subject)
                    }
                actionExecutor.startSharedTransition(shareIntent, result.user)
            }
        }

    fun hasImageViewer(): Boolean {
        val filesIntent = Intent(Intent.ACTION_VIEW)
        filesIntent.setType(DocumentsContract.Document.MIME_TYPE_DIR)
        filesIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        filesIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        filesIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val result = packageManager.resolveActivity(filesIntent, 0) != null

        return result
    }

    private fun launchPostScreenshotDeleteFlow(applicationScope: CoroutineScope, uri: Uri) {
        applicationScope.launch {
            val display = displayRepository.getDisplay(request.displayId)
            val confirmed =
                confirmDeletionDialogsFactory.confirmScreenshotDelete(
                    context = context.applicationContext,
                    display = display,
                )
            if (confirmed) {
                postRecordSnackbarDialogs.showScreenshotDeleted(uri, display)
            }
        }
    }

    fun resolveIds(iconId: Int?, labelId: Int?, descriptionId: Int): ActionButtonAppearance {
        return ActionButtonAppearance(
            iconId?.let { AppCompatResources.getDrawable(context, it) },
            labelId?.let { context.resources.getString(it) },
            context.resources.getString(descriptionId),
        )
    }

    @AssistedFactory
    interface Factory {
        fun create(
            actionExecutor: ActionExecutor,
            request: ScreenshotData,
            defer: (suspend (ScreenshotSavedResult) -> Unit) -> Unit,
        ): DefaultScreenshotActions
    }

    companion object {
        private const val TAG = "DefaultScreenshotActions"
    }
}
