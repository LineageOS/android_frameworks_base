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

package android.app.admin;

import static android.app.admin.flags.Flags.FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

import android.annotation.FlaggedApi;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
@FlaggedApi(FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED)
public class PackageDetailsTest {

    private static final String CERT_1 =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String CERT_2 =
            "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
    private static final String CERT_UPPERCASE =
            "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF";

    @Test
    public void testBuilder_constructorValidation() {
        // Verify null packageName throws NullPointerException
        assertThrows(NullPointerException.class, () -> new PackageDetails.Builder(null));
    }

    @Test
    public void testBuilder_signingKeyCertsValidationAndLowercasing() {
        // Verify null list throws NullPointerException
        assertThrows(
                NullPointerException.class,
                () -> new PackageDetails.Builder("com.android.test").setSigningKeyCerts(null));

        // Verify null element in signingKeyCerts throws NullPointerException
        List<String> listWithNull = new ArrayList<>();
        listWithNull.add(null);
        assertThrows(
                NullPointerException.class,
                () ->
                        new PackageDetails.Builder("com.android.test")
                                .setSigningKeyCerts(listWithNull));

        // Verify invalid SHA-256 cert string format (too short) throws IllegalArgumentException
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new PackageDetails.Builder("com.android.test")
                                .setSigningKeyCerts(List.of("invalid_cert")));

        // Verify non-hex chars of length 64 throws IllegalArgumentException
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new PackageDetails.Builder("com.android.test")
                                .setSigningKeyCerts(
                                        List.of(
                                                "zzzzzzzzzzzzzzzzzzzzzzzz"
                                                    + "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz")));

        // Verify uppercase hex cert string is normalized to lowercase
        PackageDetails uppercaseCertEvent =
                new PackageDetails.Builder("com.android.test")
                        .setVersionCode(12345L)
                        .setSigningKeyCerts(List.of(CERT_UPPERCASE))
                        .build();
        assertThat(uppercaseCertEvent.getSigningKeyCerts()).containsExactly(CERT_1);
    }

    @Test
    public void testEqualityAndHashCode() {
        PackageDetails base =
                new PackageDetails.Builder("com.android.test")
                        .setVersionCode(12345L)
                        .setVersionName("1.0.0")
                        .setDisplayName("Test App")
                        .setInstallerPackageName("com.android.vending")
                        .setInstallationSource(
                                PackageDetails.INSTALLATION_SOURCE_PRIVILEGED_INSTALLER)
                        .setUserFacingType(PackageDetails.USER_FACING_TYPE_USER_FACING)
                        .setSigningKeyCerts(List.of(CERT_1, CERT_2))
                        .build();

        PackageDetails same =
                new PackageDetails.Builder("com.android.test")
                        .setVersionCode(12345L)
                        .setVersionName("1.0.0")
                        .setDisplayName("Test App")
                        .setInstallerPackageName("com.android.vending")
                        .setInstallationSource(
                                PackageDetails.INSTALLATION_SOURCE_PRIVILEGED_INSTALLER)
                        .setUserFacingType(PackageDetails.USER_FACING_TYPE_USER_FACING)
                        .setSigningKeyCerts(List.of(CERT_1, CERT_2))
                        .build();

        assertEquals(base, same);
        assertEquals(base.hashCode(), same.hashCode());

        PackageDetails diffPackageName =
                new PackageDetails.Builder("com.android.other").setVersionCode(12345L).build();
        assertNotEquals(base, diffPackageName);
        assertNotEquals(base.hashCode(), diffPackageName.hashCode());
    }
}
