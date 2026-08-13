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

package com.android.server.personalcontext;

import android.annotation.NonNull;
import android.os.SystemClock;
import android.provider.DeviceConfig;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Implementation of {@link OperationGovernor} based on {@link DeviceConfig}.
 */
public class OperationGovernorImpl implements OperationGovernor {

    @GuardedBy("this")
    private final Deque<Long> mIncomingHintTimestamps = new ArrayDeque<>();
    private final LongSupplier mClock;

    @GuardedBy("this")
    private long mRateLimitWindowMs;

    @GuardedBy("this")
    private int mMaxAllowedHintsInWindow;

    public OperationGovernorImpl() {
        this(SystemClock::elapsedRealtime);
    }

    @VisibleForTesting
    public OperationGovernorImpl(@NonNull LongSupplier clock) {
        mClock = clock;
        updateConfigValues();
    }

    @Override
    public void start() {
        DeviceConfig.addOnPropertiesChangedListener(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                Runnable::run,
                this::onPropertiesChanged);
        updateConfigValues();
    }

    private synchronized void updateConfigValues() {
        mRateLimitWindowMs = DeviceConfig.getLong(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                FeatureConstants.DEFAULT_RATE_LIMIT_WINDOW_MS);
        mMaxAllowedHintsInWindow = DeviceConfig.getInt(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                FeatureConstants.DEFAULT_MAX_ALLOWED_HINTS_IN_WINDOW);
    }

    private synchronized void onPropertiesChanged(@NonNull DeviceConfig.Properties properties) {
        if (!FeatureConstants.NAMESPACE_PERSONAL_CONTEXT.equals(properties.getNamespace())) {
            return;
        }
        if (properties.getKeyset().contains(FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS)) {
            mRateLimitWindowMs = properties.getLong(
                    FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                    FeatureConstants.DEFAULT_RATE_LIMIT_WINDOW_MS);
        }
        if (properties.getKeyset().contains(FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW)) {
            mMaxAllowedHintsInWindow = properties.getInt(
                    FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                    FeatureConstants.DEFAULT_MAX_ALLOWED_HINTS_IN_WINDOW);
        }
    }

    @Override
    public synchronized boolean checkHintLimitAndRecord(int hintCount) {
        final long now = mClock.getAsLong();

        final long cutoff = now - mRateLimitWindowMs;
        while (!mIncomingHintTimestamps.isEmpty()
                && mIncomingHintTimestamps.peekFirst() < cutoff) {
            mIncomingHintTimestamps.removeFirst();
        }

        if (mMaxAllowedHintsInWindow >= 0) {
            final int candidateTotalHints = mIncomingHintTimestamps.size() + hintCount;
            if (candidateTotalHints > mMaxAllowedHintsInWindow) {
                return false;
            }
        }

        for (int i = 0; i < hintCount; i++) {
            mIncomingHintTimestamps.addLast(now);
        }
        return true;
    }
}
