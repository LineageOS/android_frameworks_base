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

package com.android.server.security.authenticationpolicy.agent;

import static com.google.common.truth.Truth.assertThat;

import android.os.Parcel;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CrossDeviceAuthenticationExtensionsTest {

    @Test
    public void testDefaultBuilder_requiresComputerControlIsFalse() {
        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder().build();

        assertThat(extensions.requiresComputerControl()).isFalse();
    }

    @Test
    public void testBuilder_setRequiresComputerControlTrue() {
        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        assertThat(extensions.requiresComputerControl()).isTrue();
    }

    @Test
    public void testParcelable_writeAndRead() {
        final CrossDeviceAuthenticationExtensions original =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticationExtensions unparceled =
                CrossDeviceAuthenticationExtensions.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled.requiresComputerControl()).isTrue();
        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.hashCode()).isEqualTo(original.hashCode());
    }

    @Test
    public void testEqualsAndHashCode() {
        final CrossDeviceAuthenticationExtensions ext1 =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();
        final CrossDeviceAuthenticationExtensions ext2 =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();
        final CrossDeviceAuthenticationExtensions ext3 =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(false)
                        .build();

        assertThat(ext1).isEqualTo(ext2);
        assertThat(ext1.hashCode()).isEqualTo(ext2.hashCode());
        assertThat(ext1).isNotEqualTo(ext3);
    }
}
