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

package com.android.systemui.screencapture.record.domain.interactor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.UserHandle
import android.provider.DocumentsContract
import androidx.media3.common.MimeTypes
import com.android.systemui.activity.data.repository.ActivityIntentRepository
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.largescreen.data.repository.ParentUriRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

class PostRecordingActionsInteractor
@AssistedInject
constructor(
    @Assisted private val videoUri: Uri,
    @Assisted private val userHandle: UserHandle,
    @Application private val context: Context,
    private val activityIntentRepository: ActivityIntentRepository,
    private val parentUriRepository: ParentUriRepository,
    @Background private val backgroundContext: CoroutineContext,
) {

    val viewIntent: Flow<Intent?> = flow {
        emitIfResolved(
            createIntent(action = Intent.ACTION_VIEW, label = null, shouldShowChooser = false)
        )
    }
    val editIntent: Flow<Intent?> = flow {
        emitIfResolved(
            createIntent(
                action = Intent.ACTION_EDIT,
                label = context.getString(R.string.screen_record_edit),
                shouldShowChooser = false,
            )
        )
    }
    val shareIntent: Flow<Intent?> = flow {
        emitIfResolved(
            createIntent(
                action = Intent.ACTION_SEND,
                label = context.getString(R.string.screenrecord_share_label),
                shouldShowChooser = true,
            )
        )
    }
    val openInParentIntent: Flow<Intent?> = flow {
        val parentUri = parentUriRepository.getParentDirectoryUri(videoUri)
        if (parentUri == null) {
            emit(null)
            return@flow
        }
        emitIfResolved(
            createIntent(
                action = Intent.ACTION_VIEW,
                label = null,
                shouldShowChooser = false,
                mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
                uri = parentUri,
            )
        )
    }

    private suspend fun FlowCollector<Intent?>.emitIfResolved(intent: Intent) {
        emit(
            intent.takeIf {
                activityIntentRepository.resolveActivity(it, 0, userHandle.identifier) != null
            }
        )
    }

    private suspend fun createIntent(
        action: String,
        label: String?,
        shouldShowChooser: Boolean,
        uri: Uri = videoUri,
        mimeType: String? = null,
    ): Intent {
        val resolvedMimeType: String =
            mimeType
                ?: withContext(backgroundContext) {
                    context.contentResolver.getType(uri) ?: MimeTypes.BASE_TYPE_VIDEO
                }
        return Intent(action)
            .setDataAndType(uri, resolvedMimeType)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_STREAM, videoUri)
            .let { intent ->
                if (shouldShowChooser) {
                    Intent.createChooser(intent, label)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } else {
                    intent
                }
            }
    }

    @AssistedFactory
    interface Factory {

        fun create(videoUri: Uri, userHandle: UserHandle): PostRecordingActionsInteractor
    }
}
