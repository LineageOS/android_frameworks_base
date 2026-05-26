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

import android.content.Context
import android.graphics.drawable.Icon
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentIconModel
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
 * - `adb shell cmd statusbar agenticon -t Hello` -> shows "Hello" whisper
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

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled) {
            return
        }
        commandRegistry.registerCommand(AgentIconCommand.NAME) { AgentIconCommand(commandCallback) }
    }

    private val commandCallback =
        object : AgentIconCommand.Callback {
            override fun onExecute(cmd: AgentIconCommand) {
                val text =
                    cmd.whisperText?.let {
                        AgentIconModel.WhisperText(
                            text = it,
                            background =
                                Icon.createWithResource(
                                    applicationContext,
                                    R.drawable.auth_credential_back_button_background,
                                ),
                        )
                    }
                val icon = cmd.icon?.toAgentIcon()
                demoAgentIconState =
                    when {
                        text != null -> text
                        icon != null -> icon
                        else -> AgentIconModel.Gone
                    }
            }

            private fun String.toAgentIcon(): AgentIconModel.IconOnly? {
                return when (this) {
                    "cake" ->
                        AgentIconModel.IconOnly(
                            icon = Icon.createWithResource(applicationContext, R.drawable.ic_cake),
                            animateIndefinitely = false,
                        )

                    "bluetooth" ->
                        AgentIconModel.IconOnly(
                            icon =
                                Icon.createWithResource(
                                    applicationContext,
                                    R.drawable.qs_bluetooth_icon_off,
                                ),
                            animateIndefinitely = false,
                        )

                    "airplane" ->
                        AgentIconModel.IconOnly(
                            icon =
                                Icon.createWithResource(
                                    applicationContext,
                                    R.drawable.qs_airplane_icon_on,
                                ),
                            animateIndefinitely = true,
                        )

                    else -> null
                }
            }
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
