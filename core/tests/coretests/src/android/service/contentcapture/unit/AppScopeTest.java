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

package android.service.contentcapture.unit;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Parcel;
import android.service.contentcapture.conversation.AppScope;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link AppScope}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AppScopeTest {

    @Test
    public void testConstructor_singleArg_defaultValues() {
        AppScope appScope = new AppScope("com.example.chat");

        assertThat(appScope.getPackageName()).isEqualTo("com.example.chat");
        assertThat(appScope.getMinPackageVersionCode()).isEqualTo(AppScope.VERSION_CODE_UNSET);
        assertThat(appScope.getMaxPackageVersionCode()).isEqualTo(AppScope.VERSION_CODE_UNSET);
        assertThat(appScope.getMinSdkVersion()).isEqualTo(0);
        assertThat(appScope.getMaxSdkVersion()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void testConstructor_nullPackageName_throwsException() {
        assertThrows(NullPointerException.class, () -> new AppScope(null));
    }

    @Test
    public void testConstructor_explicitValues_success() {
        AppScope appScope = new AppScope("com.example.chat", 100L, 200L, 31, 35);

        assertThat(appScope.getPackageName()).isEqualTo("com.example.chat");
        assertThat(appScope.getMinPackageVersionCode()).isEqualTo(100L);
        assertThat(appScope.getMaxPackageVersionCode()).isEqualTo(200L);
        assertThat(appScope.getMinSdkVersion()).isEqualTo(31);
        assertThat(appScope.getMaxSdkVersion()).isEqualTo(35);
    }

    @Test
    public void testEqualsAndHashCode() {
        AppScope scope1 = new AppScope("com.example.chat", 100L, 200L, 31, 35);
        AppScope scope2 = new AppScope("com.example.chat", 100L, 200L, 31, 35);
        AppScope scopeDifferent = new AppScope("com.example.other", 100L, 200L, 31, 35);

        assertThat(scope1).isEqualTo(scope2);
        assertThat(scope1.hashCode()).isEqualTo(scope2.hashCode());
        assertThat(scope1).isNotEqualTo(scopeDifferent);
    }

    @Test
    public void testParcelUnparcel() {
        AppScope original = new AppScope("com.example.chat", 100L, 200L, 31, 35);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AppScope unparceled = AppScope.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getPackageName()).isEqualTo("com.example.chat");
        assertThat(unparceled.getMinPackageVersionCode()).isEqualTo(100L);
        assertThat(unparceled.getMaxPackageVersionCode()).isEqualTo(200L);
        assertThat(unparceled.getMinSdkVersion()).isEqualTo(31);
        assertThat(unparceled.getMaxSdkVersion()).isEqualTo(35);
    }
}
