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

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.service.personalcontext.PersonalContextManager
import android.text.Html
import android.util.Log
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import com.android.systemui.res.R

/** A dialog activity to handle enabling Personal Context Understander request. */
class RequestEnablePersonalContextUnderstanderActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!android.service.personalcontext.Flags.allowUnderstanderRegistration()) {
            Log.w(TAG, "Request denied: allow_understander_registration flag is disabled")
            finish()
            return
        }

        if (launchedFromUid != Process.SYSTEM_UID) {
            Log.w(TAG, "Request denied: calling UID $launchedFromUid is not SYSTEM_UID")
            finish()
            return
        }

        val componentName =
            intent.getParcelableExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT,
                ComponentName::class.java,
            )
        val understanderType =
            intent.getIntExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE,
                PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN,
            )

        if (componentName == null) {
            Log.e(TAG, "componentName is null")
            finish()
            return
        }

        if (understanderType == PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN) {
            Log.e(TAG, "understanderType is not specified or unknown")
            finish()
            return
        }

        val targetUser = intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle::class.java)
        if (targetUser == null) {
            Log.e(TAG, "targetUser is null")
            finish()
            return
        }
        val targetContext = if (targetUser != user) createContextAsUser(targetUser, 0) else this
        val personalContextManager =
            targetContext.getSystemService(PersonalContextManager::class.java)
        if (personalContextManager == null) {
            Log.e(TAG, "PersonalContextManager is null")
            finish()
            return
        }

        val packageName = componentName.packageName
        val pm = targetContext.packageManager
        val appLabel =
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0))
            } catch (e: PackageManager.NameNotFoundException) {
                packageName
            }

        val escapedAppLabel = Html.escapeHtml(appLabel.toString())
        val titleText =
            Html.fromHtml(getString(R.string.personal_context_consent_title, escapedAppLabel), 0)
        val messageText =
            Html.fromHtml(getString(R.string.personal_context_consent_message, escapedAppLabel), 0)
        val appIcon =
            try {
                pm.getApplicationIcon(packageName)
            } catch (e: PackageManager.NameNotFoundException) {
                null
            }

        val inflater = layoutInflater
        val dialogView = inflater.inflate(R.layout.request_personal_context_consent_dialog, null)

        val iconView = dialogView.findViewById<ImageView>(R.id.consent_dialog_icon)
        if (appIcon != null) {
            iconView.setImageDrawable(appIcon)
        }

        val titleView = dialogView.findViewById<TextView>(R.id.consent_dialog_title)
        titleView.text = titleText

        val messageView = dialogView.findViewById<TextView>(R.id.consent_dialog_message)
        messageView.text = messageText

        val alertDialog =
            AlertDialog.Builder(this, R.style.Theme_SystemUI_Dialog_Alert_PersonalContextConsent)
                .setView(dialogView)
                .setOnCancelListener { finish() }
                .create()
        alertDialog.window?.setType(WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL)
        dialog = alertDialog

        dialogView.findViewById<Button>(R.id.button_allow_all).setOnClickListener {
            try {
                personalContextManager.setUnderstanderEnabled(componentName, understanderType, true)
                Log.i(TAG, "Set understander enabled for all: $componentName")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set understander enabled", e)
            }
            alertDialog.dismiss()
            finish()
        }

        dialogView.findViewById<Button>(R.id.button_dont_allow).setOnClickListener {
            alertDialog.dismiss()
            finish()
        }

        alertDialog.show()
    }

    internal var dialog: AlertDialog? = null

    companion object {
        private const val TAG = "RequestPcuActivity"
    }
}
