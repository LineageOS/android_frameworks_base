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
import android.content.Context
import android.content.pm.PackageManager
import android.os.RemoteException
import android.service.personalcontext.hint.BundleHint
import android.service.personalcontext.insight.BundleInsight
import android.util.Log
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import com.android.internal.app.IVoiceInteractionManagerService
import com.android.systemui.Flags.enableAceAutofillRemoteAppRenderer
import com.android.systemui.res.R
import javax.inject.Inject

/** Renderer for performing autofill remote app operations via BundleInsights. */
class AutofillRemoteAppRenderer
@Inject
constructor(
    private val context: Context,
    private val packageManager: PackageManager,
    private val autofillManager: AutofillManager?,
    private val voiceInteractionService: IVoiceInteractionManagerService?,
) {

    /** Renders the provided [insight] by performing an autofill remote app operation if valid. */
    fun onRender(insight: BundleInsight): Boolean {
        if (insight.insightTypeName != TYPE_AUTOFILL_REMOTE_APP) {
            return false
        }

        if (!enableAceAutofillRemoteAppRenderer()) {
            Log.d(TAG, "AutofillRemoteAppRenderer disabled by flag.")
            return true
        }

        val isVoiceSessionActive =
            try {
                voiceInteractionService?.isSessionRunning ?: false
            } catch (exception: RemoteException) {
                Log.e(TAG, "Failed to query VoiceInteractionManagerService", exception)
                false
            }
        if (!isVoiceSessionActive) {
            Log.w(TAG, "Unable to paste. VoiceInteractionSession is not active.")
            return true
        }

        val allowedPackage = context.getString(R.string.config_autofillRemoteAppOriginPackage)
        val publishedHint =
            insight.originHints.firstOrNull { hint ->
                val bundleHint = hint.contextHint as? BundleHint
                bundleHint?.hintTypeName == HINT_TYPE_AUTOFILL_REMOTE_APP &&
                    hint.originatingPackage == allowedPackage &&
                    packageManager.checkSignatures(hint.originatingPackage, PACKAGE_NAME_ANDROID) ==
                        PackageManager.SIGNATURE_MATCH
            }
        if (publishedHint == null) {
            Log.w(
                TAG,
                "Unable to paste. Valid $HINT_TYPE_AUTOFILL_REMOTE_APP origin hint from $allowedPackage not found.",
            )
            return true
        }

        val bundleHint = publishedHint.contextHint as? BundleHint
        if (bundleHint == null) {
            Log.w(TAG, "Unable to paste. ContextHint is not a BundleHint.")
            return true
        }

        val dataBundle = bundleHint.dataBundle
        val payloadBundle = dataBundle.getBundle(EXTRA_PAYLOAD)
        val text = payloadBundle?.getString(KEY_TEXT)
        val autofillIdentifier = dataBundle.getParcelable(EXTRA_AUTOFILL_ID, AutofillId::class.java)
        val activityIdentifier = dataBundle.getParcelable(EXTRA_ACTIVITY_ID, ActivityId::class.java)
        val activityToken = activityIdentifier?.token

        if (
            text == null ||
                autofillIdentifier == null ||
                activityIdentifier == null ||
                activityToken == null
        ) {
            Log.w(TAG, "Unable to paste. Incomplete payload in origin hint bundle.")
            return true
        }

        if (autofillManager == null) {
            Log.w(TAG, "Unable to paste. AutofillManager is null.")
            return true
        }

        autofillManager.autofillRemoteApp(
            autofillIdentifier,
            text,
            activityToken,
            activityIdentifier.taskId,
        )
        Log.i(TAG, "Performed autofill on remote app.")
        return true
    }

    companion object {
        const val TYPE_AUTOFILL_REMOTE_APP = "AutofillRemoteApp"
        const val HINT_TYPE_AUTOFILL_REMOTE_APP = "AutofillRemoteAppHint"

        private const val PACKAGE_NAME_ANDROID = "android"
        private const val TAG = "AutofillRemoteAppRenderer"
        private const val EXTRA_PAYLOAD = "message_payload"
        private const val EXTRA_AUTOFILL_ID = "autofill_id"
        private const val EXTRA_ACTIVITY_ID = "activity_id"
        private const val KEY_TEXT = "text"
    }
}
