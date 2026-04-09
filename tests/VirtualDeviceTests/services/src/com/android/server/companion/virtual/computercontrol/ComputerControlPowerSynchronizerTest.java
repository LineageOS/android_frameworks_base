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
package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.os.PowerManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Tests for {@link ComputerControlPowerSynchronizer}.
 *
 * Run test: atest ComputerControlPowerSynchronizerTest
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlPowerSynchronizerTest {
    @Mock
    private ComputerControlPowerSynchronizer.Callback mCallback;
    @Mock
    private PowerManager.WakeLock mPowerManagerWakeLock;
    private ComputerControlPowerSynchronizer mPowerSync;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mPowerSync = new ComputerControlPowerSynchronizer(mPowerManagerWakeLock, mCallback);
    }

    @After
    public void tearDown() throws Exception {
        if (mPowerSync != null) {
            mPowerSync.close();
        }
        mMockitoSession.close();
    }

    @Test
    public void obtainInteractionHandle_callsTurnDisplayOn() {
        mPowerSync.obtainInteractionHandle();
        verify(mPowerManagerWakeLock).acquire();
    }

    @Test
    public void obtainInteractionHandle_secondCallDoesNotCallTurnDisplayOnAgain() {
        mPowerSync.obtainInteractionHandle();
        mPowerSync.obtainInteractionHandle();
        verify(mPowerManagerWakeLock, times(1)).acquire();
    }

    @Test
    public void handleClose_withoutShouldTurnOffWhenInactive_doesNotCallTurnOffDisplay() {
        var interactionHandle = mPowerSync.obtainInteractionHandle();
        clearInvocations(mCallback);
        interactionHandle.close();
        verify(mPowerManagerWakeLock).release();
        verify(mCallback, never()).turnDisplayOff();
    }

    @Test
    public void handleClose_multipleHandles_callsTurnOffDisplayOnlyOnLast() {
        mPowerSync.setShouldTurnOffWhenInactive(true);
        var handle1 = mPowerSync.obtainInteractionHandle();
        var handle2 = mPowerSync.obtainInteractionHandle();
        clearInvocations(mPowerManagerWakeLock, mCallback);
        handle1.close();
        verify(mPowerManagerWakeLock, never()).release();
        verify(mCallback, never()).turnDisplayOff();
        handle2.close();
        verify(mPowerManagerWakeLock).release();
        verify(mCallback).turnDisplayOff();
    }

    @Test
    public void handleClose_alreadyClosed_throwsException() {
        var handle = mPowerSync.obtainInteractionHandle();
        handle.close();
        assertThrows(IllegalStateException.class, handle::close);
    }

    @Test
    public void setShouldTurnOffWhenInactive_true_noHandles_callsTurnOffDisplay() {
        mPowerSync.setShouldTurnOffWhenInactive(true);
        verify(mCallback).turnDisplayOff();
    }

    @Test
    public void setShouldTurnOffWhenInactive_true_withHandles_doesNotCallTurnOffDisplay() {
        mPowerSync.obtainInteractionHandle();
        mPowerSync.setShouldTurnOffWhenInactive(true);
        verify(mCallback, never()).turnDisplayOff();
    }

    @Test
    public void setShouldTurnOffWhenInactive_false_noHandle_callsTurnOnDisplay() {
        mPowerSync.setShouldTurnOffWhenInactive(true); // Transition to true first
        clearInvocations(mCallback);

        mPowerSync.setShouldTurnOffWhenInactive(false);
        verify(mCallback).turnDisplayOn();
    }

    @Test
    public void setShouldTurnOffWhenInactive_false_withHandle_doesNotCallTurnOnDisplay() {
        mPowerSync.setShouldTurnOffWhenInactive(true); // Transition to true first
        mPowerSync.obtainInteractionHandle();
        clearInvocations(mCallback);

        mPowerSync.setShouldTurnOffWhenInactive(false);
        verify(mCallback, never()).turnDisplayOn();
    }

    @Test
    public void handleClose_withShouldTurnOffWhenInactive_callsTurnDisplayOff() {
        mPowerSync.setShouldTurnOffWhenInactive(true);
        var handle = mPowerSync.obtainInteractionHandle();
        clearInvocations(mCallback);
        handle.close();
        verify(mCallback).turnDisplayOff();
    }

    @Test
    public void close_afterCloseInteractionHandleCloseDoesNothing() {
        mPowerSync.setShouldTurnOffWhenInactive(true);
        var handle = mPowerSync.obtainInteractionHandle();
        clearInvocations(mPowerManagerWakeLock);
        clearInvocations(mCallback);

        mPowerSync.close();

        handle.close();
        verify(mPowerManagerWakeLock, never()).release();
        verify(mCallback, never()).turnDisplayOff();
    }
}
