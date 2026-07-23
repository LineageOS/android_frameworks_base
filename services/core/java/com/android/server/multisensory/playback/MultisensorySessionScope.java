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

import android.annotation.Hide;
import android.annotation.IntDef;
import android.os.multisensory.MultisensoryContinuousEffect;
import android.os.multisensory.MultisensoryContinuousEffectModifier;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;

/**
 * Maintains the state machine and policy for continuous feedback sessions in the Multisensory
 * Design System.
 *
 * <p>Delegates asynchronous player operations and timer scheduling to a {@link
 * MultisensorySessionController}. This class is not thread-safe and synchronization must be managed
 * by the caller.
 */
@Hide
public final class MultisensorySessionScope {

    public static final long OPEN_SESSION_TIMEOUT_MILLIS = 250;

    @Hide
    @IntDef(prefix = {"STATE_"},
            value =
                    {
                            STATE_IDLE,
                            STATE_OPENING,
                            STATE_OPENED,
                            STATE_STARTING,
                            STATE_PLAYING,
                            STATE_STOPPING,
                    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface State {}

    public static final int STATE_IDLE = 0;
    public static final int STATE_OPENING = 1;
    public static final int STATE_OPENED = 2;
    public static final int STATE_STARTING = 3;
    public static final int STATE_PLAYING = 4;
    public static final int STATE_STOPPING = 5;

    private int mState = STATE_IDLE;
    private int mCurrentSessionTokenConstant = -1;
    private int mQueuedSessionTokenConstant = -1;
    private MultisensoryContinuousEffect mQueuedSessionEffect;
    private final MultisensorySessionController mSessionController;
    private final MultisensorySessionController.Callbacks mCallbacks;

    /** Construct a new session scope with the given controller. */
    public MultisensorySessionScope(MultisensorySessionController controller,
            MultisensorySessionController.Callbacks callbacks) {
        mSessionController = controller;
        mCallbacks = callbacks;
    }

    /** Return the current state of the session scope. */
    public @State int getCurrentState() {
        return mState;
    }

    /** Open a continuous feedback session for a token with a base effect and attributes. */
    public void openSessionForToken(int tokenConstant, MultisensoryContinuousEffect baseEffect) {
        switch (mState) {
            case STATE_IDLE -> {
                boolean openNewSession = mCurrentSessionTokenConstant == -1 && !hasQueuedEffect();
                if (openNewSession) {
                    mState = STATE_OPENING;
                    mCurrentSessionTokenConstant = tokenConstant;
                    mSessionController.createNewSessionForToken(
                            tokenConstant, baseEffect, mCallbacks);
                    mSessionController.beginOpeningSessionTimer(
                            OPEN_SESSION_TIMEOUT_MILLIS, mCallbacks);
                }
            }
            case STATE_OPENING -> {
                if (tokenConstant != mCurrentSessionTokenConstant) {
                    // We need to stop the active session and enqueue the new request
                    mState = STATE_STOPPING;
                    mCurrentSessionTokenConstant = -1;
                    mSessionController.stopActiveSession(mCallbacks);
                    mSessionController.stopOpenSessionTimer();
                    enqueueEffect(tokenConstant, baseEffect);
                }
            }
            case STATE_OPENED, STATE_STARTING -> {
                if (tokenConstant != mCurrentSessionTokenConstant) {
                    // We need to stop the active session and enqueue the new request
                    mState = STATE_STOPPING;
                    mCurrentSessionTokenConstant = -1;
                    mSessionController.stopActiveSession(mCallbacks);
                    enqueueEffect(tokenConstant, baseEffect);
                }
            }
            case STATE_PLAYING -> {
                if (tokenConstant != mCurrentSessionTokenConstant) {
                    // We need to stop the active session and enqueue the new request
                    mState = STATE_STOPPING;
                    mCurrentSessionTokenConstant = -1;
                    mSessionController.stopActiveSession(mCallbacks);
                    mSessionController.stopSessionEndListener(mCallbacks);
                    enqueueEffect(tokenConstant, baseEffect);
                }
            }
            case STATE_STOPPING -> {
                enqueueEffect(tokenConstant, baseEffect);
            }
        }
    }

    /** Handle a timeout event during session opening. */
    public void onSessionOpenTimeout() {
        if (mState == STATE_OPENING) {
            reset();
        }
    }

    /** Handle completion of opening a session. */
    public void onSessionOpened() {
        if (mState == STATE_OPENING) {
            mState = STATE_OPENED;
            mSessionController.stopOpenSessionTimer();
            clearQueuedEffect();
        }
    }

    /** Start continuous feedback playback for an opened session of the given token. */
    public void startSessionForToken(int tokenConstant) {
        if (mCurrentSessionTokenConstant == tokenConstant && mState == STATE_OPENED) {
            mState = STATE_STARTING;
            mSessionController.startOpenedSession(mCallbacks);
        }
    }

    /** Handle completion of starting a session. */
    public void onSessionStarted() {
        if (mState == STATE_STARTING) {
            mState = STATE_PLAYING;
            mSessionController.startSessionEndListener(mCallbacks);
        }
    }

    /**
     * Modify an ongoing continuous feedback session for a token with a set of modifiers.
     *
     * @param modifiers The list of modifiers to apply, it must only contain at most two modifiers
     */
    public void modifySessionForToken(
            int tokenConstant, List<MultisensoryContinuousEffectModifier> modifiers) {
        if (mCurrentSessionTokenConstant == tokenConstant && mState == STATE_PLAYING) {
            mSessionController.modifyActiveSession(modifiers);
        }
    }

    /** Stop the continuous feedback session for a given token. */
    public void stopSessionForToken(int tokenConstant) {
        switch (mState) {
            case STATE_OPENING -> {
                if (mCurrentSessionTokenConstant == tokenConstant) {
                    mState = STATE_STOPPING;
                    mSessionController.stopOpenSessionTimer();
                    mSessionController.stopActiveSession(mCallbacks);
                }
            }
            case STATE_OPENED, STATE_STARTING -> {
                if (mCurrentSessionTokenConstant == tokenConstant) {
                    mState = STATE_STOPPING;
                    mSessionController.stopActiveSession(mCallbacks);
                }
            }
            case STATE_PLAYING -> {
                if (mCurrentSessionTokenConstant == tokenConstant) {
                    mState = STATE_STOPPING;
                    mSessionController.stopSessionEndListener(mCallbacks);
                    mSessionController.stopActiveSession(mCallbacks);
                }
            }
        }
    }

    /**
     * Handle completion of stopping a session. If a new session was queued during stopping, this
     * will initiate the new session's opening flow.
     */
    public void onSessionStopped() {
        if (mState == STATE_STOPPING) {
            if (hasQueuedEffect()) {
                mState = STATE_OPENING;
                mCurrentSessionTokenConstant = mQueuedSessionTokenConstant;
                mSessionController.createNewSessionForToken(
                        mQueuedSessionTokenConstant, mQueuedSessionEffect, mCallbacks);
                mSessionController.beginOpeningSessionTimer(
                        OPEN_SESSION_TIMEOUT_MILLIS, mCallbacks);
            } else {
                reset();
            }
        }
    }

    /** The vibration data for the session has ended */
    public void onSessionDataEnd() {
        if (mState == STATE_PLAYING) {
            reset();
        }
    }

    /** Handle a failure in the active session. */
    public void onSessionFailure() {
        reset();
    }

    private void reset() {
        mState = STATE_IDLE;
        mCurrentSessionTokenConstant = -1;
        mQueuedSessionTokenConstant = -1;
        mQueuedSessionEffect = null;
    }

    private boolean hasQueuedEffect() {
        return mQueuedSessionTokenConstant != -1 && mQueuedSessionEffect != null;
    }

    private void enqueueEffect(int token, MultisensoryContinuousEffect effect) {
        mQueuedSessionTokenConstant = token;
        mQueuedSessionEffect = effect;
    }

    private void clearQueuedEffect() {
        mQueuedSessionTokenConstant = -1;
        mQueuedSessionEffect = null;
    }
}
