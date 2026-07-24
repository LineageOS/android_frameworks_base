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
 * Memory budget information for an application. These are retrieved from &lt;memory-budget&gt;
 * entries in an app's manifest, and can be obtained through ApplicationInfo.getMemoryBudgets().
 */
@FlaggedApi(android.app.Flags.FLAG_MEMORY_BUDGETS_ENABLED)
@RavenwoodKeepWholeClass
public final class MemoryBudget implements Parcelable {

    /**
     * Indicates that this MemoryBudget can apply to a process that is in the foreground (or in a
     * less important state). This is the default if "state" is not specified in the manifest.
     */
    public static final int STATE_FOREGROUND = 100;

    /**
     * Indicates that this MemoryBudget can apply to a process that is perceptible (or in a less
     * important state).
     */
    public static final int STATE_PERCEPTIBLE = 200;

    /**
     * Indicates that this MemoryBudget can apply to a process that is in the background.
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
     * Indicates that this MemoryBudget is generic, and can apply to any form factor. This is the
     * default if "feature" is not specified in the manifest.
     */
    public static final int FEATURE_UNSPECIFIED = 0;

    /**
     * Indicates that this MemoryBudget applies to the automotive form factor.
     */
    public static final int FEATURE_AUTOMOTIVE = 1;

    /**
     * Indicates that this MemoryBudget applies to the TV form factor.
     */
    public static final int FEATURE_LEANBACK = 2;

    /**
     * Indicates that this MemoryBudget applies to the watch form factor.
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

    private final long mMaxMb;
    // The process states to which this budget applies. States are ordered by importance, with more
    // important states having a lower numeric value. If this process's state is greater (i.e. less
    // important) than the one that this budget specifies, this budget may still apply if a budget
    // doesn't exist for the current state.
    private final @State int mState;
    // The feature to which the budget applies.
    private final @Feature int mFeature;
    // Additional memory needed for each display pixel.  This allows the budget to scale with
    // display size.
    private final long mAdditionalBytesPerDisplayPixel;
    // Additional memory needed per density level,
    // e.g. (N * { ldpi=0.75, mdpi=1.0, hdpi=1.5, xhdpi=2... })
    private final long mAdditionalMbPerDensity;

    /**
     * Calculate the memory budget represented by this MemoryBudget in bytes. The caller may
     * provide a WindowMetrics that is representative of the app's expected UI size
     * (e.g. WindowManager.getCurrentWindowMetrics(), WindowManager.getMaximumWindowMetrics()).
     */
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
     * Returns the memory limit (in MiB) that this MemoryBudget represents.
     */
    public long getMaxMb() {
        return mMaxMb;
    }

    /**
     * Returns the process state that this MemoryBudget applies to.
     */
    public @State int getState() {
        return mState;
    }

    /**
     * Returns the form factor that this MemoryBudget applies to.
     */
    public @Feature int getFeature() {
        return mFeature;
    }

    /**
     * Returns the additional bytes per pixel that this MemoryBudget's limit will be raised by.
     */
    public long getAdditionalBytesPerDisplayPixel() {
        return mAdditionalBytesPerDisplayPixel;
    }

    /**
     * Returns the additional memory (in MiB) that this MemoryBudget's limit will be raised by, based
     * on the screen density of the device. The formula used for calculating the additional memory
     * is (N * { ldpi=0.75, mdpi=1.0, hdpi=1.5, xhdpi=2... }).
     */
    public long getAdditionalMbPerDensity() {
        return mAdditionalMbPerDensity;
    }

    /**
     * Return the name of the state, for debug messages.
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
     * Return whether this is a supported feature.
     */
    @Hide
    public static boolean supportedFeature(int feature) {
        return feature >= 0 && feature <= FEATURE_MAX;
    }

    @Hide
    public MemoryBudget(long maxMb, @State int state) {
        this(maxMb, state, FEATURE_UNSPECIFIED, 0, 0);
    }

    @Hide
    public MemoryBudget(long maxMb, @State int state, long additionalBytesPerDisplayPixel,
            long additionalMbPerDensity) {
        this(maxMb, state, FEATURE_UNSPECIFIED, additionalBytesPerDisplayPixel,
                additionalMbPerDensity);
    }

    @Hide
    public MemoryBudget(long maxMb, @State int state, @Feature int feature,
            long additionalBytesPerDisplayPixel, long additionalMbPerDensity) {
        this.mMaxMb = maxMb;
        this.mState = state;
        this.mFeature = feature;
        this.mAdditionalBytesPerDisplayPixel = additionalBytesPerDisplayPixel;
        this.mAdditionalMbPerDensity = additionalMbPerDensity;
        validate();
    }

    @Hide
    public MemoryBudget(@NonNull MemoryBudget orig) {
        this.mMaxMb = orig.mMaxMb;
        this.mState = orig.mState;
        this.mFeature = orig.mFeature;
        this.mAdditionalBytesPerDisplayPixel = orig.mAdditionalBytesPerDisplayPixel;
        this.mAdditionalMbPerDensity = orig.mAdditionalMbPerDensity;
        validate();
    }

    private MemoryBudget(Parcel source) {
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

    public static final @NonNull Parcelable.Creator<MemoryBudget> CREATOR =
            new Parcelable.Creator<MemoryBudget>() {
                @Override
                public MemoryBudget createFromParcel(Parcel source) {
                    return new MemoryBudget(source);
                }

                @Override
                public MemoryBudget[] newArray(int size) {
                    return new MemoryBudget[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        MemoryBudget that = (MemoryBudget) o;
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
        return "MemoryBudget{maxMb=" + mMaxMb + ", state=" + stateString(mState)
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
     */
    @Hide
    public static void addBudget(List<MemoryBudget> budgetList, MemoryBudget budget) {
        budgetList.removeIf(b -> b.mState == budget.mState && b.mFeature == budget.mFeature);
        if (budgetList.size() >= MAX_BUDGETS) {
            throw new IllegalArgumentException("Too many memory budgets, limit is " + MAX_BUDGETS);
        }
        budgetList.add(budget);
    }
}
