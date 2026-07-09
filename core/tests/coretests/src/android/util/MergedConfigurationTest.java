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

package android.util;

import static com.google.common.truth.Truth.assertThat;

import android.content.res.Configuration;
import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link MergedConfiguration}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MergedConfigurationTest {

    /** Verifies that default initialization creates non-null configuration instances. */
    @Test
    public void testDefaultConstructor() {
        MergedConfiguration config = new MergedConfiguration();
        assertThat(config.getGlobalConfiguration()).isNotNull();
        assertThat(config.getOverrideConfiguration()).isNotNull();
        assertThat(config.getMergedConfiguration()).isNotNull();
    }

    /** Verifies that setting global and override configurations merges them correctly. */
    @Test
    public void testSetConfiguration() {
        Configuration global = new Configuration();
        global.orientation = Configuration.ORIENTATION_PORTRAIT;
        global.densityDpi = 160;

        Configuration override = new Configuration();
        override.orientation = Configuration.ORIENTATION_LANDSCAPE;

        MergedConfiguration merged = new MergedConfiguration(global, override);

        assertThat(merged.getGlobalConfiguration().orientation)
                .isEqualTo(Configuration.ORIENTATION_PORTRAIT);
        assertThat(merged.getOverrideConfiguration().orientation)
                .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
        assertThat(merged.getMergedConfiguration().orientation)
                .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
        assertThat(merged.getMergedConfiguration().densityDpi).isEqualTo(160);
    }

    /** Verifies updating global and override configurations independently updates merged config. */
    @Test
    public void testSetGlobalAndOverrideSeparately() {
        MergedConfiguration merged = new MergedConfiguration();

        Configuration global = new Configuration();
        global.fontScale = 1.2f;
        merged.setGlobalConfiguration(global);
        assertThat(merged.getMergedConfiguration().fontScale).isEqualTo(1.2f);

        Configuration override = new Configuration();
        override.fontScale = 1.5f;
        merged.setOverrideConfiguration(override);
        assertThat(merged.getMergedConfiguration().fontScale).isEqualTo(1.5f);
    }

    /** Verifies copying values from another MergedConfiguration instance duplicates all configs. */
    @Test
    public void testSetTo() {
        Configuration global = new Configuration();
        global.keyboard = Configuration.KEYBOARD_QWERTY;

        Configuration override = new Configuration();
        override.navigation = Configuration.NAVIGATION_DPAD;

        MergedConfiguration source = new MergedConfiguration(global, override);
        MergedConfiguration target = new MergedConfiguration();
        target.setTo(source);

        assertThat(target).isEqualTo(source);
        assertThat(target.getGlobalConfiguration().keyboard)
                .isEqualTo(Configuration.KEYBOARD_QWERTY);
        assertThat(target.getOverrideConfiguration().navigation)
                .isEqualTo(Configuration.NAVIGATION_DPAD);
    }

    /** Verifies that unsetting clears all stored configurations. */
    @Test
    public void testUnset() {
        Configuration global = new Configuration();
        global.densityDpi = 320;
        MergedConfiguration merged = new MergedConfiguration(global);
        merged.unset();

        assertThat(merged.getGlobalConfiguration().densityDpi)
                .isEqualTo(Configuration.DENSITY_DPI_UNDEFINED);
        assertThat(merged.getMergedConfiguration().densityDpi)
                .isEqualTo(Configuration.DENSITY_DPI_UNDEFINED);
    }

    /** Verifies equality and hash code consistency based on merged configuration state. */
    @Test
    public void testEqualsAndHashCode() {
        Configuration global1 = new Configuration();
        global1.orientation = Configuration.ORIENTATION_PORTRAIT;
        MergedConfiguration config1 = new MergedConfiguration(global1);

        Configuration global2 = new Configuration();
        global2.orientation = Configuration.ORIENTATION_PORTRAIT;
        MergedConfiguration config2 = new MergedConfiguration(global2);

        assertThat(config1).isEqualTo(config2);
        assertThat(config1.hashCode()).isEqualTo(config2.hashCode());
    }

    /** Verifies parceling preserves all configuration values. */
    @Test
    public void testParceling() {
        Configuration global = new Configuration();
        global.orientation = Configuration.ORIENTATION_LANDSCAPE;
        Configuration override = new Configuration();
        override.densityDpi = 240;

        MergedConfiguration original = new MergedConfiguration(global, override);

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            MergedConfiguration fromParcel = MergedConfiguration.CREATOR.createFromParcel(parcel);

            assertThat(fromParcel).isEqualTo(original);
            assertThat(fromParcel.getGlobalConfiguration().orientation)
                    .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);
            assertThat(fromParcel.getOverrideConfiguration().densityDpi).isEqualTo(240);
        } finally {
            parcel.recycle();
        }
    }
}
