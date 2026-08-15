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

package com.android.server.multisensory.playback;

import static org.junit.Assert.assertEquals;

import android.os.multisensory.MultisensoryContinuousEffect;
import android.os.multisensory.MultisensoryContinuousEffectModifier;
import android.os.multisensory.MultisensoryManager;
import android.os.multisensory.MultisensoryVibrationControlPoint;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@SmallTest
@RunWith(JUnit4.class)
public class MultisensorySessionScopeTest {

    private static final int TOKEN_DRAG = MultisensoryManager.TOKEN_DRAG_INDICATOR_CONTINUOUS;
    private static final int TOKEN_DISCRETE = MultisensoryManager.TOKEN_DRAG_INDICATOR_DISCRETE;
    private static final int TOKEN_TAP = MultisensoryManager.TOKEN_TAP_HIGH_EMPHASIS;
    private static final long TEST_WAVEFORM_DURATION_MILLIS = 500L;

    private final FakeMultisensorySessionController mController =
            new FakeMultisensorySessionController();
    private final TestCallbacks mCallbacks = new TestCallbacks();
    private final MultisensorySessionScope mUnderTest =
            new MultisensorySessionScope(mController, mCallbacks);
    private final MultisensoryContinuousEffect mBaseEffect =
            createTestEffect(TEST_WAVEFORM_DURATION_MILLIS);

    // =========================================================================================
    // Initial State Tests
    // =========================================================================================

    @Test
    public void initialState_isIdle() {
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
    }

    // =========================================================================================
    // openSessionForToken Tests
    // =========================================================================================

    @Test
    public void openSessionForToken_whenIdle_transitionsToOpeningAndCreatesSession() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getCreateNewSessionCallCount());
        assertEquals(1, mController.getBeginOpeningSessionTimerCallCount());
        assertEquals(MultisensorySessionScope.OPEN_SESSION_TIMEOUT_MILLIS,
                mController.getOpeningTimeoutMillis());
        assertEquals(TOKEN_DRAG, mController.getLastCreatedTokenConstant());
        assertEquals(mBaseEffect, mController.getLastCreatedBaseEffect());
    }

    @Test
    public void openSessionForToken_whenOpening_diffToken_stopsSessionStopsTimerAndEnqueues() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffect newEffect = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, newEffect);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());
        assertEquals(1, mController.getStopOpenSessionTimerCallCount());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(TOKEN_DISCRETE, mController.getLastCreatedTokenConstant());
        assertEquals(newEffect, mController.getLastCreatedBaseEffect());
    }

    @Test
    public void openSessionForToken_whenOpened_differentToken_stopsActiveSessionAndEnqueues() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        MultisensoryContinuousEffect newEffect = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, newEffect);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(TOKEN_DISCRETE, mController.getLastCreatedTokenConstant());
    }

    @Test
    public void openSessionForToken_whenStarting_differentToken_stopsActiveSessionAndEnqueues() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffect newEffect = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, newEffect);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(TOKEN_DISCRETE, mController.getLastCreatedTokenConstant());
    }

    @Test
    public void openSessionForToken_whenPlaying_diffToken_stopsSessionStopsListenerAndEnqueues() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffect newEffect = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, newEffect);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());
        assertEquals(1, mController.getStopSessionEndListenerCallCount());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(TOKEN_DISCRETE, mController.getLastCreatedTokenConstant());
    }

    @Test
    public void openSessionForToken_whenStopping_updatesQueuedEffect() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();

        MultisensoryContinuousEffect effectB = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, effectB);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffect effectC = createTestEffect(400L);
        mUnderTest.openSessionForToken(TOKEN_TAP, effectC);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(TOKEN_TAP, mController.getLastCreatedTokenConstant());
        assertEquals(effectC, mController.getLastCreatedBaseEffect());
    }

    // =========================================================================================
    // onSessionOpenTimeout Tests
    // =========================================================================================

    @Test
    public void onSessionOpenTimeout_whenOpening_resetsToIdle() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mController.triggerOnSessionOpeningTimeout();

        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
        assertEquals(1, mCallbacks.mSessionOpeningTimeoutCount);
    }

    // =========================================================================================
    // onSessionOpened Tests
    // =========================================================================================

    @Test
    public void onSessionOpened_whenOpening_transitionsToOpenedAndStopsOpenSessionTimer() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mController.triggerOnSessionOpened();

        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopOpenSessionTimerCallCount());
        assertEquals(1, mCallbacks.mSessionOpenedCount);
    }

    // =========================================================================================
    // startSessionForToken & onSessionStarted Tests
    // =========================================================================================

    @Test
    public void startSessionForToken_whenOpened_matchingToken_transitionsToStartingAndCalls() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        mUnderTest.startSessionForToken(TOKEN_DRAG);

        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStartOpenedSessionCallCount());
    }

    @Test
    public void onSessionStarted_whenStarting_transitionsToPlayingAndStartsSessionEndListener() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStarted();

        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStartSessionEndListenerCallCount());
        assertEquals(1, mCallbacks.mSessionStartedCount);
    }

    // =========================================================================================
    // modifySessionForToken Tests
    // =========================================================================================

    @Test
    public void modifySessionForToken_whenPlaying_matchingToken_dispatchesModifiers() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffectModifier modifier =
                new MultisensoryContinuousEffectModifier(
                        MultisensoryContinuousEffectModifier.TARGET_PARAMETER_INTENSITY);
        modifier.setModifierValue(0.8f);

        mUnderTest.modifySessionForToken(TOKEN_DRAG, List.of(modifier));

        assertEquals(1, mController.getModifiedSessions().size());
        assertEquals(1, mController.getModifiedSessions().get(0).size());
    }

    // =========================================================================================
    // stopSessionForToken Tests
    // =========================================================================================

    @Test
    public void stopSessionForToken_whenOpening_matchingToken_stopsTimerAndSession() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mUnderTest.stopSessionForToken(TOKEN_DRAG);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopOpenSessionTimerCallCount());
        assertEquals(1, mController.getStopActiveSessionCallCount());
    }

    @Test
    public void stopSessionForToken_whenOpened_matchingToken_stopsSession() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        mUnderTest.stopSessionForToken(TOKEN_DRAG);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());
    }

    @Test
    public void stopSessionForToken_whenStarting_matchingToken_stopsSession() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        mUnderTest.stopSessionForToken(TOKEN_DRAG);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopActiveSessionCallCount());
    }

    @Test
    public void stopSessionForToken_whenPlaying_matchingToken_stopsListenerAndSession() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        mUnderTest.stopSessionForToken(TOKEN_DRAG);

        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());
        assertEquals(1, mController.getStopSessionEndListenerCallCount());
        assertEquals(1, mController.getStopActiveSessionCallCount());
    }

    // =========================================================================================
    // onSessionStopped Tests
    // =========================================================================================

    @Test
    public void onSessionStopped_whenStopping_withoutQueuedEffect_resetsToIdle() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.stopSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
        assertEquals(1, mCallbacks.mSessionStoppedCount);
    }

    @Test
    public void onSessionStopped_whenStopping_withQueuedEffect_createsNewSessionForQueuedToken() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();

        MultisensoryContinuousEffect newEffect = createTestEffect(300L);
        mUnderTest.openSessionForToken(TOKEN_DISCRETE, newEffect);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStopped();

        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());
        assertEquals(2, mController.getCreateNewSessionCallCount());
        assertEquals(2, mController.getBeginOpeningSessionTimerCallCount());
        assertEquals(TOKEN_DISCRETE, mController.getLastCreatedTokenConstant());
        assertEquals(newEffect, mController.getLastCreatedBaseEffect());
    }

    // =========================================================================================
    // onSessionDataEnd Tests
    // =========================================================================================

    @Test
    public void onSessionDataEnd_whenPlaying_resetsToIdle() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        mController.triggerOnSessionDataEnd();

        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
        assertEquals(1, mCallbacks.mSessionDataEndCount);
    }

    // =========================================================================================
    // onSessionFailure Tests
    // =========================================================================================

    @Test
    public void onSessionFailure_resetsToIdleFromAnyState() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mController.triggerOnSessionFailure();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
        assertEquals(1, mCallbacks.mSessionFailureCount);

        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        mController.triggerOnSessionFailure();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());

        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        mController.triggerOnSessionFailure();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());

        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mController.triggerOnSessionOpened();
        mUnderTest.startSessionForToken(TOKEN_DRAG);
        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        mController.triggerOnSessionFailure();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());

        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        mUnderTest.stopSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        mController.triggerOnSessionFailure();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
    }

    // =========================================================================================
    // Full Sequential Lifecycle Tests
    // =========================================================================================

    @Test
    public void openStartAndStopSession_sequentialLifecycle_transitionsToIdle() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        MultisensoryContinuousEffectModifier modifier = new MultisensoryContinuousEffectModifier(
                MultisensoryContinuousEffectModifier.TARGET_PARAMETER_INTENSITY);
        modifier.setModifierValue(0.5f);
        mUnderTest.modifySessionForToken(TOKEN_DRAG, List.of(modifier));
        assertEquals(1, mController.getModifiedSessions().size());

        mUnderTest.stopSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STOPPING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStopped();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
    }

    @Test
    public void openStartAndDataEndSession_sequentialLifecycle_transitionsToIdle() {
        mUnderTest.openSessionForToken(TOKEN_DRAG, mBaseEffect);
        assertEquals(MultisensorySessionScope.STATE_OPENING, mUnderTest.getCurrentState());

        mController.triggerOnSessionOpened();
        assertEquals(MultisensorySessionScope.STATE_OPENED, mUnderTest.getCurrentState());

        mUnderTest.startSessionForToken(TOKEN_DRAG);
        assertEquals(MultisensorySessionScope.STATE_STARTING, mUnderTest.getCurrentState());

        mController.triggerOnSessionStarted();
        assertEquals(MultisensorySessionScope.STATE_PLAYING, mUnderTest.getCurrentState());

        mController.triggerOnSessionDataEnd();
        assertEquals(MultisensorySessionScope.STATE_IDLE, mUnderTest.getCurrentState());
    }

    // =========================================================================================
    // Helpers
    // =========================================================================================

    private static MultisensoryContinuousEffect createTestEffect(long durationMillis) {
        MultisensoryContinuousEffect effect = new MultisensoryContinuousEffect();
        MultisensoryVibrationControlPoint start = new MultisensoryVibrationControlPoint();
        start.timeMillis = 0;
        start.amplitude = 0f;
        start.frequencyHz = 100f;

        MultisensoryVibrationControlPoint end = new MultisensoryVibrationControlPoint();
        end.timeMillis = (int) durationMillis;
        end.amplitude = 1f;
        end.frequencyHz = 100f;

        effect.controlPoints = List.of(start, end);
        return effect;
    }

    private class TestCallbacks implements MultisensorySessionController.Callbacks {
        private int mSessionOpenedCount = 0;
        private int mSessionStartedCount = 0;
        private int mSessionStoppedCount = 0;
        private int mSessionOpeningTimeoutCount = 0;
        private int mSessionFailureCount = 0;
        private int mSessionDataEndCount = 0;

        @Override
        public void onSessionOpeningTimeout() {
            mSessionOpeningTimeoutCount++;
            mUnderTest.onSessionOpenTimeout();
        }

        @Override
        public void onSessionOpened() {
            mSessionOpenedCount++;
            mUnderTest.onSessionOpened();
        }

        @Override
        public void onSessionStarted() {
            mSessionStartedCount++;
            mUnderTest.onSessionStarted();
        }

        @Override
        public void onSessionStopped() {
            mSessionStoppedCount++;
            mUnderTest.onSessionStopped();
        }

        @Override
        public void onSessionFailure() {
            mSessionFailureCount++;
            mUnderTest.onSessionFailure();
        }

        @Override
        public void onSessionDataEnd() {
            mSessionDataEndCount++;
            mUnderTest.onSessionDataEnd();
        }
    }
}
