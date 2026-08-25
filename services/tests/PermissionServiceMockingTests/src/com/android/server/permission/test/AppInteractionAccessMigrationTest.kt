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

package com.android.server.permission.test

import android.app.AppInteractionManager.ACCESS_FLAG_ONE_TIME
import android.app.AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.companion.virtual.computercontrol.ComputerControlConsentManager
import android.os.UserHandle
import android.util.ArrayMap
import android.util.SparseArray
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession
import com.android.dx.mockito.inline.extended.StaticMockitoSession
import com.android.server.companion.virtual.computercontrol.ComputerControlDataStore
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutableAppInteractionUserState
import com.android.server.permission.access.appinteraction.AppInteractionAccessMigration
import com.android.server.permission.access.immutable.MutableIndexedListSet
import com.android.server.pm.pkg.PackageState
import com.android.server.testutils.whenever
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.quality.Strictness

@RunWith(MockitoJUnitRunner::class)
class AppInteractionAccessMigrationTest {

    @Mock private lateinit var mockDataStore: ComputerControlDataStore

    private lateinit var migration: AppInteractionAccessMigration
    private lateinit var state: MutableAccessState
    private lateinit var mockingSession: StaticMockitoSession

    private val userId = 0

    @Before
    fun setup() {
        mockDataStore = Mockito.mock(ComputerControlDataStore::class.java)
        mockingSession =
            mockitoSession()
                .mockStatic(ComputerControlDataStore::class.java)
                .strictness(Strictness.LENIENT)
                .startMocking()
        doReturn(mockDataStore).`when` { ComputerControlDataStore.getInstance() }

        val computerControlConsents = SparseArray<Map<String, Map<String, Int>>>()
        val interactorPackagesMap = ArrayMap<String, Map<String, Int>>()
        val targetConsentsMap = ArrayMap<String, Int>()
        targetConsentsMap[TARGET_PACKAGE_NAME_1] = ComputerControlConsentManager.ALLOWED
        targetConsentsMap[TARGET_PACKAGE_NAME_2] = ComputerControlConsentManager.NOT_ALLOWED
        targetConsentsMap[TARGET_PACKAGE_NAME_3] = ComputerControlConsentManager.DEFAULT
        interactorPackagesMap[INTERACTOR_PACKAGE_NAME] = targetConsentsMap
        computerControlConsents.put(INTERACTOR_UID, interactorPackagesMap)
        whenever(mockDataStore.readAutomatableAppList()).thenReturn(computerControlConsents)

        migration = AppInteractionAccessMigration()
        state = initializeState()
    }

    private fun initializeState(): MutableAccessState {
        val state = MutableAccessState()
        state.mutateExternalState().mutateUserIds().add(userId)
        state.mutateAppInteractionUserStatesNoWrite().put(userId, MutableAppInteractionUserState())
        val interactorPackageState = mockPackageState(INTERACTOR_PACKAGE_NAME, INTERACTOR_APP_ID)
        val targetPackageState1 = mockPackageState(TARGET_PACKAGE_NAME_1, TARGET_APP_ID_1)
        val targetPackageState2 = mockPackageState(TARGET_PACKAGE_NAME_2, TARGET_APP_ID_2)
        val targetPackageState3 = mockPackageState(TARGET_PACKAGE_NAME_3, TARGET_APP_ID_3)
        state
            .mutateExternalState()
            .setPackageStates(
                mapOf(
                    INTERACTOR_PACKAGE_NAME to interactorPackageState,
                    TARGET_PACKAGE_NAME_1 to targetPackageState1,
                    TARGET_PACKAGE_NAME_2 to targetPackageState2,
                    TARGET_PACKAGE_NAME_3 to targetPackageState3,
                )
            )
        state.mutateExternalState().mutateAppIdPackageNames().apply {
            put(
                INTERACTOR_APP_ID,
                MutableIndexedListSet<String>().apply { add(INTERACTOR_PACKAGE_NAME) },
            )
            put(
                TARGET_APP_ID_1,
                MutableIndexedListSet<String>().apply { add(TARGET_PACKAGE_NAME_1) },
            )
            put(
                TARGET_APP_ID_2,
                MutableIndexedListSet<String>().apply { add(TARGET_PACKAGE_NAME_2) },
            )
            put(
                TARGET_APP_ID_3,
                MutableIndexedListSet<String>().apply { add(TARGET_PACKAGE_NAME_3) },
            )
        }
        return state
    }

    private fun mockPackageState(packageName: String, appId: Int): PackageState {
        val packageState = Mockito.mock(PackageState::class.java)
        whenever(packageState.packageName).thenReturn(packageName)
        whenever(packageState.appId).thenReturn(appId)
        return packageState
    }

    @After
    fun tearDown() {
        mockingSession.finishMocking()
    }

    @Test
    fun migrateUserState_migratesConsentsToAccessFlags() {
        migration.migrateUserState(state, userId)

        val flagsMap = state.appInteractionUserStates[userId]!!.appIdAccessFlags[INTERACTOR_APP_ID]
        assertEquals(ACCESS_FLAG_USER_GRANTED, flagsMap!![TARGET_UID_1])
        assertEquals(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE, flagsMap[TARGET_UID_2])
        assertEquals(ACCESS_FLAG_ONE_TIME, flagsMap[TARGET_UID_3])
    }

    @Test
    fun migrateUserState_emptyLegacyConsents_doesNotUpdateFlags() {
        whenever(mockDataStore.readAutomatableAppList()).thenReturn(SparseArray())

        migration.migrateUserState(state, userId)

        verify(mockDataStore, times(1)).readAutomatableAppList()
        assertTrue(state.appInteractionUserStates[userId]!!.appIdAccessFlags.isEmpty())
    }

    @Test
    fun migrateUserState_otherUserConsents_ignoredForCurrentBootingUser() {
        val otherUserId = 10
        val otherUserInteractorUid = UserHandle.getUid(otherUserId, INTERACTOR_APP_ID)
        val computerControlConsents = SparseArray<Map<String, Map<String, Int>>>()
        val interactorPackagesMap = ArrayMap<String, Map<String, Int>>()
        val targetConsentsMap = ArrayMap<String, Int>()
        targetConsentsMap[TARGET_PACKAGE_NAME_1] = ComputerControlConsentManager.ALLOWED
        interactorPackagesMap[INTERACTOR_PACKAGE_NAME] = targetConsentsMap
        computerControlConsents.put(otherUserInteractorUid, interactorPackagesMap)
        whenever(mockDataStore.readAutomatableAppList()).thenReturn(computerControlConsents)

        migration.migrateUserState(state, userId)

        assertTrue(state.appInteractionUserStates[userId]!!.appIdAccessFlags.isEmpty())
    }

    @Test
    fun migrateUserState_sharedUid_moreRestrictiveOverridesLessRestrictive() {
        val computerControlConsents = SparseArray<Map<String, Map<String, Int>>>()
        val interactorPackagesMap = ArrayMap<String, Map<String, Int>>()

        // Package 1 sets less restrictive consents first
        val package1Consents =
            ArrayMap<String, Int>().apply {
                put(TARGET_PACKAGE_NAME_1, ComputerControlConsentManager.ALLOWED)
                put(TARGET_PACKAGE_NAME_2, ComputerControlConsentManager.ALLOWED)
                put(TARGET_PACKAGE_NAME_3, ComputerControlConsentManager.DEFAULT)
            }

        // Package 2 (shares same UID) sets more restrictive consents second
        val package2Consents =
            ArrayMap<String, Int>().apply {
                put(TARGET_PACKAGE_NAME_1, ComputerControlConsentManager.NOT_ALLOWED)
                put(TARGET_PACKAGE_NAME_2, ComputerControlConsentManager.DEFAULT)
                put(TARGET_PACKAGE_NAME_3, ComputerControlConsentManager.NOT_ALLOWED)
            }

        interactorPackagesMap["com.test.interactor.pkg1"] = package1Consents
        interactorPackagesMap["com.test.interactor.pkg2"] = package2Consents
        computerControlConsents.put(INTERACTOR_UID, interactorPackagesMap)
        whenever(mockDataStore.readAutomatableAppList()).thenReturn(computerControlConsents)

        migration.migrateUserState(state, userId)

        val flagsMap =
            state.appInteractionUserStates[userId]!!.appIdAccessFlags[INTERACTOR_APP_ID]!!
        // Target 1: ALLOWED -> NOT_ALLOWED: becomes USER_REVOKED | UNREQUESTABLE
        assertEquals(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE, flagsMap[TARGET_UID_1])
        // Target 2: ALLOWED -> DEFAULT: becomes ONE_TIME
        assertEquals(ACCESS_FLAG_ONE_TIME, flagsMap[TARGET_UID_2])
        // Target 3: DEFAULT -> NOT_ALLOWED: becomes USER_REVOKED | UNREQUESTABLE
        assertEquals(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE, flagsMap[TARGET_UID_3])
    }

    @Test
    fun migrateUserState_sharedUid_lessRestrictiveDoesNotOverrideMoreRestrictive() {
        val computerControlConsents = SparseArray<Map<String, Map<String, Int>>>()
        val interactorPackagesMap = ArrayMap<String, Map<String, Int>>()

        // Package 1 sets more restrictive consents first
        val package1Consents =
            ArrayMap<String, Int>().apply {
                put(TARGET_PACKAGE_NAME_1, ComputerControlConsentManager.NOT_ALLOWED)
                put(TARGET_PACKAGE_NAME_2, ComputerControlConsentManager.DEFAULT)
                put(TARGET_PACKAGE_NAME_3, ComputerControlConsentManager.NOT_ALLOWED)
            }

        // Package 2 (shares same UID) attempts to set less restrictive consents second
        val package2Consents =
            ArrayMap<String, Int>().apply {
                put(TARGET_PACKAGE_NAME_1, ComputerControlConsentManager.ALLOWED)
                put(TARGET_PACKAGE_NAME_2, ComputerControlConsentManager.ALLOWED)
                put(TARGET_PACKAGE_NAME_3, ComputerControlConsentManager.DEFAULT)
            }

        interactorPackagesMap["com.test.interactor.pkg1"] = package1Consents
        interactorPackagesMap["com.test.interactor.pkg2"] = package2Consents
        computerControlConsents.put(INTERACTOR_UID, interactorPackagesMap)
        whenever(mockDataStore.readAutomatableAppList()).thenReturn(computerControlConsents)

        migration.migrateUserState(state, userId)

        val flagsMap =
            state.appInteractionUserStates[userId]!!.appIdAccessFlags[INTERACTOR_APP_ID]!!
        // Target 1: NOT_ALLOWED -> ALLOWED: retains USER_REVOKED | UNREQUESTABLE
        assertEquals(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE, flagsMap[TARGET_UID_1])
        // Target 2: DEFAULT -> ALLOWED: retains ONE_TIME
        assertEquals(ACCESS_FLAG_ONE_TIME, flagsMap[TARGET_UID_2])
        // Target 3: NOT_ALLOWED -> DEFAULT: retains USER_REVOKED | UNREQUESTABLE
        assertEquals(ACCESS_FLAG_USER_REVOKED or ACCESS_FLAG_UNREQUESTABLE, flagsMap[TARGET_UID_3])
    }

    companion object {
        private const val INTERACTOR_PACKAGE_NAME = "com.test.interactor"
        private const val INTERACTOR_APP_ID = 10001
        private val INTERACTOR_UID = UserHandle.getUid(0, INTERACTOR_APP_ID)

        private const val TARGET_PACKAGE_NAME_1 = "com.test.target1"
        private const val TARGET_APP_ID_1 = 10002
        private val TARGET_UID_1 = UserHandle.getUid(0, TARGET_APP_ID_1)

        private const val TARGET_PACKAGE_NAME_2 = "com.test.target2"
        private const val TARGET_APP_ID_2 = 10003
        private val TARGET_UID_2 = UserHandle.getUid(0, TARGET_APP_ID_2)

        private const val TARGET_PACKAGE_NAME_3 = "com.test.target3"
        private const val TARGET_APP_ID_3 = 10004
        private val TARGET_UID_3 = UserHandle.getUid(0, TARGET_APP_ID_3)
    }
}
