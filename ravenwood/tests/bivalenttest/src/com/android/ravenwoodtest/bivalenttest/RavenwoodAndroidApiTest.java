/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.ravenwoodtest.bivalenttest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import android.os.SystemClock;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Size;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Test for simple Android APIs.
 */
@RunWith(AndroidJUnit4.class)
public class RavenwoodAndroidApiTest {
    private static final String TAG = "RavenwoodAndroidApiTest";

    /** Ensure a real API is callable*/
    @Test
    public void testArrayMapSimple() {
        final Map<String, String> map = new ArrayMap<>();

        map.put("key1", "value1");
        assertEquals("value1", map.get("key1"));
    }

    /** Ensure a real API is callable*/
    @Test
    public void testSizeSimple() {
        final var size = new Size(1, 2);

        assertEquals(2, size.getHeight());
    }

    @Test
    public void testUptime() {
        final long time = System.nanoTime();
        final long uptime = SystemClock.uptimeNanos();
        final long elapsed = SystemClock.elapsedRealtimeNanos();

        var msg = String.format("nanoTime=%d, uptimeMillis=%d, elapsedRealtime=%d",
                time, uptime, elapsed);
        Log.i(TAG, msg);

        // time and uptime should be about the same.
        final long delta = TimeUnit.NANOSECONDS.toMinutes(Math.abs(uptime - time));
        if (delta > 10) {
            // The delta should be less than 10 minutes (arbitrary, loose threshold).
            // We use a large threshold so it'd pass even when the device is _really_ slow.
            fail("System.nanoTime() and SystemClock.uptimeNanos() should match, but was: " + msg);
        }
    }
}
