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

package com.android.wm.shell;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.LongArray;

import java.util.ArrayList;

/**
 * Test Handler which supports scheduled messages and simulated time-advancements.
 */
public class TestTimelineHandler extends Handler {
    public final ArrayList<Message> mMessages = new ArrayList<>();
    public final LongArray mTimesMs = new LongArray();
    public long mTimeMs = 0;

    public TestTimelineHandler(Looper looper) {
        super(looper);
    }

    @Override
    public boolean sendMessageAtTime(Message msg, long uptimeMillis) {
        mMessages.add(msg);
        mTimesMs.add(Math.max(0, uptimeMillis - SystemClock.uptimeMillis()) + mTimeMs);
        return true;
    }

    private Message poll(long maxTimeMs) {
        long nextMs = maxTimeMs < 0 ? Long.MAX_VALUE : maxTimeMs + 1;
        int next = -1;
        for (int i = 0; i < mTimesMs.size(); ++i) {
            if (mTimesMs.get(i) < nextMs) {
                next = i;
                nextMs = mTimesMs.get(i);
            }
        }
        if (next < 0) {
            return null;
        }
        mTimesMs.remove(next);
        return mMessages.remove(next);
    }

    /** Flushes current messages, but not any messages scheduled in response. */
    public void flushAll() {
        for (Message next = poll(-1); next != null; next = poll(-1)) {
            dispatchMessage(next);
        }
    }

    /**
     * Step forward in time by {@code forwardMs} milliseconds. This will evaluate everything
     * scheduled before or at the specified time. In other words, {@code stepTime(0)} will run
     * everything that has been scheduled with {@code postDelayed(r, 0)}.
     */
    public void stepTime(long forwardMs) {
        mTimeMs += forwardMs;
        for (Message next = poll(mTimeMs); next != null; next = poll(mTimeMs)) {
            dispatchMessage(next);
        }
    }
}
