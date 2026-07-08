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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.OutcomeReceiver;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.os.Clock;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenAdaptiveRefillTest {
    private TrustTokenDatabase mDatabase;
    private TrustTokenRefreshService.Scheduler mRefillScheduler;
    private Clock mClock;
    private TrustTokenAdaptiveRefill.RefillFunction mRefillFunction;
    private OutcomeReceiver<Void, Throwable> mCallback;

    @Before
    public void setUp() {
        mDatabase = mock(TrustTokenDatabase.class);
        mRefillScheduler = mock(TrustTokenRefreshService.Scheduler.class);
        mClock = mock(Clock.class);
        when(mClock.currentTimeMillis()).thenReturn(1000000L);
        mRefillFunction = mock(TrustTokenAdaptiveRefill.RefillFunction.class);
        doAnswer(
                        invocation -> {
                            OutcomeReceiver<Void, Throwable> cb = invocation.getArgument(1);
                            cb.onResult(null);
                            return null;
                        })
                .when(mRefillFunction)
                .refill(anyInt(), any());
        mCallback = mock(OutcomeReceiver.class);
    }

    @Test
    public void testInit_defaultTargetInventory() {
        when(mDatabase.getTargetInventory()).thenReturn(null);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE)).thenReturn(0);

        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(0);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.refill(mRefillFunction, mCallback);

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction).refill(refillNumCaptor.capture(), any());
        assertThat(refillNumCaptor.getValue())
                .isEqualTo(TrustTokenAdaptiveRefill.MIN_TARGET_INVENTORY);
        ArgumentCaptor<Integer> targetCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mDatabase).updateTargetInventory(targetCaptor.capture());
        assertThat(targetCaptor.getValue()).isGreaterThan(0);
    }

    @Test
    public void testOnTokenUsed_lowInventory() {
        int initialTarget = 200;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE)).thenReturn(1);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(1);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.onTokenUsed();

        verify(mRefillScheduler).scheduleAdaptiveRefresh();

        refill.refill(mRefillFunction, mCallback);

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction).refill(refillNumCaptor.capture(), any());
        assertThat(refillNumCaptor.getValue()).isGreaterThan(initialTarget);
        ArgumentCaptor<Integer> targetCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mDatabase).updateTargetInventory(targetCaptor.capture());
        assertThat(targetCaptor.getValue()).isGreaterThan(initialTarget);

        reset(mRefillScheduler);

        refill.onTokenUsed();

        verify(mRefillScheduler, never()).scheduleAdaptiveRefresh();
    }

    @Test
    public void testOnTokenUsed_highInventory() {
        int initialTarget = 200;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE))
                .thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class)))
                .thenReturn(initialTarget);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.onTokenUsed();

        verify(mRefillScheduler, never()).scheduleAdaptiveRefresh();
    }

    @Test
    public void testRefill_targetIncrease() {
        int initialTarget = 200;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE)).thenReturn(0);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(0);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.refill(mRefillFunction, mCallback);

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction).refill(refillNumCaptor.capture(), any());
        assertThat(refillNumCaptor.getValue()).isGreaterThan(initialTarget);
        ArgumentCaptor<Integer> targetCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mDatabase).updateTargetInventory(targetCaptor.capture());
        assertThat(targetCaptor.getValue()).isGreaterThan(initialTarget);
    }

    @Test
    public void testRefill_targetIncreaseBeyondMaxLimit() {
        when(mDatabase.getTargetInventory()).thenReturn(null);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE)).thenReturn(0);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(0);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        // Make the target increase a large number of times so that it hit the maximum target.
        for (int i = 0; i < 100; i += 1) {
            refill.refill(mRefillFunction, mCallback);
        }

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction, times(100)).refill(refillNumCaptor.capture(), any());
        assertThat(refillNumCaptor.getAllValues().get(99))
                .isEqualTo(refillNumCaptor.getAllValues().get(98));
    }

    @Test
    public void testRefill_targetDecrease() {
        int initialTarget = 1000;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE))
                .thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class)))
                .thenReturn(initialTarget - 50);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        for (int i = 0; i < 50; i++) {
            refill.onTokenUsed();
        }
        refill.refill(mRefillFunction, mCallback);

        verify(mRefillFunction, never()).refill(anyInt(), any());
        ArgumentCaptor<Integer> targetCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mDatabase).updateTargetInventory(targetCaptor.capture());
        assertThat(targetCaptor.getValue()).isLessThan(initialTarget);
    }

    @Test
    public void testRefill_targetDecreaseZeroUsage() {
        int initialTarget = 1000;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE))
                .thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class)))
                .thenReturn(initialTarget - 50);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.refill(mRefillFunction, mCallback);

        verify(mRefillFunction, never()).refill(anyInt(), any());
        ArgumentCaptor<Integer> targetCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mDatabase).updateTargetInventory(targetCaptor.capture());
        assertThat(targetCaptor.getValue()).isLessThan(initialTarget);
    }

    @Test
    public void testRefill_targetDecreaseBeyondMinLimit() {
        int smallTarget = 50;
        when(mDatabase.getTargetInventory()).thenReturn(smallTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE))
                .thenReturn(smallTarget);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(10);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        // Make the target decrease a large number of times so that it hit the minimum target.
        for (int i = 0; i < 100; i += 1) {
            refill.refill(mRefillFunction, mCallback);
        }

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction, times(100)).refill(refillNumCaptor.capture(), any());
        assertThat(refillNumCaptor.getAllValues().get(99))
                .isEqualTo(refillNumCaptor.getAllValues().get(98));
    }

    @Test
    public void testRefill_fail_targetNoChange() {
        int initialTarget = 500;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE)).thenReturn(0);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class))).thenReturn(0);
        doAnswer(
                        invocation -> {
                            OutcomeReceiver<Void, Throwable> cb = invocation.getArgument(1);
                            cb.onError(new RuntimeException("Refill failed"));
                            return null;
                        })
                .when(mRefillFunction)
                .refill(anyInt(), any());

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        refill.refill(mRefillFunction, mCallback);

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction).refill(refillNumCaptor.capture(), any());
        verify(mDatabase, never()).updateTargetInventory(anyInt());
    }

    @Test
    public void testRefill_targetNoChange() {
        int initialTarget = 500;
        when(mDatabase.getTargetInventory()).thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSets(TrustTokenSet.TYPE_VERIFIED_DEVICE))
                .thenReturn(initialTarget);
        when(mDatabase.countTrustTokenSetsValidAfter(anyInt(), any(Instant.class)))
                .thenReturn(initialTarget - 200);

        TrustTokenAdaptiveRefill refill =
                new TrustTokenAdaptiveRefill(mClock, mDatabase, mRefillScheduler);
        for (int i = 0; i < 150; i++) {
            refill.onTokenUsed();
        }
        refill.refill(mRefillFunction, mCallback);

        ArgumentCaptor<Integer> refillNumCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(mRefillFunction).refill(refillNumCaptor.capture(), any());
        verify(mDatabase).updateTargetInventory(initialTarget);
    }
}
