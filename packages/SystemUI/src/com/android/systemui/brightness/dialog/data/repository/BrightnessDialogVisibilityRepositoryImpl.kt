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

package com.android.systemui.brightness.dialog.data.repository

import android.content.Intent
import android.content.Intent.EXTRA_BRIGHTNESS_DIALOG_WINDOW_TOKEN
import android.content.IntentFilter
import android.os.UserHandle
import android.view.WindowManagerPolicyConstants.EXTRA_FROM_BRIGHTNESS_KEY
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogShowRequest
import com.android.systemui.brightness.dialog.shared.model.BrightnessDialogVisibilityModel
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.settings.brightness.BrightnessDialog.ACTION_BRIGHTNESS_DIALOG_SHOWING
import com.android.systemui.settings.brightness.BrightnessDialog.PERMISSION_SELF
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

@SysUISingleton
class BrightnessDialogVisibilityRepositoryImpl
@Inject
constructor(
    private val broadcastDispatcher: BroadcastDispatcher,
    private val broadcastSender: BroadcastSender,
) : BrightnessDialogVisibilityRepository {

    override var visibility: BrightnessDialogVisibilityModel by
        mutableStateOf(BrightnessDialogVisibilityModel.Invisible)
        private set

    override val showDialogExternalRequests: Flow<BrightnessDialogShowRequest> =
        broadcastDispatcher.broadcastFlow(IntentFilter(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG)) {
            intent,
            _ ->
            BrightnessDialogShowRequest(
                triggeredByKeyPress = intent.getBooleanExtra(EXTRA_FROM_BRIGHTNESS_KEY, false),
                triggerWindowToken = intent.extras?.getBinder(EXTRA_BRIGHTNESS_DIALOG_WINDOW_TOKEN),
            )
        }

    override fun hideDialog() {
        visibility = BrightnessDialogVisibilityModel.Invisible
    }

    override fun showDialog(
        triggeredByBrightnessKey: Boolean,
        triggerWindowToken: android.os.IBinder?,
    ) {
        sendBroadcast()
        visibility =
            BrightnessDialogVisibilityModel.Visible(triggeredByBrightnessKey, triggerWindowToken)
    }

    private fun sendBroadcast() {
        broadcastSender.sendBroadcastAsUser(
            Intent(ACTION_BRIGHTNESS_DIALOG_SHOWING),
            UserHandle.SYSTEM,
            PERMISSION_SELF,
        )
    }
}
