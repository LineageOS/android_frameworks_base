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

package com.android.server.audio;

import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.util.ArrayMap;

import com.android.internal.annotations.VisibleForTesting;
import com.android.media.audio.metrics.AudioAtomsLog;

import java.util.Objects;

/**
 * Default implementation of {@link AudioStatsLogAdapter} that calls the static
 * {@link AudioAtomsLog} methods and provides tracing support.
 */
public class AudioStatsLogAdapterImpl implements AudioStatsLogAdapter {
    private static final String TAG = "AudioStatsLogAdapterImpl";
    private static final long NANOS_PER_MILLIS = 1_000_000L;
    private static final long MODE_CHANGE_TIMEOUT_MS = 3_000L;

    private final ArrayMap<IBinder, StatsLogItem> mTokenToStatsItem = new ArrayMap<>();

    private final HandlerThread mHandlerThread;
    private final Handler mHandler;

    public AudioStatsLogAdapterImpl() {
        this(null);
    }

    public AudioStatsLogAdapterImpl(Looper looper) {
        if (looper == null) {
            mHandlerThread = new HandlerThread(TAG);
            mHandlerThread.start();
            looper = mHandlerThread.getLooper();
        } else {
            mHandlerThread = null;
        }
        mHandler = new Handler(Objects.requireNonNull(looper));
    }

    @Override
    public IBinder onModeChangeStart(String tag, int uid, int mode) {
        var item = new ModeChangeStatsLog(tag, SystemClock.elapsedRealtimeNanos(), uid, mode);
        var token = new Binder("Mode stats token for " + uid + " and mode " + mode);
        synchronized (mTokenToStatsItem) {
            mTokenToStatsItem.put(token, item);
        }
        mHandler.postDelayed(() -> onModeChangeCancel(token), token, MODE_CHANGE_TIMEOUT_MS);
        item.startStatsLog(token);
        return token;
    }

    @Override
    public void onModeChangeEnd(IBinder token) {
        StatsLogItem item;
        synchronized (mTokenToStatsItem) {
            item = mTokenToStatsItem.remove(token);
        }
        if (item == null) {
            return;
        }
        mHandler.removeCallbacksAndMessages(token);
        item.endStatsLog(token);
    }

    @Override
    public void onModeChangeCancel(IBinder token) {
        StatsLogItem item;
        synchronized (mTokenToStatsItem) {
            item = mTokenToStatsItem.remove(token);
        }
        if (item == null) {
            return;
        }
        mHandler.removeCallbacksAndMessages(token);
        item.cancelStatsLog(token);
    }

    @VisibleForTesting
    int getPendingStatsLogItemsCount() {
        synchronized (mTokenToStatsItem) {
            return mTokenToStatsItem.size();
        }
    }

    private interface StatsLogItem {

        void startStatsLog(IBinder token);

        void cancelStatsLog(IBinder token);

        void endStatsLog(IBinder token);
    }

    private record ModeChangeStatsLog(String mTag, long mStartTimeNanos, int mUid, int mMode)
            implements StatsLogItem {

        @Override
        public void startStatsLog(IBinder token) {
            Trace.asyncTraceForTrackBegin(Trace.TRACE_TAG_AUDIO, "AudioModeChange",
                    "AudioModeChange::" + mTag, token.hashCode());
        }

        @Override
        public void cancelStatsLog(IBinder token) {
            Trace.asyncTraceForTrackEnd(Trace.TRACE_TAG_AUDIO, "AudioModeChange",
                    token.hashCode());
        }

        @Override
        public void endStatsLog(IBinder token) {
            Trace.asyncTraceForTrackEnd(Trace.TRACE_TAG_AUDIO, "AudioModeChange",
                    token.hashCode());
            long latencyMs =
                    (SystemClock.elapsedRealtimeNanos() - mStartTimeNanos) / NANOS_PER_MILLIS;
            AudioAtomsLog.write(AudioAtomsLog.AUDIO_MODE_STATE_CHANGED, mUid, mMode, latencyMs);
        }
    }
}
