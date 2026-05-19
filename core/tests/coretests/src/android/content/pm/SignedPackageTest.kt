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

package android.content.pm

import android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2
import android.os.Parcel
import android.platform.test.annotations.Presubmit
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@Presubmit
@RunWith(JUnit4::class)
class SignedPackageTest {

    @get:Rule
    val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testRegularPackageName_isNotWildcardPackageName() {
        val signedPackage = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(signedPackage.isWildcardPackageName).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testWildcardPackageName_isWildcardPackageName() {
        val signedPackage = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThrows(IllegalStateException::class.java) {
            signedPackage.packageName
        }
        assertThat(signedPackage.isWildcardPackageName).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testParceling_preservesWildcardState() {
        val originalWildcard = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val originalRegular = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        val parceledWildcard = parcelAndUnparcel(originalWildcard)
        val parceledRegular = parcelAndUnparcel(originalRegular)

        assertThrows(IllegalStateException::class.java) {
            parceledWildcard.packageName
        }
        assertThat(parceledWildcard.isWildcardPackageName).isTrue()

        assertThat(parceledRegular.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(parceledRegular.isWildcardPackageName).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testEquals_withWildcardPackages() {
        val wildcard1 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val wildcard2 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThat(wildcard1).isEqualTo(wildcard2)
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testEquals_betweenWildcardAndRegularPackage() {
        val wildcard = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val regular = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        assertThat(wildcard).isNotEqualTo(regular)
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testHashCode_withWildcardPackages() {
        val wildcard1 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val wildcard2 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThat(wildcard1.hashCode()).isEqualTo(wildcard2.hashCode())
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testGetPackageName_regularPackage_returnsPackageName() {
        val signedPackage = SignedPackage(TEST_PACKAGE, TEST_DIGEST)
        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testGetPackageName_wildcardPackage_throwsIllegalStateException() {
        val signedPackage = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        assertThrows(IllegalStateException::class.java) {
            signedPackage.packageName
        }
    }

    @Test
    @RequiresFlagsEnabled(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testSignedPackageParcel_preservesWildcardState() {
        val originalWildcard = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val originalRegular = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        val wildcardParcel = originalWildcard.toSignedPackageParcel()
        val regularParcel = originalRegular.toSignedPackageParcel()

        // Verify SignedPackageParcel fields
        assertThat(wildcardParcel.packageName).isEqualTo(WILDCARD_PACKAGE) // should be "*"
        assertThat(regularParcel.packageName).isEqualTo(TEST_PACKAGE)

        // Unparcel back to SignedPackage
        val unparceledWildcard = SignedPackage(wildcardParcel)
        val unparceledRegular = SignedPackage(regularParcel)

        assertThat(unparceledWildcard.isWildcardPackageName).isTrue()
        assertThat(unparceledRegular.isWildcardPackageName).isFalse()
        assertThat(unparceledRegular.packageName).isEqualTo(TEST_PACKAGE)

        // Verify equals() behaves correctly
        assertThat(unparceledWildcard).isEqualTo(originalWildcard)
        assertThat(unparceledRegular).isEqualTo(originalRegular)
    }

    private fun parcelAndUnparcel(signedPackage: SignedPackage): SignedPackage {
        val parcel = Parcel.obtain()
        return try {
            signedPackage.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            SignedPackage.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    companion object {
        private const val TEST_PACKAGE = "com.example.app"
        private const val WILDCARD_PACKAGE = "*"
        private val TEST_DIGEST: ByteArray? = null
    }
}
