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

import android.app.AppInteractionManager.ACCESS_FLAG_USER_GRANTED
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.server.permission.access.AccessPolicy
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutableAppInteractionUserState
import com.android.server.permission.access.immutable.MutableIndexedListSet
import com.android.server.permission.access.immutable.MutableIntIntMap
import com.android.server.permission.access.immutable.mutateOrPut
import com.android.server.permission.access.util.attributeInt
import com.android.server.permission.access.util.parseBinaryXml
import com.android.server.permission.access.util.serializeBinaryXml
import com.android.server.permission.access.util.tag
import com.android.server.pm.pkg.PackageState
import com.android.server.testutils.whenever
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito

@RunWith(AndroidJUnit4::class)
class AppInteractionAccessPersistenceTest {

    private lateinit var policy: AccessPolicy
    private lateinit var state: MutableAccessState

    private val userId = 0

    @Before
    fun setup() {
        policy = AccessPolicy()
        state = initializeState()
    }

    private fun initializeState(): MutableAccessState {
        val state = MutableAccessState()
        state.mutateExternalState().mutateUserIds().add(userId)
        state.mutateAppInteractionUserStatesNoWrite().put(userId, MutableAppInteractionUserState())
        val interactorPackageState = mockPackageState(INTERACTOR_PACKAGE_NAME, INTERACTOR_APP_ID)
        val targetPackageState = mockPackageState(TARGET_PACKAGE_NAME, TARGET_APP_ID)
        state
            .mutateExternalState()
            .setPackageStates(
                mapOf(
                    INTERACTOR_PACKAGE_NAME to interactorPackageState,
                    TARGET_PACKAGE_NAME to targetPackageState,
                )
            )
        state.mutateExternalState().mutateAppIdPackageNames().apply {
            put(
                INTERACTOR_APP_ID,
                MutableIndexedListSet<String>().apply { add(INTERACTOR_PACKAGE_NAME) },
            )
            put(TARGET_APP_ID, MutableIndexedListSet<String>().apply { add(TARGET_PACKAGE_NAME) })
        }
        return state
    }

    private fun mockPackageState(packageName: String, appId: Int): PackageState {
        val packageState = Mockito.mock(PackageState::class.java)
        whenever(packageState.packageName).thenReturn(packageName)
        whenever(packageState.appId).thenReturn(appId)
        return packageState
    }

    @Test
    fun testSerializeAndParse_persistsAndRestoresAccessFlags() {
        state
            .mutateAppInteractionUserState(userId)!!
            .mutateAppIdAccessFlags()
            .mutateOrPut(INTERACTOR_APP_ID) { MutableIntIntMap() }
            .put(TARGET_UID, ACCESS_FLAG_USER_GRANTED)

        val outputStream = ByteArrayOutputStream()
        outputStream.serializeBinaryXml {
            with(policy) { serializeAppInteractionUserState(state, userId) }
        }

        val restoredState = initializeState()
        ByteArrayInputStream(outputStream.toByteArray()).parseBinaryXml {
            with(policy) { parseAppInteractionUserState(restoredState, userId) }
        }

        val restoredUserState = restoredState.appInteractionUserStates[userId]!!
        assertEquals(
            ACCESS_FLAG_USER_GRANTED,
            restoredUserState.appIdAccessFlags[INTERACTOR_APP_ID]!![TARGET_UID],
        )
    }

    @Test
    fun testParseUserState_parsesAppIdAccessesXml() {
        val outputStream = ByteArrayOutputStream()
        outputStream.serializeBinaryXml {
            tag("app-interaction") {
                tag("app-id-accesses") {
                    tag("app-id") {
                        attributeInt("id", INTERACTOR_APP_ID)
                        tag("access") {
                            attributeInt("targetUid", TARGET_UID)
                            attributeInt("flags", ACCESS_FLAG_USER_GRANTED)
                        }
                    }
                }
            }
        }

        val restoredState = initializeState()
        ByteArrayInputStream(outputStream.toByteArray()).parseBinaryXml {
            with(policy) { parseAppInteractionUserState(restoredState, userId) }
        }

        val restoredUserState = restoredState.appInteractionUserStates[userId]!!
        assertEquals(
            ACCESS_FLAG_USER_GRANTED,
            restoredUserState.appIdAccessFlags[INTERACTOR_APP_ID]!![TARGET_UID],
        )
    }

    companion object {
        private const val INTERACTOR_PACKAGE_NAME = "com.test.interactor"
        private const val INTERACTOR_APP_ID = 10001
        private const val TARGET_PACKAGE_NAME = "com.test.target"
        private const val TARGET_APP_ID = 10002
        private val TARGET_UID = UserHandle.getUid(0, TARGET_APP_ID)
    }
}
