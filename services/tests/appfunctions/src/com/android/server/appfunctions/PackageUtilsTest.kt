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

package com.android.server.appfunctions

import android.content.Context
import android.content.pm.PackageManagerInternal
import android.content.pm.Signature
import android.content.pm.SigningDetails
import android.content.res.Resources
import com.android.internal.util.HexDump
import com.android.server.LocalServices
import com.android.server.pm.pkg.PackageStateInternal
import com.google.common.truth.Truth.assertThat
import java.security.MessageDigest
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class PackageUtilsTest {
    private lateinit var context: Context
    private lateinit var resources: Resources
    private lateinit var packageManagerInternal: PackageManagerInternal
    private lateinit var packageUtils: PackageUtilsImpl

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        resources = mock(Resources::class.java)
        packageManagerInternal = mock(PackageManagerInternal::class.java)

        `when`(context.resources).thenReturn(resources)

        // Register local service
        LocalServices.removeServiceForTest(PackageManagerInternal::class.java)
        LocalServices.addService(PackageManagerInternal::class.java, packageManagerInternal)

        packageUtils = PackageUtilsImpl(context)
    }

    @After
    fun tearDown() {
        LocalServices.removeServiceForTest(PackageManagerInternal::class.java)
    }

    @Test
    fun isPrivilegedOrKnownSigner_privilegedApp_returnsTrue() {
        val packageState = mock(PackageStateInternal::class.java)
        `when`(packageState.isPrivileged).thenReturn(true)
        `when`(packageManagerInternal.getPackageStateInternal(TEST_PACKAGE)).thenReturn(packageState)

        val result = packageUtils.isPrivilegedOrKnownSigner(TEST_PACKAGE)

        assertThat(result).isTrue()
    }

    @Test
    fun isPrivilegedOrKnownSigner_notPrivilegedNotKnown_returnsFalse() {
        val packageState = mock(PackageStateInternal::class.java)
        `when`(packageState.isPrivileged).thenReturn(false)
        `when`(packageState.signingDetails).thenReturn(null)
        `when`(packageManagerInternal.getPackageStateInternal(TEST_PACKAGE)).thenReturn(packageState)
        `when`(resources.getStringArray(anyInt())).thenReturn(emptyArray())

        val result = packageUtils.isPrivilegedOrKnownSigner(TEST_PACKAGE)

        assertThat(result).isFalse()
    }

    @Test
    fun isPrivilegedOrKnownSigner_knownSigner_returnsTrue() {
        val packageState = mock(PackageStateInternal::class.java)
        `when`(packageState.isPrivileged).thenReturn(false)
        `when`(packageManagerInternal.getPackageStateInternal(TEST_PACKAGE)).thenReturn(packageState)

        `when`(resources.getStringArray(com.android.internal.R.array.config_executeAppFunctionsKnownSigners))
            .thenReturn(arrayOf(TEST_SIGNATURE_DIGEST_HEX))

        val signingDetails = SigningDetails(
            arrayOf(TEST_SIGNATURE),
            SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
            null,
            null
        )
        `when`(packageState.signingDetails).thenReturn(signingDetails)

        val result = packageUtils.isPrivilegedOrKnownSigner(TEST_PACKAGE)

        assertThat(result).isTrue()
    }

    @Test
    fun isPrivilegedOrKnownSigner_notKnownSigner_returnsFalse() {
        val packageState = mock(PackageStateInternal::class.java)
        `when`(packageState.isPrivileged).thenReturn(false)
        `when`(packageManagerInternal.getPackageStateInternal(TEST_PACKAGE)).thenReturn(packageState)

        val differentSignature = Signature(ByteArray(100) { (it + 1).toByte() })
        val md = MessageDigest.getInstance("SHA-256")
        val differentDigestBytes = md.digest(differentSignature.toByteArray())
        val differentDigestHex = HexDump.toHexString(differentDigestBytes).uppercase(Locale.US)

        `when`(resources.getStringArray(com.android.internal.R.array.config_executeAppFunctionsKnownSigners))
            .thenReturn(arrayOf(differentDigestHex))

        val signingDetails = SigningDetails(
            arrayOf(TEST_SIGNATURE),
            SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
            null,
            null
        )
        `when`(packageState.signingDetails).thenReturn(signingDetails)

        val result = packageUtils.isPrivilegedOrKnownSigner(TEST_PACKAGE)

        assertThat(result).isFalse()
    }

    companion object {
        private const val TEST_PACKAGE = "com.example.app"
        private val TEST_SIGNATURE = Signature(ByteArray(100) { it.toByte() })
        private val TEST_SIGNATURE_DIGEST_HEX by lazy {
            HexDump.toHexString(MessageDigest.getInstance("SHA-256").digest(TEST_SIGNATURE.toByteArray()))
                .uppercase(Locale.US)
        }
    }
}
