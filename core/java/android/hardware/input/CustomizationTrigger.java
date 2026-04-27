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
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.view.KeyEvent;

import com.android.internal.util.DataClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Represents a trigger that initiates a peripheral customization action.
 */
@FlaggedApi(FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION)
@DataClass(genEqualsHashCode = true, genToString = true, genAidl = false)
@RavenwoodKeepWholeClass
public final class CustomizationTrigger implements Parcelable {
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

    private final @TriggerType int mType;
    private final int mCode;

    /**
     * Creates a Trigger for a specific key code.
     *
     * @param keyCode The key code for the trigger, as defined in {@link KeyEvent}.
     * @return A new Trigger instance.
     */
    @NonNull
    public static CustomizationTrigger createTriggerForKey(@CustomizableKeyCode int keyCode) {
        // TODO(b/496880844): Validate that the provided keyCode is allowed to be customized.
        return new CustomizationTrigger(TRIGGER_TYPE_KEY, keyCode);
    }



    // Code below generated by codegen v1.0.23.
    //
    // DO NOT MODIFY!
    // CHECKSTYLE:OFF Generated code
    //
    // To regenerate run:
    // $ codegen $ANDROID_BUILD_TOP/frameworks/base/core/java/android/hardware/input/CustomizationTrigger.java
    //
    // To exclude the generated code from IntelliJ auto-formatting enable (one-time):
    //   Settings > Editor > Code Style > Formatter Control
    //@formatter:off


    @DataClass.Generated.Member
    public CustomizationTrigger(
            @TriggerType int type,
            int code) {
        this.mType = type;
        com.android.internal.util.AnnotationValidations.validate(
                TriggerType.class, null, mType);
        this.mCode = code;

        // onConstructed(); // You can define this method to get a callback
    }

    @DataClass.Generated.Member
    public @TriggerType int getType() {
        return mType;
    }

    @DataClass.Generated.Member
    public int getCode() {
        return mCode;
    }

    @Override
    @DataClass.Generated.Member
    public String toString() {
        // You can override field toString logic by defining methods like:
        // String fieldNameToString() { ... }

        return "CustomizationTrigger { " +
                "type = " + mType + ", " +
                "code = " + mCode +
        " }";
    }

    @Override
    @DataClass.Generated.Member
    public boolean equals(@android.annotation.Nullable Object o) {
        // You can override field equality logic by defining either of the methods like:
        // boolean fieldNameEquals(CustomizationTrigger other) { ... }
        // boolean fieldNameEquals(FieldType otherValue) { ... }

        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        @SuppressWarnings("unchecked")
        CustomizationTrigger that = (CustomizationTrigger) o;
        //noinspection PointlessBooleanExpression
        return true
                && mType == that.mType
                && mCode == that.mCode;
    }

    @Override
    @DataClass.Generated.Member
    public int hashCode() {
        // You can override field hashCode logic by defining methods like:
        // int fieldNameHashCode() { ... }

        int _hash = 1;
        _hash = 31 * _hash + mType;
        _hash = 31 * _hash + mCode;
        return _hash;
    }

    @Override
    @DataClass.Generated.Member
    public void writeToParcel(@NonNull android.os.Parcel dest, int flags) {
        // You can override field parcelling by defining methods like:
        // void parcelFieldName(Parcel dest, int flags) { ... }

        dest.writeInt(mType);
        dest.writeInt(mCode);
    }

    @Override
    @DataClass.Generated.Member
    public int describeContents() { return 0; }

    /** @hide */
    @SuppressWarnings({"unchecked", "RedundantCast"})
    @DataClass.Generated.Member
    /* package-private */ CustomizationTrigger(@NonNull android.os.Parcel in) {
        // You can override field unparcelling by defining methods like:
        // static FieldType unparcelFieldName(Parcel in) { ... }

        int type = in.readInt();
        int code = in.readInt();

        this.mType = type;
        com.android.internal.util.AnnotationValidations.validate(
                TriggerType.class, null, mType);
        this.mCode = code;

        // onConstructed(); // You can define this method to get a callback
    }

    @DataClass.Generated.Member
    public static final @NonNull Parcelable.Creator<CustomizationTrigger> CREATOR
            = new Parcelable.Creator<CustomizationTrigger>() {
        @Override
        public CustomizationTrigger[] newArray(int size) {
            return new CustomizationTrigger[size];
        }

        @Override
        public CustomizationTrigger createFromParcel(@NonNull android.os.Parcel in) {
            return new CustomizationTrigger(in);
        }
    };

    @DataClass.Generated(
            time = 1776173533163L,
            codegenVersion = "1.0.23",
            sourceFile = "frameworks/base/core/java/android/hardware/input/CustomizationTrigger.java",
            inputSignatures = "public static final  int TRIGGER_TYPE_KEY\nprivate final @android.hardware.input.CustomizationTrigger.TriggerType int mType\nprivate final  int mCode\npublic static @android.annotation.NonNull android.hardware.input.CustomizationTrigger createTriggerForKey(int)\nclass CustomizationTrigger extends java.lang.Object implements [android.os.Parcelable]\n@com.android.internal.util.DataClass(genEqualsHashCode=true, genToString=true, genAidl=false)")
    @Deprecated
    private void __metadata() {}


    //@formatter:on
    // End of generated code

}
