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
import android.os.multisensory.MultisensoryContinuousEffect;
import android.os.multisensory.MultisensoryContinuousEffectModifier;

import java.util.List;

/**
 * Controller for a Multisensory feedback session that delivers continuous feedback that can be
 * modified in realtime. A single controller is used by the {@link
 * com.android.server.multisensory.playback.MultisensorySessionScope} to operate on a session for a
 * Multisensory token.
 */
@Hide
public interface MultisensorySessionController {
    /**
     * Create a new session for the haptic effect of the given token. This involves allocating any
     * resources. After creation is complete, {@link Callbacks#onSessionOpened()} should be called
     * to correctly advance the state of the session scope.
     *
     * @param tokenConstant Multisensory token for the session
     * @param baseEffect Haptic effect for the session
     * @param callbacks Callbacks to report the results.
     */
    void createNewSessionForToken(
            int tokenConstant, MultisensoryContinuousEffect baseEffect, Callbacks callbacks);

    /**
     * Begin playback of the haptic effect of the session that was last opened. Use {@link
     * Callbacks#onSessionStarted()} to report the completion of this operation, or {@link
     * Callbacks#onSessionFailure()} at any time if there is a failure in the session.
     *
     * @param callbacks Callbacks to report results.
     */
    void startOpenedSession(Callbacks callbacks);

    /**
     * Modify an active session with the given modifiers.
     *
     * <p>This method can modify amplitude or frequency with a single modifier in the list, or both
     * amplitude and frequency with two modifiers (one for each) in the list. Therefore, this method
     * should never receive more than two modifers in the list.
     *
     * @param modifiers modifiers of the ongoing waveform. Must be of size less than or equal to two
     */
    void modifyActiveSession(List<MultisensoryContinuousEffectModifier> modifiers);

    /**
     * Stop any session that is actively playing haptics, opened but not started, or in the process
     * of being opened.
     *
     * @param callbacks Callbacks to report the operation completion via {@link
     *     Callbacks#onSessionStopped()}.
     */
    void stopActiveSession(Callbacks callbacks);

    /**
     * Begin a timer to wait for the maximum latency allowed to open a new session.
     *
     * @param timeoutMillis The allowed maximum time to wait for a session to open
     * @param callbacks Callbacks to report the operation completion via {@link
     *     Callbacks#onSessionOpeningTimeout()}
     */
    void beginOpeningSessionTimer(long timeoutMillis, Callbacks callbacks);

    /**
     * Start listening to the end condition of an active session.
     *
     * <p>This can represent a timer that waits for the duration of a finite vibration, a listener
     * that triggers when a haptic data stream buffer gets empty, or another data end condition.
     *
     * @param callbacks Callbacks to report the operation completion via {@link
     *     Callbacks#onSessionDataEnd()}
     *     reason.
     */
    void startSessionEndListener(Callbacks callbacks);

    /** Stop any ongoing timer counting the open session timeout */
    void stopOpenSessionTimer();

    /** Stop the ongoing session end listener */
    void stopSessionEndListener(Callbacks callbacks);

    interface Callbacks {
        /** The request to open a new session reached a timeout and was never opened */
        void onSessionOpeningTimeout();

        /** A new session was opened successfully */
        void onSessionOpened();

        /** The newly opened session has started */
        void onSessionStarted();

        /** The active session was closed due to the given reason */
        void onSessionStopped();

        /** An error occurred during the active session and the session was closed */
        void onSessionFailure();

        /** The data being streamed or played in the session has ended */
        void onSessionDataEnd();
    }
}
