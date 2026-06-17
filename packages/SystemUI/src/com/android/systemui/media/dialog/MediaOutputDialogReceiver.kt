/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.media.dialog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.os.UserHandle
import android.util.Log
import com.android.settingslib.media.MediaOutputConstants
import com.android.systemui.Flags
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import com.android.systemui.settings.UserTracker
import javax.inject.Inject

private const val TAG = "MediaOutputDlgReceiver"
private val DEBUG = Log.isLoggable(TAG, Log.DEBUG)

/** BroadcastReceiver for handling media output intent */
class MediaOutputDialogReceiver
@Inject
constructor(
    private val context: Context,
    private val mediaOutputDialogManager: MediaOutputDialogManager,
    private val userTracker: UserTracker,
    private val focusedDisplayRepository: FocusedDisplayRepository,
    private val displayRepository: DisplayRepository,
) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val displayContext =
            if (Flags.mediaOutputDialogUseDisplayContext()) {
                getDisplayContext(context, intent)
            } else {
                null
            }
        when (intent.action) {
            MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG -> {
                val packageName = intent.getPackageNameExtra()
                val userHandle = intent.getUserHandleExtra()
                val mediaSessionToken = intent.getMediaSessionTokenExtra()
                launchAppRoutingDialog(displayContext, userHandle, packageName, mediaSessionToken)
            }
            MediaOutputConstants.ACTION_LAUNCH_SYSTEM_MEDIA_OUTPUT_DIALOG -> {
                val userHandle = intent.getUserHandleExtra()
                launchSystemRoutingDialog(displayContext, userHandle)
            }
        }
    }

    private fun launchAppRoutingDialog(
        displayContext: Context?,
        userHandle: UserHandle?,
        packageName: String?,
        mediaSessionToken: MediaSession.Token?,
    ) {
        if (packageName.isNullOrEmpty()) {
            Log.e(TAG, "Can't launch dialog. Package name is empty.")
            return
        }
        // TODO: b/437382985 - require userHandle to be non-null as soon as it's confirmed that
        // there are no calls to ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG outside of the AOSP code.
        val resolvedUserHandle =
            userHandle
                ?: userTracker.userHandle.also {
                    Log.w(TAG, "userHandle is null, using fallback from userTracker: $it")
                }
        mediaOutputDialogManager.createAndShow(
            userHandle = resolvedUserHandle,
            packageName,
            aboveStatusBar = false,
            dialogContext = displayContext,
            useSystemColors = true,
            token = mediaSessionToken,
        )
    }

    private fun launchSystemRoutingDialog(displayContext: Context?, userHandle: UserHandle?) {
        if (userHandle == null) {
            Log.e(TAG, "Can't launch dialog. UserHandle is empty.")
            return
        }
        mediaOutputDialogManager.createAndShowForSystemRouting(userHandle, displayContext)
    }

    private fun getDisplayContext(context: Context, intent: Intent): Context {
        val displayId = focusedDisplayRepository.focusedDisplayId.value
        val display = displayRepository.getDisplay(displayId)
        return if (display != null) {
            context.createDisplayContext(display)
        } else {
            Log.e(TAG, "There is no display with id $displayId, using default context.")
            context
        }
    }

    fun Intent.getPackageNameExtra(): String? =
        getStringExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME)

    fun Intent.getUserHandleExtra(): UserHandle? =
        getParcelableExtra(MediaOutputConstants.EXTRA_USER_HANDLE, UserHandle::class.java)

    fun Intent.getMediaSessionTokenExtra(): MediaSession.Token? =
        getParcelableExtra(
            MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN,
            MediaSession.Token::class.java,
        )
}
