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

package com.android.server.security.trusttoken;

import android.annotation.NonNull;
import android.os.OutcomeReceiver;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.Clock;

import java.io.PrintWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * This class tracks the token usage between refills and adjust the target inventory accordingly.
 *
 * <p>It increases the target if the usage is too high, and decreases the target if the usage is too
 * low. The target is capped by a minimum and a maximum.
 *
 * <p>Besides the target, the interval between refills are adjusted implicitly. The interval
 * decreases with the usage through refills triggered by low inventory. The period increases by
 * skipped refills.
 *
 * <p>Both the inventory target and the refill interval are used because it's optimal for one refill
 * to have a moderate size. A refill too small has too much overhead compared to the tokens it
 * fetch. A refill too large may cause janks or drain the entropy pool.
 *
 * <p>Note that while the target is adjusted based on the usage. The refill is based on the
 * inventory and the target. This is more robust and allows for skipped refills and refills not
 * tracked by this object.
 */
final class TrustTokenAdaptiveRefill {
    private static final String TAG = "TrustTokenAdaptiveRefill";

    @VisibleForTesting static final int MIN_TARGET_INVENTORY = 100;
    private static final int MAX_TARGET_INVENTORY = 1500;
    // The ratio determines whether the target inventory is too high compared to the usage. If the
    // token used in a refill period is less than (1 - OVER_REFILL_RATIO) * targetInventory, the
    // target should be decreased.
    private static final double OVER_REFILL_RATIO = 0.9;
    // The ratio determines whether the target inventory is too low compared to the usage. If the
    // token used in a refill period is more than (1 - UNDER_REFILL_RATIO) * targetInventory, the
    // target should be increased.
    private static final double UNDER_REFILL_RATIO = 0.2;
    // The multiplier controls how fast to increase the target.
    private static final double INCREASE_REFILL_TARGET_MULTIPLIER = 2.0;
    // The multiplier controls how fast to decrease the target.
    private static final double DECREASE_REFILL_TARGET_MULTIPLIER = 0.9;
    // The threshold of low inventory with regarding to the target inventory.
    private static final double LOW_INVENTORY_RATIO = 0.1;
    // Refill additional tokens to replace the ones expiring within REFILL_EXPIRATION_BUFFER.
    private static final Duration REFILL_EXPIRATION_BUFFER = Duration.ofDays(3);

    private final TrustTokenDatabase mDatabase;
    private final TrustTokenRefreshService.Scheduler mRefillScheduler;
    private final AtomicInteger mTokenUsed = new AtomicInteger(0);
    private final AtomicInteger mEstimatedInventory = new AtomicInteger(0);
    private int mTargetInventory = MIN_TARGET_INVENTORY;
    // The lock to ensure mTokenUsed, mTargetInventory are updated atomically during
    // the refill.
    private final Object mLock = new Object();

    private final Clock mClock;

    TrustTokenAdaptiveRefill(
            Clock clock,
            TrustTokenDatabase database,
            TrustTokenRefreshService.Scheduler refillScheduler) {
        mDatabase = database;
        mRefillScheduler = refillScheduler;
        int inventory = mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE);
        Integer targetInventory = mDatabase.getTargetInventory();
        if (targetInventory == null) {
            targetInventory = MIN_TARGET_INVENTORY;
        } else {
            // Try to recover the number of used tokens. Note that the inventory can be above the
            // target, since we may refill additional tokens if the current inventory is going to
            // expire soon.
            mTokenUsed.set(Math.max(targetInventory - inventory, 0));
        }
        mTargetInventory = targetInventory;
        mEstimatedInventory.set(inventory);
        mClock = clock;
    }

    void onTokenUsed() {
        mTokenUsed.incrementAndGet();
        if (mEstimatedInventory.decrementAndGet() < mTargetInventory * LOW_INVENTORY_RATIO) {
            mRefillScheduler.scheduleAdaptiveRefresh();
        }
    }

    @FunctionalInterface
    interface RefillFunction {
        void refill(int num, OutcomeReceiver<Void, Throwable> callback);
    }

    void refill(RefillFunction refillFunction, OutcomeReceiver<Void, Throwable> callback) {
        int newTarget;
        synchronized (mLock) {
            newTarget = adjustTarget(mTokenUsed.get(), mTargetInventory);
        }
        // Take expiring tokens into consideration.
        int predictedInventory =
                mDatabase.countTrustTokenSetsValidAfter(
                        TrustTokenSet.TYPE_VERIFIED_DEVICE,
                        Instant.ofEpochMilli(mClock.currentTimeMillis())
                                .plus(REFILL_EXPIRATION_BUFFER));
        int numToRefill = Math.max(newTarget - predictedInventory, 0);
        Slog.i(TAG, "Refilling " + numToRefill + " tokens, target inventory: " + newTarget);
        if (numToRefill == 0) {
            Slog.i(TAG, "Skipping the refill");
            synchronized (mLock) {
                persistNewTarget(newTarget);
            }
            callback.onResult(null);
            return;
        }
        OutcomeReceiver<Void, Throwable> wrappedCallback =
                new OutcomeReceiver<Void, Throwable>() {
                    @Override
                    public void onResult(Void result) {
                        synchronized (mLock) {
                            persistNewTarget(newTarget);
                        }
                        mEstimatedInventory.getAndUpdate((v) -> Math.max(v, 0) + numToRefill);
                        callback.onResult(result);
                    }

                    @Override
                    public void onError(Throwable error) {
                        callback.onError(error);
                    }
                };
        refillFunction.refill(numToRefill, wrappedCallback);
    }

    void dump(@NonNull PrintWriter fout) {
        fout.println("targetInventory: " + mTargetInventory);
        fout.println("tokenUsed: " + mTokenUsed.get());
        fout.println("estimatedInventory: " + mEstimatedInventory.get());
    }

    @GuardedBy("mLock")
    private int adjustTarget(int tokenUsed, int currentTarget) {
        if (tokenUsed > currentTarget * (1 - UNDER_REFILL_RATIO)) {
            // Used too many tokens, increase the target.
            return Math.min(
                    (int) (currentTarget * INCREASE_REFILL_TARGET_MULTIPLIER),
                    MAX_TARGET_INVENTORY);
        } else if (tokenUsed < currentTarget * (1 - OVER_REFILL_RATIO)) {
            // Used too few tokens, decrease the target.
            return Math.max(
                    (int) (currentTarget * DECREASE_REFILL_TARGET_MULTIPLIER),
                    MIN_TARGET_INVENTORY);
        } else {
            return currentTarget;
        }
    }

    @GuardedBy("mLock")
    private void persistNewTarget(int newTarget) {
        Slog.i(TAG, "Adjusting the target inventory from " + mTargetInventory + " to " + newTarget);
        mTargetInventory = newTarget;
        mDatabase.updateTargetInventory(newTarget);
        mTokenUsed.set(0);
    }
}
