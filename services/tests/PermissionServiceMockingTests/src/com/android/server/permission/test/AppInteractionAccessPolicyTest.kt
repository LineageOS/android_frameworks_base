/*
 * Copyright (C) 2025 The Android Open Source Project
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

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.android.server.permission.test

import android.Manifest.permission.EXECUTE_APP_FUNCTIONS
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_ALL
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_OTHER
import android.app.AppInteractionManager.ACCESS_FLAG_MASK_USER
import android.app.AppInteractionManager.ACCESS_FLAG_OTHER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_PREGRANTED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_REVOKED
import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.app.appfunctions.AppFunctionService
import android.content.IntentFilter
import android.os.UserHandle
import android.util.ArrayMap
import com.android.internal.pm.pkg.component.ParsedIntentInfo
import com.android.internal.pm.pkg.component.ParsedService
import com.android.server.permission.access.GetStateScope
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutableUserState
import com.android.server.permission.access.MutateStateScope
import com.android.server.permission.access.appinteraction.AppInteractionAccessPolicy
import com.android.server.permission.access.appinteraction.AppInteractionAccessPolicy.OnAppInteractionAccessFlagsChangedListener
import com.android.server.permission.access.immutable.*
import com.android.server.pm.pkg.AndroidPackage
import com.android.server.pm.pkg.PackageState
import com.android.server.pm.pkg.PackageUserState
import com.android.server.testutils.mock
import com.android.server.testutils.whenever
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

class AppInteractionAccessPolicyTest {

    private lateinit var oldState: MutableAccessState
    private lateinit var newState: MutableAccessState
    private val appInteractionPolicy = AppInteractionAccessPolicy()

    private val listener =
        object : OnAppInteractionAccessFlagsChangedListener {
            val responses = mutableListOf<Int>()
            var updates = 0

            override fun onAppInteractionAccessFlagsChanged(interactorUid: Int) {
                responses.add(interactorUid)
            }

            override fun onStateMutated() {
                updates++
            }
        }

    private fun mockPackageState(
        appId: Int,
        packageName: String,
        installedUsers: List<Int> = listOf(USER_ID_0),
        isInteractor: Boolean = false,
        isTarget: Boolean = false,
    ): PackageState = mock {
        whenever(this.appId).thenReturn(appId)
        whenever(this.packageName).thenReturn(packageName)
        whenever(this.androidPackage).thenReturn(null)
        val installedState: PackageUserState = mock { whenever(this.isInstalled).thenReturn(true) }
        val uninstalledState: PackageUserState = mock {
            whenever(this.isInstalled).thenReturn(false)
        }

        whenever(this.getUserStateOrDefault(Mockito.intThat { installedUsers.contains(it) }))
            .thenReturn(installedState)
        whenever(this.getUserStateOrDefault(Mockito.intThat { !installedUsers.contains(it) }))
            .thenReturn(uninstalledState)

        val androidPackage =
            if (isInteractor || isTarget) {
                Mockito.mock(AndroidPackage::class.java)
            } else {
                null
            }

        if (isInteractor) {
            whenever(androidPackage!!.requestedPermissions).thenReturn(setOf(EXECUTE_APP_FUNCTIONS))
        }
        if (isTarget) {
            val intentFilter =
                IntentFilter().apply { addAction(AppFunctionService.SERVICE_INTERFACE) }
            val intent: ParsedIntentInfo = mock {
                whenever(this.intentFilter).thenReturn(intentFilter)
            }
            val service: ParsedService = mock { whenever(this.intents).thenReturn(listOf(intent)) }
            whenever(androidPackage!!.services).thenReturn(listOf(service))
        }
        whenever(this.androidPackage).thenReturn(androidPackage)
    }

    @Before
    fun setUp() {
        oldState = MutableAccessState()
        createUserState(USER_ID_0)
        createUserState(USER_ID_1)
        oldState.mutateExternalState().setPackageStates(ArrayMap())
        listener.responses.clear()
        listener.updates = 0
        appInteractionPolicy.listener = listener
    }

    private fun createUserState(userId: Int) {
        oldState.mutateExternalState().mutateUserIds().add(userId)
        oldState.mutateUserStatesNoWrite().put(userId, MutableUserState())
    }

    private fun getAppInteractionFlags(
        interactorAppId: Int,
        userId: Int,
        targetUid: Int,
        state: MutableAccessState = newState,
    ): Int =
        state.userStates[userId]
            ?.appIdAppInteractionAccessFlags
            ?.get(interactorAppId)
            .getWithDefault(targetUid, 0)

    private fun setAccessFlags(
        interactorAppId: Int,
        userId: Int,
        targetUid: Int,
        flags: Int,
        state: MutableAccessState = oldState,
    ) =
        state
            .mutateUserState(userId)!!
            .mutateAppIdAppInteractionAccessFlags()
            .mutateOrPut(interactorAppId) { MutableIntIntMap() }
            .put(targetUid, flags)

    private fun addPackageState(packageState: PackageState, state: MutableAccessState = oldState) {
        state.mutateExternalState().apply {
            setPackageStates(
                packageStates.toMutableMap().apply { put(packageState.packageName, packageState) }
            )
            mutateAppIdPackageNames()
                .mutateOrPut(packageState.appId) { MutableIndexedListSet() }
                .add(packageState.packageName)
        }
    }

    private fun removePackageState(
        packageState: PackageState,
        state: MutableAccessState = oldState,
    ) {
        state.mutateExternalState().apply {
            setPackageStates(
                packageStates.toMutableMap().apply { remove(packageState.packageName) }
            )
            mutateAppIdPackageNames()
                .mutateOrPut(packageState.appId) { MutableIndexedListSet() }
                .remove(packageState.packageName)
        }
    }

    private inline fun mutateState(action: MutateStateScope.() -> Unit) {
        newState = oldState.toMutable()
        MutateStateScope(oldState, newState).action()
        with(appInteractionPolicy) { GetStateScope(newState).onStateMutated() }
    }

    @Test
    fun testOnPackageInstalled_defaultToNoFlags() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        assertWithMessage("Flags should default to 0")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, oldState))
            .isEqualTo(0)
    }

    @Test
    fun testGetAccessFlags() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        val flags: Int
        GetStateScope(oldState).apply {
            with(appInteractionPolicy) {
                flags = getAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, USER_ID_0)
            }
        }
        assertWithMessage("Flags should be $ACCESS_FLAG_USER_GRANTED when set")
            .that(flags)
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testUpdateAccessFlags_invalidFlag_throwsException() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        NONEXISTENT_FLAGS,
                        NONEXISTENT_FLAGS,
                    )
                    assertWithMessage("Specifying an invalid flag should result in an exception")
                        .fail()
                } catch (_: IllegalArgumentException) {}
            }
        }
    }

    @Test
    fun testUpdateAccessFlags_provideFlagNotInMask_throwsException() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        0,
                        ACCESS_FLAG_PREGRANTED,
                    )
                    assertWithMessage(
                            "If a flag is specified without being in the flag mask, an " +
                                "exception should be thrown"
                        )
                        .fail()
                } catch (_: IllegalArgumentException) {}
            }
        }
    }

    @Test
    fun testUpdateAccessFlags_setOpposingFlags_throwsException() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        ACCESS_FLAG_MASK_USER,
                        ACCESS_FLAG_MASK_USER,
                    )
                    assertWithMessage(
                            "Expected an exception to be thrown when USER flags are set together"
                        )
                        .fail()
                } catch (_: IllegalArgumentException) {}

                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        ACCESS_FLAG_MASK_OTHER,
                        ACCESS_FLAG_MASK_OTHER,
                    )
                    assertWithMessage(
                            "Expected an exception to be thrown when OTHER flags are set together"
                        )
                        .fail()
                } catch (_: IllegalArgumentException) {}
            }
        }
    }

    @Test
    fun testUpdateAccessFlags_setWithoutClearingOpposing_throwsException() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)

        mutateState {
            with(appInteractionPolicy) {
                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        ACCESS_FLAG_USER_REVOKED,
                        ACCESS_FLAG_USER_REVOKED,
                    )
                    assertWithMessage(
                            "Expected an exception to be thrown when the USER_DENIED flag is set " +
                                " without clearing the GRANTED flag"
                        )
                        .fail()
                } catch (_: IllegalArgumentException) {}

                try {
                    updateAccessFlags(
                        INTERACTOR_APP_ID,
                        USER_ID_0,
                        TARGET_APP_ID,
                        USER_ID_0,
                        ACCESS_FLAG_OTHER_REVOKED,
                        ACCESS_FLAG_OTHER_REVOKED,
                    )
                    assertWithMessage(
                            "Expected an exception to be thrown when the OTHER_DENIED flag is set " +
                                "without clearing the GRANTED flag"
                        )
                        .fail()
                } catch (_: IllegalArgumentException) {}
            }
        }
    }

    @Test
    fun testUpdateAccessFlags_clearSingleOpposing_doesntThrow() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)

        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_USER_GRANTED,
                    0,
                )
            }
        }
    }

    @Test
    fun testUpdateAccessFlags_interactorNotInstalled() {
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }

        assertWithMessage("Flags should not be set for non-installed interactor")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testUpdateAccessFlags_targetNotInstalled() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        addPackageState(interactor)
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }

        assertWithMessage("Flags should not be set for non-installed target")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testUpdateAccessFlags_invalidUser() {
        oldState.mutateUserStatesNoWrite().remove(USER_ID_1)
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_1,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }

        assertWithMessage("Invalid users should not have flags set")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testUpdateAccessFlags_invalidTarget() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }

        assertWithMessage("Invalid targets should not have flags set")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testUpdateAccessFlags_interactorHasNoPermission() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }

        assertWithMessage("Apps without EXECUTE_APP_FUNCTION should not have flags set")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testUpdateAccessFlags_validFlagsSet() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)

        val flags = ACCESS_FLAG_USER_GRANTED or ACCESS_FLAG_PREGRANTED
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_0,
                    TARGET_APP_ID,
                    USER_ID_0,
                    flags or ACCESS_FLAG_MASK_USER,
                    flags,
                )
            }
        }
        assertWithMessage("Valid flags for valid app IDs should have flags set")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(flags)
    }

    @Test
    fun testUpdateAccessFlags_callsListenerIfChanged() {
        createUserState(USER_ID_1)
        val interactor =
            mockPackageState(
                INTERACTOR_APP_ID,
                INTERACTOR_PKG_NAME,
                isInteractor = true,
                installedUsers = listOf(USER_ID_1),
            )
        val target =
            mockPackageState(
                TARGET_APP_ID,
                TARGET_PKG_NAME,
                isTarget = true,
                installedUsers = listOf(USER_ID_1),
            )
        addPackageState(interactor)
        addPackageState(target)
        setAccessFlags(
            INTERACTOR_APP_ID,
            USER_ID_1,
            UserHandle.getUid(USER_ID_1, TARGET_APP_ID),
            ACCESS_FLAG_PREGRANTED,
        )
        listener.responses.clear()
        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_1,
                    TARGET_APP_ID,
                    USER_ID_1,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
            }
        }
        assertWithMessage("Expected listener to not be called when no change happened")
            .that(listener.responses)
            .isEmpty()
        assertWithMessage("Expected onStateMutated call to listener, even if no change happened")
            .that(listener.updates)
            .isEqualTo(1)
        listener.updates = 0

        mutateState {
            with(appInteractionPolicy) {
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_1,
                    TARGET_APP_ID,
                    USER_ID_1,
                    ACCESS_FLAG_PREGRANTED,
                    0,
                )
                updateAccessFlags(
                    INTERACTOR_APP_ID,
                    USER_ID_1,
                    TARGET_APP_ID,
                    USER_ID_1,
                    ACCESS_FLAG_MASK_USER,
                    ACCESS_FLAG_USER_GRANTED,
                )
            }
        }
        assertWithMessage("Expected listener to be called when change happened")
            .that(listener.responses.size)
            .isEqualTo(2)
        assertWithMessage("Expected listener to be called when change happened")
            .that(listener.responses.first())
            .isEqualTo(UserHandle.getUid(USER_ID_1, INTERACTOR_APP_ID))
        assertWithMessage("Expected listener to be called when change happened")
            .that(listener.responses[1])
            .isEqualTo(UserHandle.getUid(USER_ID_1, INTERACTOR_APP_ID))
        assertWithMessage("Expected multiple update calls, but only one mutate call")
            .that(listener.updates)
            .isEqualTo(1)
    }

    @Test
    fun testGetTargetPackageNames_needService() {
        val notTarget = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(notTarget)
        addPackageState(target)
        val targets =
            with(appInteractionPolicy) { GetStateScope(oldState).getTargetPackageNames(0) }
        assertWithMessage("Expected target with AppFunctionService to be included in target list")
            .that(targets)
            .contains(TARGET_PKG_NAME)
        assertWithMessage(
                "Expected target without AppFunctionService not to be included in target list"
            )
            .that(targets)
            .doesNotContain(INTERACTOR_PKG_NAME)
    }

    @Test
    fun testGetInteractorPackageNames_needPermission() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val notInteractor = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(notInteractor)
        val targets =
            with(appInteractionPolicy) { GetStateScope(oldState).getInteractorPackageNames(0) }
        assertWithMessage("Expected interactor to be included in interactors list")
            .that(targets)
            .contains(INTERACTOR_PKG_NAME)
        assertWithMessage(
                "Expected app without EXECUTE_APP_FUNCTIONS not to be included in interactors list"
            )
            .that(targets)
            .doesNotContain(TARGET_PKG_NAME)
    }

    @Test
    fun testGetInteractorPackageNames() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        addPackageState(interactor)
        val targets =
            with(appInteractionPolicy) { GetStateScope(oldState).getInteractorPackageNames(0) }
        assertWithMessage("Apps with EXECUTE_APP_FUNCTIONS should be included")
            .that(targets)
            .contains(INTERACTOR_PKG_NAME)
    }

    @Test
    fun testOnAppIdRemoved_interactorFlagsCleared() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val otherInteractor =
            mockPackageState(
                OTHER_INTERACTOR_APP_ID,
                OTHER_INTERACTOR_PKG_NAME,
                isInteractor = true,
            )
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        val otherTarget =
            mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(otherInteractor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState { with(appInteractionPolicy) { onAppIdRemoved(INTERACTOR_APP_ID) } }
        assertWithMessage(
                "all flags for an interactor should be cleared when its app id is removed"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage(
                "all flags for an interactor should be cleared when its app id is removed"
            )
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(0)
        assertWithMessage("only the interactor being removed should have its flags cleared")
            .that(
                getAppInteractionFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnAppIdRemoved_targetFlagsCleared() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        val otherTarget = mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState { with(appInteractionPolicy) { onAppIdRemoved(TARGET_APP_ID) } }
        assertWithMessage("target flags should be removed")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage("only flags related to the removed app id should be removed")
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnPackageUninstalled_interactorFlagsCleared() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val otherInteractor =
            mockPackageState(
                OTHER_INTERACTOR_APP_ID,
                OTHER_INTERACTOR_PKG_NAME,
                isInteractor = true,
            )
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        val otherTarget =
            mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(otherInteractor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        // remove the interactor package from user 0
        addPackageState(
            mockPackageState(
                INTERACTOR_APP_ID,
                INTERACTOR_PKG_NAME,
                isInteractor = true,
                installedUsers = listOf(USER_ID_1),
            )
        )
        assertWithMessage("expected to find in old")
            .that(
                oldState.userStates[USER_ID_1]!!
                    .appIdAppInteractionAccessFlags
                    .contains(INTERACTOR_APP_ID)
            )
            .isTrue()
        mutateState {
            assertWithMessage("expected to find in new")
                .that(
                    newState.userStates[USER_ID_1]!!
                        .appIdAppInteractionAccessFlags
                        .contains(INTERACTOR_APP_ID)
                )
                .isTrue()
            with(appInteractionPolicy) {
                onPackageUninstalled(INTERACTOR_PKG_NAME, INTERACTOR_APP_ID, USER_ID_0)
            }
        }
        assertWithMessage(
                "flags for an interactor in a given user should be cleared when its package is removed from that user"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage(
                "flags for an interactor in a given user should be cleared when its package is removed from that user"
            )
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(0)
        assertWithMessage("flags for an interactor in other users should not be cleared")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
        assertWithMessage("only the interactor being removed should have its flags cleared")
            .that(
                getAppInteractionFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnPackageUninstalled_targetFlagsCleared() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        val otherTarget = mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        val targetUid = UserHandle.getUid(USER_ID_1, TARGET_APP_ID)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, targetUid, ACCESS_FLAG_USER_GRANTED)
        // remove the target package from user 0
        addPackageState(
            mockPackageState(
                TARGET_APP_ID,
                TARGET_PKG_NAME,
                isInteractor = true,
                installedUsers = listOf(USER_ID_1),
            )
        )
        mutateState {
            with(appInteractionPolicy) {
                onPackageUninstalled(TARGET_PKG_NAME, TARGET_APP_ID, USER_ID_0)
            }
        }
        assertWithMessage("target flags should be removed across all users")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage("target flags should be removed across all users")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage(
                "target flags for the same package, but another user, should not be removed"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, targetUid, newState))
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
        assertWithMessage("only flags related to the removed package should be removed")
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnPackageRemoved_interactorFlagsCleared() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val otherInteractor =
            mockPackageState(
                OTHER_INTERACTOR_APP_ID,
                OTHER_INTERACTOR_PKG_NAME,
                isInteractor = true,
            )
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        val otherTarget =
            mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(otherInteractor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        assertWithMessage("expected to find in old")
            .that(
                oldState.userStates[USER_ID_1]!!
                    .appIdAppInteractionAccessFlags
                    .contains(INTERACTOR_APP_ID)
            )
            .isTrue()
        mutateState {
            removePackageState(interactor, newState)
            assertWithMessage("expected to find in new")
                .that(
                    newState.userStates[USER_ID_1]!!
                        .appIdAppInteractionAccessFlags
                        .contains(INTERACTOR_APP_ID)
                )
                .isTrue()
            with(appInteractionPolicy) { onPackageRemoved(INTERACTOR_PKG_NAME, INTERACTOR_APP_ID) }
        }
        assertWithMessage(
                "flags for an interactor in a given user should be cleared when its package is removed from that user"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage(
                "flags for an interactor in a given user should be cleared when its package is removed from that user"
            )
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(0)
        assertWithMessage("flags for an interactor in other users should be cleared")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage("only the interactor being removed should have its flags cleared")
            .that(
                getAppInteractionFlags(OTHER_INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnPackageRemoved_targetFlagsCleared() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        val otherTarget = mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        val targetUid = UserHandle.getUid(USER_ID_1, TARGET_APP_ID)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, targetUid, ACCESS_FLAG_USER_GRANTED)
        mutateState {
            removePackageState(target, newState)
            with(appInteractionPolicy) { onPackageRemoved(TARGET_PKG_NAME, TARGET_APP_ID) }
        }
        assertWithMessage("target flags should be removed across all users")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage("target flags should be removed across all users")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(0)
        assertWithMessage("target flags for the same package, but another user, should be removed")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, targetUid, newState))
            .isEqualTo(0)
        assertWithMessage("only flags related to the removed package should be removed")
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, newState)
            )
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnUserRemoved_targetFlagsClearedAcrossAllUsers() {
        val interactor = mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME)
        addPackageState(interactor)
        addPackageState(target)
        // Target app is user 0, interactor is user 1
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState { with(appInteractionPolicy) { onUserRemoved(USER_ID_0) } }
        assertWithMessage("all target flags corresponding to the removed user should be removed")
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_1, TARGET_APP_ID, newState))
            .isEqualTo(0)
    }

    @Test
    fun testOnPackageAdded_invalidInteractorFlagsRetained() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val notInteractor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = false)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState {
            addPackageState(notInteractor, newState)
            with(appInteractionPolicy) { onPackageAdded(notInteractor) }
        }
        assertWithMessage(
                "all flags for an interactor that updates to no longer be an interactor should be retained on package add"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    @Test
    fun testOnPackageAdded_invalidTargetFlagsRetained() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        val notTarget = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = false)
        val otherTarget =
            mockPackageState(OTHER_TARGET_APP_ID, OTHER_TARGET_PKG_NAME, isTarget = true)
        addPackageState(interactor)
        addPackageState(target)
        addPackageState(otherTarget)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState {
            addPackageState(notTarget, newState)
            with(appInteractionPolicy) {
                onPackageAdded(notTarget)
                // Should be a no op
                onPackageAdded(otherTarget)
            }
        }
        assertWithMessage(
                "all flags for a target that updates to no longer be a target should be retained on package add"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
        assertWithMessage(
                "all flags for a target that updates, but is still a target should not be cleared on package add"
            )
            .that(
                getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, OTHER_TARGET_APP_ID, newState)
            )
            .isNotEqualTo(0)
    }

    @Test
    fun testOnStorageVolumeMounted_trimAccessFlagsChecksUninstalled() {
        val interactor =
            mockPackageState(INTERACTOR_APP_ID, INTERACTOR_PKG_NAME, isInteractor = true)
        val target = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = true)
        val notTarget = mockPackageState(TARGET_APP_ID, TARGET_PKG_NAME, isTarget = false)
        addPackageState(interactor)
        addPackageState(target)
        setAccessFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, ACCESS_FLAG_USER_GRANTED)
        mutateState {
            addPackageState(notTarget, newState)
            with(appInteractionPolicy) {
                onStorageVolumeMounted(
                    volumeUuid = "someUuid",
                    packageNames = listOf(TARGET_PKG_NAME),
                    isSystemUpdated = false,
                )
            }
        }
        assertWithMessage(
                "all flags for a target that is mounted and invalid should be retained"
            )
            .that(getAppInteractionFlags(INTERACTOR_APP_ID, USER_ID_0, TARGET_APP_ID, newState))
            .isEqualTo(ACCESS_FLAG_USER_GRANTED)
    }

    companion object {
        const val INTERACTOR_PKG_NAME = "interactorPkg"
        const val OTHER_INTERACTOR_PKG_NAME = "otherInteractorPkg"
        const val TARGET_PKG_NAME = "targetPkg"
        const val OTHER_TARGET_PKG_NAME = "otherTargetPkg"
        const val INTERACTOR_APP_ID = 0
        const val TARGET_APP_ID = 1
        const val OTHER_INTERACTOR_APP_ID = 2
        const val OTHER_TARGET_APP_ID = 3
        const val USER_ID_0 = 0
        const val USER_ID_1 = 1

        const val NONEXISTENT_FLAGS = ACCESS_FLAG_MASK_ALL.inv()
    }
}
