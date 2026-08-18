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

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class OomKillRecordTest {

    @Test
    public void testConstructorAndGetters() {
        OomKillRecord record = new OomKillRecord(
                123456789L, 1001, 10002, "com.example.app", (short) 200,
                50000L, 20000L, 10000L, 5000L, 1000L);

        assertEquals(123456789L, record.getTimestampMilli());
        assertEquals(1001, record.getPid());
        assertEquals(10002, record.getUid());
        assertEquals("com.example.app", record.getProcessName());
        assertEquals((short) 200, record.getOomScoreAdj());
    }
}
