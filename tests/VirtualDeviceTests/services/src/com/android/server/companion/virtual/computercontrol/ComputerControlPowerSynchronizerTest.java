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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.os.CancellationSignal;
import android.os.PowerManager;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;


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
    @Mock
    private ScheduledExecutorService mScheduler;
    @Captor
    private ArgumentCaptor<Runnable> mRunnableCaptor;
    @Captor
    private ArgumentCaptor<Consumer<Boolean>> mWindowsDrawnCallbackCaptor;
    private ComputerControlPowerSynchronizer mPowerSync;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        doAnswer((inv) -> {
            ((Runnable) inv.getArguments()[0]).run();
            return null;
        }).when(mScheduler).execute(any(Runnable.class));
        mPowerSync = new ComputerControlPowerSynchronizer(mPowerManagerWakeLock, mCallback,
                mScheduler);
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
        handle.close();
        clearInvocations(mPowerManagerWakeLock);
        clearInvocations(mCallback);

        mPowerSync.close();

        verify(mPowerManagerWakeLock, never()).release();
        verify(mCallback, never()).turnDisplayOff();
    }

    @Test
    public void ensureDisplayOn_successSequence() {
        mPowerSync.notifyDisplayState(false);
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(null, listener);

        // Verify state WAITING_FOR_DISPLAY_ON
        verify(mCallback).turnDisplayOn();

        // Simulate display ON
        mPowerSync.notifyDisplayState(true);

        // Capture and run the delay task (1s)
        verify(mScheduler).schedule(mRunnableCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        mRunnableCaptor.getValue().run();

        // Verify forceWindowDraw was called and simulate completion
        verify(mCallback).forceWindowDraw(mWindowsDrawnCallbackCaptor.capture());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        // Verify listener was notified with true
        verify(listener).accept(true);
    }

    @Test
    public void ensureDisplayOn_shortcutIfDisplayOn() {
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(null, listener);

        verify(listener).accept(true);
    }

    @Test
    public void ensureDisplayOn_concurrentJoining() {
        mPowerSync.notifyDisplayState(false);
        Consumer<Boolean> listener1 = mock(Consumer.class);
        Consumer<Boolean> listener2 = mock(Consumer.class);

        // First call starts the sequence
        mPowerSync.ensureDisplayOn(null, listener1);
        verify(mCallback).turnDisplayOn();

        // Second call while sequence is ongoing should join
        mPowerSync.ensureDisplayOn(null, listener2);
        verify(mCallback, times(2)).turnDisplayOn();

        // Complete the sequence
        mPowerSync.notifyDisplayState(true);

        verify(mScheduler).schedule(mRunnableCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        mRunnableCaptor.getValue().run();

        // Verify forceWindowDraw was called and simulate completion
        verify(mCallback).forceWindowDraw(mWindowsDrawnCallbackCaptor.capture());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        // Verify both listeners were notified
        verify(listener1).accept(true);
        verify(listener2).accept(true);
    }

    @Test
    public void ensureDisplayOn_globalTimeout() {
        mPowerSync.notifyDisplayState(false);
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(null, listener);
        verify(mCallback).turnDisplayOn();

        // Capture the timeout task
        verify(mScheduler).schedule(mRunnableCaptor.capture(),
                org.mockito.ArgumentMatchers.anyLong(), eq(TimeUnit.MILLISECONDS));

        // Run the timeout task
        mRunnableCaptor.getValue().run();

        // Verify listener failed
        verify(listener).accept(false);
    }

    @Test
    public void ensureDisplayOn_forceWindowDrawFailure() {
        mPowerSync.notifyDisplayState(false);
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(null, listener);
        verify(mCallback).turnDisplayOn();

        // Simulate display ON
        mPowerSync.notifyDisplayState(true);

        // Capture and run the delay task (1s)
        verify(mScheduler).schedule(mRunnableCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        mRunnableCaptor.getValue().run();

        // Verify forceWindowDraw was called and simulate failure
        verify(mCallback).forceWindowDraw(mWindowsDrawnCallbackCaptor.capture());
        mWindowsDrawnCallbackCaptor.getValue().accept(false);

        // Verify listener failed
        verify(listener).accept(false);
    }

    @Test
    public void ensureDisplayOn_cancellation() {
        mPowerSync.notifyDisplayState(false);
        CancellationSignal signal = new CancellationSignal();
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(signal, listener);
        verify(mCallback).turnDisplayOn();

        // Cancel the signal
        signal.cancel();

        // The sequence should reset to IDLE. To verify, start a new sequence.
        Consumer<Boolean> listener2 = mock(Consumer.class);
        mPowerSync.ensureDisplayOn(null, listener2);

        // Should call turnDisplayOn
        verify(mCallback, times(2)).turnDisplayOn();
    }

    @Test
    public void ensureDisplayOn_partialCancellation() {
        mPowerSync.notifyDisplayState(false);
        CancellationSignal signal1 = new CancellationSignal();
        Consumer<Boolean> listener1 = mock(Consumer.class);
        Consumer<Boolean> listener2 = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(signal1, listener1);
        mPowerSync.ensureDisplayOn(null, listener2);

        // Cancel the first one
        signal1.cancel();

        // The sequence should NOT reset because listener2 is still there.
        // To verify, complete the sequence and see if listener2 is called.
        mPowerSync.notifyDisplayState(true);

        verify(mScheduler).schedule(mRunnableCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        mRunnableCaptor.getValue().run();

        verify(mCallback).forceWindowDraw(mWindowsDrawnCallbackCaptor.capture());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        verify(listener1, never()).accept(org.mockito.ArgumentMatchers.anyBoolean());
        verify(listener2).accept(true);
    }

    @Test
    public void ensureDisplayOn_closeDuringSequence() {
        mPowerSync.notifyDisplayState(false);
        Consumer<Boolean> listener = mock(Consumer.class);

        mPowerSync.ensureDisplayOn(null, listener);
        verify(mCallback).turnDisplayOn();

        // Close the synchronizer while sequence is active
        mPowerSync.close();

        // Verify pending listeners fail immediately
        verify(listener).accept(false);
    }
}
