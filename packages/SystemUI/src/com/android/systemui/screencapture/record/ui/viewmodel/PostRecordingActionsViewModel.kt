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

package com.android.systemui.screencapture.record.ui.viewmodel

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.Display
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.internal.logging.UiEventLogger
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import com.android.systemui.screencapture.domain.interactor.ScreenCaptureUiInteractor
import com.android.systemui.screencapture.record.domain.interactor.PostRecordingActionsInteractor
import com.android.systemui.screencapture.record.shared.model.ScreenRecordEvent
import com.android.systemui.screenrecord.service.ActivityStartingReceiver
import com.android.systemui.settings.UserTracker
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class PostRecordingActionsViewModel
@AssistedInject
constructor(
    @Assisted private val videoUri: Uri,
    @Assisted private val displayId: Int,
    private val context: Context,
    private val broadcastSender: BroadcastSender,
    private val userTracker: UserTracker,
    private val drawableLoaderViewModel: DrawableLoaderViewModel,
    private val screenCaptureUiInteractor: ScreenCaptureUiInteractor,
    private val uiEventLogger: UiEventLogger,
    private val activityStarter: ActivityStarter,
    postRecordingActionsInteractorFactory: PostRecordingActionsInteractor.Factory,
) : HydratedActivatable(), DrawableLoaderViewModel by drawableLoaderViewModel {

    private val postRecordingActionsInteractor =
        postRecordingActionsInteractorFactory.create(videoUri, userTracker.userHandle)

    private var openInParentIntent: Intent? by mutableStateOf(null)
    private var editIntent: Intent? by mutableStateOf(null)
    private var viewIntent: Intent? by mutableStateOf(null)
    private var shareIntent: Intent? by mutableStateOf(null)

    val canOpenInParent: Boolean by derivedStateOf { openInParentIntent != null }
    val canEdit: Boolean by derivedStateOf { editIntent != null }
    val canShare: Boolean by derivedStateOf { shareIntent != null }

    var isEditAvailable: Boolean by mutableStateOf(false)
        private set

    override suspend fun onActivated() {
        coroutineScope {
            postRecordingActionsInteractor.openInParentIntent
                .onEach { openInParentIntent = it }
                .launchIn(this)
            postRecordingActionsInteractor.shareIntent.onEach { shareIntent = it }.launchIn(this)
            postRecordingActionsInteractor.viewIntent.onEach { viewIntent = it }.launchIn(this)
            postRecordingActionsInteractor.editIntent.onEach { editIntent = it }.launchIn(this)
        }
        isEditAvailable = isIntentAvailable(Intent.ACTION_EDIT, videoUri, "video/mp4")
    }

    private fun isIntentAvailable(action: String, uri: Uri, mimeType: String): Boolean {
        val intent = Intent(action).setDataAndType(uri, mimeType)
        return context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) !=
            null
    }

    fun new() {
        uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_NEW)
        screenCaptureUiInteractor.show(ScreenCaptureUiParameters.Record())
    }

    fun edit() {
        editIntent?.let {
            uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_EDIT)
            startVideoActivity(it)
        }
    }

    fun view() {
        viewIntent?.let {
            uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_PREVIEW)
            startVideoActivity(it)
        }
    }

    fun openInFolder() {
        openInParentIntent?.let {
            uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_OPEN_IN_FOLDER)
            startVideoActivity(it)
        }
    }

    fun share() {
        shareIntent?.let {
            uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_SHARE)
            startVideoActivity(it)
        }
    }

    fun delete() {
        uiEventLogger.log(ScreenRecordEvent.SCREEN_RECORD_POST_RECORDING_DELETE_BUTTON_TAPPED)
    }

    /** Executes a [runnable] after the keyguard is dismissed. */
    fun executeDismissingKeyguard(runnable: Runnable) {
        activityStarter.executeRunnableDismissingKeyguard(
            runnable,
            /* cancelAction= */ null,
            /* dismissShade= */ true,
            /* afterKeyguardGone= */ true,
            /* deferred= */ false,
        )
    }

    private fun startVideoActivity(videoIntent: Intent) {
        executeDismissingKeyguard {
            broadcastSender.sendBroadcastAsUser(
                intent =
                    ActivityStartingReceiver.wrapIntent(
                        context = context,
                        intent = videoIntent,
                        optionsBundle =
                            displayId
                                .takeIf { it != Display.INVALID_DISPLAY }
                                ?.let { validDisplayId ->
                                    ActivityOptions.makeBasic()
                                        .apply { launchDisplayId = validDisplayId }
                                        .toBundle()
                                },
                    ),
                userHandle = userTracker.userHandle,
            )
        }
    }

    @AssistedFactory
    interface Factory {

        fun create(videoUri: Uri, displayId: Int): PostRecordingActionsViewModel
    }
}
