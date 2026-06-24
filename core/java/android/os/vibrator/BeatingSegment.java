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

package android.os.vibrator;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.TestApi;
import android.os.Parcel;
import android.os.VibrationEffect;
import android.os.VibratorInfo;
import android.util.MathUtils;

import com.android.internal.util.Preconditions;

import java.util.Locale;
import java.util.Objects;

/**
 * A {@link VibrationEffectSegment} that represents a beating effect segment.
 *
 * <p>A beating effect is created by mixing two sinusoidal signals with similar frequencies,
 * producing a vibration that pulses at the difference of those frequencies (the beats per second).
 * The overall amplitude envelope transitions from a starting amplitude scale to an ending
 * amplitude scale over the specified duration. The start amplitude scale is always 0 for the
 * whole envelope. The carrier
 * frequency (expressed as sharpness) can also be controlled.
 *
 * <p>The amplitude scales and sharpness are expressed by float values in the range [0, 1].
 * The beats per second is expressed by a positive finite float value.
 */
@TestApi
@FlaggedApi(Flags.FLAG_BEATING_EFFECT_API)
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public final class BeatingSegment extends VibrationEffectSegment {
    private final float mStartAmplitudeScale;
    private final float mEndAmplitudeScale;
    private final long mDuration;
    private final float mBeatsPerSecond;
    private final float mSharpness;

    BeatingSegment(@NonNull Parcel in) {
        this(in.readFloat(), in.readFloat(), in.readLong(), in.readFloat(), in.readFloat(),
                in.readLong());
    }

    @Hide
    public BeatingSegment(float startAmplitudeScale, float endAmplitudeScale, long duration,
            float beatsPerSecond, float sharpness) {
        this(startAmplitudeScale, endAmplitudeScale, duration, beatsPerSecond, sharpness, -1);
    }

    /**
     * @param startAmplitudeScale The starting amplitude scale of the segment, in the range [0, 1].
     * @param endAmplitudeScale The ending amplitude scale of the segment, in the range [0, 1].
     * @param duration The duration of the segment in milliseconds. The value must be greater than
     *     0.
     * @param beatsPerSecond The number of beats per second. The value must be greater than 0.
     * @param sharpness The sharpness of the vibration, which maps to the carrier frequency, in the
     *     range [0, 1].
     * @param startTimeMillis The time in milliseconds at which this segment should start within the
     *     overall {@link VibrationEffect}. The default value is -1. When the value is negative, it
     *     means the segment is not the first segment of an atomic event, it is an intermediate
     *     segment.
     */
    @Hide
    public BeatingSegment(
            float startAmplitudeScale,
            float endAmplitudeScale,
            long duration,
            float beatsPerSecond,
            float sharpness,
            long startTimeMillis) {
        super(startTimeMillis);
        mStartAmplitudeScale = startAmplitudeScale;
        mEndAmplitudeScale = endAmplitudeScale;
        mDuration = duration;
        mBeatsPerSecond = beatsPerSecond;
        mSharpness = sharpness;
    }

    public float getStartAmplitudeScale() {
        return mStartAmplitudeScale;
    }

    public float getEndAmplitudeScale() {
        return mEndAmplitudeScale;
    }

    @Override
    public long getDuration() {
        return mDuration;
    }

    public float getBeatsPerSecond() {
        return mBeatsPerSecond;
    }

    public float getSharpness() {
        return mSharpness;
    }

    @Hide
    @Override
    public boolean areVibrationFeaturesSupported(@NonNull VibratorInfo vibratorInfo) {
        // Same as BasicPwleSegment.
        return vibratorInfo.areEnvelopeEffectsSupported();
    }

    @Hide
    @Override
    public boolean isHapticFeedbackCandidate() {
        return true;
    }

    @Hide
    @Override
    public void validate() {
        Preconditions.checkArgumentPositive((float)mDuration,
                "Duration must be greater than zero.");
        Preconditions.checkArgumentInRange(mStartAmplitudeScale, 0f, 1f, "startAmplitudeScale");
        Preconditions.checkArgumentInRange(mEndAmplitudeScale, 0f, 1f, "endAmplitudeScale");
        Preconditions.checkArgumentInRange(mSharpness, 0f, 1f, "sharpness");
        Preconditions.checkArgumentPositive(mBeatsPerSecond,
                "Beats per second must be greater than zero.");
    }

    @Hide
    @NonNull
    @Override
    public BeatingSegment resolve(int defaultAmplitude) {
        return this;
    }

    @Hide
    @NonNull
    @Override
    public BeatingSegment scale(float scaleFactor) {
        float newStartAmplitudeScale = VibrationEffect.scale(mStartAmplitudeScale, scaleFactor);
        float newEndAmplitudeScale = VibrationEffect.scale(mEndAmplitudeScale, scaleFactor);
        if (Float.compare(mStartAmplitudeScale, newStartAmplitudeScale) == 0
                && Float.compare(mEndAmplitudeScale, newEndAmplitudeScale) == 0) {
            return this;
        }
        return new BeatingSegment(newStartAmplitudeScale, newEndAmplitudeScale, mDuration,
                mBeatsPerSecond, mSharpness, getStartTimeMillis());
    }

    @Hide
    @NonNull
    @Override
    public BeatingSegment applyAdaptiveScale(float scaleFactor) {
        float newStartAmplitudeScale = MathUtils.constrain(
                mStartAmplitudeScale * scaleFactor, 0f, 1f);
        float newEndAmplitudeScale = MathUtils.constrain(mEndAmplitudeScale * scaleFactor, 0f, 1f);
        if (Float.compare(mStartAmplitudeScale, newStartAmplitudeScale) == 0
                && Float.compare(mEndAmplitudeScale, newEndAmplitudeScale) == 0) {
            return this;
        }
        return new BeatingSegment(newStartAmplitudeScale, newEndAmplitudeScale, mDuration,
                mBeatsPerSecond, mSharpness, getStartTimeMillis());
    }

    @Hide
    @NonNull
    @Override
    public BeatingSegment applyEffectStrength(int effectStrength) {
        return this;
    }

    @Hide
    @NonNull
    @Override
    public BeatingSegment applyStartTime(long startTimeMillis) {
        return new BeatingSegment(mStartAmplitudeScale, mEndAmplitudeScale, mDuration,
                mBeatsPerSecond, mSharpness, startTimeMillis);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BeatingSegment that = (BeatingSegment) o;
        return Float.compare(that.mStartAmplitudeScale, mStartAmplitudeScale) == 0
                && Float.compare(that.mEndAmplitudeScale, mEndAmplitudeScale) == 0
                && mDuration == that.mDuration
                && Float.compare(that.mBeatsPerSecond, mBeatsPerSecond) == 0
                && Float.compare(that.mSharpness, mSharpness) == 0
                && getStartTimeMillis() == that.getStartTimeMillis();
    }

    @Override
    public int hashCode() {
        return Objects.hash(mStartAmplitudeScale, mEndAmplitudeScale, mDuration, mBeatsPerSecond,
                mSharpness, getStartTimeMillis());
    }

    @Override
    public String toString() {
        return "Beating{"
                + "startAmplitudeScale=" + mStartAmplitudeScale
                + ", endAmplitudeScale=" + mEndAmplitudeScale
                + ", duration=" + mDuration
                + ", beatsPerSecond=" + mBeatsPerSecond
                + ", sharpness=" + mSharpness
                + (getStartTimeMillis() > 0 ? ", startTimeMillis=" + getStartTimeMillis() : "")
                + '}';
    }

    @Hide
    @Override
    public String toDebugString() {
        return String.format(Locale.US,
                "Beating=%dms(amplitudeScale=%.2f to %.2f, %.2f beats/sec, sharpness=%.2f%s)",
                mDuration, mStartAmplitudeScale, mEndAmplitudeScale, mBeatsPerSecond, mSharpness,
                ", startTime=" + getStartTimeMillis());
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(PARCEL_TOKEN_BEATING);
        dest.writeFloat(mStartAmplitudeScale);
        dest.writeFloat(mEndAmplitudeScale);
        dest.writeLong(mDuration);
        dest.writeFloat(mBeatsPerSecond);
        dest.writeFloat(mSharpness);
        dest.writeLong(getStartTimeMillis());
    }

    @NonNull
    public static final Creator<BeatingSegment> CREATOR =
            new Creator<BeatingSegment>() {
                @Override
                public BeatingSegment createFromParcel(Parcel in) {
                    // Skip the type token
                    in.readInt();
                    return new BeatingSegment(in);
                }

                @Override
                public BeatingSegment[] newArray(int size) {
                    return new BeatingSegment[size];
                }
            };
}
