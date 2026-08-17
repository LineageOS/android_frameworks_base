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

import java.time.Duration;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ParcelDurationTest {

    @Test
    public void testConstructorAndGetDuration() {
        Duration duration = Duration.ofSeconds(123, 456789);
        ParcelDuration pd = new ParcelDuration(duration);

        assertEquals(duration, pd.getDuration());
        assertEquals(duration.toString(), pd.toString());

        ParcelDuration pdFromMillis = new ParcelDuration(5000L);
        assertEquals(Duration.ofSeconds(5), pdFromMillis.getDuration());
    }

    @Test
    public void testParcelable() {
        Duration duration = Duration.ofSeconds(42, 100);
        ParcelDuration pd = new ParcelDuration(duration);

        Parcel parcel = Parcel.obtain();
        try {
            pd.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            ParcelDuration fromParcel = ParcelDuration.CREATOR.createFromParcel(parcel);
            assertNotNull(fromParcel);
            assertEquals(duration, fromParcel.getDuration());
        } finally {
            parcel.recycle();
        }
    }
}
