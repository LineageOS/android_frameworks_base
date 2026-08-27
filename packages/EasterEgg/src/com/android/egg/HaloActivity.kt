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

package com.android.egg

import android.app.Activity
import android.app.StatusBarManager
import android.content.Intent
import android.os.Bundle
import android.os.OutcomeReceiver
import android.util.Log
import com.android.egg.landroid.MainActivity

/** Special trampoline activity to handle assist intents.
 */
class HaloActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // chatty logs, useful for observing the different ways the activity is launched
        // (halo, power key)
        Log.v("Landroid.HaloActivity", "intent: ${intent?.toUri(0)}")

        // This is an easter egg, not a digital assistant.
        // If you longpress power, do something reasonable.
        if (intent?.action == Intent.ACTION_ASSIST) {
            // IMPORTANT: showPowerMenu requires a permission (prosaically
            // named SHOW_POWER_MENU) that is only granted to the current
            // assistant role holder. To ensure no other package can invoke us
            // via ACTION_ASSIST and thereby gain this function, the manifest
            // protects this entire activity with
            // android.permission.BIND_VOICE_INTERACTION.
            getSystemService(StatusBarManager::class.java)
                ?.showPowerMenu(
                    mainExecutor,
                    OutcomeReceiver<Int, Throwable> {})
        } else {
            val forwardIntent = (intent?.let { Intent(it) } ?: Intent())
                .setClass(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(forwardIntent)
        }

        finish()
    }
}
