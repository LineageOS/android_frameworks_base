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
import android.app.ActivityOptions;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.util.DataClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Arrays;
import java.util.Objects;

/**
 * Data payload for {@code PreferredDisplayLaunchRule}.
 *
 * <p>It specifies an ordered chain of resolvers that dictate how the preferred launch display is
 * calculated.
 *
 * <p>The resolvers (e.g. {@link #RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN}) are evaluated
 * sequentially in the exact order they appear in the array. The first resolver that successfully
 * finds a valid display will be used as the candidate launch target.
 *
 * <p>After a candidate display is resolved, compatibility checks will be run to verify if the
 * candidate display is compatible with the current launch context. If the checks fail, the launch
 * will be rerouted (e.g. to the default display) to ensure compatibility.
 */
@Hide
@RavenwoodKeepWholeClass
@DataClass(genEqualsHashCode = true, genGetters = false, genParcelable = true, genToString = true)
public final class PreferredDisplayLaunchRuleData implements Parcelable {
    // region Resolver types -----------------------------------------------------------------------
    /**
     * Resolves display area from {@link ActivityOptions#getLaunchTaskDisplayArea()},
     * see {@code OPTION_TOKEN_RESOLVER}.
     */
    public static final int RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN = 0;
    /**
     * Resolves display area from {@link ActivityOptions#getLaunchTaskDisplayAreaFeatureId()}
     * and {@link ActivityOptions#getLaunchDisplayId()}, see {@code OPTION_FEATURE_RESOLVER}.
     */
    public static final int RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID = 1;
    /**
     * Resolves the default task display area on the display ID specified in
     * {@link ActivityOptions#getLaunchDisplayId()}, see {@code OPTION_DISPLAY_RESOLVER}.
     */
    public static final int RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID = 2;
    /**
     * Resolves display area from the launch source activity's handover task display area
     * if it is no-display, see {@code SOURCE_NO_DISPLAY_AREA_RESOLVER}.
     */
    public static final int RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA = 3;
    /**
     * Resolves the default task display area on the launch source activity's handover launch
     * display ID if it is no-display, see {@code SOURCE_NO_DISPLAY_ID_RESOLVER}.
     */
    public static final int RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID = 4;
    /**
     * Resolves the launch source activity's display area unless the task currently being
     * positioned was explicitly provided and is already visibly requested, see
     * {@code SOURCE_AREA_RESOLVER}.
     */
    public static final int RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK = 5;
    /**
     * Resolves the display area of the task currently being positioned if it was explicitly
     * provided, see {@code TASK_RESOLVER}.
     */
    public static final int RESOLVER_TARGET_TASK_TDA = 6;
    /**
     * Resolves the default task display area on the display ID specified in
     * {@link ActivityOptions#getCallerDisplayId()}, see {@code CALLER_RESOLVER}.
     */
    public static final int RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID = 7;

    @DataClass.SuppressConstDefsGeneration
    public static final int MIN_RESOLVER = RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN;
    @DataClass.SuppressConstDefsGeneration
    public static final int MAX_RESOLVER = RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID;
    // endregion Resolver types --------------------------------------------------------------------

    @NonNull private final int[] mResolvers;
    private final boolean mResolveAsFinal;

    public PreferredDisplayLaunchRuleData(@NonNull @Resolver int[] resolvers) {
        this(resolvers, false /* resolveAsFinal */);
    }

    @NonNull
    public int[] getResolvers() {
        return mResolvers;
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
        for (int i = 0; i < mResolvers.length; i++) {
            final int resolver = mResolvers[i];
            if (resolver < MIN_RESOLVER || resolver > MAX_RESOLVER) {
                throw new IllegalArgumentException("resolver must be in range "
                        + MIN_RESOLVER + "~" + MAX_RESOLVER + " but was " + resolver);
            }
        }
    }
    // endregion Constructor validation ------------------------------------------------------------

    // region toString helpers ---------------------------------------------------------------------
    private String resolversToString() {
        final StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < mResolvers.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(resolverToString(mResolvers[i]));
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
    // $ codegen $ANDROID_BUILD_TOP/frameworks/base/core/java/android/window/PreferredDisplayLaunchRuleData.java
    //
    // To exclude the generated code from IntelliJ auto-formatting enable (one-time):
    //   Settings > Editor > Code Style > Formatter Control
    //@formatter:off


    @IntDef(prefix = "RESOLVER_", value = {
        RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN,
        RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID,
        RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID,
        RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA,
        RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID,
        RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK,
        RESOLVER_TARGET_TASK_TDA,
        RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID
    })
    @Retention(RetentionPolicy.SOURCE)
    @DataClass.Generated.Member
    public @interface Resolver {}

    @DataClass.Generated.Member
    public static @NonNull String resolverToString(@Resolver int value) {
        switch (value) {
            case RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN:
                    return "RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN";
            case RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID:
                    return "RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID";
            case RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID:
                    return "RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID";
            case RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA:
                    return "RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA";
            case RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID:
                    return "RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID";
            case RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK:
                    return "RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK";
            case RESOLVER_TARGET_TASK_TDA:
                    return "RESOLVER_TARGET_TASK_TDA";
            case RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID:
                    return "RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID";
            default: return Integer.toHexString(value);
        }
    }

    @DataClass.Generated.Member
    public PreferredDisplayLaunchRuleData(
            @NonNull int[] resolvers,
            boolean resolveAsFinal) {
        this.mResolvers = resolvers;
        Objects.requireNonNull(mResolvers);
        this.mResolveAsFinal = resolveAsFinal;

        onConstructed();
    }

    @Override
    @DataClass.Generated.Member
    public String toString() {
        // You can override field toString logic by defining methods like:
        // String fieldNameToString() { ... }

        return "PreferredDisplayLaunchRuleData { " +
                "resolvers = " + resolversToString() + ", " +
                "resolveAsFinal = " + mResolveAsFinal +
        " }";
    }

    @Override
    @DataClass.Generated.Member
    public boolean equals(@Nullable Object o) {
        // You can override field equality logic by defining either of the methods like:
        // boolean fieldNameEquals(PreferredDisplayLaunchRuleData other) { ... }
        // boolean fieldNameEquals(FieldType otherValue) { ... }

        if (this == o) return true;
        if (!(o instanceof PreferredDisplayLaunchRuleData)) return false;
        @SuppressWarnings("unchecked")
        PreferredDisplayLaunchRuleData that = (PreferredDisplayLaunchRuleData) o;
        //noinspection PointlessBooleanExpression
        return true
                && Arrays.equals(mResolvers, that.mResolvers)
                && mResolveAsFinal == that.mResolveAsFinal;
    }

    @Override
    @DataClass.Generated.Member
    public int hashCode() {
        // You can override field hashCode logic by defining methods like:
        // int fieldNameHashCode() { ... }

        int _hash = 1;
        _hash = 31 * _hash + Arrays.hashCode(mResolvers);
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
        dest.writeIntArray(mResolvers);
    }

    @Override
    @DataClass.Generated.Member
    public int describeContents() { return 0; }

    @Hide
    @SuppressWarnings({"unchecked", "RedundantCast"})
    @DataClass.Generated.Member
    /* package-private */ PreferredDisplayLaunchRuleData(@NonNull Parcel in) {
        // You can override field unparcelling by defining methods like:
        // static FieldType unparcelFieldName(Parcel in) { ... }

        byte flg = in.readByte();
        boolean resolveAsFinal = (flg & 0x2) != 0;
        int[] resolvers = in.createIntArray();

        this.mResolvers = resolvers;
        Objects.requireNonNull(mResolvers);
        this.mResolveAsFinal = resolveAsFinal;

        onConstructed();
    }

    @DataClass.Generated.Member
    public static final @NonNull Parcelable.Creator<PreferredDisplayLaunchRuleData> CREATOR
            = new Parcelable.Creator<PreferredDisplayLaunchRuleData>() {
        @Override
        public PreferredDisplayLaunchRuleData[] newArray(int size) {
            return new PreferredDisplayLaunchRuleData[size];
        }

        @Override
        public PreferredDisplayLaunchRuleData createFromParcel(@NonNull Parcel in) {
            return new PreferredDisplayLaunchRuleData(in);
        }
    };

    @DataClass.Generated(
            time = 1787647126654L,
            codegenVersion = "1.0.25",
            sourceFile = "frameworks/base/core/java/android/window/PreferredDisplayLaunchRuleData.java",
            inputSignatures = "public static final  int RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN\npublic static final  int RESOLVER_ACTIVITY_OPTIONS_TDA_FEATURE_AND_DISPLAY_ID\npublic static final  int RESOLVER_ACTIVITY_OPTIONS_LAUNCH_DISPLAY_ID\npublic static final  int RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_TDA\npublic static final  int RESOLVER_SOURCE_NO_DISPLAY_ACTIVITY_HANDOVER_DISPLAY_ID\npublic static final  int RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK\npublic static final  int RESOLVER_TARGET_TASK_TDA\npublic static final  int RESOLVER_ACTIVITY_OPTIONS_CALLER_DISPLAY_ID\npublic static final @com.android.internal.util.DataClass.SuppressConstDefsGeneration int MIN_RESOLVER\npublic static final @com.android.internal.util.DataClass.SuppressConstDefsGeneration int MAX_RESOLVER\nprivate final @android.annotation.NonNull int[] mResolvers\nprivate final  boolean mResolveAsFinal\npublic @android.annotation.NonNull int[] getResolvers()\npublic  boolean shouldResolveAsFinal()\nprivate  void onConstructed()\nprivate  java.lang.String resolversToString()\nclass PreferredDisplayLaunchRuleData extends java.lang.Object implements [android.os.Parcelable]\n@com.android.internal.util.DataClass(genEqualsHashCode=true, genGetters=false, genParcelable=true, genToString=true)")
    @Deprecated
    private void __metadata() {}


    //@formatter:on
    // endregion End of generated code

}
