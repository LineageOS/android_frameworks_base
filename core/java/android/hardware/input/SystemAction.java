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
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.util.DataClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Represents system actions, such as Volume up/down, Screenshot, etc.
 */
@FlaggedApi(FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION)
@DataClass(genConstDefs = false, genAidl = false)
@RavenwoodKeepWholeClass
public final class SystemAction implements Parcelable {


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
            SYSTEM_ACTION_TYPE_VOLUME_UP
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SystemActionType {
    }

    private final @SystemActionType int mSystemActionType;



    // Code below generated by codegen v1.0.23.
    //
    // DO NOT MODIFY!
    // CHECKSTYLE:OFF Generated code
    //
    // To regenerate run:
    // $ codegen $ANDROID_BUILD_TOP/frameworks/base/core/java/android/hardware/input/SystemAction.java
    //
    // To exclude the generated code from IntelliJ auto-formatting enable (one-time):
    //   Settings > Editor > Code Style > Formatter Control
    //@formatter:off


    @DataClass.Generated.Member
    public SystemAction(
            @SystemActionType int systemActionType) {
        this.mSystemActionType = systemActionType;
        com.android.internal.util.AnnotationValidations.validate(
                SystemActionType.class, null, mSystemActionType);

        // onConstructed(); // You can define this method to get a callback
    }

    @DataClass.Generated.Member
    public @SystemActionType int getSystemActionType() {
        return mSystemActionType;
    }

    @Override
    @DataClass.Generated.Member
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        // You can override field parcelling by defining methods like:
        // void parcelFieldName(Parcel dest, int flags) { ... }

        dest.writeInt(mSystemActionType);
    }

    @Override
    @DataClass.Generated.Member
    public int describeContents() { return 0; }

    /** @hide */
    @SuppressWarnings({"unchecked", "RedundantCast"})
    @DataClass.Generated.Member
    /* package-private */ SystemAction(@NonNull Parcel in) {
        // You can override field unparcelling by defining methods like:
        // static FieldType unparcelFieldName(Parcel in) { ... }

        int systemActionType = in.readInt();

        this.mSystemActionType = systemActionType;
        com.android.internal.util.AnnotationValidations.validate(
                SystemActionType.class, null, mSystemActionType);

        // onConstructed(); // You can define this method to get a callback
    }

    @DataClass.Generated.Member
    public static final @NonNull Parcelable.Creator<SystemAction> CREATOR
            = new Parcelable.Creator<SystemAction>() {
        @Override
        public SystemAction[] newArray(int size) {
            return new SystemAction[size];
        }

        @Override
        public SystemAction createFromParcel(@NonNull Parcel in) {
            return new SystemAction(in);
        }
    };

    @DataClass.Generated(
            time = 1776780612791L,
            codegenVersion = "1.0.23",
            sourceFile = "frameworks/base/core/java/android/hardware/input/SystemAction.java",
            inputSignatures = "public static final  int SYSTEM_ACTION_TYPE_BACK\npublic static final  int SYSTEM_ACTION_TYPE_BRIGHTNESS_DOWN\npublic static final  int SYSTEM_ACTION_TYPE_BRIGHTNESS_UP\npublic static final  int SYSTEM_ACTION_TYPE_CALCULATOR\npublic static final  int SYSTEM_ACTION_TYPE_DICTATION\npublic static final  int SYSTEM_ACTION_TYPE_EMOJI_MENU\npublic static final  int SYSTEM_ACTION_TYPE_FORWARD\npublic static final  int SYSTEM_ACTION_TYPE_LOCK\npublic static final  int SYSTEM_ACTION_TYPE_MEDIA_NEXT\npublic static final  int SYSTEM_ACTION_TYPE_MEDIA_PLAY_PAUSE\npublic static final  int SYSTEM_ACTION_TYPE_MEDIA_PREVIOUS\npublic static final  int SYSTEM_ACTION_TYPE_PRINT_SCREEN\npublic static final  int SYSTEM_ACTION_TYPE_SCREEN_CAPTURE\npublic static final  int SYSTEM_ACTION_TYPE_SHOW_DESKTOP\npublic static final  int SYSTEM_ACTION_TYPE_VOLUME_DOWN\npublic static final  int SYSTEM_ACTION_TYPE_VOLUME_MUTE\npublic static final  int SYSTEM_ACTION_TYPE_VOLUME_UP\nprivate final @android.hardware.input.SystemAction.SystemActionType int mSystemActionType\nclass SystemAction extends java.lang.Object implements [android.os.Parcelable]\n@com.android.internal.util.DataClass(genConstDefs=false, genAidl=false)")
    @Deprecated
    private void __metadata() {}


    //@formatter:on
    // End of generated code

}
