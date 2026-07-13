/*
 * Copyright (C) 2020 The Android Open Source Project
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

package android.os;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.TestApi;
import android.os.vibrator.Flags;
import android.util.SparseArray;

import com.android.internal.util.Preconditions;

import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;

/**
 * A CombinedVibration describes a combination of haptic effects to be performed by one or more
 * {@link Vibrator Vibrators}.
 *
 * These effects may be any number of things, from single shot vibrations to complex waveforms.
 *
 * @see VibrationEffect
 */
@SuppressWarnings({"ParcelNotFinal", "ParcelCreator"}) // Parcel only extended here.
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public abstract class CombinedVibration implements Parcelable {
    private static final int PARCEL_TOKEN_MONO = 1;
    private static final int PARCEL_TOKEN_STEREO = 2;

    /** Prevent subclassing from outside of the framework. */
    CombinedVibration() {
    }

    /**
     * Create a vibration that plays a single effect on the default vibrator.
     */
    @Hide
    @NonNull
    public static CombinedVibration createDefault(@NonNull VibrationEffect effect) {
        CombinedVibration combined = new Mono(effect, /* isDefaultVibratorTarget= */ true);
        combined.validate();
        return combined;
    }

    /**
     * Create a vibration that plays a single effect in parallel on all available vibrators.
     *
     * <p>This creates a parallel vibration that plays the given {@link VibrationEffect} across all
     * available vibrators on the device at the same time.
     *
     * @param effect The {@link VibrationEffect} to perform.
     * @return The combined vibration representing the effect to be played in parallel on all
     *     vibrators.
     */
    @NonNull
    public static CombinedVibration createParallel(@NonNull VibrationEffect effect) {
        CombinedVibration combined = new Mono(effect, /* isDefaultVibratorTarget= */ false);
        combined.validate();
        return combined;
    }

    /**
     * Start creating a vibration that plays explicit effects in parallel on specific target
     * vibrators.
     *
     * <p>A parallel combination takes one or more {@link VibrationEffect VibrationEffects} mapped
     * to explicit vibrator IDs to be performed simultaneously.
     *
     * @see CombinedVibration.ParallelCombination
     */
    @NonNull
    public static ParallelCombination startParallel() {
        return new ParallelCombination();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Gets the estimated duration of the combined vibration in milliseconds.
     *
     * <p>For parallel combinations this means the maximum duration of any individual {@link
     * VibrationEffect}.
     *
     * <p>For combinations of effects without a defined end (e.g. a Waveform with a non-negative
     * repeat index), this returns Long.MAX_VALUE. For effects with an unknown duration (e.g.
     * Prebaked effects where the length is device and potentially run-time dependent), this returns
     * -1.
     */
    @TestApi
    public abstract long getDuration();

    /**
     * Gets the estimated duration of the combined vibration in milliseconds.
     *
     * <p>For effects with hardware-dependent constants (e.g. primitive compositions), this returns
     * the estimated duration based on the {@link VibratorInfo}. For all other effects this will
     * return the same as {@link #getDuration()}.
     */
    @Hide
    public abstract long getDuration(@Nullable SparseArray<VibratorInfo> vibratorInfos);

    /**
     * Returns true if this effect could represent a touch haptic feedback.
     *
     * <p>It is strongly recommended that an instance of {@link VibrationAttributes} is specified
     * for each vibration, with the correct usage. When a vibration is played with usage UNKNOWN,
     * then this method will be used to classify the most common use case and make sure they are
     * covered by the user settings for "Touch feedback".
     */
    @Hide
    public boolean isHapticFeedbackCandidate() {
        return false;
    }


    /**
     * Returns whether this combined vibration is timeline anchored.
     *
     * <p>A combined vibration is timeline anchored if all its effects are timeline anchored.
     * Parallel combinations require that all effects be either all timeline anchored or all not
     * timeline anchored.
     */
    @Hide
    public abstract boolean isTimelineAnchored();

    @Hide
    public abstract void validate();

    /**
     * Applies given effect transformation with a fixed parameter to each effect in this vibration.
     *
     * @param transformation The vibration effect transformation to be applied to all effects
     * @param param          The fixed parameter to be applied in all effect transformations
     * @return the result of running the given transformation on all effects of this vibration
     */
    @Hide
    public abstract <ParamT> CombinedVibration transform(
            VibrationEffect.Transformation<ParamT> transformation, ParamT param);

    /**
     * Applies given vibrator adapter to each effect in this combined vibration.
     *
     * @param adapter The vibrator adapter to be used on this vibration
     * @return the result of running the given adapter on all effects of this vibration
     */
    @Hide
    public abstract CombinedVibration adapt(VibratorAdapter adapter);

    @Hide
    public abstract boolean hasVibrator(int vibratorId);

    @Hide
    public abstract boolean hasVendorEffects();

    /**
     * Returns a compact version of the {@link #toString()} result for debugging purposes.
     */
    @Hide
    public abstract String toDebugString();

    /**
     * Adapts a {@link VibrationEffect} to a specific device vibrator using the ID.
     *
     * <p>This can be used for adapting effects to the capabilities of the specific device vibrator
     * it's been mapped to by the combined vibration.
     */
    @Hide
    public interface VibratorAdapter {

        /**
         * Return the list of vibrator IDs available on the device, to be used by {@link
         * CombinedVibration} to fan-out individual effects that aren't assigned to a specific
         * vibrator.
         */
        int[] getAvailableVibratorIds();

        /**
         * Returns the list of target vibrator IDs for a given combined vibration.
         *
         * <p>For default vibrations, returns the default target vibrators (such as the primary
         * vibrator when primary routing is active). For parallel vibrations, returns all
         * available vibrators.
         */
        default int[] getTargetVibratorIds(CombinedVibration vibration) {
            return getAvailableVibratorIds();
        }

        /** Adapts a {@link VibrationEffect} to a given vibrator. */
        VibrationEffect adaptToVibrator(int vibratorId, @NonNull VibrationEffect effect);
    }

    /**
     * A combination of haptic effects that should be played in multiple vibrators in parallel.
     *
     * @see CombinedVibration#startParallel()
     */
    public static final class ParallelCombination {

        private final SparseArray<VibrationEffect> mEffects = new SparseArray<>();

        ParallelCombination() {
        }

        /**
         * Add or replace a one shot vibration effect to be performed by the specified vibrator.
         *
         * @param vibratorId The id of the vibrator that should perform this effect.
         * @param effect     The effect this vibrator should play.
         * @return The {@link ParallelCombination} object to enable adding
         * multiple effects in one chain.
         * @see VibrationEffect#createOneShot(long, int)
         */
        @NonNull
        public ParallelCombination addVibrator(int vibratorId, @NonNull VibrationEffect effect) {
            mEffects.put(vibratorId, effect);
            return this;
        }

        /**
         * Combine all of the added effects into a {@link CombinedVibration}.
         *
         * <p>If {@link Flags#compositionApi()} is enabled, all effects added to this combination
         * must be consistent regarding timeline anchoring: they must either all be timeline
         * anchored (see {@link VibrationEffect#isTimelineAnchored()}) or none of them should be.
         *
         * <p>The {@link ParallelCombination} object is still valid after this
         * call, so you can continue adding more effects to it and generating more
         * {@link CombinedVibration}s by calling this method again.
         *
         * @return The {@link CombinedVibration} resulting from combining the added effects to
         * be played in parallel.
         * @throws IllegalStateException if the combination is empty or if it contains a mix of
         *                               timeline anchored and non-timeline anchored effects.
         *
         */
        @NonNull
        public CombinedVibration combine() {
            if (mEffects.size() == 0) {
                throw new IllegalStateException(
                        "Combination must have at least one element to combine.");
            }
            if (Flags.compositionApi()) {
                boolean isAllEffectsTimelineAnchored = true;
                int timelineAnchoredCount = 0;
                for (int i = 0; i < mEffects.size(); i++) {
                    if (mEffects.valueAt(i).isTimelineAnchored()) {
                        timelineAnchoredCount++;
                    } else {
                        isAllEffectsTimelineAnchored = false;
                    }
                }
                if (!isAllEffectsTimelineAnchored && timelineAnchoredCount > 0) {
                    throw new IllegalStateException(
                            "Composed effects with timeline anchoring cannot be combined in"
                                + " parallel with non-timeline anchored effects.");
                }
            }
            CombinedVibration combined = new Stereo(mEffects);
            combined.validate();
            return combined;
        }
    }

    /**
     * Represents a single {@link VibrationEffect} to be performed across vibrators.
     *
     * <p>Note that device-specific configurations may restrict default vibrations to specific
     * target vibrators.
     */
    @TestApi
    public static final class Mono extends CombinedVibration {
        private final VibrationEffect mEffect;
        private final boolean mIsDefaultVibratorTarget;

        Mono(Parcel in) {
            mEffect = VibrationEffect.CREATOR.createFromParcel(in);
            mIsDefaultVibratorTarget = in.dataAvail() > 0 ? in.readBoolean() : false;
        }

        Mono(@NonNull VibrationEffect effect) {
            this(effect, /* isDefaultVibratorTarget= */ false);
        }

        Mono(@NonNull VibrationEffect effect, boolean isDefaultVibratorTarget) {
            mEffect = effect;
            mIsDefaultVibratorTarget = isDefaultVibratorTarget;
        }

        /**
         * Returns true if this vibration is configured for target vibrator routing.
         */
        @Hide
        public boolean isDefaultVibratorTarget() {
            return mIsDefaultVibratorTarget;
        }

        @NonNull
        public VibrationEffect getEffect() {
            return mEffect;
        }

        @Override
        public long getDuration() {
            return mEffect.getDuration();
        }

        @Hide
        @Override
        public long getDuration(@Nullable SparseArray<VibratorInfo> vibratorInfos) {
            if (vibratorInfos == null) {
                return getDuration();
            }
            long maxDuration = 0;
            for (int i = 0; i < vibratorInfos.size(); i++) {
                long duration = mEffect.getDuration(vibratorInfos.valueAt(i));
                if ((duration == Long.MAX_VALUE) || (duration < 0)) {
                    return duration;
                }
                maxDuration = Math.max(maxDuration, duration);
            }
            return maxDuration;
        }

        @Hide
        @Override
        public boolean isHapticFeedbackCandidate() {
            return mEffect.isHapticFeedbackCandidate();
        }

        @Hide
        @Override
        public boolean isTimelineAnchored() {
            return mEffect.isTimelineAnchored();
        }

        @Hide
        @Override
        public void validate() {
            mEffect.validate();
        }

        @Hide
        @Override
        public <ParamT> CombinedVibration transform(
                VibrationEffect.Transformation<ParamT> transformation, ParamT param) {
            VibrationEffect newEffect = transformation.transform(mEffect, param);
            if (mEffect.equals(newEffect)) {
                return this;
            }
            // Make sure the validate methods are triggered
            return mIsDefaultVibratorTarget
                    ? CombinedVibration.createDefault(newEffect)
                    : CombinedVibration.createParallel(newEffect);
        }

        @Hide
        @Override
        public CombinedVibration adapt(VibratorAdapter adapter) {
            ParallelCombination combination = CombinedVibration.startParallel();
            boolean hasSameEffects = true;
            for (int vibratorId : adapter.getTargetVibratorIds(this)) {
                VibrationEffect newEffect = adapter.adaptToVibrator(vibratorId, mEffect);
                if (newEffect == null) {
                    // The vibration effect contains unsupported segments and cannot be played.
                    return null;
                }
                combination.addVibrator(vibratorId, newEffect);
                hasSameEffects &= mEffect.equals(newEffect);
            }
            if (hasSameEffects) {
                return this;
            }
            // Make sure the validate methods are triggered
            return combination.combine();
        }

        @Hide
        @Override
        public boolean hasVibrator(int vibratorId) {
            return true;
        }

        @Hide
        @Override
        public boolean hasVendorEffects() {
            return mEffect instanceof VibrationEffect.VendorEffect;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Mono)) {
                return false;
            }
            Mono other = (Mono) o;
            return mEffect.equals(other.mEffect)
                    && mIsDefaultVibratorTarget == other.mIsDefaultVibratorTarget;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mEffect, mIsDefaultVibratorTarget);
        }

        @Override
        public String toString() {
            return "Mono{mEffect=" + mEffect + ", mIsDefaultVibratorTarget="
                    + mIsDefaultVibratorTarget + '}';
        }

        @Hide
        @Override
        public String toDebugString() {
            // Simplify vibration string, use the single effect to represent it.
            return mEffect.toDebugString();
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel out, int flags) {
            out.writeInt(PARCEL_TOKEN_MONO);
            mEffect.writeToParcel(out, flags);
            out.writeBoolean(mIsDefaultVibratorTarget);
        }

        @NonNull
        public static final Parcelable.Creator<Mono> CREATOR =
                new Parcelable.Creator<Mono>() {
                    @Override
                    public Mono createFromParcel(@NonNull Parcel in) {
                        // Skip the type token
                        in.readInt();
                        return new Mono(in);
                    }

                    @Override
                    @NonNull
                    public Mono[] newArray(int size) {
                        return new Mono[size];
                    }
                };
    }

    /**
     * Represents a set of {@link VibrationEffect VibrationEffects} associated to individual
     * vibrators that should be played at the same time.
     */
    @TestApi
    public static final class Stereo extends CombinedVibration {

        /** Mapping vibrator ids to effects. */
        private final SparseArray<VibrationEffect> mEffects;

        Stereo(Parcel in) {
            int size = in.readInt();
            mEffects = new SparseArray<>(size);
            for (int i = 0; i < size; i++) {
                int vibratorId = in.readInt();
                if (mEffects.indexOfKey(vibratorId) >= 0) {
                    throw new BadParcelableException("Duplicate vibrator id in parcel: "
                            + vibratorId);
                }
                mEffects.put(vibratorId, VibrationEffect.CREATOR.createFromParcel(in));
            }
        }

        Stereo(@NonNull SparseArray<VibrationEffect> effects) {
            mEffects = new SparseArray<>(effects.size());
            for (int i = 0; i < effects.size(); i++) {
                mEffects.put(effects.keyAt(i), effects.valueAt(i));
            }
        }

        /** Effects to be performed in parallel, where each key represents the vibrator id. */
        @NonNull
        public SparseArray<VibrationEffect> getEffects() {
            return mEffects;
        }

        @Override
        public long getDuration() {
            return getDuration(idx -> mEffects.valueAt(idx).getDuration());
        }

        @Hide
        @Override
        public long getDuration(@Nullable SparseArray<VibratorInfo> vibratorInfos) {
            if (vibratorInfos == null) {
                return getDuration();
            }
            return getDuration(idx -> {
                VibrationEffect effect = mEffects.valueAt(idx);
                VibratorInfo info = vibratorInfos.get(mEffects.keyAt(idx));
                return effect.getDuration(info);
            });
        }

        private long getDuration(Function<Integer, Long> durationFn) {
            long maxDuration = Long.MIN_VALUE;
            boolean hasUnknownStep = false;
            for (int i = 0; i < mEffects.size(); i++) {
                long duration = durationFn.apply(i);
                if (duration == Long.MAX_VALUE) {
                    // If any duration is repeating, this combination duration is also repeating.
                    return duration;
                }
                maxDuration = Math.max(maxDuration, duration);
                // If any step is unknown, this combination duration will also be unknown, unless
                // any step is repeating. Repeating vibrations take precedence over non-repeating
                // ones in the service, so continue looping to check for repeating steps.
                hasUnknownStep |= duration < 0;
            }
            if (hasUnknownStep) {
                // If any step is unknown, this combination duration is also unknown.
                return -1;
            }
            return maxDuration;
        }

        @Hide
        @Override
        public boolean isHapticFeedbackCandidate() {
            for (int i = 0; i < mEffects.size(); i++) {
                if (!mEffects.valueAt(i).isHapticFeedbackCandidate()) {
                    return false;
                }
            }
            return true;
        }

        @Hide
        @Override
        public boolean isTimelineAnchored() {
            return mEffects.size() > 0 && mEffects.valueAt(0).isTimelineAnchored();
        }

        @Hide
        @Override
        public void validate() {
            Preconditions.checkArgument(mEffects.size() > 0,
                    "There should be at least one effect set for a combined effect");
            for (int i = 0; i < mEffects.size(); i++) {
                mEffects.valueAt(i).validate();
            }
        }

        @Hide
        @Override
        public <ParamT> CombinedVibration transform(
                VibrationEffect.Transformation<ParamT> transformation, ParamT param) {
            ParallelCombination combination = CombinedVibration.startParallel();
            boolean hasSameEffects = true;
            for (int i = 0; i < mEffects.size(); i++) {
                int vibratorId = mEffects.keyAt(i);
                VibrationEffect effect = mEffects.valueAt(i);
                VibrationEffect newEffect = transformation.transform(effect, param);
                combination.addVibrator(vibratorId, newEffect);
                hasSameEffects &= effect.equals(newEffect);
            }
            if (hasSameEffects) {
                return this;
            }
            // Make sure the validate methods are triggered
            return combination.combine();
        }

        @Hide
        @Override
        public CombinedVibration adapt(VibratorAdapter adapter) {
            ParallelCombination combination = CombinedVibration.startParallel();
            boolean hasSameEffects = true;
            for (int i = 0; i < mEffects.size(); i++) {
                int vibratorId = mEffects.keyAt(i);
                VibrationEffect effect = mEffects.valueAt(i);
                VibrationEffect newEffect = adapter.adaptToVibrator(vibratorId, effect);
                if (newEffect == null) {
                    // The vibration effect contains unsupported segments and cannot be played.
                    return null;
                }
                combination.addVibrator(vibratorId, newEffect);
                hasSameEffects &= effect.equals(newEffect);
            }
            if (hasSameEffects) {
                return this;
            }
            // Make sure the validate methods are triggered
            return combination.combine();
        }

        @Hide
        @Override
        public boolean hasVibrator(int vibratorId) {
            return mEffects.indexOfKey(vibratorId) >= 0;
        }

        @Hide
        @Override
        public boolean hasVendorEffects() {
            for (int i = 0; i < mEffects.size(); i++) {
                if (mEffects.valueAt(i) instanceof VibrationEffect.VendorEffect) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Stereo)) {
                return false;
            }
            Stereo other = (Stereo) o;
            if (mEffects.size() != other.mEffects.size()) {
                return false;
            }
            for (int i = 0; i < mEffects.size(); i++) {
                if (!mEffects.valueAt(i).equals(other.mEffects.get(mEffects.keyAt(i)))) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return mEffects.contentHashCode();
        }

        @Override
        public String toString() {
            return "Stereo{mEffects=" + mEffects + '}';
        }

        @Hide
        @Override
        public String toDebugString() {
            StringJoiner sj = new StringJoiner(",", "Stereo{", "}");
            for (int i = 0; i < mEffects.size(); i++) {
                sj.add(String.format(Locale.ROOT, "vibrator(id=%d): %s",
                        mEffects.keyAt(i), mEffects.valueAt(i).toDebugString()));
            }
            return sj.toString();
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel out, int flags) {
            out.writeInt(PARCEL_TOKEN_STEREO);
            out.writeInt(mEffects.size());
            for (int i = 0; i < mEffects.size(); i++) {
                out.writeInt(mEffects.keyAt(i));
                mEffects.valueAt(i).writeToParcel(out, flags);
            }
        }

        @NonNull
        public static final Parcelable.Creator<Stereo> CREATOR =
                new Parcelable.Creator<Stereo>() {
                    @Override
                    public Stereo createFromParcel(@NonNull Parcel in) {
                        // Skip the type token
                        in.readInt();
                        return new Stereo(in);
                    }

                    @Override
                    @NonNull
                    public Stereo[] newArray(int size) {
                        return new Stereo[size];
                    }
                };
    }

    @NonNull
    public static final Parcelable.Creator<CombinedVibration> CREATOR =
            new Parcelable.Creator<CombinedVibration>() {
                @Override
                public CombinedVibration createFromParcel(Parcel in) {
                    int token = in.readInt();
                    if (token == PARCEL_TOKEN_MONO) {
                        return new Mono(in);
                    } else if (token == PARCEL_TOKEN_STEREO) {
                        return new Stereo(in);
                    } else {
                        throw new IllegalStateException(
                                "Unexpected combined vibration event type token in parcel.");
                    }
                }

                @Override
                public CombinedVibration[] newArray(int size) {
                    return new CombinedVibration[size];
                }
            };
}
