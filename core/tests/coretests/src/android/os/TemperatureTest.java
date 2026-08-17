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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class TemperatureTest {

    @Test
    public void testValidTypeAndStatus() {
        assertTrue(Temperature.isValidType(Temperature.TYPE_CPU));
        assertTrue(Temperature.isValidType(Temperature.TYPE_GPU));
        assertTrue(Temperature.isValidType(Temperature.TYPE_BATTERY));
        assertTrue(Temperature.isValidType(Temperature.TYPE_SKIN));
        assertFalse(Temperature.isValidType(-2));

        assertTrue(Temperature.isValidStatus(Temperature.THROTTLING_NONE));
        assertTrue(Temperature.isValidStatus(Temperature.THROTTLING_LIGHT));
        assertTrue(Temperature.isValidStatus(Temperature.THROTTLING_SEVERE));
        assertFalse(Temperature.isValidStatus(-1));
    }

    @Test
    public void testConstructorAndGetters() {
        Temperature temp = new Temperature(
                42.5f, Temperature.TYPE_CPU, "cpu0", Temperature.THROTTLING_LIGHT);
        assertEquals(42.5f, temp.getValue(), 0.001f);
        assertEquals(Temperature.TYPE_CPU, temp.getType());
        assertEquals("cpu0", temp.getName());
        assertEquals(Temperature.THROTTLING_LIGHT, temp.getStatus());
    }

    @Test
    public void testEqualsAndHashCode() {
        Temperature t1 = new Temperature(
                35.0f, Temperature.TYPE_GPU, "gpu0", Temperature.THROTTLING_NONE);
        Temperature t2 = new Temperature(
                35.0f, Temperature.TYPE_GPU, "gpu0", Temperature.THROTTLING_NONE);
        Temperature t3 = new Temperature(
                36.0f, Temperature.TYPE_GPU, "gpu0", Temperature.THROTTLING_NONE);

        assertEquals(t1, t2);
        assertEquals(t1.hashCode(), t2.hashCode());
        assertNotEquals(t1, t3);
        assertNotNull(t1.toString());
    }

    @Test
    public void testParcelable() {
        Temperature original = new Temperature(
                37.0f, Temperature.TYPE_SKIN, "skin", Temperature.THROTTLING_MODERATE);

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            Temperature fromParcel = Temperature.CREATOR.createFromParcel(parcel);
            assertNotNull(fromParcel);
            assertEquals(original, fromParcel);
        } finally {
            parcel.recycle();
        }
    }
}
