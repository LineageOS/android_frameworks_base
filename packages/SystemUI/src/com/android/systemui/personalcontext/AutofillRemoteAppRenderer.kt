/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.app.assist.ActivityId
import android.service.personalcontext.insight.BundleInsight
import android.util.Log
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import javax.inject.Inject

/** Renderer for performing autofill remote app operations via BundleInsights. */
class AutofillRemoteAppRenderer @Inject constructor(private val autofillManager: AutofillManager?) {

    fun onRender(insight: BundleInsight): Boolean {
        if (insight.insightTypeName != TYPE_AUTOFILL_REMOTE_APP) {
            return false
        }

        if (!com.android.systemui.Flags.enableAceAutofillRemoteAppRenderer()) {
            Log.d(TAG, "AutofillRemoteAppRenderer disabled by flag.")
            return true
        }

        val bundle = insight.dataBundle
        val activityId = bundle.getParcelable(EXTRA_ACTIVITY_ID) as? ActivityId
        val autofillId = bundle.getParcelable(EXTRA_AUTOFILL_ID) as? AutofillId
        val token = activityId?.token
        val text = bundle.getString(EXTRA_TEXT_TO_PASTE)

        if (token == null || autofillId == null) {
            Log.w(TAG, "Unable to paste text with token $token, autofillID $autofillId")
            return true
        }

        if (text == null) {
            Log.w(TAG, "Unable to paste. Text to paste is null.")
            return true
        }

        if (autofillManager == null) {
            Log.w(TAG, "Unable to paste. AutofillManager is null.")
            return true
        }

        autofillManager.autofillRemoteApp(autofillId, text, token, activityId.taskId)
        Log.i(TAG, "Performed autofill on remote app.")
        return true
    }

    companion object {
        const val TYPE_AUTOFILL_REMOTE_APP = "AutofillRemoteApp"

        private const val TAG = "AutofillRemoteAppRenderer"
        private const val EXTRA_ACTIVITY_ID = "activity_id"
        private const val EXTRA_AUTOFILL_ID = "autofill_id"
        private const val EXTRA_TEXT_TO_PASTE = "text_to_paste"
    }
}
