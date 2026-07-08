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

package com.android.systemui.shade

import android.app.ActivityManager
import android.os.Build
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.scene.data.repository.DualShadeEducationRepository
import com.android.systemui.shade.shared.flag.DualShadeFlag
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import java.io.PrintWriter
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** ADB shell commands for overriding Dual Shade Education values. */
@SysUISingleton
class DualShadeEducationCommand
@Inject
constructor(
    private val repository: DualShadeEducationRepository,
    private val commandRegistry: CommandRegistry,
    @Background private val backgroundScope: CoroutineScope,
) : Command, CoreStartable {

    override fun start() {
        if (!Build.IS_DEBUGGABLE || !DualShadeFlag.isEnabled) {
            return
        }
        commandRegistry.registerCommand(COMMAND_ROOT) { this }
    }

    override fun execute(pw: PrintWriter, args: List<String>) {
        if (args.isEmpty()) {
            help(pw)
            return
        }

        when (args[0].lowercase()) {
            "reset" -> {
                backgroundScope.launch {
                    repository.setEverShownNotificationsShade(false)
                    repository.setEverShownQuickSettingsShade(false)
                    repository.setEverShownNotificationsTooltip(false)
                    repository.setEverShownQuickSettingsTooltip(false)
                }
                pw.println("Dispatched reset for all flags.")
                if (ActivityManager.isRunningInUserTestHarness()) {
                    pw.println(
                        "WARNING: Device is in test harness mode, disabling Dual Shade education."
                    )
                    pw.println("To exit harness mode, run:")
                    pw.println("  adb root")
                    pw.println("  adb shell setprop persist.sys.test_harness 0")
                    pw.println("  adb shell setprop persist.adb.watchdog.timeout_secs 0")
                }
            }
            "status" ->
                with(repository.impressions) {
                    pw.println("Current Dual Shade Education Status:")
                    pw.println("  everShownNotificationsShade: $everShownNotificationsShade")
                    pw.println("  everShownQuickSettingsShade: $everShownQuickSettingsShade")
                    pw.println("  everShownNotificationsTooltip: $everShownNotificationsTooltip")
                    pw.println("  everShownQuickSettingsTooltip: $everShownQuickSettingsTooltip")
                }
            "set-shown" -> {
                if (args.size < 3) {
                    pw.println("Error: Missing arguments for set-shown.")
                    help(pw)
                    return
                }
                val element = args[1].lowercase()
                val value = args[2].toBoolean()
                backgroundScope.launch {
                    repository.apply {
                        when (element) {
                            "notifications-shade" -> setEverShownNotificationsShade(value)
                            "quick-settings-shade" -> setEverShownQuickSettingsShade(value)
                            "notifications-tooltip" -> setEverShownNotificationsTooltip(value)
                            "quick-settings-tooltip" -> setEverShownQuickSettingsTooltip(value)
                            else -> pw.println("Error: Unknown element '$element'.")
                        }
                    }
                }
                pw.println("Dispatched set-shown for $element to $value.")
            }
            else -> {
                pw.println("Error: Unknown command '${args[0]}'.")
                help(pw)
            }
        }
    }

    override fun help(pw: PrintWriter) {
        pw.println("Usage: adb shell cmd statusbar $COMMAND_ROOT <command>")
        pw.println("Available commands:")
        pw.println("  reset: Resets all 'ever shown' flags to false.")
        pw.println("  status: Prints the current status of all flags.")
        pw.println("  set-shown <element> <true|false>: Sets a specific flag.")
        pw.println("Available elements for set-shown:")
        pw.println("  notifications-shade")
        pw.println("  quick-settings-shade")
        pw.println("  notifications-tooltip")
        pw.println("  quick-settings-tooltip")
    }

    companion object {
        const val COMMAND_ROOT = "dual-shade-education"
    }
}
