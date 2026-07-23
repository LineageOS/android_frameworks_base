/*
 * Copyright 2023 The Android Open Source Project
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

import android.annotation.FlaggedApi;
import android.annotation.FloatRange;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.NonNull;

import com.android.window.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Threshold values that are sent with
 * {@link android.view.WindowManager#registerTrustedPresentationListener(IBinder,
 * TrustedPresentationThresholds, Executor, Consumer)}
 */
public final class TrustedPresentationThresholds implements Parcelable {
    /**
     * Signal occlusion based on the trusted presentation thresholds.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_PRESENTATION_STRICT_OCCLUSION)
    public static final int SIGNAL_MODE_TRUSTED_PRESENTATION = 0;

    /**
     * Only signal occlusion when the system is certain that the window is obscured
     * by truly opaque windows.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_PRESENTATION_STRICT_OCCLUSION)
    public static final int SIGNAL_MODE_STRICT_OCCLUSION = 1;

    /**
     * Signal trusted presentation for a {@link android.view.SurfaceControlViewHost} by
     * incorporating host transparent region verification when composited behind its host
     * window in composition order.
     * <p>
     * <b>Verification Requirements & Guarantees:</b>
     * <ul>
     *   <li>The system verifies transparent regions in the host window. Sub-pixel or
     *       negligible cutouts may be ignored during evaluation.</li>
     *   <li><b>Periodic Sampling Guarantee:</b> Unlike default presentation verification
     *       (which continuously evaluates visibility on every composition frame), this mode
     *       relies on periodic sampling (at least several times a second) of host transparent
     *       regions when the {@link android.view.SurfaceControlViewHost} is behind its host
     *       window in composition order. Consequently, this mode provides a
     *       <b>weaker visibility guarantee</b>.</li>
     * </ul>
     */
    @FlaggedApi(Flags.FLAG_VERIFIED_TRANSPARENT_REGION_FOR_TPL)
    public static final int SIGNAL_MODE_VERIFIED_TRANSPARENT_REGION = 2;

    @Hide
    @IntDef(prefix = {"SIGNAL_MODE_"}, value = {
            SIGNAL_MODE_TRUSTED_PRESENTATION,
            SIGNAL_MODE_STRICT_OCCLUSION,
            SIGNAL_MODE_VERIFIED_TRANSPARENT_REGION
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SignalMode {}

    /**
     * The min alpha the Window is required to have to be considered inside the
     * threshold.
     */
    @FloatRange(from = 0f, fromInclusive = false, to = 1f)
    private final float mMinAlpha;

    /**
     * The min fraction of the Window that was presented to the user to be considered
     * inside the threshold.
     */
    @FloatRange(from = 0f, fromInclusive = false, to = 1f)
    private final float mMinFractionRendered;

    /**
     * The time in milliseconds required for the Window to be in the threshold.
     */
    @IntRange(from = 1)
    private final int mStabilityRequirementMs;

    /**
     * The mode that determines when to signal occlusion.
     */
    private final int mSignalMode;

    /**
     * The min alpha the Window is required to have to be considered inside the
     * threshold.
     */
    public @FloatRange(from = 0f, fromInclusive = false, to = 1f) float getMinAlpha() {
        return mMinAlpha;
    }

    /**
     * The min fraction of the Window that was presented to the user to be considered
     * inside the threshold.
     */
    public @FloatRange(from = 0f, fromInclusive = false, to = 1f) float getMinFractionRendered() {
        return mMinFractionRendered;
    }

    /**
     * The time in milliseconds required for the Window to be in the threshold.
     */
    public @IntRange(from = 1) int getStabilityRequirementMillis() {
        return mStabilityRequirementMs;
    }

    /**
     * Returns the mode that determines when to signal occlusion.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_PRESENTATION_STRICT_OCCLUSION)
    public @SignalMode int getSignalMode() {
        return mSignalMode;
    }

    private void checkValid() {
        if (mMinAlpha <= 0 || mMinFractionRendered <= 0 || mStabilityRequirementMs < 1) {
            throw new IllegalArgumentException(
                    "TrustedPresentationThresholds values are invalid");
        }
    }

    /**
     * Creates a new TrustedPresentationThresholds. The default signal mode is
     * {@link #SIGNAL_MODE_TRUSTED_PRESENTATION}.
     *
     * @param minAlpha               The min alpha the Window is required to
     *                               have to be considered inside the
     *                               threshold.
     * @param minFractionRendered    The min fraction of the Window that was presented
     *                               to the user to be considered
     *                               inside the threshold.
     * @param stabilityRequirementMs The time in milliseconds required for the
     *                               Window to be in the threshold.
     */
    public TrustedPresentationThresholds(
            @FloatRange(from = 0f, fromInclusive = false, to = 1f)
            float minAlpha,
            @FloatRange(from = 0f, fromInclusive = false, to = 1f)
            float minFractionRendered,
            @IntRange(from = 1) int stabilityRequirementMs) {
        this(minAlpha, minFractionRendered, stabilityRequirementMs,
                SIGNAL_MODE_TRUSTED_PRESENTATION);
    }

    /**
     * Creates a new TrustedPresentationThresholds.
     *
     * @param minAlpha               The min alpha the Window is required to
     *                               have to be considered inside the
     *                               threshold.
     * @param minFractionRendered    The min fraction of the Window that was presented
     *                               to the user to be considered
     *                               inside the threshold.
     * @param stabilityRequirementMs The time in milliseconds required for the
     *                               Window to be in the threshold.
     * @param signalMode             The mode that determines when to signal occlusion.
     */
    @FlaggedApi(Flags.FLAG_TRUSTED_PRESENTATION_STRICT_OCCLUSION)
    public TrustedPresentationThresholds(
            @FloatRange(from = 0f, fromInclusive = false, to = 1f)
            float minAlpha,
            @FloatRange(from = 0f, fromInclusive = false, to = 1f)
            float minFractionRendered,
            @IntRange(from = 1) int stabilityRequirementMs,
            @SignalMode int signalMode) {
        this.mMinAlpha = minAlpha;
        this.mMinFractionRendered = minFractionRendered;
        this.mStabilityRequirementMs = stabilityRequirementMs;
        this.mSignalMode = signalMode;
        checkValid();
    }

    @Override
    public String toString() {
        return "TrustedPresentationThresholds { "
                + "minAlpha = " + mMinAlpha + ", "
                + "minFractionRendered = " + mMinFractionRendered + ", "
                + "stabilityRequirementMs = " + mStabilityRequirementMs + ", "
                + "signalMode = " + mSignalMode
                + " }";
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeFloat(mMinAlpha);
        dest.writeFloat(mMinFractionRendered);
        dest.writeInt(mStabilityRequirementMs);
        dest.writeInt(mSignalMode);
    }

    @Override
    public int describeContents() {
        return 0;
    }


    @Override
    public int hashCode() {
        return Objects.hash(mMinAlpha, mMinFractionRendered, mStabilityRequirementMs, mSignalMode);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TrustedPresentationThresholds that)) {
            return false;
        }
        return mMinAlpha == that.mMinAlpha
                && mMinFractionRendered == that.mMinFractionRendered
                && mStabilityRequirementMs == that.mStabilityRequirementMs
                && mSignalMode == that.mSignalMode;
    }

    @Hide
    TrustedPresentationThresholds(@NonNull Parcel in) {
        mMinAlpha = in.readFloat();
        mMinFractionRendered = in.readFloat();
        mStabilityRequirementMs = in.readInt();
        mSignalMode = in.readInt();

        checkValid();
    }

    public static final @NonNull Creator<TrustedPresentationThresholds> CREATOR =
            new Creator<TrustedPresentationThresholds>() {
                @Override
                public TrustedPresentationThresholds[] newArray(int size) {
                    return new TrustedPresentationThresholds[size];
                }

                @Override
                public TrustedPresentationThresholds createFromParcel(@NonNull Parcel in) {
                    return new TrustedPresentationThresholds(in);
                }
            };
}
