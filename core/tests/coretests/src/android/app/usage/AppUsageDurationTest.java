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
 * limitations under the License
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
public class AppUsageDurationTest {
    private static final String TEST_PACKAGE_NAME = "com.example.app";
    private static final long TEST_USAGE_DURATION_MILLIS = 50L;
    private static final long TEST_START_TIME_MILLIS = 100L;
    private static final long TEST_END_TIME_MILLIS = 200L;

    @Test
    public void constructor_validArguments() {
        AppUsageDuration appUsageDuration =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS);

        assertThat(appUsageDuration.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
        assertThat(appUsageDuration.getTotalUsageDurationMillis())
                .isEqualTo(TEST_USAGE_DURATION_MILLIS);
        assertThat(appUsageDuration.getStartTimeMillis()).isEqualTo(TEST_START_TIME_MILLIS);
        assertThat(appUsageDuration.getEndTimeMillis()).isEqualTo(TEST_END_TIME_MILLIS);
    }

    @Test
    public void constructor_zeroDuration_shouldNotThrow() {
        AppUsageDuration appUsageDuration =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME, 0L, TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS);

        assertThat(appUsageDuration.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
        assertThat(appUsageDuration.getTotalUsageDurationMillis()).isEqualTo(0L);
        assertThat(appUsageDuration.getStartTimeMillis()).isEqualTo(TEST_START_TIME_MILLIS);
        assertThat(appUsageDuration.getEndTimeMillis()).isEqualTo(TEST_END_TIME_MILLIS);
    }

    @Test
    public void constructor_shouldThrowForNegativeDuration() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDuration(
                            TEST_PACKAGE_NAME, -10L, TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS);
                });
    }

    @Test
    public void constructor_shouldThrowForNullPackageName() {
        assertThrows(
                NullPointerException.class,
                () -> {
                    new AppUsageDuration(
                            null,
                            TEST_USAGE_DURATION_MILLIS,
                            TEST_START_TIME_MILLIS,
                            TEST_END_TIME_MILLIS);
                });
    }

    @Test
    public void constructor_shouldThrowForEndTimeBeforeStartTime() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDuration(TEST_PACKAGE_NAME, TEST_USAGE_DURATION_MILLIS, 200L, 100L);
                });
    }

    @Test
    public void constructor_shouldThrowForNegativeStartTime() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDuration(
                            TEST_PACKAGE_NAME,
                            TEST_USAGE_DURATION_MILLIS,
                            -10L,
                            TEST_END_TIME_MILLIS);
                });
    }

    @Test
    public void constructor_shouldThrowForNegativeEndTime() {
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    new AppUsageDuration(
                            TEST_PACKAGE_NAME,
                            TEST_USAGE_DURATION_MILLIS,
                            TEST_START_TIME_MILLIS,
                            -10L);
                });
    }

    @Test
    public void writeToParcel_andCreateFromParcel_shouldBeEqual() {
        AppUsageDuration originalAppUsageDuration =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS);

        Parcel p = Parcel.obtain();
        try {
            originalAppUsageDuration.writeToParcel(p, 0);
            p.setDataPosition(0);

            AppUsageDuration fromParcel = AppUsageDuration.CREATOR.createFromParcel(p);

            assertThat(fromParcel.getPackageName())
                    .isEqualTo(originalAppUsageDuration.getPackageName());
            assertThat(fromParcel.getTotalUsageDurationMillis())
                    .isEqualTo(originalAppUsageDuration.getTotalUsageDurationMillis());
            assertThat(fromParcel).isEqualTo(originalAppUsageDuration);
            assertThat(fromParcel.hashCode()).isEqualTo(originalAppUsageDuration.hashCode());
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForNegativeDuration() {
        Parcel p = Parcel.obtain();
        try {
            p.writeString8(TEST_PACKAGE_NAME);
            p.writeLong(-10L);
            p.writeLong(TEST_START_TIME_MILLIS);
            p.writeLong(TEST_END_TIME_MILLIS);
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDuration.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForNullPackageName() {
        Parcel p = Parcel.obtain();
        try {
            p.writeString8(null);
            p.writeLong(TEST_USAGE_DURATION_MILLIS);
            p.writeLong(TEST_START_TIME_MILLIS);
            p.writeLong(TEST_END_TIME_MILLIS);
            p.setDataPosition(0);

            assertThrows(
                    NullPointerException.class, () -> AppUsageDuration.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForEndTimeBeforeStartTime() {
        Parcel p = Parcel.obtain();
        try {
            p.writeString8(TEST_PACKAGE_NAME);
            p.writeLong(TEST_USAGE_DURATION_MILLIS);
            p.writeLong(200L);
            p.writeLong(100L);
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDuration.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForNegativeStartTime() {
        Parcel p = Parcel.obtain();
        try {
            p.writeString8(TEST_PACKAGE_NAME);
            p.writeLong(TEST_USAGE_DURATION_MILLIS);
            p.writeLong(-10L);
            p.writeLong(TEST_END_TIME_MILLIS);
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDuration.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void createFromParcel_shouldThrowForNegativeEndTime() {
        Parcel p = Parcel.obtain();
        try {
            p.writeString8(TEST_PACKAGE_NAME);
            p.writeLong(TEST_USAGE_DURATION_MILLIS);
            p.writeLong(TEST_START_TIME_MILLIS);
            p.writeLong(-10L);
            p.setDataPosition(0);

            assertThrows(
                    IllegalArgumentException.class,
                    () -> AppUsageDuration.CREATOR.createFromParcel(p));
        } finally {
            p.recycle();
        }
    }

    @Test
    public void equalsAndHashCode_shouldBeConsistent() {
        AppUsageDuration appUsageDuration1 =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS);
        AppUsageDuration appUsageDuration2 =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS);
        AppUsageDuration appUsageDuration3 =
                new AppUsageDuration(
                        "com.other.app",
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        TEST_END_TIME_MILLIS);
        AppUsageDuration appUsageDuration4 =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME, 60L, TEST_START_TIME_MILLIS, TEST_END_TIME_MILLIS);
        AppUsageDuration appUsageDuration5 =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME, TEST_USAGE_DURATION_MILLIS, 150L, TEST_END_TIME_MILLIS);
        AppUsageDuration appUsageDuration6 =
                new AppUsageDuration(
                        TEST_PACKAGE_NAME,
                        TEST_USAGE_DURATION_MILLIS,
                        TEST_START_TIME_MILLIS,
                        300L);

        assertThat(appUsageDuration1).isEqualTo(appUsageDuration2);
        assertThat(appUsageDuration1.hashCode()).isEqualTo(appUsageDuration2.hashCode());

        assertThat(appUsageDuration1).isNotEqualTo(appUsageDuration3);
        assertThat(appUsageDuration1.hashCode()).isNotEqualTo(appUsageDuration3.hashCode());

        assertThat(appUsageDuration1).isNotEqualTo(appUsageDuration4);
        assertThat(appUsageDuration1.hashCode()).isNotEqualTo(appUsageDuration4.hashCode());

        assertThat(appUsageDuration1).isNotEqualTo(appUsageDuration5);
        assertThat(appUsageDuration1.hashCode()).isNotEqualTo(appUsageDuration5.hashCode());

        assertThat(appUsageDuration1).isNotEqualTo(appUsageDuration6);
        assertThat(appUsageDuration1.hashCode()).isNotEqualTo(appUsageDuration6.hashCode());

        assertThat(appUsageDuration1).isNotEqualTo(null);
        assertThat(appUsageDuration1).isNotEqualTo(new Object());
    }
}
