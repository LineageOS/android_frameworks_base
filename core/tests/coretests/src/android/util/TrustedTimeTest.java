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

package android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class TrustedTimeTest {

    private static class FakeTrustedTime implements TrustedTime {
        private boolean mRefreshed = false;

        @Override
        public boolean forceRefresh() {
            mRefreshed = true;
            return true;
        }

        @Override
        public boolean hasCache() {
            return mRefreshed;
        }

        @Override
        public long getCacheAge() {
            return 1000L;
        }

        @Override
        public long currentTimeMillis() {
            return 1700000000000L;
        }
    }

    @Test
    public void testTrustedTimeImplementation() {
        FakeTrustedTime time = new FakeTrustedTime();
        assertTrue(time.forceRefresh());
        assertTrue(time.hasCache());
        assertEquals(1000L, time.getCacheAge());
        assertEquals(1700000000000L, time.currentTimeMillis());
    }
}
