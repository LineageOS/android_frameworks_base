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

package com.android.systemui.agenticon.domain.interactor

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.provider.AlarmClock
import androidx.annotation.VisibleForTesting
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentContextualEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskEventModel
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.AgentTaskUpdateModel
import com.android.systemui.agenticon.shared.model.AppEgressModel
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.res.R
import com.android.systemui.statusbar.commandline.CommandRegistry
import com.android.systemui.statusbar.commandline.ParseableCommand
import com.android.systemui.statusbar.commandline.Type
import java.io.PrintWriter
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Interactor letting us trigger the agent icon UI via demo mode commands.
 *
 * Usage:
 * - `adb shell cmd statusbar agenticon -i cake` -> shows cake icon
 * - `adb shell cmd statusbar agenticon -t Hello` -> shows "Hello" whisper, default background
 * - `adb shell cmd statusbar agenticon -t Hello -b true` -> shows "Hello" whisper, custom
 *   background
 * - `adb shell cmd statusbar agenticon -c` -> clear the agent icon
 */
@SysUISingleton
class AgentIconDemoCommandInteractor
@Inject
constructor(
    @Application private val applicationContext: Context,
    @Background private val backgroundScope: CoroutineScope,
    private val commandRegistry: CommandRegistry,
    private val interactor: AgentIconInteractor,
    private val agentEgressInteractor: AgentEgressInteractor,
    @AgentIconLog logBuffer: LogBuffer,
) : CoreStartable {
    private val logger = Logger(logBuffer, tag = "DemoCommand")

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !interactor.isFeatureSupported) {
            return
        }
        commandRegistry.registerCommand(AgentIconCommand.NAME) { AgentIconCommand(commandCallback) }
    }

    private val commandCallback =
        object : AgentIconCommand.Callback {
            override fun onExecute(cmd: AgentIconCommand) {
                val state = cmd.icon?.toAgentTaskState(cmd.loop ?: false)
                val event = cmd.toAgentTaskEvent()

                if (cmd.clear || (state == null && event == null)) {
                    interactor.resetAndTransitionToDefaultState()
                    logger.d("Clear all agent state")
                } else if (cmd.contextual && event != null) {
                    backgroundScope.launch {
                        val contextual =
                            AgentContextualEventModel(
                                mainContent = event.mainContent,
                                clickAction = event.clickAction,
                                background = event.background,
                                instanceId = interactor.generateInstanceId(),
                                attributionCallback = { logger.d("attribution callback!") },
                            )
                        val result = interactor.publishContextualEvent(contextual)
                        logger.d({ "publish contextual: $str1\nresult=$bool1" }) {
                            str1 = contextual.toString()
                            bool1 = result
                        }
                    }
                } else {
                    val update = AgentTaskUpdateModel(state = state, event = event)
                    // Note: This setter won't work if the default state isn't set.
                    // Consider adding another command for setting default state during demo mode.
                    backgroundScope.launch {
                        val result = interactor.setAgentTask(update)
                        logger.d({ "setAgentTask: $str1\nresult=$str2" }) {
                            str1 = update.toString()
                            str2 = result.toString()
                        }
                    }
                }

                if (cmd.egress) {
                    agentEgressInteractor.notePccEgressFromApp(
                        AppEgressModel.Egress(packageName = null, UserHandle.USER_NULL)
                    )
                }
            }

            private fun AgentIconCommand.toAgentTaskEvent(): AgentTaskEventModel? {
                val text = this.whisperText ?: return null
                val backgroundIcon =
                    if (this.addWhisperCustomBackground == true) {
                        Icon.createWithResource(
                            applicationContext,
                            R.drawable.ic_screen_record_background,
                        )
                    } else if (this.addWhisperAnimatedBackground == true) {
                        Icon.createWithResource(
                            applicationContext,
                            R.drawable.ic_pill_animated_background,
                        )
                    } else {
                        null
                    }
                val background = backgroundIcon?.let {
                    UntrustedIconModel(
                        icon = it,
                        contentDescription = null,
                        appPackageName = PACKAGE_NAME,
                        userId = applicationContext.userId,
                    )
                }

                return AgentTaskEventModel(
                    mainContent =
                        EventMainContentModel(
                            text = text,
                            leadingIcons = emptyList(),
                            trailingIcons = emptyList(),
                        ),
                    background = background,
                    clickAction = EventClickAction.PendingIntent(createFakeClickAction()),
                )
            }

            private fun String.toAgentTaskState(loop: Boolean): AgentTaskStateModel? {
                val iconRes =
                    when (this) {
                        "cake" -> R.drawable.ic_cake
                        "bluetooth" -> R.drawable.qs_bluetooth_icon_off
                        "airplane" -> R.drawable.qs_airplane_icon_on
                        "loading" -> R.drawable.ic_agent_task_loading
                        else -> return null
                    }
                val icon = Icon.createWithResource(applicationContext, iconRes)
                val description =
                    when (this) {
                        "cake" -> "Ordering cake"
                        "bluetooth" -> "Bluetooth"
                        "airplane" -> "Booking flight"
                        "loading" -> "Loading task"
                        else -> ""
                    }
                return AgentTaskStateModel(
                    icon =
                        UntrustedIconModel(
                            icon = icon,
                            contentDescription = description,
                            appPackageName = PACKAGE_NAME,
                            userId = applicationContext.userId,
                        ),
                    clickAction = createFakeClickAction(),
                    shouldLoopAnimation = loop,
                )
            }
        }

    /**
     * Creates a fake click action for the demo agent icon/whisper.
     *
     * The PendingIntent is created on-demand so it isn't persistently stored in SysUI memory.
     */
    private fun createFakeClickAction(): PendingIntent =
        PendingIntent.getActivity(
            applicationContext,
            /* requestCode= */ 0,
            Intent(AlarmClock.ACTION_SHOW_ALARMS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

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
    val loop: Boolean? by
        param(
            longName = "loop",
            shortName = "l",
            description = "Whether the icon animation should loop",
            valueParser = Type.Boolean,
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

    val addWhisperAnimatedBackground: Boolean? by
        param(
            longName = "whisperAnimatedBackground",
            shortName = "a",
            description =
                "Optional animated background to show in the agent whisper UI for demo/test mode",
            valueParser = Type.Boolean,
        )

    val clear: Boolean by
        flag(longName = "clear", shortName = "c", description = "Clear the agent icon")

    val egress: Boolean by
        flag(longName = "egress", shortName = "e", description = "Indicate egress is happening")

    val contextual: Boolean by
        flag(
            longName = "contextual",
            shortName = "s",
            description =
                "Indicate that the text (if any) should be sent as a contextual event. If so, no icon will be sent",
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
