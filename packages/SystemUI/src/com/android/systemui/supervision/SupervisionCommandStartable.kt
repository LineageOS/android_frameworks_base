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
package com.android.systemui.supervision

import android.os.Build
import com.android.systemui.CoreStartable
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import com.android.systemui.supervision.domain.interactor.SupervisionInteractor
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import dagger.Lazy
import java.io.PrintWriter
import javax.inject.Inject

@SysUISingleton
class SupervisionCommandStartable
@Inject
constructor(
    private val commandRegistry: CommandRegistry,
    private val sceneInteractor: SceneInteractor,
    private val activityStarter: ActivityStarter,
    private val deviceEntryInteractor: Lazy<DeviceEntryInteractor>,
    private val supervisionInteractor: SupervisionInteractor,
) : CoreStartable, Command {

    override fun start() {
        if (Flags.supervisionLockscreenScene() && Build.IS_DEBUGGABLE) {
            commandRegistry.registerCommand(COMMAND) { this }
        }
    }

    override fun execute(pw: PrintWriter, args: List<String>) {
        when (args.firstOrNull() ?: ACTION_SHOW) {
            ACTION_SHOW -> {
                activityStarter.dismissKeyguardThenExecute(
                    {
                        sceneInteractor.changeScene(
                            toScene = Scenes.Supervision,
                            loggingReason = LOGGING_REASON,
                        )
                        false
                    },
                    null,
                    true,
                )
                pw.println("Requested transition to Supervision scene")
            }
            ACTION_DISMISS -> {
                deviceEntryInteractor.get().attemptDeviceEntry(loggingReason = LOGGING_REASON)
                pw.println("Dismissed Supervision scene")
            }
            ACTION_MODE -> {
                val modeStr = args.getOrNull(1)?.uppercase() ?: "NONE"
                try {
                    val mode = RestrictionMode.valueOf(modeStr)
                    supervisionInteractor.restrictionMode = mode
                    pw.println("Set Supervision RestrictionMode to $mode")
                } catch (e: IllegalArgumentException) {
                    pw.println(
                        "Invalid mode: $modeStr. Options: ${RestrictionMode.values().joinToString()}"
                    )
                }
            }
            ACTION_LOCK -> {
                val lockStr = args.getOrNull(1)?.uppercase() ?: "HARD_LOCK"
                try {
                    val lock = LockMode.valueOf(lockStr)
                    supervisionInteractor.lockMode = lock
                    pw.println("Set Supervision LockMode to $lock")
                } catch (e: IllegalArgumentException) {
                    pw.println(
                        "Invalid lock mode: $lockStr. Options: ${LockMode.values().joinToString()}"
                    )
                }
            }
            else -> help(pw)
        }
    }

    override fun help(pw: PrintWriter) {
        pw.println("Usage: adb shell cmd statusbar supervision [show|dismiss]")
    }

    companion object {
        private const val COMMAND = "supervision"
        private const val ACTION_SHOW = "show"
        private const val ACTION_DISMISS = "dismiss"
        private const val ACTION_MODE = "mode"
        private const val ACTION_LOCK = "lock"
        private const val LOGGING_REASON = "adb supervision command"
    }
}
