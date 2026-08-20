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

package android.app.usage;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.Parcel;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AppUsageDurationQueryTest {
    private static final long TEST_START_TIME_MILLIS = 1000L;
    private static final long TEST_END_TIME_MILLIS = 5000L;
    private static final int TEST_INTERVAL_TYPE = UsageStatsManager.INTERVAL_DAILY;

    @Test
    public void builder_validArguments() {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .build();

        assertThat(query.getStartTimeMillis()).isEqualTo(TEST_START_TIME_MILLIS);
        assertThat(query.getEndTimeMillis()).isEqualTo(TEST_END_TIME_MILLIS);
        assertThat(query.getIntervalType()).isEqualTo(TEST_INTERVAL_TYPE);
    }

    @Test
    public void builder_setterMethods() {
        AppUsageDurationQuery query =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .setStartTimeMillis(2000L)
                        .setEndTimeMillis(6000L)
                        .setIntervalType(UsageStatsManager.INTERVAL_WEEKLY)
                        .build();

        assertThat(query.getStartTimeMillis()).isEqualTo(2000L);
        assertThat(query.getEndTimeMillis()).isEqualTo(6000L);
        assertThat(query.getIntervalType()).isEqualTo(UsageStatsManager.INTERVAL_WEEKLY);
    }

    @Test
    public void builder_shouldThrowForNegativeStartTime() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDurationQuery.Builder(
                            -10L, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE);
                });
    }

    @Test
    public void builder_shouldThrowForEndTimeBeforeStartTime() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDurationQuery.Builder(
                            TEST_END_TIME_MILLIS, TEST_START_TIME_MILLIS, TEST_INTERVAL_TYPE);
                });
    }

    @Test
    public void builder_shouldThrowForInvalidIntervalType() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDurationQuery.Builder(
                            TEST_START_TIME_MILLIS,
                            TEST_END_TIME_MILLIS,
                            -1 /* invalid interval */);
                });
    }

    @Test
    public void equalsAndHashCode_shouldBeConsistent() {
        AppUsageDurationQuery query1 =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .build();
        AppUsageDurationQuery query2 =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .build();
        AppUsageDurationQuery queryDifferentStart =
                new AppUsageDurationQuery.Builder(
                                2000L, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .build();
        AppUsageDurationQuery queryDifferentEnd =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, 8000L, TEST_INTERVAL_TYPE)
                        .build();
        AppUsageDurationQuery queryDifferentInterval =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS,
                                TEST_END_TIME_MILLIS,
                                UsageStatsManager.INTERVAL_WEEKLY)
                        .build();

        assertThat(query1).isEqualTo(query2);
        assertThat(query1.hashCode()).isEqualTo(query2.hashCode());

        assertThat(query1).isNotEqualTo(queryDifferentStart);
        assertThat(query1.hashCode()).isNotEqualTo(queryDifferentStart.hashCode());

        assertThat(query1).isNotEqualTo(queryDifferentEnd);
        assertThat(query1.hashCode()).isNotEqualTo(queryDifferentEnd.hashCode());

        assertThat(query1).isNotEqualTo(queryDifferentInterval);
        assertThat(query1.hashCode()).isNotEqualTo(queryDifferentInterval.hashCode());

        assertThat(query1).isNotEqualTo(null);
        assertThat(query1).isNotEqualTo(new Object());
    }

    @Test
    public void writeToParcel_andCreateFromParcel_shouldBeEqual() {
        AppUsageDurationQuery originalQuery =
                new AppUsageDurationQuery.Builder(
                                TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS, TEST_INTERVAL_TYPE)
                        .build();

        Parcel p = Parcel.obtain();
        try {
            originalQuery.writeToParcel(p, 0);
            p.setDataPosition(0);

            AppUsageDurationQuery fromParcel = AppUsageDurationQuery.CREATOR.createFromParcel(p);

            assertThat(fromParcel.getStartTimeMillis())
                    .isEqualTo(originalQuery.getStartTimeMillis());
            assertThat(fromParcel.getEndTimeMillis()).isEqualTo(originalQuery.getEndTimeMillis());
            assertThat(fromParcel.getIntervalType()).isEqualTo(originalQuery.getIntervalType());
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForNegativeStartTime() {
        Parcel p = Parcel.obtain();
        try {
            p.writeLong(-10L); // startTimeMillis
            p.writeLong(TEST_END_TIME_MILLIS); // endTimeMillis
            p.writeInt(TEST_INTERVAL_TYPE); // intervalType
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDurationQuery.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForEndTimeBeforeStartTime() {
        Parcel p = Parcel.obtain();
        try {
            p.writeLong(TEST_END_TIME_MILLIS); // startTimeMillis
            p.writeLong(TEST_START_TIME_MILLIS); // endTimeMillis
            p.writeInt(TEST_INTERVAL_TYPE); // intervalType
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDurationQuery.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForInvalidIntervalType() {
        Parcel p = Parcel.obtain();
        try {
            p.writeLong(TEST_START_TIME_MILLIS); // startTimeMillis
            p.writeLong(TEST_END_TIME_MILLIS); // endTimeMillis
            p.writeInt(-1); // invalid intervalType
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDurationQuery.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }
}
