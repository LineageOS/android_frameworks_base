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
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.service.personalcontext.PersonalContextManager
import android.text.Html
import android.util.Log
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

        val personalContextManager = getSystemService(PersonalContextManager::class.java)
        if (personalContextManager == null) {
            Log.e(TAG, "PersonalContextManager is null")
            finish()
            return
        }

        val packageName = componentName.packageName
        val pm = packageManager
        val appLabel =
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0))
            } catch (e: PackageManager.NameNotFoundException) {
                packageName
            }

        val escapedAppLabel = Html.escapeHtml(appLabel.toString())
        val message =
            Html.fromHtml(getString(R.string.personal_context_consent_message, escapedAppLabel), 0)

        AlertDialog.Builder(this)
            .setTitle(R.string.personal_context_consent_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                try {
                    personalContextManager.setUnderstanderEnabled(
                        componentName,
                        understanderType,
                        true,
                    )
                    Log.i(TAG, "Set understander enabled: $componentName")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to set understander enabled", e)
                }
                finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        private const val TAG = "RequestPcuActivity"
    }
}
