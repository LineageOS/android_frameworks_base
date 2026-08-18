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

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CpuUsageInfoTest {

    @Test
    public void testConstructorAndGetters() {
        CpuUsageInfo info = new CpuUsageInfo(12345L, 67890L);
        assertEquals(12345L, info.getActive());
        assertEquals(67890L, info.getTotal());
        assertEquals(0, info.describeContents());
    }

    @Test
    public void testParcelable() {
        CpuUsageInfo original = new CpuUsageInfo(100L, 200L);

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            CpuUsageInfo fromParcel = CpuUsageInfo.CREATOR.createFromParcel(parcel);
            assertNotNull(fromParcel);
            assertEquals(100L, fromParcel.getActive());
            assertEquals(200L, fromParcel.getTotal());
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testCreator_newArray() {
        CpuUsageInfo[] array = CpuUsageInfo.CREATOR.newArray(5);
        assertNotNull(array);
        assertEquals(5, array.length);
    }
}
