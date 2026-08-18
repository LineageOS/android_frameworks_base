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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class SimpleClockTest {

    private static class TestClock extends SimpleClock {
        private final long mCurrentMillis;

        TestClock(ZoneId zone, long currentMillis) {
            super(zone);
            mCurrentMillis = currentMillis;
        }

        @Override
        public long millis() {
            return mCurrentMillis;
        }
    }

    @Test
    public void testClockMethods() {
        ZoneId zoneUtc = ZoneOffset.UTC;
        TestClock clock = new TestClock(zoneUtc, 1700000000000L);

        assertEquals(zoneUtc, clock.getZone());
        assertEquals(1700000000000L, clock.millis());
        assertEquals(Instant.ofEpochMilli(1700000000000L), clock.instant());

        ZoneId zoneOther = ZoneId.of("America/Los_Angeles");
        Clock withZone = clock.withZone(zoneOther);
        assertNotNull(withZone);
        assertEquals(zoneOther, withZone.getZone());
        assertEquals(1700000000000L, withZone.millis());
    }
}
