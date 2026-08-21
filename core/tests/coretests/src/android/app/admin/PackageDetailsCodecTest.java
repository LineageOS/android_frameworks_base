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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.annotation.FlaggedApi;
import android.platform.test.annotations.Presubmit;
import android.util.Base64;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
@FlaggedApi(FLAG_PACKAGE_FAILURE_SECURITY_LOGGING_ENABLED)
public class PackageDetailsCodecTest {

    private static final String CERT_1 =
            "a1b2c3d4a1b2c3d4a1b2c3d4a1b2c3d4a1b2c3d4a1b2c3d4a1b2c3d4a1b2c3d4";
    private static final String CERT_2 =
            "e5f6a7b8e5f6a7b8e5f6a7b8e5f6a7b8e5f6a7b8e5f6a7b8e5f6a7b8e5f6a7b8";

    @Test
    public void testEncodeAndDecode_fullEvent() throws Exception {
        PackageDetails original =
                new PackageDetails.Builder("com.example.app")
                        .setVersionCode(123456L)
                        .setVersionName("1.2.3")
                        .setDisplayName("Example App")
                        .setInstallerPackageName("com.android.vending")
                        .setInstallationSource(
                                PackageDetails.INSTALLATION_SOURCE_PRIVILEGED_INSTALLER)
                        .setUserFacingType(PackageDetails.USER_FACING_TYPE_USER_FACING)
                        .setSigningKeyCerts(List.of(CERT_1, CERT_2))
                        .build();

        String serialized = PackageDetailsCodec.encode(original);
        assertNotNull(serialized);

        PackageDetails decoded = PackageDetailsCodec.decode(serialized);
        assertNotNull(decoded);
        assertEquals(original.getPackageName(), decoded.getPackageName());
        assertEquals(original.getVersionCode(), decoded.getVersionCode());
        assertEquals(original.getVersionName(), decoded.getVersionName());
        assertEquals(original.getDisplayName(), decoded.getDisplayName());
        assertEquals(original.getInstallerPackageName(), decoded.getInstallerPackageName());
        assertEquals(original.getInstallationSource(), decoded.getInstallationSource());
        assertEquals(original.getUserFacingType(), decoded.getUserFacingType());
        assertThat(decoded.getSigningKeyCerts())
                .containsExactlyElementsIn(original.getSigningKeyCerts())
                .inOrder();
        assertEquals(original, decoded);
    }

    @Test
    public void testEncodeAndDecode_minimalEvent() throws Exception {
        PackageDetails original =
                new PackageDetails.Builder("com.example.minimal").setVersionCode(100L).build();

        String serialized = PackageDetailsCodec.encode(original);
        assertNotNull(serialized);

        PackageDetails decoded = PackageDetailsCodec.decode(serialized);
        assertNotNull(decoded);
        assertEquals("com.example.minimal", decoded.getPackageName());
        assertEquals(100L, decoded.getVersionCode());
        assertNull(decoded.getVersionName());
        assertNull(decoded.getDisplayName());
        assertNull(decoded.getInstallerPackageName());
        assertEquals(
                PackageDetails.INSTALLATION_SOURCE_UNSPECIFIED, decoded.getInstallationSource());
        assertEquals(PackageDetails.USER_FACING_TYPE_UNSPECIFIED, decoded.getUserFacingType());
        assertThat(decoded.getSigningKeyCerts()).isEmpty();
        assertEquals(original, decoded);
    }

    @Test
    public void testEncodeAndDecode_nullAndEmpty() {
        assertNull(PackageDetailsCodec.encode(null));
        assertNull(PackageDetailsCodec.decode(null));
        assertNull(PackageDetailsCodec.decode(""));
        assertNull(PackageDetailsCodec.decode("definitely not a valid deserialized string"));
    }

    /**
     * Verifies that {@link PackageDetailsCodec#encode(PackageDetails)} outputs a valid Base64
     * string that does not contain newlines or null bytes, ensuring safety for native logging.
     */
    @Test
    public void testEncode_producesSafeBase64String() {
        PackageDetails details =
                new PackageDetails.Builder("com.example.app")
                        .setVersionCode(100L)
                        .setVersionName("1.0")
                        .build();

        String encoded = PackageDetailsCodec.encode(details);

        assertNotNull(encoded);
        // Base64 with NO_WRAP should not contain newlines or null bytes
        assertThat(encoded).doesNotContain("\n");
        assertThat(encoded).doesNotContain("\r");
        assertThat(encoded).doesNotContain("\0");

        // Verify that the string can be decoded as valid Base64
        byte[] decodedBytes = Base64.decode(encoded, Base64.NO_WRAP);
        assertNotNull(decodedBytes);
        assertThat(decodedBytes.length).isGreaterThan(0);
    }

    /**
     * Verifies that {@link PackageDetailsCodec#decode(String)} handles invalid Base64 strings
     * gracefully by returning null instead of throwing an exception.
     */
    @Test
    public void testDecode_invalidBase64String_returnsNull() {
        // String containing characters invalid in standard Base64 encoding
        String invalidBase64 = "!!!NotValidBase64!!!";

        PackageDetails decoded = PackageDetailsCodec.decode(invalidBase64);
        assertNull(decoded);
    }
}
