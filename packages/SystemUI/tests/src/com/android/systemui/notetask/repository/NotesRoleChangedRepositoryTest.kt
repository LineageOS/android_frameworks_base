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

package com.android.systemui.notetask.repository

import android.app.role.RoleManager
import android.app.role.RoleManager.ROLE_NOTES
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectValues
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.eq
import com.android.systemui.util.mockito.withArgCaptor
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

/** atest SystemUITests:NotesRoleChangedRepositoryTest */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
internal class NotesRoleChangedRepositoryTest : SysuiTestCase() {

    @Mock lateinit var roleManager: RoleManager

    private val executor = FakeExecutor(FakeSystemClock())
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var underTest: NotesRoleChangedRepository

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        underTest =
            NotesRoleChangedRepository(roleManager = roleManager, backgroundExecutor = executor)
    }

    @Test
    fun notesRoleHolderChangedForUserFlow_emitsOnNotesRoleChanged() =
        testScope.runTest {
            val user0 = UserHandle.of(0)
            val user10 = UserHandle.of(10)
            val values by collectValues(underTest.notesRoleHolderChangedForUserFlow)
            val callback = withArgCaptor {
                verify(roleManager)
                    .addOnRoleHoldersChangedListenerAsUser(
                        eq(executor),
                        capture(),
                        eq(UserHandle.ALL),
                    )
            }

            callback.onRoleHoldersChanged(ROLE_NOTES, user0)
            callback.onRoleHoldersChanged(ROLE_NOTES, user10)

            assertThat(values).containsExactly(user0, user10).inOrder()
        }

    @Test
    fun notesRoleHolderChangedForUserFlow_ignoresOtherRoleChanges() =
        testScope.runTest {
            val user0 = UserHandle.of(0)
            val values by collectValues(underTest.notesRoleHolderChangedForUserFlow)
            val callback = withArgCaptor {
                verify(roleManager)
                    .addOnRoleHoldersChangedListenerAsUser(
                        eq(executor),
                        capture(),
                        eq(UserHandle.ALL),
                    )
            }

            callback.onRoleHoldersChanged("other_role", user0)
            callback.onRoleHoldersChanged(ROLE_NOTES, user0)

            assertThat(values).containsExactly(user0)
        }

    @Test
    fun notesRoleHolderChangedForUserFlow_unregistersOnCancellation() =
        testScope.runTest {
            val job = launch { underTest.notesRoleHolderChangedForUserFlow.collect {} }
            val callback = withArgCaptor {
                verify(roleManager)
                    .addOnRoleHoldersChangedListenerAsUser(
                        eq(executor),
                        capture(),
                        eq(UserHandle.ALL),
                    )
            }

            job.cancelAndJoin()

            verify(roleManager)
                .removeOnRoleHoldersChangedListenerAsUser(eq(callback), eq(UserHandle.ALL))
        }
}
