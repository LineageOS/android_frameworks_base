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
import static org.junit.Assert.assertNull;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ParcelableHolderTest {

    @Test
    public void testStabilityAndSetGetParcelable() {
        ParcelableHolder holder = new ParcelableHolder(Parcelable.PARCELABLE_STABILITY_LOCAL);
        assertEquals(Parcelable.PARCELABLE_STABILITY_LOCAL, holder.getStability());

        assertNull(holder.getParcelable(Bundle.class));

        Bundle bundle = new Bundle();
        bundle.putString("key", "value");
        holder.setParcelable(bundle);

        Bundle retrieved = holder.getParcelable(Bundle.class);
        assertNotNull(retrieved);
        assertEquals("value", retrieved.getString("key"));
    }

    @Test
    public void testParcelableSerialization() {
        ParcelableHolder holder = new ParcelableHolder(Parcelable.PARCELABLE_STABILITY_LOCAL);
        Bundle bundle = new Bundle();
        bundle.putInt("num", 42);
        holder.setParcelable(bundle);

        Parcel parcel = Parcel.obtain();
        try {
            holder.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            ParcelableHolder fromParcel = ParcelableHolder.CREATOR.createFromParcel(parcel);
            assertNotNull(fromParcel);
            assertEquals(Parcelable.PARCELABLE_STABILITY_LOCAL, fromParcel.getStability());

            Bundle unparceled = fromParcel.getParcelable(Bundle.class);
            assertNotNull(unparceled);
            assertEquals(42, unparceled.getInt("num"));
        } finally {
            parcel.recycle();
        }
    }
}
