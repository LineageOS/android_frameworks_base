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
public class PooledStringReaderWriterTest {

    @Test
    public void testWriteAndReadPooledStrings() {
        Parcel parcel = Parcel.obtain();
        try {
            PooledStringWriter writer = new PooledStringWriter(parcel);
            writer.writeString("apple");
            writer.writeString("banana");
            writer.writeString("apple"); // duplicate
            writer.writeString("cherry");
            writer.writeString("banana"); // duplicate

            assertEquals(3, writer.getStringCount());
            writer.finish();

            parcel.setDataPosition(0);
            PooledStringReader reader = new PooledStringReader(parcel);
            assertEquals(3, reader.getStringCount());

            assertEquals("apple", reader.readString());
            assertEquals("banana", reader.readString());
            assertEquals("apple", reader.readString());
            assertEquals("cherry", reader.readString());
            assertEquals("banana", reader.readString());
        } finally {
            parcel.recycle();
        }
    }
}
