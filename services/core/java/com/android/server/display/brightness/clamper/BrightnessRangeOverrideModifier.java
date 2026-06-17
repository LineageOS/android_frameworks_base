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
import static com.android.server.display.brightness.BrightnessReason.MODIFIER_RANGE_OVERRIDE;
import static com.android.server.display.brightness.BrightnessUtils.isValidBrightnessValue;

import android.annotation.FloatRange;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManagerInternal.DisplayPowerRequest;
import android.os.Handler;
import android.util.SparseDoubleArray;
import android.util.Log;
import android.util.MathUtils;

import com.android.internal.display.BrightnessSynchronizer;
import com.android.server.display.DisplayBrightnessState;
import com.android.server.display.brightness.clamper.BrightnessClamperController.ClamperChangeListener;
import com.android.server.display.brightness.clamper.BrightnessClamperController.ModifiersAggregatedState;
import com.android.server.display.brightness.clamper.BrightnessClamperController.StatefulModifier;

import java.io.PrintWriter;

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
    private final SparseDoubleArray mMinBrightnessMap = new SparseDoubleArray();
    private final SparseDoubleArray mMaxBrightnessMap = new SparseDoubleArray();
    private final ClamperChangeListener mChangeListener;

    private float mMinBrightness = BRIGHTNESS_MIN;
    private float mMaxBrightness = BRIGHTNESS_MAX;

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
            mApplied = true;
        } else {
            mApplied = false;
        }
    }

    @Override
    public void stop() {
        mStopped = true;
    }

    @Override
    public void dump(PrintWriter writer) {
        writer.println("BrightnessRangeOverrideModifier:");
        StringBuilder map = new StringBuilder("{");
        for (int i = 0; i < mMinBrightnessMap.size(); i++) {
            int reason = mMinBrightnessMap.keyAt(i);
            map.append(reason)
                    .append(":[")
                    .append(mMinBrightnessMap.get(reason, BRIGHTNESS_MIN))
                    .append(",")
                    .append(mMaxBrightnessMap.get(reason, BRIGHTNESS_MAX))
                    .append("],");
        }
        map.append("}");
        writer.println("  mBrightnessRangeMap: " + map);
        writer.println("  mMinBrightness: " + mMinBrightness);
        writer.println("  mMaxBrightness: " + mMaxBrightness);
        writer.println("  mApplied: " + mApplied);
        writer.println("  mStopped: " + mStopped);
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

    public void setBrightnessRange(
            @FloatRange(from = 0f, to = 1f) float min,
            @FloatRange(from = 0f, to = 1f) float max,
            int reason) {
        if (!isValidBrightnessValue(min) || !isValidBrightnessValue(max) || min > max) {
            Log.e(TAG, "Bad value for range " + reason + ": [" + min + ", " + max + "]",
                    new Exception());
            return;
        }

        mHandler.post(
                () -> {
                    float lastMin = mMinBrightness;
                    float lastMax = mMaxBrightness;
                    putBrightnessRange(min, max, reason);
                    reconfigureBrightnessRange();
                    if (!BrightnessSynchronizer.floatEquals(lastMin, mMinBrightness)
                            || !BrightnessSynchronizer.floatEquals(lastMax, mMaxBrightness)) {
                        mChangeListener.onChanged();
                    }
                });
    }

    private void putBrightnessRange(float min, float max, int reason) {
        if (BrightnessSynchronizer.floatEquals(min, BRIGHTNESS_MIN)
                && BrightnessSynchronizer.floatEquals(max, BRIGHTNESS_MAX)) {
            mMinBrightnessMap.delete(reason);
            mMaxBrightnessMap.delete(reason);
        } else {
            mMinBrightnessMap.put(reason, min);
            mMaxBrightnessMap.put(reason, max);
        }
    }

    private void reconfigureBrightnessRange() {
        mMaxBrightness = BRIGHTNESS_MAX;
        for (int i = 0; i < mMaxBrightnessMap.size(); i++) {
            mMaxBrightness = MathUtils.min(mMaxBrightness, (float) mMaxBrightnessMap.valueAt(i));
        }
        mMinBrightness = BRIGHTNESS_MIN;
        for (int i = 0; i < mMinBrightnessMap.size(); i++) {
            mMinBrightness = MathUtils.max(mMinBrightness, (float) mMinBrightnessMap.valueAt(i));
        }
        // Prioritize the max brightness limit.
        mMinBrightness = MathUtils.min(mMinBrightness, mMaxBrightness);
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
}
