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

package android.app.customization.clock;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Parcelable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClockInstanceTest {

    private ComponentName mTestComponent;
    private ClockDescription mTestDescription;
    private ParcelFileDescriptor mTestPfd;

    @Before
    public void setUp() throws Exception {
        mTestComponent = new ComponentName("com.android.test", "com.android.test.ClockService");
        mTestDescription = new ClockDescription(
                mTestComponent, "clock_1", "Title", "Desc", 0xFF0000, null, null);

        // Open /dev/null as a safe way to get a valid ParcelFileDescriptor for testing
        mTestPfd = ParcelFileDescriptor.open(
                new File("/dev/null"), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @After
    public void tearDown() throws IOException {
        if (mTestPfd != null) {
            mTestPfd.close();
        }
    }

    @Test
    public void constructor_andGetters_workCorrectly() {
        Map<String, ParcelFileDescriptor> assets = Map.of("test_asset", mTestPfd);
        ClockInstance instance = new ClockInstance(mTestDescription, assets);

        assertThat(instance.getClockDescription()).isEqualTo(mTestDescription);
        assertThat(instance.getAssets()).isEqualTo(assets);
    }

    @Test
    public void equals_returnsTrue_whenDescriptionAndAssetsMatch() {
        Map<String, ParcelFileDescriptor> assets = Map.of("test_asset", mTestPfd);
        ClockInstance instance1 = new ClockInstance(mTestDescription, assets);
        ClockInstance instance2 = new ClockInstance(mTestDescription, assets);

        assertThat(instance1).isEqualTo(instance2);
    }

    @Test
    public void equals_returnsFalse_whenAssetsDiffer() {
        ClockInstance instance1 = new ClockInstance(mTestDescription, null);
        ClockInstance instance2 = new ClockInstance(
                mTestDescription, Map.of("test_asset", mTestPfd));

        assertThat(instance1).isNotEqualTo(instance2);
    }

    @Test
    public void describeContents_returnsZero_whenAssetsAreNull() {
        ClockInstance instance = new ClockInstance(mTestDescription, null);

        assertThat(instance.describeContents()).isEqualTo(0);
    }

    @Test
    public void describeContents_returnsZero_whenAssetsAreEmpty() {
        ClockInstance instance = new ClockInstance(mTestDescription, Collections.emptyMap());

        assertThat(instance.describeContents()).isEqualTo(0);
    }

    @Test
    public void describeContents_returnsFileDescriptorFlag_whenAssetsArePresent() {
        ClockInstance instance = new ClockInstance(
                mTestDescription, Map.of("test_asset", mTestPfd));

        assertThat(instance.describeContents()).isEqualTo(Parcelable.CONTENTS_FILE_DESCRIPTOR);
    }

    @Test
    public void parcel_roundTripSucceeds_withNullAssets() {
        ClockInstance source = new ClockInstance(mTestDescription, null);

        Parcel parcel = Parcel.obtain();
        source.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ClockInstance destination = ClockInstance.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(destination.getClockDescription()).isEqualTo(source.getClockDescription());
        assertThat(destination.getAssets()).isNull();
    }

    @Test
    public void parcel_roundTripSucceeds_withAssets() {
        ClockInstance source = new ClockInstance(mTestDescription, Map.of("test_asset", mTestPfd));

        Parcel parcel = Parcel.obtain();
        source.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ClockInstance destination = ClockInstance.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(destination.getClockDescription()).isEqualTo(source.getClockDescription());
        assertThat(destination.getAssets()).isNotNull();
        assertThat(destination.getAssets()).hasSize(1);
        assertThat(destination.getAssets()).containsKey("test_asset");

        // Verify the unparceled file descriptor is still valid
        ParcelFileDescriptor destPfd = destination.getAssets().get("test_asset");
        assertThat(destPfd.getFileDescriptor().valid()).isTrue();
    }
}