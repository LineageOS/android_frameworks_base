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

package com.android.systemui.agenticon.data.repository

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.provider.AlarmClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.res.R
import com.android.systemui.statusbar.commandline.CommandRegistry
import com.android.systemui.statusbar.commandline.ParseableCommand
import com.android.systemui.statusbar.commandline.Type
import java.io.PrintWriter
import javax.inject.Inject

/**
 * Repository letting us trigger the agent icon UI via demo mode commands.
 *
 * Usage:
 * - `adb shell cmd statusbar agenticon -i cake` -> shows cake icon
 * - `adb shell cmd statusbar agenticon -t Hello` -> shows "Hello" whisper, default background
 * - `adb shell cmd statusbar agenticon -t Hello -b true` -> shows "Hello" whisper, custom
 *   background
 */
@SysUISingleton
class AgentIconDemoCommandRepository
@Inject
constructor(
    @Application private val applicationContext: Context,
    private val commandRegistry: CommandRegistry,
) : CoreStartable {
    var demoAgentIconState by mutableStateOf<AgentIconModel>(AgentIconModel.Gone)
        private set

    private val fakeClickAction =
        PendingIntent.getActivity(
            applicationContext,
            /* requestCode= */ 0,
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            PendingIntent.FLAG_IMMUTABLE,
        )

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }
        commandRegistry.registerCommand(AgentIconCommand.NAME) { AgentIconCommand(commandCallback) }
    }

    private val commandCallback =
        object : AgentIconCommand.Callback {
            override fun onExecute(cmd: AgentIconCommand) {
                val text = cmd.toAgentWhisperText()
                val icon = cmd.icon?.toAgentIcon()
                demoAgentIconState =
                    when {
                        text != null -> text
                        icon != null -> icon
                        else -> AgentIconModel.Gone
                    }
            }

            private fun AgentIconCommand.toAgentWhisperText(): AgentIconModel.WhisperText? {
                val text = this.whisperText
                return if (text != null) {
                    AgentIconModel.WhisperText(
                        text = text,
                        background =
                            if (this.addWhisperCustomBackground == true) {
                                UntrustedIconModel(
                                    icon =
                                        Icon.createWithResource(
                                            applicationContext,
                                            R.drawable.ic_screen_record_background,
                                        ),
                                    contentDescription = null,
                                    appPackageName = PACKAGE_NAME,
                                )
                            } else {
                                null
                            },
                        clickAction = fakeClickAction,
                    )
                } else {
                    null
                }
            }

            private fun String.toAgentIcon(): AgentIconModel.IconOnly? {
                return when (this) {
                    "cake" ->
                        AgentIconModel.IconOnly(
                            icon =
                                UntrustedIconModel(
                                    icon =
                                        Icon.createWithResource(
                                            applicationContext,
                                            R.drawable.ic_cake,
                                        ),
                                    contentDescription = "Ordering cake",
                                    appPackageName = PACKAGE_NAME,
                                ),
                            animateIndefinitely = false,
                            clickAction = fakeClickAction,
                        )

                    "bluetooth" ->
                        AgentIconModel.IconOnly(
                            icon =
                                UntrustedIconModel(
                                    icon =
                                        Icon.createWithResource(
                                            applicationContext,
                                            R.drawable.qs_bluetooth_icon_off,
                                        ),
                                    contentDescription = "Bluetooth",
                                    appPackageName = PACKAGE_NAME,
                                ),
                            animateIndefinitely = false,
                            clickAction = fakeClickAction,
                        )

                    "airplane" ->
                        AgentIconModel.IconOnly(
                            icon =
                                UntrustedIconModel(
                                    icon =
                                        Icon.createWithResource(
                                            applicationContext,
                                            R.drawable.qs_airplane_icon_on,
                                        ),
                                    contentDescription = "Booking flight",
                                    appPackageName = PACKAGE_NAME,
                                ),
                            animateIndefinitely = true,
                            clickAction = fakeClickAction,
                        )

                    else -> null
                }
            }
        }

    companion object {
        private const val PACKAGE_NAME = "com.android.systemui"
    }
}

@VisibleForTesting
class AgentIconCommand(private val callback: Callback) : ParseableCommand(NAME) {
    val icon: String? by
        param(
            longName = "icon",
            shortName = "i",
            description =
                "Name of the icon to show in the agent UI. " +
                    "Valid options: 'cake', 'bluetooth', 'airplane'",
            valueParser = Type.String,
        )
    val whisperText: String? by
        param(
            longName = "text",
            shortName = "t",
            description = "Whisper text to show in the agent UI",
            valueParser = Type.String,
        )

    val addWhisperCustomBackground: Boolean? by
        param(
            longName = "whisperCustomBackground",
            shortName = "b",
            description = "Optional background to show in the agent whisper UI",
            valueParser = Type.Boolean,
        )

    override fun execute(pw: PrintWriter) {
        callback.onExecute(this)
    }

    interface Callback {
        fun onExecute(cmd: AgentIconCommand)
    }

    companion object {
        @VisibleForTesting const val NAME = "agenticon"
    }
}
