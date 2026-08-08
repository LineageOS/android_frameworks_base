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

package android.content.pm;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.view.WindowMetrics;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;

/**
 * Memory budget information for an application. {@code MemoryBudgetInfo} entries are retrieved from
 * &lt;memory-budget&gt; entries in an application's manifest, and can be obtained through
 * {@link PackageManager#getMemoryBudgets}.
 *
 * <p>
 *
 * A {@code MemoryBudgetInfo} that is declared in the Android manifest sets a ceiling on the memory
 * available to the package or to a process within the package.
 * {@code MemoryBudgetInfo} declarations may appear at the application level and at the
 * process level.  The two are independent and neither overrides the other.  In practice,
 * however, the smaller budget dominates.
 *
 * <p>
 *
 * Every {@code MemoryBudgetInfo} has a state and a feature; these two attributes determine if and
 * when the {@code MemoryBudgetInfo} is applicable.  <ul>
 *
 *  <li> The state is the operational state of the process or the application, and is one of
 * Foreground, Perceptible, or Background.
 *
 *  <li> The feature selects for device form-factor and is one of Unspecified, TV, Auto, and
 * Watch.
 * </ul>
 *
 * A {@code MemoryBudgetInfo} is <em>applicable</em> to a process if its feature is
 * Unspecified or if its feature matches the device's form-factor. A
 * {@code MemoryBudgetInfo} <em>applies</em> to a process if it is applicable to the
 * process and the {@code MemoryBudgetInfo} state is less than or equal to the operational
 * state of the process. Applications also have state, which is roughly the lowest state
 * of any process running in the application.
 *
 * <p>
 * A {@code MemoryBudgetInfo} declares an upper bound on the amount of memory the process or
 * application may use.  The upper bound is computed from three factors:
 * <ul>
 * <li> {@code maxMb} is a baseline amount of memory, expressed in MiB.  This must be positive.
 * <li> {@code additionalBytesPerPixel} is a scaling factor: bytes per display pixel.  This must
 * be non-negative and defaults to zero.
 * <li> {@code additionalMbPerDensity} is a scaling factor: MiB times display density. This must
 * be non-negative and defaults to zero.
 * </ul>
 * The actual limit is calculated as the {@code maxMb} value plus the scale factors applied to the
 * default display of the device.
 *
 * <p>
 *
 * If a process RSS exceeds its declared budget then the kernel will force it to drop memory.
 * This usually means dropping file cache pages but it may also mean that some memory will be
 * moved to swap.  In most cases this happens without any impact on the process, but if the
 * process is actively using more memory than the budget limit, the process will slow down as
 * pages are swapped out and then back in.  In the limit, the process may ANR.
 */
@FlaggedApi(android.app.Flags.FLAG_MEMORY_BUDGETS_ENABLED)
@RavenwoodKeepWholeClass
public final class MemoryBudgetInfo implements Parcelable {

    /**
     * Indicates that this {@code MemoryBudgetInfo} can apply to a process that is in the
     * foreground (or in a less important state). This is the default if "state" is not
     * specified in the manifest.
     */
    public static final int STATE_FOREGROUND = 100;

    /**
     * Indicates that this {@code MemoryBudgetInfo} can apply to a process that is perceptible
     * (or in a less important state).
     */
    public static final int STATE_PERCEPTIBLE = 200;

    /**
     * Indicates that this {@code MemoryBudgetInfo} can apply to a process that is in the
     * background.
     */
    public static final int STATE_BACKGROUND = 300;

    // LINT.IfChange
    @IntDef(prefix = { "STATE_" }, value = {
            STATE_FOREGROUND,
            STATE_PERCEPTIBLE,
            STATE_BACKGROUND
    })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface State {}

    /**
     * Indicates that this {@code MemoryBudgetInfo} is generic, and can apply to any form
     * factor. This is the default if "feature" is not specified in the manifest.
     */
    public static final int FEATURE_UNSPECIFIED = 0;

    /**
     * Indicates that this {@code MemoryBudgetInfo} applies to the automotive form factor.
     */
    public static final int FEATURE_AUTOMOTIVE = 1;

    /**
     * Indicates that this {@code MemoryBudgetInfo} applies to the TV form factor.
     */
    public static final int FEATURE_LEANBACK = 2;

    /**
     * Indicates that this {@code MemoryBudgetInfo} applies to the watch form factor.
     */
    public static final int FEATURE_WATCH = 3;

    private static final int FEATURE_MAX = FEATURE_WATCH;

    @IntDef(prefix = { "FEATURE_" }, value = {
        FEATURE_UNSPECIFIED,
        FEATURE_AUTOMOTIVE,
        FEATURE_LEANBACK,
        FEATURE_WATCH
    })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface Feature {}
    // LINT.ThenChange(/core/res/res/values/attrs_manifest.xml)

    // Upper limits on the values.
    @Hide
    public static final long MAX_MAXMB = 1024 * 1024L;
    @Hide
    public static final long MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL = 4096L;
    @Hide
    public static final long MAX_ADDITIONAL_MB_PER_DENSITY = 4096L;
    // Permit at most 100 budgets in a manifest, to protect against DoS attacks.
    @Hide
    public static final int MAX_BUDGETS = 100;

    private static final long BYTES_PER_MB = 1024 * 1024L;

    // The "baseline" maximum memory allowed by the budget, expressed in MiB.  The value must be
    // positive but less than MAX_MAXMB.  There is no default.
    private final long mMaxMb;

    // The process states to which this budget applies. States are ordered by importance, with more
    // important states having a lower numeric value. If this process's state is greater (i.e. less
    // important) than the one that this budget specifies, this budget may still apply if a budget
    // doesn't exist for the current state.  MemoryBudgetInfo does not have a default but the
    // manifest parser defaults state to STATE_FOREGROUND.
    private final @State int mState;

    // The feature to which the budget applies.  The feature should be one of the @Feature values
    // but that list may expand in the future.  A manifest developed in a future Android release
    // may have a feature that is not in the list.  Use {@link #supportedFeature(int)} to learn
    // if the value is known to this software release.  The default is FEATURE_UNSPECIFIED.
    private final @Feature int mFeature;

    // Additional memory needed for each display pixel.  This allows the budget to scale with
    // display size.  The default is 0.
    private final long mAdditionalBytesPerDisplayPixel;

    // Additional memory needed per density level,
    // e.g. (N * { ldpi=0.75, mdpi=1.0, hdpi=1.5, xhdpi=2... }).  The default is 0.
    private final long mAdditionalMbPerDensity;

    /**
     * Calculate the memory budget represented by this {@code MemoryBudgetInfo} in bytes.
     * The caller may provide a WindowMetrics that is representative of the app's expected
     * UI size (e.g. WindowManager.getCurrentWindowMetrics(),
     * WindowManager.getMaximumWindowMetrics()).
     */
    @Hide
    public long calculateBudgetInBytes(@Nullable WindowMetrics wm) {
        long result = mMaxMb * BYTES_PER_MB;
        if (wm != null) {
            long area = (long) wm.getBounds().width() * wm.getBounds().height();
            result += mAdditionalBytesPerDisplayPixel * area
                      + (long) ((double) mAdditionalMbPerDensity * wm.getDensity() * BYTES_PER_MB);
        }
        return result;
    }

    /**
     * Returns the memory limit (in MiB) that this {@code MemoryBudgetInfo} represents.
     * @return The memory limit (in MiB) that this {@code MemoryBudgetInfo} represents.
     */
    public @IntRange(from = 1, to = MAX_MAXMB) long getMaxMb() {
        return mMaxMb;
    }

    /**
     * Returns the process state in which this {@code MemoryBudgetInfo} applies.
     * @return The process state in which this {@code MemoryBudgetInfo} applies.
     */
    public @State int getState() {
        return mState;
    }

    /**
     * Returns the form factor to which this {@code MemoryBudgetInfo} applies.
     * @return The form factor to which this {@code MemoryBudgetInfo} applies.
     */
    public @Feature int getFeature() {
        return mFeature;
    }

    /**
     * Returns the additional bytes per pixel that this {@code MemoryBudgetInfo}'s limit will
     * be raised by.
     * @return The additionalBytesPerDisplayPixel attribute.
     */
    public @IntRange(from = 0, to = MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL)
            long getAdditionalBytesPerDisplayPixel() {
        return mAdditionalBytesPerDisplayPixel;
    }

    /**
     * Returns the additional memory (in MiB) that this {@code MemoryBudgetInfo}'s limit will
     * be raised by, based on the screen density of the device. The formula used for
     * calculating the additional memory is (N * { ldpi=0.75, mdpi=1.0, hdpi=1.5, xhdpi=2... }).
     * @return The additionalMbPerDensity attribute.
     */
    public @IntRange(from = 0, to = MAX_ADDITIONAL_MB_PER_DENSITY)
            long getAdditionalMbPerDensity() {
        return mAdditionalMbPerDensity;
    }

    /**
     * Return the name of the state, for debug messages.
     * @param state The state for which a name is requested.
     * @return The name of the state; unsupported states return "unknown".
     */
    @Hide
    public static String stateString(int state) {
        return switch (state) {
            case STATE_FOREGROUND -> "foreground";
            case STATE_PERCEPTIBLE -> "perceptible";
            case STATE_BACKGROUND -> "background";
            default -> "unknown";
        };
    }

    /**
     * Return the name of the feature, for debug messages.
     * @param feature The feature for which a name is requested.
     * @return The name of the feature; unsupported features return "unknown".
     */
    @Hide
    public static String featureString(int feature) {
        return switch (feature) {
            case FEATURE_UNSPECIFIED -> "unspecified";
            case FEATURE_AUTOMOTIVE -> "automotive";
            case FEATURE_LEANBACK -> "leanback";
            case FEATURE_WATCH -> "watch";
            default -> "unknown";
        };
    }

    /**
     * Return whether this is a supported feature in the current release.  Features may be added
     * in future Android releases and used in manifests that are then provided to older Android
     * releases.  This function is used to determine if the feature from the manifest is known to
     * the current software release.
     *
     * @param feature An (integer) feature from the Android manifest.
     * @return true if the feature is known to the current software release.
     */
    @Hide
    public static boolean supportedFeature(int feature) {
        return feature >= 0 && feature <= FEATURE_MAX;
    }

    /**
     * Create a new {@code MemoryBudgetInfo} that applies to all form factors (the feature is
     * unspecified).  The additionalBytesPerDisplayPixel attribute is zero and the
     * additionalMbPerDensity attribute is zero, which means there is no additional memory based on
     * the device's display.
     * @param maxMb The memory budget, expressed in MiB.  Must be a positive number less than
     *              MAX_MAXMB.
     * @param state The state in which the budget should be applied.
     */
    @Hide
    public MemoryBudgetInfo(@IntRange(from = 1, to = MAX_MAXMB) long maxMb,
            @State int state) {
        this(maxMb, state, FEATURE_UNSPECIFIED, 0, 0);
    }

    /**
     * Create a new {@code MemoryBudgetInfo} that applies to all form factors (the feature is
     * unspecified).
     * @param maxMb The memory budget, expressed in MiB.
     * @param state The state in which the budget should be applied.
     * @param additionalBytesPerDisplayPixel Additional memory, in bytes, added to the budget for
     *              each display pixel.
     * @param additionalMbPerDensity Additional memory, expressed in MiB, to be multiplied by the
     *              density scale factor of the device. See {@link android.util.DisplayMetrics}
     *              for a definition of display density scale factors.
     */
    @Hide
    public MemoryBudgetInfo(@IntRange(from = 1, to = MAX_MAXMB) long maxMb,
            @State int state,
            @IntRange(from = 0, to = MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL)
            long additionalBytesPerDisplayPixel,
            @IntRange(from = 0, to = MAX_ADDITIONAL_MB_PER_DENSITY)
            long additionalMbPerDensity) {
        this(maxMb, state, FEATURE_UNSPECIFIED, additionalBytesPerDisplayPixel,
                additionalMbPerDensity);
    }

    /**
     * Create a new {@code MemoryBudgetInfo}.
     * @param maxMb The memory budget, expressed in MiB.  Must be a positive number less than
     *              MAX_MAXMB.
     * @param state The state in which the budget should be applied.
     * @param feature The feature for which the budget applies.
     * @param additionalBytesPerDisplayPixel Additional memory, in bytes, added to the budget for
     *              each display pixel.
     * @param additionalMbPerDensity Additional memory, expressed in MiB, to be multiplied by the
     *              density scale factor of the device.
     */
    @Hide
    public MemoryBudgetInfo(@IntRange(from = 1, to = MAX_MAXMB) long maxMb,
            @State int state,
            @Feature int feature,
            @IntRange(from = 0, to = MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL)
            long additionalBytesPerDisplayPixel,
            @IntRange(from = 0, to = MAX_ADDITIONAL_MB_PER_DENSITY)
            long additionalMbPerDensity) {
        this.mMaxMb = maxMb;
        this.mState = state;
        this.mFeature = feature;
        this.mAdditionalBytesPerDisplayPixel = additionalBytesPerDisplayPixel;
        this.mAdditionalMbPerDensity = additionalMbPerDensity;
        validate();
    }

    /**
     * Create a new {@code MemoryBudgetInfo} that is a copy of the argument.
     * @param orig the original {@code MemoryBudgetInfo} object.
     */
    @Hide
    public MemoryBudgetInfo(@NonNull MemoryBudgetInfo orig) {
        this.mMaxMb = orig.mMaxMb;
        this.mState = orig.mState;
        this.mFeature = orig.mFeature;
        this.mAdditionalBytesPerDisplayPixel = orig.mAdditionalBytesPerDisplayPixel;
        this.mAdditionalMbPerDensity = orig.mAdditionalMbPerDensity;
        validate();
    }

    private MemoryBudgetInfo(Parcel source) {
        mMaxMb = source.readLong();
        mState = source.readInt();
        mFeature = source.readInt();
        mAdditionalBytesPerDisplayPixel = source.readLong();
        mAdditionalMbPerDensity = source.readLong();
        validate();
    }

    // Throw an exception if the constructed object is invalid.
    private void validate() {
        if (mMaxMb > MAX_MAXMB || mMaxMb <= 0) {
            throw new IllegalArgumentException("Budget maxMb invalid: " + mMaxMb);
        }
        if (mAdditionalBytesPerDisplayPixel > MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL
                || mAdditionalBytesPerDisplayPixel < 0) {
            throw new IllegalArgumentException("Budget mAdditionalBytesPerDisplayPixel invalid: "
                    + mAdditionalBytesPerDisplayPixel);
        }
        if (mAdditionalMbPerDensity > MAX_ADDITIONAL_MB_PER_DENSITY
                || mAdditionalMbPerDensity < 0) {
            throw new IllegalArgumentException("Budget mAdditionalMbPerDensity invalid: "
                    + mAdditionalMbPerDensity);
        }
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeLong(mMaxMb);
        dest.writeInt(mState);
        dest.writeInt(mFeature);
        dest.writeLong(mAdditionalBytesPerDisplayPixel);
        dest.writeLong(mAdditionalMbPerDensity);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Parcelable.Creator<MemoryBudgetInfo> CREATOR =
            new Parcelable.Creator<MemoryBudgetInfo>() {
                @Override
                public MemoryBudgetInfo createFromParcel(Parcel source) {
                    return new MemoryBudgetInfo(source);
                }

                @Override
                public MemoryBudgetInfo[] newArray(int size) {
                    return new MemoryBudgetInfo[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MemoryBudgetInfo that = (MemoryBudgetInfo) o;
        return mMaxMb == that.mMaxMb && mState == that.mState && mFeature == that.mFeature
                && mAdditionalBytesPerDisplayPixel == that.mAdditionalBytesPerDisplayPixel
                && mAdditionalMbPerDensity == that.mAdditionalMbPerDensity;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mMaxMb, mState, mFeature, mAdditionalBytesPerDisplayPixel,
                mAdditionalMbPerDensity);
    }

    @Override
    public String toString() {
        return "MemoryBudgetInfo{maxMb=" + mMaxMb + ", state=" + stateString(mState)
                + ", feature=" + featureString(mFeature)
                + ", additionalBytesPerDisplayPixel=" + mAdditionalBytesPerDisplayPixel
                + ", additionalMbPerDensity=" + mAdditionalMbPerDensity + "}";
    }

    /**
     * This method adds a budget to a list of budgets.  The incoming budget replaces any existing
     * budgets with the same state and feature. Thus, if there are duplicate budgets in the
     * manifest, the last budget is the one that is saved.
     *
     * The method throws an exception if the list size is at or above MAX_BUDGETS.
     *
     * @param budgetList The list of budgets to be updated.
     * @param budget A budget that must be appended to the list.
     */
    @Hide
    public static void addBudget(List<MemoryBudgetInfo> budgetList, MemoryBudgetInfo budget) {
        budgetList.removeIf(b -> b.mState == budget.mState && b.mFeature == budget.mFeature);
        if (budgetList.size() >= MAX_BUDGETS) {
            throw new IllegalArgumentException("Too many memory budgets, limit is " + MAX_BUDGETS);
        }
        budgetList.add(budget);
    }
}
