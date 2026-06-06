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

import android.util.LongArray;

import com.android.wm.shell.common.ShellExecutor;

import java.util.ArrayList;

/**
 * Test Executor which supports scheduled executions and time-stepping.
 */
public class TestTimelineShellExecutor implements ShellExecutor {
    long mTimeMs = 0;
    final LongArray mTimesMs = new LongArray();
    final ArrayList<Runnable> mRunnables = new ArrayList<>();

    /** Set to true when this executor should behave as if it is running on the caller's thread. */
    public boolean mIsCurrentThread = false;

    @Override
    public void execute(Runnable runnable) {
        if (mIsCurrentThread) {
            runnable.run();
            return;
        }
        mTimesMs.add(mTimeMs);
        mRunnables.add(runnable);
    }

    @Override
    public void executeDelayed(Runnable r, long delayMillis) {
        mTimesMs.add(mTimeMs + delayMillis);
        mRunnables.add(r);
    }

    @Override
    public void removeCallbacks(Runnable r) {
        final int idx = mRunnables.indexOf(r);
        if (idx >= 0) {
            mTimesMs.remove(idx);
            mRunnables.remove(idx);
        }
    }

    @Override
    public boolean hasCallback(Runnable r) {
        return mRunnables.contains(r);
    }

    private Runnable poll(long maxTimeMs) {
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
        return mRunnables.remove(next);
    }

    /**
     * Step forward in time by {@code forwardMs} milliseconds. This will evaluate everything
     * scheduled before or at the specified time. In other words, {@code stepTime(0)} will run
     * everything that has been scheduled with {@code executeDelayed(r, 0)}.
     */
    public void stepTime(long forwardMs) {
        mTimeMs += forwardMs;
        for (Runnable next = poll(mTimeMs); next != null; next = poll(mTimeMs)) {
            next.run();
        }
    }

    /** Flushes all runnables until there are none left -- includes runnables added during flush. */
    public void flushAll() {
        for (Runnable next = poll(-1); next != null; next = poll(-1)) {
            next.run();
        }
    }
}
