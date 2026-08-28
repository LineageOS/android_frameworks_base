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

package com.android.systemui.personalcontext

import android.app.AlertDialog
import android.app.personalcontext.PersonalContextManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.os.ResultReceiver
import android.service.personalcontext.Flags
import android.text.Html
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A dialog activity to handle confirming user feedback requests for Personal Context. */
class RequestFeedbackConfirmationActivity
@Inject
constructor(
    @Background private val bgDispatcher: CoroutineDispatcher = Dispatchers.IO,
    @Main private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Flags.surfaceBasedWorkflows()) {
            Log.w(TAG, "Request denied: surface_based_workflows flag is disabled")
            finish()
            return
        }

        if (launchedFromUid != Process.SYSTEM_UID) {
            Log.w(TAG, "Request denied: calling UID $launchedFromUid is not SYSTEM_UID")
            finish()
            return
        }

        val packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)
        val resultReceiver =
            intent.getParcelableExtra(
                PersonalContextManager.EXTRA_FEEDBACK_RESULT_RECEIVER,
                ResultReceiver::class.java,
            )

        if (packageName.isNullOrEmpty() || resultReceiver == null) {
            Log.w(TAG, "Missing package name or result receiver")
            resultReceiver?.send(RESULT_CANCELED, null)
            finish()
            return
        }

        val pm = packageManager

        val dialogView =
            layoutInflater.inflate(R.layout.request_personal_context_feedback_dialog, null)

        val iconView = dialogView.findViewById<ImageView>(R.id.feedback_dialog_icon)
        val titleView = dialogView.findViewById<TextView>(R.id.feedback_dialog_title)
        val messageView = dialogView.findViewById<TextView>(R.id.feedback_dialog_message)

        val escapedPackageName = Html.escapeHtml(packageName)
        titleView.text =
            Html.fromHtml(
                getString(R.string.personal_context_feedback_title, escapedPackageName),
                0,
            )
        messageView.text =
            Html.fromHtml(
                getString(R.string.personal_context_feedback_message, escapedPackageName),
                0,
            )

        val alertDialog =
            AlertDialog.Builder(this, R.style.Theme_SystemUI_Dialog_Alert_PersonalContextConsent)
                .setView(dialogView)
                .setOnCancelListener {
                    resultReceiver.send(RESULT_CANCELED, null)
                    finish()
                }
                .create()
        alertDialog.window?.setType(WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL)
        dialog = alertDialog

        dialogView.findViewById<Button>(R.id.button_send_feedback).setOnClickListener {
            resultReceiver.send(RESULT_OK, null)
            alertDialog.dismiss()
            finish()
        }

        dialogView.findViewById<Button>(R.id.button_dont_send).setOnClickListener {
            resultReceiver.send(RESULT_CANCELED, null)
            alertDialog.dismiss()
            finish()
        }

        alertDialog.show()

        lifecycleScope.launch(mainDispatcher) {
            val (appLabel, appIcon) =
                withContext(bgDispatcher) {
                    val appInfo =
                        try {
                            pm.getApplicationInfo(packageName, 0)
                        } catch (e: PackageManager.NameNotFoundException) {
                            null
                        }
                    val label = appInfo?.let { pm.getApplicationLabel(it) } ?: packageName
                    val icon =
                        try {
                            pm.getApplicationIcon(packageName)
                        } catch (e: PackageManager.NameNotFoundException) {
                            null
                        }
                    Pair(label, icon)
                }

            val escapedAppLabel = Html.escapeHtml(appLabel.toString())
            titleView.text =
                Html.fromHtml(
                    getString(R.string.personal_context_feedback_title, escapedAppLabel),
                    0,
                )
            messageView.text =
                Html.fromHtml(
                    getString(R.string.personal_context_feedback_message, escapedAppLabel),
                    0,
                )
            if (appIcon != null) {
                iconView.setImageDrawable(appIcon)
            }
        }
    }

    internal var dialog: AlertDialog? = null

    companion object {
        private const val TAG = "RequestFeedbackConfirmationActivity"
    }
}
