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
import android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED
import android.os.BadParcelableException
import android.os.Parcel
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.Presubmit
import android.platform.test.flag.junit.SetFlagsRule
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(JUnit4::class)
class SignedPackageTest {

    @get:Rule
    val setFlagsRule = SetFlagsRule()

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testRegularPackageName_isNotWildcardPackageName() {
        val signedPackage = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(signedPackage.isWildcardPackageName).isFalse()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testWildcardPackageName_isWildcardPackageName() {
        val signedPackage = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThrows(IllegalStateException::class.java) {
            signedPackage.packageName
        }
        assertThat(signedPackage.isWildcardPackageName).isTrue()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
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
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testEquals_withWildcardPackages() {
        val wildcard1 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val wildcard2 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThat(wildcard1).isEqualTo(wildcard2)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testEquals_betweenWildcardAndRegularPackage() {
        val wildcard = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val regular = SignedPackage(TEST_PACKAGE, TEST_DIGEST)

        assertThat(wildcard).isNotEqualTo(regular)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testHashCode_withWildcardPackages() {
        val wildcard1 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        val wildcard2 = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)

        assertThat(wildcard1.hashCode()).isEqualTo(wildcard2.hashCode())
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testGetPackageName_regularPackage_returnsPackageName() {
        val signedPackage = SignedPackage(TEST_PACKAGE, TEST_DIGEST)
        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testGetPackageName_wildcardPackage_throwsIllegalStateException() {
        val signedPackage = SignedPackage(WILDCARD_PACKAGE, TEST_DIGEST)
        assertThrows(IllegalStateException::class.java) {
            signedPackage.packageName
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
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

    @Test
    @EnableFlags(FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
    fun testSignedPackageParcel_withDigest_preservesDigest() {
        val original = SignedPackage(TEST_PACKAGE, TEST_CERTIFICATE_DIGEST_1)

        val parcel = original.toSignedPackageParcel()
        assertThat(parcel.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(parcel.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_1)

        val unparceled = SignedPackage(parcel)
        assertThat(unparceled.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(unparceled.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_1)
        assertThat(unparceled).isEqualTo(original)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun testSignedPackageParcel_withCertHistory_truncatesToLatestDigest() {
        val history = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val original = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history)

        val parcel = original.toSignedPackageParcel()
        assertThat(parcel.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(parcel.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_2)

        val unparceled = SignedPackage(parcel)
        assertThat(unparceled.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(unparceled.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_2)
        assertThat(unparceled.certificateDigestHistory).containsExactly(TEST_CERTIFICATE_DIGEST_2)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun constructor_withDigest_createsSingleItemHistory() {
        val signedPackage = SignedPackage(TEST_PACKAGE, TEST_CERTIFICATE_DIGEST_1)

        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(signedPackage.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_1)
        assertThat(signedPackage.hasCertificateDigest()).isTrue()
        assertThat(signedPackage.certificateDigestHistory).hasSize(1)
        assertThat(signedPackage.certificateDigestHistory!![0]).isEqualTo(TEST_CERTIFICATE_DIGEST_1)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun constructor_withoutDigest_resultsInNullHistory() {
        val signedPackage = SignedPackage(TEST_PACKAGE, null)

        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(signedPackage.hasCertificateDigest()).isFalse()
        assertThat(signedPackage.certificateDigestHistory).isNull()
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun getCertificateDigest_whenCertHistoryNull_throwsNullPointerException() {
        val signedPackage = SignedPackage(TEST_PACKAGE, null)

        assertThrows(NullPointerException::class.java) {
            signedPackage.certificateDigest
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun createWithCertificateDigestHistory_withValidHistory_preservesHistory() {
        val history = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val signedPackage = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history)

        assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
        assertThat(signedPackage.certificateDigest).isEqualTo(TEST_CERTIFICATE_DIGEST_2)
        assertThat(signedPackage.hasCertificateDigest()).isTrue()
        assertThat(signedPackage.certificateDigestHistory).hasSize(2)
        assertThat(signedPackage.certificateDigestHistory!![0]).isEqualTo(TEST_CERTIFICATE_DIGEST_1)
        assertThat(signedPackage.certificateDigestHistory!![1]).isEqualTo(TEST_CERTIFICATE_DIGEST_2)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun createWithCertificateDigestHistory_withEmptyHistory_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, listOf())
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun createWithCertificateDigestHistory_withOversizedHistory_throwsIllegalArgumentException() {
        val history =
            List(SignedPackage.MAX_CERTIFICATE_HISTORY_SIZE + 1) {
                TEST_CERTIFICATE_DIGEST_1
            }
        assertThrows(IllegalArgumentException::class.java) {
            SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history)
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withHistory_preservesHistory() {
        val history = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val original = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history)

        val parceled = parcelAndUnparcel(original)

        assertThat(parceled.packageName).isEqualTo(original.packageName)
        assertThat(parceled.certificateDigest).isEqualTo(original.getCertificateDigest())
        assertThat(parceled.certificateDigestHistory).hasSize(original.certificateDigestHistory!!.size)
        assertThat(parceled.certificateDigestHistory!![0]).isEqualTo(original.certificateDigestHistory!![0])
        assertThat(parceled.certificateDigestHistory!![1]).isEqualTo(original.certificateDigestHistory!![1])
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withSingleDigest_preservesHistory() {
        val original = SignedPackage(TEST_PACKAGE, TEST_CERTIFICATE_DIGEST_1)

        val parceled = parcelAndUnparcel(original)

        assertThat(parceled.packageName).isEqualTo(original.packageName)
        assertThat(parceled.certificateDigest).isEqualTo(original.certificateDigest)
        assertThat(parceled.certificateDigestHistory).hasSize(1)
        assertThat(parceled.certificateDigestHistory!![0]).isEqualTo(TEST_CERTIFICATE_DIGEST_1)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withNullDigest_preservesNullHistory() {
        val original = SignedPackage(TEST_PACKAGE, null)

        val parceled = parcelAndUnparcel(original)

        assertThat(parceled.packageName).isEqualTo(original.packageName)
        assertThat(parceled.hasCertificateDigest()).isFalse()
        assertThat(parceled.certificateDigestHistory).isNull()
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun equals_and_hashCode_withHistory() {
        val history1 = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val history2 = listOf(TEST_CERTIFICATE_DIGEST_1)

        val signedPackage1 = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history1)
        val signedPackage2 = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history1)
        val signedPackage3 = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history2)
        val signedPackage4 = SignedPackage(TEST_PACKAGE, TEST_CERTIFICATE_DIGEST_2)

        assertThat(signedPackage1).isEqualTo(signedPackage2)
        assertThat(signedPackage1).isNotEqualTo(signedPackage3)
        assertThat(signedPackage1).isNotEqualTo(signedPackage4)
        assertThat(signedPackage1.hashCode()).isEqualTo(signedPackage2.hashCode())
        assertThat(signedPackage1.hashCode()).isNotEqualTo(signedPackage3.hashCode())
        assertThat(signedPackage1.hashCode()).isNotEqualTo(signedPackage4.hashCode())
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun equals_and_hashCode_withDifferentHistoryOrder_notEqual() {
        val history1 = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val history2 = listOf(TEST_CERTIFICATE_DIGEST_2, TEST_CERTIFICATE_DIGEST_1)

        val signedPackage1 = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history1)
        val signedPackage2 = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history2)

        assertThat(signedPackage1).isNotEqualTo(signedPackage2)
        assertThat(signedPackage1.hashCode()).isNotEqualTo(signedPackage2.hashCode())
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun testEquals_withWildcardPackages_differentHistory_notEqual() {
        val wildcardWithHistory = SignedPackage.createWithCertificateDigestHistory(
            WILDCARD_PACKAGE,
            listOf(TEST_CERTIFICATE_DIGEST_1)
        )
        val wildcardEmptyHistory = SignedPackage(
            WILDCARD_PACKAGE,
            null
        )
        assertThat(wildcardWithHistory).isNotEqualTo(wildcardEmptyHistory)
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun testEqualsAndHashCode_withEmptyAndNonEmptyHistory_notEqual() {
        val withHistory = SignedPackage.createWithCertificateDigestHistory(
            TEST_PACKAGE,
            listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        )
        val emptyHistory = SignedPackage(TEST_PACKAGE, null)

        assertThat(withHistory).isNotEqualTo(emptyHistory)
        assertThat(emptyHistory).isNotEqualTo(withHistory)
        assertThat(withHistory.hashCode()).isNotEqualTo(emptyHistory.hashCode())
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun createWithCertificateDigestHistory_historyContainingNullDigest_IllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            SignedPackage.createWithCertificateDigestHistory(
                TEST_PACKAGE,
                listOf(TEST_CERTIFICATE_DIGEST_1, null)
            )
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun testToString() {
        val history = listOf(TEST_CERTIFICATE_DIGEST_1, TEST_CERTIFICATE_DIGEST_2)
        val packageWithHistory = SignedPackage.createWithCertificateDigestHistory(TEST_PACKAGE, history)
        val packageWithoutHistory = SignedPackage(TEST_PACKAGE, TEST_CERTIFICATE_DIGEST_1)
        val packageNull = SignedPackage(TEST_PACKAGE, null)

        assertThat(packageWithHistory.toString()).isEqualTo(
            "SignedPackage{packageName=com.example.app, certificateDigestHistory=[010203, 040506]}"
        )
        assertThat(packageWithoutHistory.toString()).isEqualTo(
            "SignedPackage{packageName=com.example.app, certificateDigestHistory=[010203]}"
        )
        assertThat(packageNull.toString()).isEqualTo(
            "SignedPackage{packageName=com.example.app, certificateDigestHistory=null}"
        )
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withTooLargeHistorySize_throwsBadParcelableException() {
        val parcel = Parcel.obtain()
        try {
            parcel.writeString8(TEST_PACKAGE)
            parcel.writeInt(SignedPackage.MAX_CERTIFICATE_HISTORY_SIZE + 1)
            parcel.setDataPosition(0)

            assertThrows(BadParcelableException::class.java) {
                SignedPackage.CREATOR.createFromParcel(parcel)
            }
        } finally {
            parcel.recycle()
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withNullDigestInHistory_throwsBadParcelableException() {
        val parcel = Parcel.obtain()
        try {
            parcel.writeString8(TEST_PACKAGE)
            parcel.writeInt(2)
            parcel.writeByteArray(TEST_CERTIFICATE_DIGEST_1)
            parcel.writeByteArray(null)
            parcel.setDataPosition(0)

            assertThrows(BadParcelableException::class.java) {
                SignedPackage.CREATOR.createFromParcel(parcel)
            }
        } finally {
            parcel.recycle()
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withZeroCertHistorySize_throwsBadParcelableException() {
        val parcel = Parcel.obtain()
        try {
            parcel.writeString8(TEST_PACKAGE)
            parcel.writeInt(0)
            parcel.setDataPosition(0)

            assertThrows(BadParcelableException::class.java) {
                SignedPackage.CREATOR.createFromParcel(parcel)
            }
        } finally {
            parcel.recycle()
        }
    }

    @Test
    @EnableFlags(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun parceling_withNegativeCertHistorySize_createsSignedPackageWithNullHistory() {
        val parcel = Parcel.obtain()
        try {
            parcel.writeString8(TEST_PACKAGE)
            parcel.writeInt(-1)
            parcel.setDataPosition(0)

            val signedPackage = SignedPackage.CREATOR.createFromParcel(parcel)
            assertThat(signedPackage.packageName).isEqualTo(TEST_PACKAGE)
            assertThat(signedPackage.hasCertificateDigest()).isFalse()
            assertThat(signedPackage.certificateDigestHistory).isNull()
        } finally {
            parcel.recycle()
        }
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

        private val TEST_CERTIFICATE_DIGEST_1 = byteArrayOf(1, 2, 3)
        private val TEST_CERTIFICATE_DIGEST_2 = byteArrayOf(4, 5, 6)
    }
}
