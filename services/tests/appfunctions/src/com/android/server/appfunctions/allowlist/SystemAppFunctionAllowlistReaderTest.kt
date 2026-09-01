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

package com.android.server.appfunctions.allowlist

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.platform.test.annotations.RequiresFlagsDisabled
import com.android.server.appfunctions.PackageUtils as AppPackageUtils
import android.content.pm.Signature
import android.content.pm.SignedPackage
import android.content.pm.SigningInfo
import android.os.Bundle
import android.os.allowlist.AllowlistManager
import android.os.allowlist.AllowlistRequest
import android.os.allowlist.AllowlistResponse
import android.content.pm.SignedPackageWithMetadata
import android.os.allowlist.SignedPackageMultiMap
import android.os.allowlist.SignedPackageWithMetadataMultiMap
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.util.PackageUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.server.appfunctions.ServiceConfig
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.function.Consumer
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
@RequiresFlagsEnabled(android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_FUNCTION_MANAGER)
class SystemAppFunctionAllowlistReaderTest {
    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var packageManager: PackageManager
    private lateinit var allowlistManager: AllowlistManager
    private lateinit var serviceConfig: ServiceConfig
    private lateinit var allowlistReader: SystemAppFunctionAllowlistReader

    private val directExecutor = MoreExecutors.directExecutor()

    @Before
    fun setUp() {
        context = mock(Context::class.java)
        packageManager = mock(PackageManager::class.java)
        allowlistManager = mock(AllowlistManager::class.java)
        serviceConfig = mock(ServiceConfig::class.java)
        appPackageUtils = mock(AppPackageUtils::class.java)

        `when`(serviceConfig.appFunctionAllowlistCacheSize).thenReturn(TEST_CACHE_SIZE)
        // Default to privileged to allow old tests to pass when flag is ON
        `when`(appPackageUtils.isPrivilegedOrKnownSigner(any()))
            .thenReturn(true)

        allowlistReader =
            SystemAppFunctionAllowlistReader(
                context,
                packageManager,
                allowlistManager,
                serviceConfig,
                directExecutor,
                appPackageUtils
            )
    }

    @Test
    fun isAllowlisted_samePackage_returnsTrue() {
        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, AGENT_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlisted_packageNotFound_returnsFalse() {
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenThrow(PackageManager.NameNotFoundException())

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_noSigningInfo_returnsFalse() {
        val packageInfo =
            PackageInfo().apply {
                packageName = AGENT_PACKAGE
                signingInfo = null
            }
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_noCertificates_returnsFalse() {
        val packageInfo =
            PackageInfo().apply {
                packageName = AGENT_PACKAGE
                signingInfo = SigningInfo()
            }
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_nullMap_returnFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, null)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_emptyMap_returnFalse() {
        val allowlistMap = emptyMap<SignedPackage, List<SignedPackage>>()
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_agentMissingFromMap_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val otherAgentSignedPackage = buildSignedPackage(OTHER_AGENT_PACKAGE, SIGNATURE)
        val otherSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(otherAgentSignedPackage to listOf(otherSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_agentWrongSignature_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, WRONG_SIGNATURE)
        val otherSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(otherSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_allowlistContainsTarget_returnsTrue() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun getAllowlistedTargetPackages_returnsTargetSet() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.getAllowlistedTargetPackages(AGENT_PACKAGE, 0).get()

        assertThat(result).containsExactly(TARGET_PACKAGE)
    }

    @Test
    fun isAllowlistedAgent_returnsTrueWhenAllowlisted() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlistedAgent(AGENT_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlistedAgent_returnsTrueWhenAllowlistedButNoTargets() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val allowlistMap = mapOf(agentSignedPackage to emptyList<SignedPackage>())
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlistedAgent(AGENT_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlistedAgent_returnsFalseWhenNotAllowlisted() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val allowlistMap = emptyMap<SignedPackage, List<SignedPackage>>()
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlistedAgent(AGENT_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun getAllowlistedTargetPackages_queryException_returnsNull() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_UNKNOWN, null)

        val result = allowlistReader.getAllowlistedTargetPackages(AGENT_PACKAGE, 0).get()

        assertThat(result).isNull()
    }

    @Test
    fun isAllowlistedAgent_queryException_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_UNKNOWN, null)

        val result = allowlistReader.isAllowlistedAgent(AGENT_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_allowlistDoesNotContainTarget_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val otherSignedPackage = buildSignedPackage(OTHER_TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(otherSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_allowlistContainsWildcard_returnsTrue() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val wildcardSignedPackage = buildSignedPackage("*")
        val allowlistMap = mapOf(agentSignedPackage to listOf(wildcardSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlisted_providerError_returnsTrue() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_PROVIDER, null)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlisted_networkError_returnsTrue() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_NETWORK, null)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlisted_unknownError_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_UNKNOWN, null)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_queryAllowlistThrowsSynchronousException_returnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        `when`(allowlistManager.queryAllowlist(any(), any(), any()))
            .thenThrow(RuntimeException("Simulated sync exception"))

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsDisabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_multipleCertificates_usesLastCertificateShouldReturnTrue() {
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(WRONG_SIGNATURE, SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)

        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsDisabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_multipleCertificates_useFirstCertificateShouldReturnFalse() {
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(WRONG_SIGNATURE, SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)

        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, WRONG_SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun onAllowlistChanged_updatesMultipleAgents() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupPackageInfo(OTHER_AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val otherAgentSignedPackage = buildSignedPackage(OTHER_AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(
                agentSignedPackage to listOf(targetSignedPackage),
                otherAgentSignedPackage to listOf(targetSignedPackage),
            ),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        allowlistReader.isAllowlisted(OTHER_AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        // Update the allowlist, remove target from AGENT_PACKAGE and update OTHER_AGENT_PACKAGE to
        // contain OTHER_TARGET_PACKAGE.
        val otherTargetSignedPackage = buildSignedPackage(OTHER_TARGET_PACKAGE)
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(
                agentSignedPackage to emptyList(),
                otherAgentSignedPackage to listOf(otherTargetSignedPackage),
            ),
        )

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))

        assertThat(allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()).isFalse()
        assertThat(allowlistReader.isAllowlisted(OTHER_AGENT_PACKAGE, TARGET_PACKAGE, 0).get())
            .isFalse()
        assertThat(
                allowlistReader.isAllowlisted(OTHER_AGENT_PACKAGE, OTHER_TARGET_PACKAGE, 0).get()
            )
            .isTrue()
    }

    @Test
    fun onAllowlistChanged_removesDeletedAgentFromCache() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        // Notify the listener that the original agent has been removed
        // from the allowlist.
        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, emptyMap())

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))
        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun onAllowlistChanged_queryFails_keepsOldCache() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        // Notify the listener that the allowlist has changed but the query
        // fails with a network error.
        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_NETWORK, null)

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))
        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    fun isAllowlisted_enforcesCacheCapacity_returnsCorrectResult() {
        val agents = (1..5).map { "com.example.agent$it" }
        for (agent in agents) {
            setupPackageInfo(agent, SIGNATURE, 0)
        }
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = agents.associate {
            buildSignedPackage(it, SIGNATURE) to listOf(targetSignedPackage)
        }
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        for (i in 1..3) {
            for (agent in agents) {
                assertThat(allowlistReader.isAllowlisted(agent, TARGET_PACKAGE, 0).get()).isTrue()
                assertThat(allowlistReader.isAllowlisted(agent, OTHER_TARGET_PACKAGE, 0).get())
                    .isFalse()
                assertThat(
                        allowlistReader.isAllowlisted(OTHER_AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
                    )
                    .isFalse()
            }
        }
        // No matter how many times isAllowlisted is called, the allowlist
        // listener should only be added once.
        verify(allowlistManager, times(1)).addOnAllowlistChangedListener(any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun onAllowlistChanged_notifiesObserver() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        val listener = mock(AppFunctionAllowlistReader.AllowlistChangeListener::class.java)
        allowlistReader.startObservingAllowlistChanges(listener)

        // Update allowlist to remove target
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to emptyList()),
        )

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))

        verify(listener).onAllowlistChanged(AGENT_PACKAGE)
    }

    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun onAllowlistChanged_cacheIncomplete_notifiesAllPackages() {
        val agent1 = "com.example.agent1"
        val agent2 = "com.example.agent2"
        val agent3 = "com.example.agent3"
        setupPackageInfo(agent1, SIGNATURE, 0)
        setupPackageInfo(agent2, SIGNATURE, 0)
        setupPackageInfo(agent3, SIGNATURE, 0)

        val agent1Signed = buildSignedPackage(agent1, SIGNATURE)
        val agent2Signed = buildSignedPackage(agent2, SIGNATURE)
        val agent3Signed = buildSignedPackage(agent3, SIGNATURE)
        val targetSigned = buildSignedPackage(TARGET_PACKAGE)
        val newTargetSigned = buildSignedPackage("com.example.newtarget")

        // 1. Initial allowlist has 3 agents (> TEST_CACHE_SIZE of 2), making the cache incomplete
        val initialMap = mapOf(
            agent1Signed to listOf(targetSigned),
            agent2Signed to listOf(targetSigned),
            agent3Signed to listOf(targetSigned)
        )
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, initialMap)

        // Populate cache (so mCache is populated with 2 items and mIsFullyCached = false)
        allowlistReader.isAllowlisted(agent1, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>

        val listener = mock(AppFunctionAllowlistReader.AllowlistChangeListener::class.java)
        allowlistReader.startObservingAllowlistChanges(listener)

        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        // 2. Setup updated allowlist response (with different targets)
        val updatedMap = mapOf(
            agent1Signed to listOf(newTargetSigned),
            agent2Signed to listOf(newTargetSigned),
            agent3Signed to listOf(newTargetSigned)
        )
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, updatedMap)

        // Trigger change listener
        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))

        // Since the previous cache was incomplete, we expect over-notification for all packages
        verify(listener).onAllowlistChanged(agent1)
        verify(listener).onAllowlistChanged(agent2)
        verify(listener).onAllowlistChanged(agent3)
    }

    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun onAllowlistChanged_targetsNotChanged_doesNotNotifyObserver() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)

        // 1. Setup initial allowlist targets
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )
        // Populate cache
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        val listener = mock(AppFunctionAllowlistReader.AllowlistChangeListener::class.java)
        allowlistReader.startObservingAllowlistChanges(listener)

        // 2. Setup the SAME allowlist response (no change)
        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )

        // Trigger change listener
        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))

        // 3. Verify that the observer is NEVER notified!
        verify(listener, org.mockito.Mockito.never()).onAllowlistChanged(org.mockito.ArgumentMatchers.anyString())
    }

    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun onAllowlistChanged_newPackageAdded_notifiesObserver() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to emptyList()),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        val listener = mock(AppFunctionAllowlistReader.AllowlistChangeListener::class.java)
        allowlistReader.startObservingAllowlistChanges(listener)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))
        verify(listener).onAllowlistChanged(AGENT_PACKAGE)
    }

    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun onAllowlistChanged_existingPackageRemoved_notifiesObserver() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            mapOf(agentSignedPackage to listOf(targetSignedPackage)),
        )
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        @Suppress("UNCHECKED_CAST")
        val listenerCaptor =
            ArgumentCaptor.forClass(Consumer::class.java)
                as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager)
            .addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())

        val listener = mock(AppFunctionAllowlistReader.AllowlistChangeListener::class.java)
        allowlistReader.startObservingAllowlistChanges(listener)

        setupAllowlistResponse(
            AllowlistManager.RESPONSE_STATUS_SUCCESS,
            emptyMap(),
        )

        listenerCaptor.value.accept(mock(AllowlistRequest::class.java))
        verify(listener).onAllowlistChanged(AGENT_PACKAGE)
    }


    private fun setupPackageInfo(packageName: String, signature: Signature, userId: Int) {
        val packageInfo = PackageInfo().apply { this.packageName = packageName }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory).thenReturn(arrayOf(signature))
        packageInfo.signingInfo = mockSigningInfo

        `when`(packageManager.getPackageInfoAsUser(eq(packageName), anyInt(), eq(userId)))
            .thenReturn(packageInfo)
    }

    private fun buildSignedPackage(
        packageName: String,
        signature: Signature? = null,
    ): SignedPackage {
        val digest = signature?.let { PackageUtils.computeSha256DigestBytes(it.toByteArray()) }
        return SignedPackage(packageName, digest)
    }

    private fun setupAllowlistResponse(
        status: Int,
        allowlistMap: Map<SignedPackage, List<SignedPackage>>?,
    ) {
        doAnswer { invocation ->
                val consumer = invocation.arguments[2] as Consumer<AllowlistResponse>
                val data = Bundle()
                if (allowlistMap != null) {
                    val multiMap = SignedPackageMultiMap(allowlistMap)
                    data.putParcelable(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                        multiMap,
                    )
                }
                consumer.accept(AllowlistResponse(status, data))
            }
            .`when`(allowlistManager)
            .queryAllowlist(any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_shouldReturnsTrue_whenIsPrivilegedAndV2FlagEnabled() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_flagOn_notPrivilegedCaller_returnsFalse() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsDisabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_flagOff_notPrivilegedCaller_returnsTrue() {
        setUpReaderWithNullPackageUtils()
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_flagOn_temporaryCaller_returnsTrue() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        allowlistReader.setTemporaryCaller(AGENT_PACKAGE)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_flagOn_temporaryCaller_cleared_returnsFalse() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        allowlistReader.setTemporaryCaller(AGENT_PACKAGE)
        allowlistReader.setTemporaryCaller(null)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun getAllowlistedTargetPackages_flagOn_notPrivilegedCaller_returnsNull() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.getAllowlistedTargetPackages(AGENT_PACKAGE, 0).get()

        assertThat(result).isNull()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun getAllowlistedTargetPackages_flagOn_isPrivilegedCaller_returnsTargets() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.getAllowlistedTargetPackages(AGENT_PACKAGE, 0).get()

        assertThat(result).containsExactly(TARGET_PACKAGE)
    }


    @Test
    fun isAllowlisted_completeCache_agentNotInCache_fastPathReturnsFalse() {
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        setupPackageInfo(OTHER_AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        // System allowlist has 1 agent (<= TEST_CACHE_SIZE of 2), so cache is complete
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        // Populate complete cache
        allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        // OTHER_AGENT_PACKAGE is missing and cache is complete, so should return false immediately
        val result = allowlistReader.isAllowlisted(OTHER_AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    fun isAllowlisted_incompleteCache_agentNotInCache_fallsBackToRemoteQuery() {
        val agent1 = "com.example.agent1"
        val agent2 = "com.example.agent2"
        val agent3 = "com.example.agent3"
        setupPackageInfo(agent1, SIGNATURE, 0)
        setupPackageInfo(agent2, SIGNATURE, 0)
        setupPackageInfo(agent3, SIGNATURE, 0)

        val agent1Signed = buildSignedPackage(agent1, SIGNATURE)
        val agent2Signed = buildSignedPackage(agent2, SIGNATURE)
        val agent3Signed = buildSignedPackage(agent3, SIGNATURE)
        val targetSigned = buildSignedPackage(TARGET_PACKAGE)

        // Remote allowlist has 3 items (> TEST_CACHE_SIZE of 2), so cache is incomplete
        val allowlistMap = mapOf(
            agent1Signed to listOf(targetSigned),
            agent2Signed to listOf(targetSigned),
            agent3Signed to listOf(targetSigned)
        )
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        // 1. Populate the cache. The population query retrieves all entries.
        // Since size of map (3) > TEST_CACHE_SIZE (2), cache is marked incomplete.
        allowlistReader.isAllowlisted(agent1, TARGET_PACKAGE, 0).get()

        // Verify queryAllowlist was called once for cache population
        verify(allowlistManager, times(1)).queryAllowlist(any(), any(), any())

        // 2. Query agent3, which is not in the cache (due to capacity eviction
        // or initial population limit).
        // Since mIsFullyCached is false, it must NOT use the fast-path but execute a fallback query.
        val result = allowlistReader.isAllowlisted(agent3, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
        // Verify queryAllowlist was called a second time (fallback query for agent3)
        verify(allowlistManager, times(2)).queryAllowlist(any(), any(), any())
    }

    @Test
    fun isAllowlisted_enforcesCacheCapacity_byCombinedAgentAndTargetCount() {
        val agent1 = "com.example.agent1"
        val agent2 = "com.example.agent2"
        setupPackageInfo(agent1, SIGNATURE, 0)
        setupPackageInfo(agent2, SIGNATURE, 0)

        val agent1Signed = buildSignedPackage(agent1, SIGNATURE)
        val agent2Signed = buildSignedPackage(agent2, SIGNATURE)
        val target1 = buildSignedPackage("com.example.target1")
        val target2 = buildSignedPackage("com.example.target2")

        // TEST_CACHE_SIZE is 2.
        // agent1 has 1 target (weight = 1 + 1 = 2).
        // agent2 has 1 target (weight = 1 + 1 = 2).
        // Map has total weight 4 (> TEST_CACHE_SIZE of 2).
        val allowlistMap = mapOf(
            agent1Signed to listOf(target1),
            agent2Signed to listOf(target2)
        )
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        // 1. Query agent1. This triggers cache population.
        // Cache will populate with agent1 (weight = 2).
        // agent2 will be skipped because it would exceed the weight limit of 2.
        // mIsFullyCached will be set to false.
        assertThat(allowlistReader.isAllowlisted(agent1, "com.example.target1", 0).get()).isTrue()

        // Verify queryAllowlist was called once for cache population
        verify(allowlistManager, times(1)).queryAllowlist(any(), any(), any())

        // 2. Query agent1 again. Since it is cached, this should NOT trigger a remote query.
        assertThat(allowlistReader.isAllowlisted(agent1, "com.example.target1", 0).get()).isTrue()
        verify(allowlistManager, times(1)).queryAllowlist(any(), any(), any())

        // 3. Query agent2. Since it was skipped during population, this must
        // trigger a fallback remote query.
        assertThat(allowlistReader.isAllowlisted(agent2, "com.example.target2", 0).get()).isTrue()
        // Verify queryAllowlist was called a second time (fallback query for agent2)
        verify(allowlistManager, times(2)).queryAllowlist(any(), any(), any())
    }



    @Test
    @RequiresFlagsEnabled(
        android.app.appfunctions.flags.Flags.FLAG_ENABLE_ALLOWLIST_IN_GET_STATE_API
    )
    fun listenerUpdates_concurrencyControl_discardsStaleUpdates() {
        // 1. Setup initial state and register listener
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)

        // Trigger registration of the listener
        allowlistReader.startObservingAllowlistChanges { CompletableFuture.completedFuture(null) }

        // Capture the registered listener
        @Suppress("UNCHECKED_CAST")
        val listenerCaptor = ArgumentCaptor.forClass(Consumer::class.java) as ArgumentCaptor<Consumer<AllowlistRequest>>
        verify(allowlistManager).addOnAllowlistChangedListener(any(), any(), listenerCaptor.capture())
        val allowlistListener = listenerCaptor.value

        // Setup initial cache population
        val targetSignedPackage1 = buildSignedPackage("com.example.target1")
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, mapOf(agentSignedPackage to listOf(targetSignedPackage1)))

        // Trigger read to populate cache initially
        assertThat(allowlistReader.isAllowlisted(AGENT_PACKAGE, "com.example.target1", 0).get()).isTrue()

        // Now setup mock to capture callbacks for subsequent queries (to simulate race)
        val callbacks = mutableListOf<Consumer<AllowlistResponse>>()
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val consumer = invocation.arguments[2] as Consumer<AllowlistResponse>
            callbacks.add(consumer)
            null
        }.`when`(allowlistManager).queryAllowlist(any(), any(), any())

        // Trigger listener event 1 (simulating Change 1)
        allowlistListener.accept(AllowlistRequest(AllowlistManager.ALLOWLIST_ID_APP_FUNCTION, Bundle()))

        // Trigger listener event 2 (simulating Change 2)
        allowlistListener.accept(AllowlistRequest(AllowlistManager.ALLOWLIST_ID_APP_FUNCTION, Bundle()))

        // Verify we captured two queries
        assertThat(callbacks).hasSize(2)
        val callbackB = callbacks[0]
        val callbackC = callbacks[1]

        // Setup responses for B and C
        val targetSignedPackage2 = buildSignedPackage("com.example.target2")
        val targetSignedPackage3 = buildSignedPackage("com.example.target3")

        val responseB = buildResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, mapOf(agentSignedPackage to listOf(targetSignedPackage2)))
        val responseC = buildResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, mapOf(agentSignedPackage to listOf(targetSignedPackage3)))

        // Complete C first (newer update)
        callbackC.accept(responseC)
        // Cache should now have target3
        assertThat(allowlistReader.isAllowlisted(AGENT_PACKAGE, "com.example.target3", 0).get()).isTrue()

        // Complete B last (older stale update)
        callbackB.accept(responseB)

        // Cache should STILL have target3, and NOT target2
        assertThat(allowlistReader.isAllowlisted(AGENT_PACKAGE, "com.example.target3", 0).get()).isTrue()
        assertThat(allowlistReader.isAllowlisted(AGENT_PACKAGE, "com.example.target2", 0).get()).isFalse()
    }

    private fun buildResponse(
        status: Int,
        allowlistMap: Map<SignedPackage, List<SignedPackage>>?,
    ): AllowlistResponse {
        val data = Bundle()
        if (allowlistMap != null) {
            val multiMap = SignedPackageMultiMap(allowlistMap)
            data.putParcelable(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_MULTI_MAP,
                multiMap,
            )
        }
        return AllowlistResponse(status, data)
    }

    private fun setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner: Boolean) {
        context = mock(Context::class.java)
        appPackageUtils = mock(AppPackageUtils::class.java)
        `when`(appPackageUtils.isPrivilegedOrKnownSigner(any()))
            .thenReturn(isPrivilegedOrKnownSigner)

        allowlistReader = SystemAppFunctionAllowlistReader(
            context,
            packageManager,
            allowlistManager,
            serviceConfig,
            directExecutor,
            appPackageUtils
        )
    }

    private fun setUpReaderWithNullPackageUtils() {
        context = mock(Context::class.java)
        allowlistReader = SystemAppFunctionAllowlistReader(
            context,
            packageManager,
            allowlistManager,
            serviceConfig,
            directExecutor,
            null
        )
    }

    private fun buildSignedPackageWithMetadata(
        packageName: String,
        signature: Signature? = null,
        metadata: Bundle = Bundle(),
    ): SignedPackageWithMetadata {
        val digest = signature?.let { PackageUtils.computeSha256DigestBytes(it.toByteArray()) }
        return SignedPackageWithMetadata(SignedPackage(packageName, digest), metadata)
    }

    private fun buildSignedPackageWithMetadata(
        packageName: String,
        signatures: List<Signature>,
        metadata: Bundle = Bundle(),
    ): SignedPackageWithMetadata {
        val digests = signatures.map { PackageUtils.computeSha256DigestBytes(it.toByteArray()) }
        return SignedPackageWithMetadata(
            SignedPackage.createWithCertificateDigestHistory(packageName, digests),
            metadata,
        )
    }

    private fun setupAllowlistResponseV2(
        status: Int,
        allowlistMap: Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>>?,
    ) {
        doAnswer { invocation ->
                val consumer = invocation.arguments[2] as Consumer<AllowlistResponse>
                val data = Bundle()
                if (allowlistMap != null) {
                    val multiMap = SignedPackageWithMetadataMultiMap(allowlistMap)
                    data.putParcelable(
                        AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGE_WITH_METADATA_MULTI_MAP,
                        multiMap,
                    )
                }
                consumer.accept(AllowlistResponse(status, data))
            }
            .`when`(allowlistManager)
            .queryAllowlist(any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_metadataDownloaded_skipsPreinstalledCheck() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)

        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, true)
        }
        val agentSigned = buildSignedPackageWithMetadata(AGENT_PACKAGE, SIGNATURE, metadata)
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_metadataPreinstalled_enforcesPreinstalledCheck_nonPrivilegedFails() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)

        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_PREINSTALLED, true)
        }
        val agentSigned = buildSignedPackageWithMetadata(AGENT_PACKAGE, SIGNATURE, metadata)
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_metadataPreinstalled_enforcesPreinstalledCheck_privilegedSucceeds() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)

        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_PREINSTALLED, true)
        }
        val agentSigned = buildSignedPackageWithMetadata(AGENT_PACKAGE, SIGNATURE, metadata)
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_metadataMissing_defaultToPreinstalledCheck_nonPrivilegedFails() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)

        val agentSigned = buildSignedPackageWithMetadata(AGENT_PACKAGE, SIGNATURE, Bundle.EMPTY)
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsDisabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagDisabled_fallbackToV1() {
        setUpReaderWithNullPackageUtils()
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_providerNoV2Support_fallbackToV1() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = false)
        setupPackageInfo(AGENT_PACKAGE, SIGNATURE, 0)
        val agentSignedPackage = buildSignedPackage(AGENT_PACKAGE, SIGNATURE)
        val targetSignedPackage = buildSignedPackage(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSignedPackage to listOf(targetSignedPackage))
        setupAllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()
        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_certificateHistoryMatches_returnsTrue() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(SIGNATURE, WRONG_SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)
        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, true)
        }
        val agentSigned = buildSignedPackageWithMetadata(
            AGENT_PACKAGE, listOf(SIGNATURE, WRONG_SIGNATURE), metadata
        )
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_certificateHistoryMatchesPastSigner_returnsTrue() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(SIGNATURE, WRONG_SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)
        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, true)
        }
        // Allowlist contains only the past signer
        val agentSigned = buildSignedPackageWithMetadata(
            AGENT_PACKAGE, listOf(SIGNATURE), metadata
        )
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_certificateHistoryMatchesCurrentSigner_returnsTrue() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(SIGNATURE, WRONG_SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)
        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, true)
        }
        // Allowlist contains only the current signer
        val agentSigned = buildSignedPackageWithMetadata(
            AGENT_PACKAGE, listOf(WRONG_SIGNATURE), metadata
        )
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun isAllowlisted_v2FlagEnabled_certificateHistoryMismatch_returnsFalse() {
        setUpReaderWithPackageUtils(isPrivilegedOrKnownSigner = true)
        val packageInfo = PackageInfo().apply { this.packageName = AGENT_PACKAGE }
        val mockSigningInfo = mock(SigningInfo::class.java)
        `when`(mockSigningInfo.signingCertificateHistory)
            .thenReturn(arrayOf(SIGNATURE, WRONG_SIGNATURE))
        packageInfo.signingInfo = mockSigningInfo
        `when`(packageManager.getPackageInfoAsUser(eq(AGENT_PACKAGE), anyInt(), eq(0)))
            .thenReturn(packageInfo)
        val metadata = Bundle().apply {
            putBoolean(AllowlistManager.METADATA_KEY_APP_FUNCTION_TYPE_DOWNLOADED, true)
        }
        // Allowlist contains an unrelated signature not present in the app's history
        val agentSigned = buildSignedPackageWithMetadata(
            AGENT_PACKAGE, listOf(UNRELATED_SIGNATURE), metadata
        )
        val targetSigned = buildSignedPackageWithMetadata(TARGET_PACKAGE)
        val allowlistMap = mapOf(agentSigned to listOf(targetSigned))
        setupAllowlistResponseV2(AllowlistManager.RESPONSE_STATUS_SUCCESS, allowlistMap)

        val result = allowlistReader.isAllowlisted(AGENT_PACKAGE, TARGET_PACKAGE, 0).get()

        assertThat(result).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_ancestorCertMatches_returnsTrue() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val digestNew = PackageUtils.computeSha256DigestBytes(WRONG_SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld, digestNew)
        )
        val allowlistedOld = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld)
        )

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(agentPackage, allowlistedOld)
        ).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_currentCertMatches_returnsTrue() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val digestNew = PackageUtils.computeSha256DigestBytes(WRONG_SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld, digestNew)
        )
        val allowlistedNew = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestNew)
        )

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(agentPackage, allowlistedNew)
        ).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_unrelatedCert_returnsFalse() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val digestNew = PackageUtils.computeSha256DigestBytes(WRONG_SIGNATURE.toByteArray())
        val digestUnrelated =
            PackageUtils.computeSha256DigestBytes(UNRELATED_SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld, digestNew)
        )
        val allowlistedUnrelated = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestUnrelated)
        )

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(
                agentPackage, allowlistedUnrelated
            )
        ).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_allowlistNoCert_returnsFalse() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld)
        )
        val allowlistedNoCert = SignedPackage(AGENT_PACKAGE, null)

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(
                agentPackage, allowlistedNoCert
            )
        ).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_allowlistRequiresCert_agentHasNoCert_returnsFalse() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val agentPackageNoCert = SignedPackage(AGENT_PACKAGE, null)
        val allowlistedWithCert = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld)
        )

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(
                agentPackageNoCert, allowlistedWithCert
            )
        ).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_differentPackageName_returnsFalse() {
        val digestOld = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digestOld)
        )
        val otherPackage = SignedPackage.createWithCertificateDigestHistory(
            OTHER_AGENT_PACKAGE, listOf(digestOld)
        )

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(agentPackage, otherPackage)
        ).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
    fun packageSignatureMatches_allowlistIsWildcard_returnsFalse() {
        val digest = PackageUtils.computeSha256DigestBytes(SIGNATURE.toByteArray())
        val agentPackage = SignedPackage.createWithCertificateDigestHistory(
            AGENT_PACKAGE, listOf(digest)
        )
        val wildcardPackage = SignedPackage("*", null)

        assertThat(
            SystemAppFunctionAllowlistReader.packageSignatureMatches(agentPackage, wildcardPackage)
        ).isFalse()
    }

    private lateinit var context: Context
    private lateinit var appPackageUtils: AppPackageUtils

    companion object {
        private const val TEST_CACHE_SIZE = 2
        private const val AGENT_PACKAGE = "com.example.agent"
        private const val TARGET_PACKAGE = "com.example.target"
        private const val OTHER_AGENT_PACKAGE = "com.example.agent.other"
        private const val OTHER_TARGET_PACKAGE = "com.example.other"
        private val SIGNATURE = Signature("1234".toByteArray())
        private val WRONG_SIGNATURE = Signature("2345".toByteArray())
        private val UNRELATED_SIGNATURE = Signature("9999".toByteArray())
    }
}
