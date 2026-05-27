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

import static com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION;
import static com.android.internal.util.Preconditions.checkArgument;

import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents system actions, such as Volume up/down, Screenshot, etc.
 */
@FlaggedApi(FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION)
@RavenwoodKeepWholeClass
public final class SystemAction extends CustomizationAction {

    /**
     * System Action type: Back.
     * <p>
     * Specifies the action to go back when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_BACK = 1;

    /**
     * System Action type: Brightness down.
     * <p>
     * Specifies the action to decrease screen brightness when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_BRIGHTNESS_DOWN = 2;

    /**
     * System Action type: Brightness up.
     * <p>
     * Specifies the action to increase screen brightness when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_BRIGHTNESS_UP = 3;

    /**
     * System Action type: Calculator.
     * <p>
     * Specifies the action to launch calculator app when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_CALCULATOR = 4;

    /**
     * System Action type: Dictation.
     * <p>
     * Specifies the action to start dictation when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_DICTATION = 5;

    /**
     * System Action type: Emoji menu.
     * <p>
     * Specifies the action to show emoji menu when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_EMOJI_MENU = 6;

    /**
     * System Action type: Forward.
     * <p>
     * Specifies the action to go forward when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_FORWARD = 7;

    /**
     * System Action type: Lock screen.
     * <p>
     * Specifies the action to lock screen when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_LOCK = 8;

    /**
     * System Action type: Media next.
     * <p>
     * Specifies the action to skip to the next media track when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_MEDIA_NEXT = 9;

    /**
     * System Action type: Media play/pause.
     * <p>
     * Specifies the action to toggle media play/pause when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_MEDIA_PLAY_PAUSE = 10;

    /**
     * System Action type: Media previous.
     * <p>
     * Specifies the action to skip to the previous media track when the peripheral input is
     * triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_MEDIA_PREVIOUS = 11;

    /**
     * System Action type: Print screen.
     * <p>
     * Specifies the action to take a snapshot that is first sent to the foreground
     * app for handling. If the app does not consume it, the framework captures the
     * screen, mimicking {@link android.view.KeyEvent#KEYCODE_SYSRQ}.
     */
    public static final int SYSTEM_ACTION_TYPE_PRINT_SCREEN = 12;

    /**
     * System Action type: Screen capture.
     * <p>
     * Specifies the action to trigger a global framework-level screenshot. Unlike
     * {@link #SYSTEM_ACTION_TYPE_PRINT_SCREEN}, this action bypasses the
     * foreground app and typically displays system UI tools for editing or sharing.
     */
    public static final int SYSTEM_ACTION_TYPE_SCREEN_CAPTURE = 13;

    /**
     * System Action type: Show desktop.
     * <p>
     * Specifies the action to show desktop when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_SHOW_DESKTOP = 14;

    /**
     * System Action type: Volume down.
     * <p>
     * Specifies the action to decrease the current system volume level when the peripheral input
     * is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_VOLUME_DOWN = 15;

    /**
     * System Action type: Volume mute.
     * <p>
     * Specifies the action to toggle the system mute state or mute the current volume when the
     * peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_VOLUME_MUTE = 16;

    /**
     * System Action type: Volume up.
     * <p>
     * Specifies the action to increase the current system volume level when the peripheral input
     * is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_VOLUME_UP = 17;

    /**
     * System Action type: Do nothing.
     * <p>
     * Specifies that no action should occur when the peripheral input is triggered,
     * effectively swallowing the default hardware behavior.
     */
    public static final int SYSTEM_ACTION_TYPE_DO_NOTHING = 18;

    /**
     * System Action type: Close window.
     * <p>
     * Specifies the action to close the actively focused window workspace when the
     * peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_CLOSE_WINDOW = 19;

    /**
     * System Action type: Partial Screenshot.
     * <p>
     * Specifies the action to activate the system region capture utility to take a partial
     * screenshot when the peripheral input is triggered.
     */
    public static final int SYSTEM_ACTION_TYPE_PARTIAL_SCREENSHOT = 20;

    /**
     * System Action type: Assist.
     * <p>
     * Specifies the action to launch the assistant.
     */
    public static final int SYSTEM_ACTION_TYPE_ASSIST = 21;

    /**
     * System Action type: Contextual Insert.
     * <p>
     * Specifies the action to trigger contextual insertion on the focused text input field.
     */
    public static final int SYSTEM_ACTION_TYPE_CONTEXTUAL_INSERT = 22;

    /**
     * System Action type: Contextual Search.
     * <p>
     * Specifies the action to trigger contextual search.
     */
    public static final int SYSTEM_ACTION_TYPE_CONTEXTUAL_SEARCH = 23;

    /**
     * System Action type: Contextual Query.
     * <p>
     * Specifies the action to trigger contextual query.
     */
    public static final int SYSTEM_ACTION_TYPE_CONTEXTUAL_QUERY = 24;

    /**
     * System Action type: Voice Assist.
     * <p>
     * Specifies the action to trigger Voice Assistant.
     */
    public static final int SYSTEM_ACTION_TYPE_VOICE_ASSIST = 25;

    /**
     * @hide
     */
    @IntDef(prefix = "SYSTEM_ACTION_TYPE_", value = {
            SYSTEM_ACTION_TYPE_BACK,
            SYSTEM_ACTION_TYPE_BRIGHTNESS_DOWN,
            SYSTEM_ACTION_TYPE_BRIGHTNESS_UP,
            SYSTEM_ACTION_TYPE_CALCULATOR,
            SYSTEM_ACTION_TYPE_DICTATION,
            SYSTEM_ACTION_TYPE_EMOJI_MENU,
            SYSTEM_ACTION_TYPE_FORWARD,
            SYSTEM_ACTION_TYPE_LOCK,
            SYSTEM_ACTION_TYPE_MEDIA_NEXT,
            SYSTEM_ACTION_TYPE_MEDIA_PLAY_PAUSE,
            SYSTEM_ACTION_TYPE_MEDIA_PREVIOUS,
            SYSTEM_ACTION_TYPE_PRINT_SCREEN,
            SYSTEM_ACTION_TYPE_SCREEN_CAPTURE,
            SYSTEM_ACTION_TYPE_SHOW_DESKTOP,
            SYSTEM_ACTION_TYPE_VOLUME_DOWN,
            SYSTEM_ACTION_TYPE_VOLUME_MUTE,
            SYSTEM_ACTION_TYPE_VOLUME_UP,
            SYSTEM_ACTION_TYPE_DO_NOTHING,
            SYSTEM_ACTION_TYPE_CLOSE_WINDOW,
            SYSTEM_ACTION_TYPE_PARTIAL_SCREENSHOT,
            SYSTEM_ACTION_TYPE_ASSIST,
            SYSTEM_ACTION_TYPE_CONTEXTUAL_INSERT,
            SYSTEM_ACTION_TYPE_CONTEXTUAL_SEARCH,
            SYSTEM_ACTION_TYPE_CONTEXTUAL_QUERY,
            SYSTEM_ACTION_TYPE_VOICE_ASSIST
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SystemActionType {
    }

    @NonNull
    private final AidlSystemAction mAidlSystemAction;

    /**
     * Creates a new {@link SystemAction} with the specified action type.
     *
     * @param systemActionType The type of system action to be performed, such as
     *                         {@link #SYSTEM_ACTION_TYPE_SCREEN_CAPTURE}.
     * @throws IllegalArgumentException if the provided action type does not match any
     *                                  defined {@link SystemActionType}.
     */
    public SystemAction(@SystemActionType int systemActionType) {
        // Manual validation because @SystemActionType is SOURCE-retained.
        checkArgument(systemActionType >= SYSTEM_ACTION_TYPE_BACK
                && systemActionType <= SYSTEM_ACTION_TYPE_VOICE_ASSIST,
                "Invalid SystemActionType: %s",  systemActionType);

        mAidlSystemAction = new AidlSystemAction();
        mAidlSystemAction.actionType = systemActionType;
    }


    /**
     * Returns the specific type of system action to be performed.
     * <p>
     * The returned value corresponds to one of the system action type constants,
     * such as {@link #SYSTEM_ACTION_TYPE_SCREEN_CAPTURE} which defines the behavior
     * triggered by the peripheral customization.
     *
     * @return the type of system action
     */
    @SystemActionType
    public int getSystemActionType() {
        return mAidlSystemAction.actionType;
    }

    /** @hide */
    @NonNull
    public AidlSystemAction getAidlSystemAction() {
        return mAidlSystemAction;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SystemAction that = (SystemAction) o;
        return Objects.equals(mAidlSystemAction, that.mAidlSystemAction);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mAidlSystemAction);
    }
}
