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
import android.hardware.input.SystemAction
import android.view.KeyEvent
import com.android.hardware.input.test.app.model.ActionOption
import com.android.hardware.input.test.app.model.TriggerOption

object CustomizableTriggers {

    val CUSTOMIZABLE_KEYCODES =
        intArrayOf(
            // Standard Function Keys
            KeyEvent.KEYCODE_F1,
            KeyEvent.KEYCODE_F2,
            KeyEvent.KEYCODE_F3,
            KeyEvent.KEYCODE_F4,
            KeyEvent.KEYCODE_F5,
            KeyEvent.KEYCODE_F6,
            KeyEvent.KEYCODE_F7,
            KeyEvent.KEYCODE_F8,
            KeyEvent.KEYCODE_F9,
            KeyEvent.KEYCODE_F10,
            KeyEvent.KEYCODE_F11,
            KeyEvent.KEYCODE_F12,

            // Extended Function Keys
            KeyEvent.KEYCODE_F13,
            KeyEvent.KEYCODE_F14,
            KeyEvent.KEYCODE_F15,
            KeyEvent.KEYCODE_F16,
            KeyEvent.KEYCODE_F17,
            KeyEvent.KEYCODE_F18,
            KeyEvent.KEYCODE_F19,
            KeyEvent.KEYCODE_F20,
            KeyEvent.KEYCODE_F21,
            KeyEvent.KEYCODE_F22,
            KeyEvent.KEYCODE_F23,
            KeyEvent.KEYCODE_F24,

            // System and UI Navigation
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_FORWARD,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_SYSRQ,
            KeyEvent.KEYCODE_FULLSCREEN,
            KeyEvent.KEYCODE_SCREENSHOT,

            // Volume and Media Controls
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,

            // Hardware Controls
            KeyEvent.KEYCODE_BRIGHTNESS_UP,
            KeyEvent.KEYCODE_BRIGHTNESS_DOWN,

            // Application Launchers
            KeyEvent.KEYCODE_CALCULATOR,
            KeyEvent.KEYCODE_CALENDAR,
            KeyEvent.KEYCODE_CONTACTS,
            KeyEvent.KEYCODE_MUSIC,
            KeyEvent.KEYCODE_EXPLORER,
            KeyEvent.KEYCODE_ENVELOPE,
            KeyEvent.KEYCODE_BOOKMARK,
            KeyEvent.KEYCODE_CAMERA,

            // Assistant and Input Tools
            KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_DICTATE,
            KeyEvent.KEYCODE_NEW,
            KeyEvent.KEYCODE_EMOJI_PICKER,
        )

    fun getAllTriggerOptions(context: Context): List<TriggerOption> =
        CUSTOMIZABLE_KEYCODES.map { keyCode ->
            TriggerOption(label = getKeyCodeName(context, keyCode), keyCode = keyCode)
        }

    fun getAllActionOptions(context: Context): List<ActionOption> {
        return listOf(
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_SHOW_DESKTOP,
                context.getString(R.string.action_show_desktop),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_LOCK,
                context.getString(R.string.action_lock),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_BACK,
                context.getString(R.string.action_back),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_FORWARD,
                context.getString(R.string.action_forward),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_MEDIA_PLAY_PAUSE,
                context.getString(R.string.action_media_play_pause),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_MEDIA_PREVIOUS,
                context.getString(R.string.action_media_previous),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_MEDIA_NEXT,
                context.getString(R.string.action_media_next),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_VOLUME_DOWN,
                context.getString(R.string.action_volume_down),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_VOLUME_UP,
                context.getString(R.string.action_volume_up),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_VOLUME_MUTE,
                context.getString(R.string.action_volume_mute),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_BRIGHTNESS_DOWN,
                context.getString(R.string.action_brightness_down),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_BRIGHTNESS_UP,
                context.getString(R.string.action_brightness_up),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_PRINT_SCREEN,
                context.getString(R.string.action_print_screen),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_SCREEN_CAPTURE,
                context.getString(R.string.action_screen_capture),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_CALCULATOR,
                context.getString(R.string.action_calculator),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_EMOJI_MENU,
                context.getString(R.string.action_emoji_menu),
            ),
            ActionOption(
                SystemAction.SYSTEM_ACTION_TYPE_DICTATION,
                context.getString(R.string.action_dictation),
            ),
        )
    }

    fun getKeyCodeName(context: Context, keyCode: Int): String =
        KeyEvent.keyCodeToString(keyCode).removePrefix(context.getString(R.string.keycode_prefix))
}
