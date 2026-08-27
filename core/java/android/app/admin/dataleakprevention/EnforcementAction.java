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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/** Represents the outcome of a rule match. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class EnforcementAction implements Parcelable {
    // Priorities for verdicts. Higher priority means more restrictive.
    @Hide public static final int VERDICT_ALLOWED_PRIORITY = 100_000;
    @Hide public static final int VERDICT_REDACTED_PRIORITY = 800_000;
    @Hide public static final int VERDICT_BLOCKED_PRIORITY = 900_000;

    // LINT.IfChange

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({VERDICT_ALLOWED, VERDICT_BLOCKED, VERDICT_REDACTED})
    public @interface Verdict {}

    /** Allows matching Data Leak Prevention rules. */
    public static final int VERDICT_ALLOWED = 1;

    /** Blocks matching Data Leak Prevention rules. */
    public static final int VERDICT_BLOCKED = 2;

    /**
     * Redacts matching Data Leak Prevention rules.
     *
     * <p>This typically indicates that the data was partially redacted prior to the transfer.
     * Currently, this is only applicable to screen capture events.
     */
    public static final int VERDICT_REDACTED = 3;

    /** The default enforcement action. Permits the data leak event and does not report it. */
    @NonNull @Hide
    public static final EnforcementAction DEFAULT_ALLOW =
            new EnforcementAction(VERDICT_ALLOWED, /* reportingEnabled= */ false);

    private final @Verdict int mVerdict;
    private final boolean mReportingEnabled;
    private final @Nullable String mBriefHelpMessage;
    private final @Nullable String mDetailedHelpMessage;

    /**
     * Creates an {@link EnforcementAction}.
     *
     * @param verdict the verdict of the enforcement action, one of {@link #VERDICT_ALLOWED}, {@link
     *     #VERDICT_BLOCKED}, or {@link #VERDICT_REDACTED}.
     * @param reportingEnabled whether reporting is enabled for this action.
     */
    public EnforcementAction(@Verdict int verdict, boolean reportingEnabled) {
        this(verdict, reportingEnabled, null, null);
    }

    /**
     * Creates an {@link EnforcementAction}.
     *
     * @param verdict the verdict of the enforcement action, one of {@link #VERDICT_ALLOWED}, {@link
     *     #VERDICT_BLOCKED}, or {@link #VERDICT_REDACTED}.
     * @param reportingEnabled whether reporting is enabled for this action.
     * @param briefHelpMessage a brief help message to show the user, or {@code null}. Strings
     *     longer than 50 characters will be truncated.
     * @param detailedHelpMessage a detailed help message to show the user, or {@code null}. Strings
     *     longer than 150 characters will be truncated.
     * @hide
     */
    @Hide
    public EnforcementAction(
            @Verdict int verdict,
            boolean reportingEnabled,
            @Nullable String briefHelpMessage,
            @Nullable String detailedHelpMessage) {
        if (verdict != VERDICT_ALLOWED
                && verdict != VERDICT_BLOCKED
                && verdict != VERDICT_REDACTED) {
            throw new IllegalArgumentException("Invalid verdict: " + verdict);
        }
        mVerdict = verdict;
        mReportingEnabled = reportingEnabled;
        mBriefHelpMessage = safeTruncate(briefHelpMessage, 50);
        mDetailedHelpMessage = safeTruncate(detailedHelpMessage, 150);
    }

    /**
     * Creates an {@link EnforcementAction} with {@link #VERDICT_ALLOWED} that displays help
     * messages to the user while still permitting the data leak event (i.e. "inform mode").
     *
     * @param reportingEnabled whether reporting is enabled for this action.
     * @param briefHelpMessage a brief help message to show the user, or {@code null}. Strings
     *     longer than 50 characters will be truncated.
     * @param detailedHelpMessage a detailed help message to show the user, or {@code null}. Strings
     *     longer than 150 characters will be truncated.
     * @return an {@link EnforcementAction} with {@link #VERDICT_ALLOWED} and the given messages.
     */
    @NonNull
    public static EnforcementAction createAllowWithHelpMessage(
            boolean reportingEnabled,
            @Nullable String briefHelpMessage,
            @Nullable String detailedHelpMessage) {
        return new EnforcementAction(
                VERDICT_ALLOWED, reportingEnabled, briefHelpMessage, detailedHelpMessage);
    }

    private EnforcementAction(Parcel in) {
        mVerdict = in.readInt();
        mReportingEnabled = in.readBoolean();
        mBriefHelpMessage = safeTruncate(in.readString8(), 50);
        mDetailedHelpMessage = safeTruncate(in.readString8(), 150);
    }

    /**
     * Returns the verdict of the enforcement action.
     *
     * @return the verdict of the enforcement action.
     */
    public @Verdict int getVerdict() {
        return mVerdict;
    }

    /**
     * Returns whether reporting is enabled for this enforcement action.
     *
     * @return {@code true} if reporting is enabled, {@code false} otherwise
     */
    public boolean isReportingEnabled() {
        return mReportingEnabled;
    }

    /**
     * Returns a brief help message to be displayed.
     *
     * @return a brief help message, or {@code null} if none is set.
     */
    @Nullable
    public String getBriefHelpMessage() {
        return mBriefHelpMessage;
    }

    /**
     * Returns a detailed help message to be displayed.
     *
     * @return a detailed help message, or {@code null} if none is set.
     */
    @Nullable
    public String getDetailedHelpMessage() {
        return mDetailedHelpMessage;
    }

    /**
     * Returns the restrictiveness score of the enforcement action.
     *
     * <p>The restrictiveness score is used to compare enforcement actions. The higher the score,
     * the more restrictive the action.
     *
     * @return the restrictiveness score of the action
     */
    @Hide
    public int getRestrictivenessScore() {
        int score =
                switch (mVerdict) {
                    case EnforcementAction.VERDICT_BLOCKED ->
                            EnforcementAction.VERDICT_BLOCKED_PRIORITY;
                    case EnforcementAction.VERDICT_REDACTED ->
                            EnforcementAction.VERDICT_REDACTED_PRIORITY;
                    case EnforcementAction.VERDICT_ALLOWED ->
                            EnforcementAction.VERDICT_ALLOWED_PRIORITY;
                    default -> {
                        throw new IllegalArgumentException("Unrecognized verdict: " + mVerdict);
                    }
                };
        if (mReportingEnabled) {
            score += 100;
        }
        return score;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        EnforcementAction that = (EnforcementAction) o;
        return mVerdict == that.mVerdict
                && mReportingEnabled == that.mReportingEnabled
                && Objects.equals(mBriefHelpMessage, that.mBriefHelpMessage)
                && Objects.equals(mDetailedHelpMessage, that.mDetailedHelpMessage);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mVerdict, mReportingEnabled, mBriefHelpMessage, mDetailedHelpMessage);
    }

    @Override
    public String toString() {
        return "EnforcementAction {mVerdict="
                + mVerdict
                + ", mReportingEnabled="
                + mReportingEnabled
                + ", mBriefHelpMessage="
                + mBriefHelpMessage
                + ", mDetailedHelpMessage="
                + mDetailedHelpMessage
                + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mVerdict);
        dest.writeBoolean(mReportingEnabled);
        dest.writeString8(mBriefHelpMessage);
        dest.writeString8(mDetailedHelpMessage);
    }

    private static @Nullable String safeTruncate(@Nullable String s, int maxLength) {
        if (s == null || s.length() <= maxLength) {
            return s;
        }
        int len = maxLength;
        if (Character.isHighSurrogate(s.charAt(len - 1))) {
            len--;
        }
        return s.substring(0, len);
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<EnforcementAction> CREATOR =
            new Parcelable.Creator<EnforcementAction>() {
                @Override
                public EnforcementAction createFromParcel(Parcel in) {
                    return new EnforcementAction(in);
                }

                @Override
                public EnforcementAction[] newArray(int size) {
                    return new EnforcementAction[size];
                }
            };
    // LINT.ThenChange(/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
