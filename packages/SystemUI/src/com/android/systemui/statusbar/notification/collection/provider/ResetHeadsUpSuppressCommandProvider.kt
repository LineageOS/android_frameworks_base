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

package com.android.systemui.statusbar.notification.collection.provider

import android.os.Build
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import java.io.PrintWriter
import javax.inject.Inject

/**
 * A debug command provider which is used to reset/release snoozed or suppressed heads up
 * notifications by calling [HeadsUpManager.releaseAllImmediately].
 */
@SysUISingleton
class ResetHeadsUpSuppressCommandProvider
@Inject
constructor(private val commandRegistry: CommandRegistry) {
    /**
     * Interface for listeners that want to be notified when a reset heads up suppress command is
     * executed.
     */
    interface ResetHeadsUpSuppressListener {
        /** Called when the reset heads up suppress command is executed. */
        fun onResetHeadsUpSuppress()
    }

    /**
     * Sets the listener that will be notified when the reset command is executed. Typically, this
     * listener will be the [HeadsUpManager].
     */
    fun setListener(listener: ResetHeadsUpSuppressListener) {
        if (Build.isDebuggable()) {
            commandRegistry.registerCommand("reset-headsup-suppress") {
                ResetHeadsUpSuppressCommand(listener)
            }
            Log.d(TAG, "Registered reset-headsup-suppress command")
        }
    }

    private class ResetHeadsUpSuppressCommand(val listener: ResetHeadsUpSuppressListener) :
        Command {

        override fun execute(pw: PrintWriter, args: List<String>) {
            Log.d(TAG, "Removing all heads-up suppressions immediately.")
            pw.print("Removing all heads-up suppressions immediately ... ")
            listener.onResetHeadsUpSuppress()
            pw.println("DONE")
        }

        override fun help(pw: PrintWriter) {
            pw.println("Usage: adb shell cmd statusbar reset-headsup-suppress")
            pw.println(
                "   Reset and release all snoozed/suppressed heads up notifications immediately."
            )
        }
    }

    private companion object {
        private const val TAG = "ResetHeadsUpSuppress"
    }
}
