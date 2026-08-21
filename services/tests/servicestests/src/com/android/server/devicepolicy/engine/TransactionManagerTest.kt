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

package com.android.server.devicepolicy.engine

import android.app.admin.NoArgsPolicyKey
import android.content.ComponentName
import com.android.server.devicepolicy.EnforcingAdmin
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TransactionManagerTest {

    private lateinit var transactionManager: TransactionManager
    private var writeCount = 0

    private val USER_10 = 10
    private val SCOPE_USER_10 = Scope.user(USER_10)
    private val POLICY_KEY_1 = NoArgsPolicyKey("policy_1")
    private val ADMIN_1 =
        EnforcingAdmin.createEnterpriseEnforcingAdmin(
            ComponentName("com.example.admin1", "Receiver"),
            USER_10,
        )

    @Before
    fun setUp() {
        writeCount = 0
        transactionManager = TransactionManager { writeCount++ }
    }

    /** Tests executing a read transaction and reading initial state. */
    @Test
    fun readTransaction_providesAccessToStoreAndTopology() {
        val result =
            transactionManager.readTransaction { tx ->
                assertThat(tx.store).isNotNull()
                assertThat(tx.topology).isNotNull()
                assertThat(tx.topology.containsScope(Scope.device())).isTrue()
                "read_result"
            }

        assertThat(result).isEqualTo("read_result")
    }

    /** Tests that a write transaction without requestPersist does not trigger onWrite. */
    @Test
    fun writeTransaction_withoutRequestPersist_doesNotTriggerOnWrite() {
        val result =
            transactionManager.writeTransaction { tx ->
                tx.store.putEnforcingAdmin(ADMIN_1)
                tx.store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1.adminKey, "val1")
                "write_result"
            }

        assertThat(result).isEqualTo("write_result")
        assertThat(writeCount).isEqualTo(0)
    }

    /** Tests that a write transaction with requestPersist triggers onWrite. */
    @Test
    fun writeTransaction_withRequestPersist_triggersOnWrite() {
        transactionManager.writeTransaction { tx ->
            tx.store.putEnforcingAdmin(ADMIN_1)
            tx.store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1.adminKey, "val1")
            tx.requestPersist()
        }

        assertThat(writeCount).isEqualTo(1)
    }

    /** Tests that mutations in writeTransaction are visible in subsequent readTransaction. */
    @Test
    fun writeTransaction_mutationsVisibleInSubsequentReadTransaction() {
        transactionManager.writeTransaction { tx ->
            tx.topology.processEvent(Event.UserCreated(USER_10))
            tx.store.putEnforcingAdmin(ADMIN_1)
            tx.store.putAdminPolicy(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1.adminKey, "val1")
        }

        transactionManager.readTransaction { tx ->
            assertThat(tx.topology.containsScope(SCOPE_USER_10)).isTrue()
            assertThat(
                    tx.store.getAdminPolicy<String>(SCOPE_USER_10, POLICY_KEY_1, ADMIN_1.adminKey)
                )
                .isEqualTo("val1")
        }
    }

    /** Tests that if an exception is thrown in writeTransaction, locks are released cleanly. */
    @Test
    fun writeTransaction_exceptionThrown_releasesLockAndDoesNotPersist() {
        assertThrows(IllegalStateException::class.java) {
            transactionManager.writeTransaction { tx ->
                tx.requestPersist()
                throw IllegalStateException("Test error")
            }
        }

        assertThat(writeCount).isEqualTo(0)

        // Verify next transaction can still acquire lock without deadlock
        val readResult = transactionManager.readTransaction { "success" }
        assertThat(readResult).isEqualTo("success")
    }

    /** Tests that if an exception is thrown in readTransaction, locks are released cleanly. */
    @Test
    fun readTransaction_exceptionThrown_releasesLock() {
        assertThrows(IllegalStateException::class.java) {
            transactionManager.readTransaction { throw IllegalStateException("Test error") }
        }

        // Verify next transaction can still acquire lock without deadlock
        val writeResult = transactionManager.writeTransaction { "success" }
        assertThat(writeResult).isEqualTo("success")
    }

    /** Tests that null arguments throw NullPointerException. */
    @Test
    fun nullArguments_throwNullPointerException() {
        assertThrows(NullPointerException::class.java) { TransactionManager(null!!) }
        assertThrows(NullPointerException::class.java) {
            transactionManager.readTransaction<Unit>(null!!)
        }
        assertThrows(NullPointerException::class.java) {
            transactionManager.writeTransaction<Unit>(null!!)
        }
    }
}
