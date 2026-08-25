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

package android.view;

import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * Tests for {@link FrameRateVelocityPoint}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class FrameRateVelocityPointTest {

    @Test
    public void testConstructorAndGetters() {
        final FrameRateVelocityPoint point = new FrameRateVelocityPoint(60.0f, 120.0f);

        assertEquals(60.0f, point.getFramePerSecond(), 0.0f);
        assertEquals(120.0f, point.getDpPerSecond(), 0.0f);
    }

    @Test
    public void testEqualsAndHashCode() {
        final FrameRateVelocityPoint point1 = new FrameRateVelocityPoint(60.0f, 120.0f);
        final FrameRateVelocityPoint point2 = new FrameRateVelocityPoint(60.0f, 120.0f);
        final FrameRateVelocityPoint pointDiffFps = new FrameRateVelocityPoint(90.0f, 120.0f);
        final FrameRateVelocityPoint pointDiffDp = new FrameRateVelocityPoint(60.0f, 240.0f);

        // Reflexive
        assertEquals(point1, point1);

        // Symmetric
        assertEquals(point1, point2);
        assertEquals(point2, point1);
        assertEquals(point1.hashCode(), point2.hashCode());
        assertEquals(point1.hashCode(), point1.hashCode());

        // Not equal checks
        assertNotEquals(point1, pointDiffFps);
        assertNotEquals(point1, pointDiffDp);
        assertNotEquals(point1, null);
        assertNotEquals(point1, new Object());
    }

    @Test
    public void testParcelable() {
        final FrameRateVelocityPoint original = new FrameRateVelocityPoint(120.0f, 300.0f);
        final Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            final FrameRateVelocityPoint restored =
                    FrameRateVelocityPoint.CREATOR.createFromParcel(parcel);

            assertEquals(original, restored);
            assertEquals(0, original.describeContents());

            final FrameRateVelocityPoint[] array = FrameRateVelocityPoint.CREATOR.newArray(3);
            assertEquals(3, array.length);
        } finally {
            parcel.recycle();
        }
    }
}
