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

import android.os.multisensory.MultisensoryContinuousEffect;
import android.os.multisensory.MultisensoryContinuousEffectModifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Fake implementation of {@link MultisensorySessionController} for unit testing {@link
 * MultisensorySessionScope}.
 */
public class FakeMultisensorySessionController implements MultisensorySessionController {

    private Callbacks mActiveCallbacks;

    private int mLastCreatedTokenConstant = -1;
    private MultisensoryContinuousEffect mLastCreatedBaseEffect;
    private int mCreateNewSessionCallCount = 0;

    private int mStartOpenedSessionCallCount = 0;
    private int mStopActiveSessionCallCount = 0;
    private int mStopOpenSessionTimerCallCount = 0;
    private int mStopSessionEndListenerCallCount = 0;

    private long mOpeningTimeoutMillis = -1;
    private int mBeginOpeningSessionTimerCallCount = 0;
    private int mStartSessionEndListenerCallCount = 0;

    private final List<List<MultisensoryContinuousEffectModifier>> mModifiedSessions =
            new ArrayList<>();

    public Callbacks getActiveCallbacks() {
        return mActiveCallbacks;
    }

    public int getLastCreatedTokenConstant() {
        return mLastCreatedTokenConstant;
    }

    public MultisensoryContinuousEffect getLastCreatedBaseEffect() {
        return mLastCreatedBaseEffect;
    }

    public int getCreateNewSessionCallCount() {
        return mCreateNewSessionCallCount;
    }

    public int getStartOpenedSessionCallCount() {
        return mStartOpenedSessionCallCount;
    }

    public int getStopActiveSessionCallCount() {
        return mStopActiveSessionCallCount;
    }

    public int getStopOpenSessionTimerCallCount() {
        return mStopOpenSessionTimerCallCount;
    }

    public int getStopSessionEndListenerCallCount() {
        return mStopSessionEndListenerCallCount;
    }

    public long getOpeningTimeoutMillis() {
        return mOpeningTimeoutMillis;
    }

    public int getBeginOpeningSessionTimerCallCount() {
        return mBeginOpeningSessionTimerCallCount;
    }

    public int getStartSessionEndListenerCallCount() {
        return mStartSessionEndListenerCallCount;
    }

    public List<List<MultisensoryContinuousEffectModifier>> getModifiedSessions() {
        return mModifiedSessions;
    }

    @Override
    public void createNewSessionForToken(
            int tokenConstant, MultisensoryContinuousEffect baseEffect, Callbacks callbacks) {
        mLastCreatedTokenConstant = tokenConstant;
        mLastCreatedBaseEffect = baseEffect;
        mCreateNewSessionCallCount++;
        mActiveCallbacks = callbacks;
    }

    @Override
    public void startOpenedSession(Callbacks callbacks) {
        mStartOpenedSessionCallCount++;
        mActiveCallbacks = callbacks;
    }

    @Override
    public void modifyActiveSession(List<MultisensoryContinuousEffectModifier> modifiers) {
        mModifiedSessions.add(modifiers);
    }

    @Override
    public void stopActiveSession(Callbacks callbacks) {
        mStopActiveSessionCallCount++;
        mActiveCallbacks = callbacks;
    }

    @Override
    public void beginOpeningSessionTimer(long timeoutMillis, Callbacks callbacks) {
        mOpeningTimeoutMillis = timeoutMillis;
        mBeginOpeningSessionTimerCallCount++;
        mActiveCallbacks = callbacks;
    }

    @Override
    public void startSessionEndListener(Callbacks callbacks) {
        mActiveCallbacks = callbacks;
        mStartSessionEndListenerCallCount++;
    }

    @Override
    public void stopOpenSessionTimer() {
        mStopOpenSessionTimerCallCount++;
        mOpeningTimeoutMillis = -1;
    }

    @Override
    public void stopSessionEndListener(Callbacks callbacks) {
        mStopSessionEndListenerCallCount++;
        mActiveCallbacks = callbacks;
    }

    /** Triggers the session opened callback on active callbacks. */
    public void triggerOnSessionOpened() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionOpened();
        }
    }

    /** Triggers the session started callback on active callbacks. */
    public void triggerOnSessionStarted() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionStarted();
        }
    }

    /** Triggers the session stopped callback on active callbacks. */
    public void triggerOnSessionStopped() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionStopped();
        }
    }

    /** Triggers the session opening timeout callback on active callbacks. */
    public void triggerOnSessionOpeningTimeout() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionOpeningTimeout();
        }
    }

    /** Triggers the session failure callback on active callbacks. */
    public void triggerOnSessionFailure() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionFailure();
        }
    }

    /** Triggers the session data end callback on active callbacks. */
    public void triggerOnSessionDataEnd() {
        if (mActiveCallbacks != null) {
            mActiveCallbacks.onSessionDataEnd();
        }
    }
}
