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

package android.hardware.input;

/**
 * The type of action to be performed.
 * @hide
 */
@Backing(type="int")
enum SimpleActionType {
    BACK = 1,
    BRIGHTNESS_DOWN = 2,
    BRIGHTNESS_UP = 3,
    CALCULATOR = 4,
    DICTATION = 5,
    EMOJI_MENU = 6,
    FORWARD = 7,
    LOCK = 8,
    MEDIA_NEXT = 9,
    MEDIA_PLAY_PAUSE = 10,
    MEDIA_PREVIOUS = 11,
    PRINT_SCREEN = 12,
    SCREEN_CAPTURE = 13,
    SHOW_DESKTOP = 14,
    VOLUME_DOWN = 15,
    VOLUME_MUTE = 16,
    VOLUME_UP = 17,
    DO_NOTHING = 18,
    CLOSE_WINDOW = 19,
    PARTIAL_SCREENSHOT = 20,
    ASSIST = 21,
    CONTEXTUAL_INSERT = 22,
    CONTEXTUAL_SEARCH = 23,
    CONTEXTUAL_QUERY = 24,
    VOICE_ASSIST = 25,
    COPY = 26,
    PASTE = 27,
    CUT = 28,
    SWITCH_INPUT_LANGUAGE = 29,
}