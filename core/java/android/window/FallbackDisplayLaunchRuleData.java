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

package android.window;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.util.DataClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Arrays;
import java.util.Objects;

/**
 * Data payload for {@code FallbackDisplayLaunchRule}.
 *
 * <p>Specifies an ordered chain of fallback strategies evaluated when no candidate display
 * has been resolved by preceding rules.
 *
 * <p>The fallbacks (e.g. {@link #FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA}) are
 * evaluated sequentially in the exact order they appear in the array. The first fallback that
 * successfully finds a valid display where the activity can be placed will be used as the
 * candidate launch target.
 *
 * <p>This rule is intended to be evaluated as the final stage of display resolution. Strategies
 * attempt to place the activity on a display area related to the source or starting process
 * before falling back to the top-focused display area or root default display area.
 */
@Hide
@RavenwoodKeepWholeClass
@DataClass(genEqualsHashCode = true, genGetters = false, genParcelable = true, genToString = true)
public final class FallbackDisplayLaunchRuleData implements Parcelable {
    // region Fallback types -----------------------------------------------------------------------
    /**
     * Resolves display area of the top activity from the process that started the target activity
     * (based on the target activity record's launchedFromPid and launchedFromUid),
     * see {@code LAUNCHING_RECORD_FALLBACK}.
     */
    public static final int FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA = 0;
    /**
     * Resolves display area of the top activity from the process hosting the target activity
     * (based on the target activity record's process name and UID), see {@code RECORD_FALLBACK}.
     */
    public static final int FALLBACK_TARGET_ACTIVITY_PROCESS_TDA = 1;
    /**
     * Resolves display area of the top activity from the real calling process initiating the
     * activity start request (based on the request's real calling PID and UID),
     * see {@code SOURCE_PROCESS_FALLBACK}.
     */
    public static final int FALLBACK_REAL_CALLING_PROCESS_TDA = 2;
    /**
     * Resolves the default task display area on the top-focused display if the activity can be
     * placed on it, or falls back to the root default task display area,
     * see {@code DEFAULT_FALLBACK}.
     */
    public static final int FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA = 3;

    @DataClass.SuppressConstDefsGeneration
    public static final int MIN_FALLBACK = FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA;
    @DataClass.SuppressConstDefsGeneration
    public static final int MAX_FALLBACK = FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA;
    // endregion Fallback types --------------------------------------------------------------------

    @NonNull private final int[] mFallbacks;
    private final boolean mResolveAsFinal;

    public FallbackDisplayLaunchRuleData(@NonNull @Fallback int[] fallbacks) {
        this(fallbacks, false /* resolveAsFinal */);
    }

    @NonNull
    public int[] getFallbacks() {
        return mFallbacks;
    }

    /**
     * Indicates whether the resolved display routing should be treated as final.
     * When {@code true}, subsequent rules will not override the resolved display.
     */
    public boolean shouldResolveAsFinal() {
        return mResolveAsFinal;
    }

    // region Constructor validation ---------------------------------------------------------------
    private void onConstructed() {
        for (int i = 0; i < mFallbacks.length; i++) {
            final int fallback = mFallbacks[i];
            if (fallback < MIN_FALLBACK || fallback > MAX_FALLBACK) {
                throw new IllegalArgumentException("fallback must be in range "
                        + MIN_FALLBACK + "~" + MAX_FALLBACK + " but was " + fallback);
            }
        }
    }
    // endregion Constructor validation ------------------------------------------------------------

    // region toString helpers ---------------------------------------------------------------------
    private String fallbacksToString() {
        final StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < mFallbacks.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(fallbackToString(mFallbacks[i]));
        }
        return sb.append("]").toString();
    }
    // endregion toString helpers ------------------------------------------------------------------



    // region Code below generated by codegen v1.0.25.
    //
    // DO NOT MODIFY!
    // CHECKSTYLE:OFF Generated code
    // CHECKSTYLE:OFF LineLength
    //
    // To regenerate run:
    // $ codegen $ANDROID_BUILD_TOP/frameworks/base/core/java/android/window/FallbackDisplayLaunchRuleData.java
    //
    // To exclude the generated code from IntelliJ auto-formatting enable (one-time):
    //   Settings > Editor > Code Style > Formatter Control
    //@formatter:off


    @IntDef(prefix = "FALLBACK_", value = {
        FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA,
        FALLBACK_TARGET_ACTIVITY_PROCESS_TDA,
        FALLBACK_REAL_CALLING_PROCESS_TDA,
        FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA
    })
    @Retention(RetentionPolicy.SOURCE)
    @DataClass.Generated.Member
    public @interface Fallback {}

    @DataClass.Generated.Member
    public static @NonNull String fallbackToString(@Fallback int value) {
        switch (value) {
            case FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA:
                    return "FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA";
            case FALLBACK_TARGET_ACTIVITY_PROCESS_TDA:
                    return "FALLBACK_TARGET_ACTIVITY_PROCESS_TDA";
            case FALLBACK_REAL_CALLING_PROCESS_TDA:
                    return "FALLBACK_REAL_CALLING_PROCESS_TDA";
            case FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA:
                    return "FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA";
            default: return Integer.toHexString(value);
        }
    }

    @DataClass.Generated.Member
    public FallbackDisplayLaunchRuleData(
            @NonNull int[] fallbacks,
            boolean resolveAsFinal) {
        this.mFallbacks = fallbacks;
        Objects.requireNonNull(mFallbacks);
        this.mResolveAsFinal = resolveAsFinal;

        onConstructed();
    }

    @Override
    @DataClass.Generated.Member
    public String toString() {
        // You can override field toString logic by defining methods like:
        // String fieldNameToString() { ... }

        return "FallbackDisplayLaunchRuleData { " +
                "fallbacks = " + fallbacksToString() + ", " +
                "resolveAsFinal = " + mResolveAsFinal +
        " }";
    }

    @Override
    @DataClass.Generated.Member
    public boolean equals(@Nullable Object o) {
        // You can override field equality logic by defining either of the methods like:
        // boolean fieldNameEquals(FallbackDisplayLaunchRuleData other) { ... }
        // boolean fieldNameEquals(FieldType otherValue) { ... }

        if (this == o) return true;
        if (!(o instanceof FallbackDisplayLaunchRuleData)) return false;
        @SuppressWarnings("unchecked")
        FallbackDisplayLaunchRuleData that = (FallbackDisplayLaunchRuleData) o;
        //noinspection PointlessBooleanExpression
        return true
                && Arrays.equals(mFallbacks, that.mFallbacks)
                && mResolveAsFinal == that.mResolveAsFinal;
    }

    @Override
    @DataClass.Generated.Member
    public int hashCode() {
        // You can override field hashCode logic by defining methods like:
        // int fieldNameHashCode() { ... }

        int _hash = 1;
        _hash = 31 * _hash + Arrays.hashCode(mFallbacks);
        _hash = 31 * _hash + Boolean.hashCode(mResolveAsFinal);
        return _hash;
    }

    @Override
    @DataClass.Generated.Member
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        // You can override field parcelling by defining methods like:
        // void parcelFieldName(Parcel dest, int flags) { ... }

        byte flg = 0;
        if (mResolveAsFinal) flg |= 0x2;
        dest.writeByte(flg);
        dest.writeIntArray(mFallbacks);
    }

    @Override
    @DataClass.Generated.Member
    public int describeContents() { return 0; }

    @Hide
    @SuppressWarnings({"unchecked", "RedundantCast"})
    @DataClass.Generated.Member
    /* package-private */ FallbackDisplayLaunchRuleData(@NonNull Parcel in) {
        // You can override field unparcelling by defining methods like:
        // static FieldType unparcelFieldName(Parcel in) { ... }

        byte flg = in.readByte();
        boolean resolveAsFinal = (flg & 0x2) != 0;
        int[] fallbacks = in.createIntArray();

        this.mFallbacks = fallbacks;
        Objects.requireNonNull(mFallbacks);
        this.mResolveAsFinal = resolveAsFinal;

        onConstructed();
    }

    @DataClass.Generated.Member
    public static final @NonNull Parcelable.Creator<FallbackDisplayLaunchRuleData> CREATOR
            = new Parcelable.Creator<FallbackDisplayLaunchRuleData>() {
        @Override
        public FallbackDisplayLaunchRuleData[] newArray(int size) {
            return new FallbackDisplayLaunchRuleData[size];
        }

        @Override
        public FallbackDisplayLaunchRuleData createFromParcel(@NonNull Parcel in) {
            return new FallbackDisplayLaunchRuleData(in);
        }
    };

    @DataClass.Generated(
            time = 1787732511152L,
            codegenVersion = "1.0.25",
            sourceFile = "frameworks/base/core/java/android/window/FallbackDisplayLaunchRuleData.java",
            inputSignatures = "public static final  int FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA\npublic static final  int FALLBACK_TARGET_ACTIVITY_PROCESS_TDA\npublic static final  int FALLBACK_REAL_CALLING_PROCESS_TDA\npublic static final  int FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA\npublic static final @com.android.internal.util.DataClass.SuppressConstDefsGeneration int MIN_FALLBACK\npublic static final @com.android.internal.util.DataClass.SuppressConstDefsGeneration int MAX_FALLBACK\nprivate final @android.annotation.NonNull int[] mFallbacks\nprivate final  boolean mResolveAsFinal\npublic @android.annotation.NonNull int[] getFallbacks()\npublic  boolean shouldResolveAsFinal()\nprivate  void onConstructed()\nprivate  java.lang.String fallbacksToString()\nclass FallbackDisplayLaunchRuleData extends java.lang.Object implements [android.os.Parcelable]\n@com.android.internal.util.DataClass(genEqualsHashCode=true, genGetters=false, genParcelable=true, genToString=true)")
    @Deprecated
    private void __metadata() {}


    //@formatter:on
    // endregion End of generated code

}
