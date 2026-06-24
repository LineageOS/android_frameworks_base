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

package android.platform.test.ravenwood;

import android.util.Log;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Helper class to track and log execution timings for Ravenwood startup phases.
 * Deferring format and JNI log overhead to a single buffered call at the end.
 */
public class RavenwoodTimingLogger {
    private final String mName;
    private final Map<String, Long> mTimings = new LinkedHashMap<>();
    private final long mStartTime;
    private long mLastTime;

    public RavenwoodTimingLogger(String name) {
        mName = name;
        mStartTime = System.currentTimeMillis();
        mLastTime = mStartTime;
    }

    /**
     * Record a timing mark with the given label.
     * Calculates the time elapsed since the last mark (or since creation if first mark).
     */
    public void mark(String label) {
        long now = System.currentTimeMillis();
        mTimings.put(label, now - mLastTime);
        mLastTime = now;
    }

    /**
     * Dump all recorded timings to Log.i using a single log call.
     */
    public void dump(String tag) {
        long total = System.currentTimeMillis() - mStartTime;
        StringBuilder sb = new StringBuilder();
        sb.append("=== ").append(mName).append(" Timing Profile ===\n");
        for (Map.Entry<String, Long> entry : mTimings.entrySet()) {
            sb.append(String.format("  %-45s : %4d ms\n", entry.getKey(), entry.getValue()));
        }
        sb.append(String.format("  %-45s : %4d ms\n", "Total (elapsed)", total));
        sb.append("=================================================");
        Log.v(tag, sb.toString());
    }
}
