/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.display.brightness.clamper;

import static android.os.PowerManager.BRIGHTNESS_MAX;
import static android.os.PowerManager.BRIGHTNESS_MIN;

import static com.android.server.display.DisplayBrightnessState.CUSTOM_ANIMATION_DURATION_NOT_SET;
import static com.android.server.display.brightness.BrightnessReason.MODIFIER_RANGE_OVERRIDE;
import static com.android.server.display.brightness.BrightnessUtils.isValidBrightnessValue;

import android.hardware.display.DisplayManagerInternal.DisplayPowerRequest;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.MathUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.display.BrightnessSynchronizer;
import com.android.server.display.DisplayBrightnessState;
import com.android.server.display.brightness.BrightnessRangeOverride;
import com.android.server.display.brightness.clamper.BrightnessClamperController.ClamperChangeListener;
import com.android.server.display.brightness.clamper.BrightnessClamperController.ModifiersAggregatedState;
import com.android.server.display.brightness.clamper.BrightnessClamperController.StatefulModifier;

import java.io.PrintWriter;
import java.util.NoSuchElementException;

/**
 * Modifier that applies brightness override in the form of a range, without modifying the overall
 * brightness range of the display.
 *
 * <p>This is defined as a separate modifier from the
 * {@link com.android.server.display.brightness.strategy.OverrideBrightnessStrategy} to ensure the
 * range limits are only applied when needed. If the strategies choose a brightness value within
 * the range then the value will be preserved, but if it is outside the range then it'll be clamped.
 *
 * <p>Multiple range overrides can be applied at the same time by using different reasons.
 */
class BrightnessRangeOverrideModifier implements BrightnessStateModifier, StatefulModifier {
    private static final String TAG = "BrightnessRangeOverrideModifier";

    private final Handler mHandler;
    private final SparseArray<ActiveOverride> mOverrides = new SparseArray<>();
    private final ClamperChangeListener mChangeListener;

    private float mMinBrightness = BRIGHTNESS_MIN;
    private float mMaxBrightness = BRIGHTNESS_MAX;

    private boolean mOverridePending = false;
    private long mPendingAnimationDurationMillis = CUSTOM_ANIMATION_DURATION_NOT_SET;

    private boolean mApplied = false;
    private boolean mStopped = false;

    BrightnessRangeOverrideModifier(Handler handler, ClamperChangeListener listener) {
        mHandler = handler;
        mChangeListener = listener;
    }

    @Override
    public void apply(DisplayPowerRequest request, DisplayBrightnessState.Builder stateBuilder) {
        float brightness = stateBuilder.getBrightness();
        if (shouldApply(brightness)) {
            stateBuilder.setBrightness(
                    MathUtils.constrain(brightness, mMinBrightness, mMaxBrightness));
            stateBuilder.getBrightnessReason().addModifier(MODIFIER_RANGE_OVERRIDE);
            // set custom or fast change when a pending override is activated, even if the modifier
            // was already being applied. This allows range updates to also apply custom animations.
            // Once activated let other strategies/modifiers set animation duration fields.
            if (mOverridePending) {
                applyCustomAnimationDuration(stateBuilder);
            }
            mApplied = true;
        } else {
            // set custom or fast change only when modifier is first deactivated.
            // Once deactivated let other strategies/modifiers set animation duration fields.
            if (mApplied) {
                applyCustomAnimationDuration(stateBuilder);
            }
            mApplied = false;
        }
        // Pending override must be cleared even when it's not applied.
        // It should only be applied the first time the range override is set/unset.
        mPendingAnimationDurationMillis = CUSTOM_ANIMATION_DURATION_NOT_SET;
        mOverridePending = false;
    }

    @Override
    public void stop() {
        mStopped = true;
    }

    @Override
    public void dump(PrintWriter writer) {
        writer.println("BrightnessRangeOverrideModifier:");
        writer.println("  mMinBrightness: " + mMinBrightness);
        writer.println("  mMaxBrightness: " + mMaxBrightness);
        writer.println("  mApplied: " + mApplied);
        writer.println("  mStopped: " + mStopped);
        writer.println("  mOverridePending: " + mOverridePending);
        writer.println("  mPendingAnimationDurationMillis: " + mPendingAnimationDurationMillis);
        writer.println("  Overrides:");
        for (int i = 0; i < mOverrides.size(); i++) {
            writer.println("    " + mOverrides.valueAt(i));
        }
    }

    @Override
    public boolean shouldListenToLightSensor() {
        return false;
    }

    @Override
    public void setAmbientLux(float lux) {
        // noop
    }

    @Override
    public void applyStateChange(ModifiersAggregatedState aggregatedState) {
        if (shouldApply()) {
            if (mMinBrightness > aggregatedState.mMinOverrideBrightness) {
                aggregatedState.mMinOverrideBrightness = mMinBrightness;
            }
            if (mMaxBrightness < aggregatedState.mMaxOverrideBrightness) {
                aggregatedState.mMaxOverrideBrightness = mMaxBrightness;
            }
        }
    }

    public void setBrightnessRange(BrightnessRangeOverride request) {
        if (!isValidBrightnessValue(request.minBrightness())
                || !isValidBrightnessValue(request.maxBrightness())
                || request.minBrightness() > request.maxBrightness()) {
            Slog.e(TAG, "Bad brightness range override: " + request, new Exception());
            return;
        }
        mHandler.post(
                () -> {
                    putRequest(request);
                    boolean isUpdated = reconfigureBrightnessRange();
                    if (isUpdated) {
                        // Always reset the custom duration when a new request updates the range.
                        mOverridePending = true;
                        mPendingAnimationDurationMillis = request.hasCustomAnimationDuration()
                                ? request.animationDurationMillis()
                                : CUSTOM_ANIMATION_DURATION_NOT_SET;
                    }
                });
    }

    private void putRequest(BrightnessRangeOverride request) {
        int reason = request.reason();
        ActiveOverride oldOverride = mOverrides.get(reason);

        if (!request.isFullBrightnessRange()
                && oldOverride != null
                && oldOverride.isSameToken(request)) {
            // Same client is updating the override range, keep link to death and update request.
            oldOverride.updateOverrideRequest(request);
            return;
        }

        // If client is requesting full brightness range then remove it by setting it to null.
        ActiveOverride newOverride =
                request.isFullBrightnessRange() ? null : new ActiveOverride(request);

        try {
            // First try to link to new client token, request will be ignored if this fails.
            if (newOverride != null) {
                newOverride.linkToDeath();
            }
            // Unlink and remove old override for same reason, new request was successfully linked.
            if (oldOverride != null) {
                oldOverride.unlinkToDeath();
                mOverrides.delete(reason);
            }
            // Save new override.
            if (newOverride != null) {
                mOverrides.put(reason, newOverride);
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to link to death, ignoring request " + newOverride, e);
        }
    }

    private boolean reconfigureBrightnessRange() {
        float lastMin = mMinBrightness;
        float lastMax = mMaxBrightness;
        mMinBrightness = BRIGHTNESS_MIN;
        mMaxBrightness = BRIGHTNESS_MAX;
        for (int i = 0; i < mOverrides.size(); i++) {
            BrightnessRangeOverride override = mOverrides.valueAt(i).mRequest;
            mMinBrightness = MathUtils.max(mMinBrightness, override.minBrightness());
            mMaxBrightness = MathUtils.min(mMaxBrightness, override.maxBrightness());
        }
        // Prioritize the max brightness limit.
        mMinBrightness = MathUtils.min(mMinBrightness, mMaxBrightness);
        // Notify if range has changed.
        if (!BrightnessSynchronizer.floatEquals(lastMin, mMinBrightness)
                || !BrightnessSynchronizer.floatEquals(lastMax, mMaxBrightness)) {
            mChangeListener.onChanged();
            return true;
        }
        return false;
    }

    private void applyCustomAnimationDuration(DisplayBrightnessState.Builder stateBuilder) {
        if (mPendingAnimationDurationMillis == CUSTOM_ANIMATION_DURATION_NOT_SET) {
            stateBuilder.setIsSlowChange(false);
        } else {
            stateBuilder.setCustomAnimationDurationMillis(mPendingAnimationDurationMillis);
        }
    }

    private boolean shouldApply() {
        return !mStopped
                && (!BrightnessSynchronizer.floatEquals(mMinBrightness, BRIGHTNESS_MIN)
                        || !BrightnessSynchronizer.floatEquals(mMaxBrightness, BRIGHTNESS_MAX));
    }

    private boolean shouldApply(float brightness) {
        // mMinBrightness < mMaxBrightness is always true so here we only need to check if the
        // at least one of the bounds is set and the brightness is outside the range.
        return shouldApply() && (brightness < mMinBrightness || brightness > mMaxBrightness);
    }

    /** Helper class to track active overrides and link to client token death. */
    private final class ActiveOverride implements IBinder.DeathRecipient {
        BrightnessRangeOverride mRequest;

        ActiveOverride(BrightnessRangeOverride request) {
            mRequest = request;
        }

        boolean isSameToken(BrightnessRangeOverride request) {
            return mRequest.token().equals(request.token());
        }

        void updateOverrideRequest(BrightnessRangeOverride newRequest) {
            mRequest = newRequest;
        }

        @Override
        public void binderDied() {
            mHandler.post(() -> {
                final int reason = mRequest.reason();
                ActiveOverride override = mOverrides.get(reason);
                if (override == null || !override.isSameToken(mRequest)) {
                    // Active override for this reason is no longer from the same client, ignore it.
                    return;
                }
                mOverrides.delete(reason);
                reconfigureBrightnessRange();
            });
        }

        void linkToDeath() throws RemoteException {
            mRequest.token().linkToDeath(this, 0);
        }

        void unlinkToDeath() {
            try {
                mRequest.token().unlinkToDeath(this, 0);
            } catch (NoSuchElementException e) {
                Slog.e(TAG, "Failed to unlink to death", e);
            }
        }

        @Override
        public String toString() {
            return mRequest.toString();
        }
    }
}
