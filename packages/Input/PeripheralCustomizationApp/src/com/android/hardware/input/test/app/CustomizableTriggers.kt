/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.hardware.input.test.app

import android.content.Context
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.SimpleCustomizationAction
import android.view.KeyEvent
import com.android.hardware.input.Flags.enablePoemInputCustomizationApiV2
import android.view.MotionEvent
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.InputDeviceInfo
import com.android.hardware.input.test.app.model.TriggerOption

object CustomizableTriggers {

    val CUSTOMIZABLE_KEYCODES =
        intArrayOf(
            // Standard Function Keys
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F3,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F4,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F5,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F6,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F7,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F8,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F9,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F10,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F11,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F12,

            // Extended Function Keys
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F13,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F14,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F15,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F16,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F17,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F18,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F19,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F20,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F21,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F22,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F23,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F24,

            // System and UI Navigation
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_BACK,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_FORWARD,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MENU,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MOVE_HOME,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_SEARCH,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_SYSRQ,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_FULLSCREEN,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_SCREENSHOT,

            // Volume and Media Controls
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_VOLUME_UP,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_VOLUME_DOWN,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_VOLUME_MUTE,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MEDIA_PLAY_PAUSE,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MEDIA_STOP,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MEDIA_NEXT,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MEDIA_PREVIOUS,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MEDIA_EJECT,

            // Hardware Control
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_BRIGHTNESS_UP,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_BRIGHTNESS_DOWN,

            // Application Launchers
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_CALCULATOR,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_CALENDAR,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_CONTACTS,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_MUSIC,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_EXPLORER,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_ENVELOPE,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_BOOKMARK,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_CAMERA,

            // Assistant and Input Tools
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_ASSIST,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_DICTATE,
            KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_NEW,
        )

    val CUSTOMIZABLE_MOUSE_BUTTONS =
        intArrayOf(
            MotionEvent.BUTTON_BACK,
            MotionEvent.BUTTON_FORWARD,
            MotionEvent.BUTTON_TERTIARY,
            MotionEvent.BUTTON_EXTRA,
            MotionEvent.BUTTON_SIDE,
            MotionEvent.BUTTON_TASK,
        )

    fun getTriggerOptionsForDevice(
        context: Context,
        device: InputDeviceInfo? = null,
    ): List<TriggerOption> {
        return when (device?.type) {
            InputDeviceInfo.DeviceType.MOUSE -> {
                CUSTOMIZABLE_MOUSE_BUTTONS.map { buttonCode ->
                    TriggerOption(
                        getMouseButtonName(context, buttonCode),
                        buttonCode,
                        TriggerOption.TriggerType.MOUSE,
                    )
                }
            }

            else -> {
                CUSTOMIZABLE_KEYCODES.map { keyCode ->
                    TriggerOption(
                        getKeyCodeName(context, keyCode),
                        keyCode,
                        TriggerOption.TriggerType.KEYBOARD,
                    )
                }
            }
        }
    }

    private fun getMouseButtonName(context: Context, buttonCode: Int): String {
        return when (buttonCode) {
            MotionEvent.BUTTON_BACK -> context.getString(R.string.mouse_back)
            MotionEvent.BUTTON_FORWARD -> context.getString(R.string.mouse_forward)
            MotionEvent.BUTTON_TERTIARY -> context.getString(R.string.mouse_tertiary)
            MotionEvent.BUTTON_EXTRA -> context.getString(R.string.mouse_extra)
            MotionEvent.BUTTON_SIDE -> context.getString(R.string.mouse_side)
            MotionEvent.BUTTON_TASK -> context.getString(R.string.mouse_task)
            else -> "Button $buttonCode"
        }
    }

    fun getAllActionOptions(context: Context): List<ActionOption> {
        val actions = mutableListOf(
            ActionOption.System(
                SimpleCustomizationAction.TYPE_DO_NOTHING,
                context.getString(R.string.action_do_nothing),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_PARTIAL_SCREENSHOT,
                context.getString(R.string.action_partial_screenshot),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_SHOW_DESKTOP,
                context.getString(R.string.action_show_desktop),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_LOCK,
                context.getString(R.string.action_lock),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_BACK,
                context.getString(R.string.action_back),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_FORWARD,
                context.getString(R.string.action_forward),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_MEDIA_PLAY_PAUSE,
                context.getString(R.string.action_media_play_pause),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_MEDIA_PREVIOUS,
                context.getString(R.string.action_media_previous),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_MEDIA_NEXT,
                context.getString(R.string.action_media_next),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_VOLUME_DOWN,
                context.getString(R.string.action_volume_down),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_VOLUME_UP,
                context.getString(R.string.action_volume_up),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_VOLUME_MUTE,
                context.getString(R.string.action_volume_mute),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_BRIGHTNESS_DOWN,
                context.getString(R.string.action_brightness_down),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_BRIGHTNESS_UP,
                context.getString(R.string.action_brightness_up),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_PRINT_SCREEN,
                context.getString(R.string.action_print_screen),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_SCREEN_CAPTURE,
                context.getString(R.string.action_screen_capture),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_CALCULATOR,
                context.getString(R.string.action_calculator),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_CLOSE_WINDOW,
                context.getString(R.string.action_close_window),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_EMOJI_MENU,
                context.getString(R.string.action_emoji_menu),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_DICTATION,
                context.getString(R.string.action_dictation),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_ASSIST,
                context.getString(R.string.action_assist),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_CONTEXTUAL_INSERT,
                context.getString(R.string.action_contextual_insert),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_CONTEXTUAL_SEARCH,
                context.getString(R.string.action_contextual_search),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_CONTEXTUAL_QUERY,
                context.getString(R.string.action_contextual_query),
            ),
            ActionOption.System(
                SimpleCustomizationAction.TYPE_VOICE_ASSIST,
                context.getString(R.string.action_voice_assist),
            ),
            ActionOption.CustomApp(context.getString(R.string.action_custom_app)),
        )
        if (enablePoemInputCustomizationApiV2()) {
            actions.add(
                ActionOption.System(
                    SimpleCustomizationAction.TYPE_COPY,
                    context.getString(R.string.action_copy),
                )
            )
            actions.add(
                ActionOption.System(
                    SimpleCustomizationAction.TYPE_PASTE,
                    context.getString(R.string.action_paste),
                )
            )
            actions.add(
                ActionOption.System(
                    SimpleCustomizationAction.TYPE_CUT,
                    context.getString(R.string.action_cut),
                )
            )
            actions.add(
                ActionOption.System(
                    SimpleCustomizationAction.TYPE_SWITCH_INPUT_LANGUAGE,
                    context.getString(R.string.action_switch_input_language),
                )
            )
        }
        return actions
    }

    fun getKeyCodeName(context: Context, keyCode: Int): String =
        KeyEvent.keyCodeToString(keyCode).removePrefix(context.getString(R.string.keycode_prefix))
}
