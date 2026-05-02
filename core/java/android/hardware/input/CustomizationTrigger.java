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

import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.view.KeyEvent;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a trigger that initiates a peripheral customization action.
 */
@FlaggedApi(FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION)
@RavenwoodKeepWholeClass
public final class CustomizationTrigger {
    /**
     * Key trigger type
     */
    public static final int TRIGGER_TYPE_KEY = 1;

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"TRIGGER_TYPE_"}, value = {
            TRIGGER_TYPE_KEY
    })
    public @interface TriggerType {
    }

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"CUSTOMIZABLE_KEYCODE_"}, value = {
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F1,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F2,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F3,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F4,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F5,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F6,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F7,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F8,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F9,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F10,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F11,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F12,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F13,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F14,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F15,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F16,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F17,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F18,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F19,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F20,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F21,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F22,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F23,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_F24,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_ASSIST,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_BACK,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_BOOKMARK,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_BRIGHTNESS_DOWN,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_BRIGHTNESS_UP,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_CALCULATOR,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_CALENDAR,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_CAMERA,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_CONTACTS,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_DICTATE,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_ENVELOPE,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_EXPLORER,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_FORWARD,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_FULLSCREEN,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MEDIA_EJECT,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MEDIA_NEXT,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MEDIA_PLAY_PAUSE,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MEDIA_PREVIOUS,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MEDIA_STOP,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MENU,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MOVE_HOME,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_MUSIC,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_NEW,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_SCREENSHOT,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_SEARCH,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_SYSRQ,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_VOLUME_DOWN,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_VOLUME_MUTE,
            CustomizableKeyCode.CUSTOMIZABLE_KEYCODE_VOLUME_UP
    })
    public @interface CustomizableKeyCode {
        int CUSTOMIZABLE_KEYCODE_F1 = KeyEvent.KEYCODE_F1;
        int CUSTOMIZABLE_KEYCODE_F2 = KeyEvent.KEYCODE_F2;
        int CUSTOMIZABLE_KEYCODE_F3 = KeyEvent.KEYCODE_F3;
        int CUSTOMIZABLE_KEYCODE_F4 = KeyEvent.KEYCODE_F4;
        int CUSTOMIZABLE_KEYCODE_F5 = KeyEvent.KEYCODE_F5;
        int CUSTOMIZABLE_KEYCODE_F6 = KeyEvent.KEYCODE_F6;
        int CUSTOMIZABLE_KEYCODE_F7 = KeyEvent.KEYCODE_F7;
        int CUSTOMIZABLE_KEYCODE_F8 = KeyEvent.KEYCODE_F8;
        int CUSTOMIZABLE_KEYCODE_F9 = KeyEvent.KEYCODE_F9;
        int CUSTOMIZABLE_KEYCODE_F10 = KeyEvent.KEYCODE_F10;
        int CUSTOMIZABLE_KEYCODE_F11 = KeyEvent.KEYCODE_F11;
        int CUSTOMIZABLE_KEYCODE_F12 = KeyEvent.KEYCODE_F12;
        int CUSTOMIZABLE_KEYCODE_F13 = KeyEvent.KEYCODE_F13;
        int CUSTOMIZABLE_KEYCODE_F14 = KeyEvent.KEYCODE_F14;
        int CUSTOMIZABLE_KEYCODE_F15 = KeyEvent.KEYCODE_F15;
        int CUSTOMIZABLE_KEYCODE_F16 = KeyEvent.KEYCODE_F16;
        int CUSTOMIZABLE_KEYCODE_F17 = KeyEvent.KEYCODE_F17;
        int CUSTOMIZABLE_KEYCODE_F18 = KeyEvent.KEYCODE_F18;
        int CUSTOMIZABLE_KEYCODE_F19 = KeyEvent.KEYCODE_F19;
        int CUSTOMIZABLE_KEYCODE_F20 = KeyEvent.KEYCODE_F20;
        int CUSTOMIZABLE_KEYCODE_F21 = KeyEvent.KEYCODE_F21;
        int CUSTOMIZABLE_KEYCODE_F22 = KeyEvent.KEYCODE_F22;
        int CUSTOMIZABLE_KEYCODE_F23 = KeyEvent.KEYCODE_F23;
        int CUSTOMIZABLE_KEYCODE_F24 = KeyEvent.KEYCODE_F24;
        int CUSTOMIZABLE_KEYCODE_ASSIST = KeyEvent.KEYCODE_ASSIST;
        int CUSTOMIZABLE_KEYCODE_BACK = KeyEvent.KEYCODE_BACK;
        int CUSTOMIZABLE_KEYCODE_BOOKMARK = KeyEvent.KEYCODE_BOOKMARK;
        int CUSTOMIZABLE_KEYCODE_BRIGHTNESS_DOWN = KeyEvent.KEYCODE_BRIGHTNESS_DOWN;
        int CUSTOMIZABLE_KEYCODE_BRIGHTNESS_UP = KeyEvent.KEYCODE_BRIGHTNESS_UP;
        int CUSTOMIZABLE_KEYCODE_CALCULATOR = KeyEvent.KEYCODE_CALCULATOR;
        int CUSTOMIZABLE_KEYCODE_CALENDAR = KeyEvent.KEYCODE_CALENDAR;
        int CUSTOMIZABLE_KEYCODE_CAMERA = KeyEvent.KEYCODE_CAMERA;
        int CUSTOMIZABLE_KEYCODE_CONTACTS = KeyEvent.KEYCODE_CONTACTS;
        int CUSTOMIZABLE_KEYCODE_DICTATE = KeyEvent.KEYCODE_DICTATE;
        int CUSTOMIZABLE_KEYCODE_ENVELOPE = KeyEvent.KEYCODE_ENVELOPE;
        int CUSTOMIZABLE_KEYCODE_EXPLORER = KeyEvent.KEYCODE_EXPLORER;
        int CUSTOMIZABLE_KEYCODE_FORWARD = KeyEvent.KEYCODE_FORWARD;
        int CUSTOMIZABLE_KEYCODE_FULLSCREEN = KeyEvent.KEYCODE_FULLSCREEN;
        int CUSTOMIZABLE_KEYCODE_MEDIA_EJECT = KeyEvent.KEYCODE_MEDIA_EJECT;
        int CUSTOMIZABLE_KEYCODE_MEDIA_NEXT = KeyEvent.KEYCODE_MEDIA_NEXT;
        int CUSTOMIZABLE_KEYCODE_MEDIA_PLAY_PAUSE = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        int CUSTOMIZABLE_KEYCODE_MEDIA_PREVIOUS = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        int CUSTOMIZABLE_KEYCODE_MEDIA_STOP = KeyEvent.KEYCODE_MEDIA_STOP;
        int CUSTOMIZABLE_KEYCODE_MENU = KeyEvent.KEYCODE_MENU;
        int CUSTOMIZABLE_KEYCODE_MOVE_HOME = KeyEvent.KEYCODE_MOVE_HOME;
        int CUSTOMIZABLE_KEYCODE_MUSIC = KeyEvent.KEYCODE_MUSIC;
        int CUSTOMIZABLE_KEYCODE_NEW = KeyEvent.KEYCODE_NEW;
        int CUSTOMIZABLE_KEYCODE_SCREENSHOT = KeyEvent.KEYCODE_SCREENSHOT;
        int CUSTOMIZABLE_KEYCODE_SEARCH = KeyEvent.KEYCODE_SEARCH;
        int CUSTOMIZABLE_KEYCODE_SYSRQ = KeyEvent.KEYCODE_SYSRQ;
        int CUSTOMIZABLE_KEYCODE_VOLUME_DOWN = KeyEvent.KEYCODE_VOLUME_DOWN;
        int CUSTOMIZABLE_KEYCODE_VOLUME_MUTE = KeyEvent.KEYCODE_VOLUME_MUTE;
        int CUSTOMIZABLE_KEYCODE_VOLUME_UP = KeyEvent.KEYCODE_VOLUME_UP;
    }

    @NonNull
    private final AidlCustomizationTrigger mAidlTrigger;

    private CustomizationTrigger(@NonNull AidlCustomizationTrigger aidlTrigger) {
        this.mAidlTrigger = aidlTrigger;
    }

    /**
     * Creates a Trigger for a specific key code.
     *
     * @param keyCode The key code for the trigger, as defined in {@link KeyEvent}.
     * @return A new Trigger instance.
     */
    @NonNull
    public static CustomizationTrigger createTriggerForKey(@CustomizableKeyCode int keyCode) {
        // TODO(b/496880844): Validate that the provided keyCode is allowed to be customized.
        AidlCustomizationTrigger aidlTrigger = new AidlCustomizationTrigger();
        aidlTrigger.mType = TRIGGER_TYPE_KEY;
        aidlTrigger.mCode = keyCode;
        return new CustomizationTrigger(aidlTrigger);
    }

    /** @hide */
    @NonNull
    public AidlCustomizationTrigger getAidlTrigger() {
        return mAidlTrigger;
    }

    /**
     * Returns the type of the trigger, indicating the customizable code this trigger holds.
     * For example, {@link #TRIGGER_TYPE_KEY} indicates the trigger is a key press.
     */
    public @TriggerType int getType() {
        return mAidlTrigger.mType;
    }

    /**
     * Returns the code of the trigger.
     *
     * <p>The meaning of this code depends on the value returned by {@link #getType()}:</p>
     * <ul>
     *   <li>If {@link #getType()} is {@link #TRIGGER_TYPE_KEY}, this represents a key code
     *   from {@link android.view.KeyEvent}.</li>
     * </ul>
     *
     * @return The integer code of the trigger.
     */
    public int getCode() {
        return mAidlTrigger.mCode;
    }

    @Override
    public String toString() {
        return "CustomizationTrigger { type = " + getType() + ", code = " + getCode() + " }";
    }

    @Override
    public boolean equals(@android.annotation.Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CustomizationTrigger that = (CustomizationTrigger) o;
        return this.getType() == that.getType() && this.getCode() == that.getCode();
    }

    @Override
    public int hashCode() {
        return Objects.hash(getType(), getCode());
    }
}