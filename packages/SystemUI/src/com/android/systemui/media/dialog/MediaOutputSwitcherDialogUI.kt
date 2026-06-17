/*
 * Copyright (C) 2023 The Android Open Source Project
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

import android.annotation.MainThread
import android.content.Context
import android.media.session.MediaSession
import android.os.UserHandle
import android.text.TextUtils
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.CommandQueue
import javax.inject.Inject

/** Controls display of media output switcher. */
@SysUISingleton
class MediaOutputSwitcherDialogUI
@Inject
constructor(
    private val mCommandQueue: CommandQueue,
    private val mMediaOutputDialogManager: MediaOutputDialogManager,
    private val focusedDisplayContext: FocusedDisplayContext,
) : CoreStartable, CommandQueue.Callbacks {

    override fun start() {
        mCommandQueue.addCallback(this)
    }

    @MainThread
    override fun showMediaOutputSwitcher(
        packageName: String,
        userHandle: UserHandle,
        sessionToken: MediaSession.Token?,
    ) {
        if (!TextUtils.isEmpty(packageName)) {
            val displayContext =
                if (Flags.mediaOutputDialogUseDisplayContext()) {
                    focusedDisplayContext.getDisplayContext()
                } else {
                    null
                }

            mMediaOutputDialogManager.createAndShow(
                userHandle,
                packageName,
                aboveStatusBar = false,
                dialogContext = displayContext,
                view = null,
                token = sessionToken,
            )
        } else {
            Log.e(TAG, "Unable to launch media output dialog. Package name is empty.")
        }
    }

    companion object {
        private const val TAG = "MediaOutputSwitcherDialogUI"
    }
}
