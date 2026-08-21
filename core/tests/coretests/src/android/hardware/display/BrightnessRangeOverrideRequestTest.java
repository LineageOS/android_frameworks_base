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

package android.hardware.display;

import static android.hardware.display.BrightnessRangeOverrideRequest.ANIMATION_DURATION_UNSET;
import static android.hardware.display.BrightnessRangeOverrideRequest.BRIGHTNESS_UNSET;
import static android.hardware.display.BrightnessRangeOverrideRequest.Builder;
import static android.hardware.display.BrightnessRangeOverrideRequest.CREATOR;
import static android.hardware.display.BrightnessRangeOverrideRequest.REASON_NONE;
import static android.hardware.display.BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class BrightnessRangeOverrideRequestTest {

    @Test
    public void testDefaultValues() {
        BrightnessRangeOverrideRequest request = new Builder(REASON_USER_AUTHENTICATION).build();
        assertThat(request.getReason()).isEqualTo(REASON_USER_AUTHENTICATION);
        assertThat(request.getMinBrightness()).isEqualTo(BRIGHTNESS_UNSET);
        assertThat(request.getMaxBrightness()).isEqualTo(BRIGHTNESS_UNSET);
        assertThat(request.getBrightnessUnit()).isEqualTo(DisplayManager.BRIGHTNESS_UNIT_RAW);
        assertThat(request.getAnimationDurationMillis()).isEqualTo(ANIMATION_DURATION_UNSET);
    }

    @Test
    public void testUnsetValues() {
        BrightnessRangeOverrideRequest request = new Builder(REASON_USER_AUTHENTICATION)
                .setMinBrightness(BRIGHTNESS_UNSET)
                .setMaxBrightness(BRIGHTNESS_UNSET)
                .setAnimationDurationMillis(ANIMATION_DURATION_UNSET)
                .build();
        assertThat(request.getMinBrightness()).isEqualTo(BRIGHTNESS_UNSET);
        assertThat(request.getMaxBrightness()).isEqualTo(BRIGHTNESS_UNSET);
        assertThat(request.getAnimationDurationMillis()).isEqualTo(ANIMATION_DURATION_UNSET);
    }

    @Test
    public void testInvalidRange() {
        assertThrows(IllegalArgumentException.class,
                () -> new Builder(REASON_NONE).setMinBrightness(50).setMaxBrightness(10).build());
    }

    @Test
    public void testInvalidAnimationDuration() {
        assertThrows(IllegalArgumentException.class,
                () -> new Builder(REASON_NONE).setAnimationDurationMillis(-10).build());
        assertThrows(IllegalArgumentException.class,
                () -> new Builder(REASON_NONE).setAnimationDurationMillis(0).build());
    }

    @Test
    public void testBuilderAndGetters() {
        BrightnessRangeOverrideRequest request =
                new Builder(REASON_USER_AUTHENTICATION)
                        .setMinBrightness(100)
                        .setMaxBrightness(500)
                        .setBrightnessUnit(DisplayManager.BRIGHTNESS_UNIT_NITS)
                        .setAnimationDurationMillis(200L)
                        .build();

        assertThat(request.getReason()).isEqualTo(REASON_USER_AUTHENTICATION);
        assertThat(request.getMinBrightness()).isEqualTo(100f);
        assertThat(request.getMaxBrightness()).isEqualTo(500f);
        assertThat(request.getBrightnessUnit()).isEqualTo(DisplayManager.BRIGHTNESS_UNIT_NITS);
        assertThat(request.getAnimationDurationMillis()).isEqualTo(200L);
    }

    @Test
    public void testEqualsAndHashCode() {
        Builder builder =
                new Builder(REASON_USER_AUTHENTICATION)
                        .setMinBrightness(100)
                        .setMaxBrightness(500)
                        .setBrightnessUnit(DisplayManager.BRIGHTNESS_UNIT_NITS)
                        .setAnimationDurationMillis(200L);
        BrightnessRangeOverrideRequest request = builder.build();

        assertThat(request).isEqualTo(builder.build());
        assertThat(request.hashCode()).isEqualTo(builder.build().hashCode());
        assertThat(request).isNotEqualTo(builder.setMaxBrightness(600).build());
    }

    @Test
    public void testParcelable() {
        BrightnessRangeOverrideRequest request =
                new Builder(REASON_USER_AUTHENTICATION)
                        .setMinBrightness(20)
                        .setMaxBrightness(80)
                        .setBrightnessUnit(DisplayManager.BRIGHTNESS_UNIT_PERCENTAGE)
                        .setAnimationDurationMillis(1234L)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            request.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            BrightnessRangeOverrideRequest restored = CREATOR.createFromParcel(parcel);
            assertThat(restored).isEqualTo(request);
        } finally {
            parcel.recycle();
        }
    }
}
