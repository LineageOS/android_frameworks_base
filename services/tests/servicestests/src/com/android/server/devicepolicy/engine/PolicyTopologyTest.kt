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

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class PolicyTopologyTest {

    private lateinit var topology: PolicyTopology

    private val USER_10 = 10
    private val USER_20 = 20

    private val SCOPE_USER_10 = Scope.user(USER_10)
    private val SCOPE_USER_20 = Scope.user(USER_20)
    private val SCOPE_DEVICE = Scope.device()

    private val RESOURCE_USER_10 = Resource.perUser(USER_10)
    private val RESOURCE_USER_20 = Resource.perUser(USER_20)
    private val RESOURCE_DEVICE = Resource.deviceWide()

    @Before
    fun setUp() {
        topology = PolicyTopology()
    }

    @Test
    fun constructor_addsDeviceToDeviceEdge() {
        assertThat(topology.containsScope(SCOPE_DEVICE)).isTrue()
        assertThat(topology.containsResource(RESOURCE_DEVICE)).isTrue()
        assertThat(
            topology.getAffectedResources(
                SCOPE_DEVICE,
                listOf(PolicyPropagationRule.DEVICE_TO_DEVICE),
            )
        )
            .containsExactly(RESOURCE_DEVICE)
    }

    @Test
    fun evaluateEvent_userCreated_addsNodesAndEdges() {
        val dirtyEdges = topology.processEvent(Event.UserCreated(USER_10))

        assertThat(topology.containsScope(SCOPE_USER_10)).isTrue()
        assertThat(topology.containsResource(RESOURCE_USER_10)).isTrue()

        assertThat(topology.getAffectedResources(SCOPE_USER_10, listOf(PolicyPropagationRule.SELF)))
            .containsExactly(RESOURCE_USER_10)
        assertThat(
            topology.getAffectedResources(
                SCOPE_DEVICE,
                listOf(PolicyPropagationRule.DEVICE_TO_USER),
            )
        )
            .containsExactly(RESOURCE_USER_10)

        assertThat(dirtyEdges)
            .containsExactly(
                PolicyTopology.Path(SCOPE_USER_10, PolicyPropagationRule.SELF, RESOURCE_USER_10),
                PolicyTopology.Path(
                    SCOPE_DEVICE,
                    PolicyPropagationRule.DEVICE_TO_USER,
                    RESOURCE_USER_10,
                ),
            )
    }

    @Test
    fun evaluateEvent_userRemoved_removesNodesAndEdges() {
        topology.processEvent(Event.UserCreated(USER_10))

        val dirtyEdges = topology.processEvent(Event.UserRemoved(USER_10))

        assertThat(topology.containsScope(SCOPE_USER_10)).isFalse()
        assertThat(topology.containsResource(RESOURCE_USER_10)).isFalse()
        assertThat(
            topology.getAffectedResources(
                SCOPE_DEVICE,
                listOf(PolicyPropagationRule.DEVICE_TO_USER),
            )
        )
            .isEmpty()

        assertThat(dirtyEdges)
            .containsExactly(
                PolicyTopology.Path(SCOPE_USER_10, PolicyPropagationRule.SELF, RESOURCE_USER_10),
                PolicyTopology.Path(
                    SCOPE_DEVICE,
                    PolicyPropagationRule.DEVICE_TO_USER,
                    RESOURCE_USER_10,
                ),
            )
    }

    @Test
    fun evaluateEvent_inheritableProfile_addsEdge() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserCreated(USER_20))

        val dirtyEdges = topology.processEvent(Event.InheritableProfile(USER_20, USER_10))

        assertThat(
            topology.getAffectedResources(
                SCOPE_USER_10,
                listOf(PolicyPropagationRule.INHERITABLE_PROFILE),
            )
        )
            .containsExactly(RESOURCE_USER_20)

        assertThat(dirtyEdges)
            .containsExactly(
                PolicyTopology.Path(
                    SCOPE_USER_10,
                    PolicyPropagationRule.INHERITABLE_PROFILE,
                    RESOURCE_USER_20,
                )
            )
    }

    @Test
    fun evaluateEvent_userStarted_addsEdge() {
        topology.processEvent(Event.UserCreated(USER_10))

        val dirtyEdges = topology.processEvent(Event.UserStarted(USER_10))

        assertThat(
            topology.getAffectedResources(
                SCOPE_USER_10,
                listOf(PolicyPropagationRule.SESSION_ACTIVE),
            )
        )
            .containsExactly(RESOURCE_DEVICE)

        assertThat(dirtyEdges)
            .containsExactly(
                PolicyTopology.Path(
                    SCOPE_USER_10,
                    PolicyPropagationRule.SESSION_ACTIVE,
                    RESOURCE_DEVICE,
                )
            )
    }

    @Test
    fun evaluateEvent_userStopped_removesEdge() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserStarted(USER_10))

        val dirtyEdges = topology.processEvent(Event.UserStopped(USER_10))

        assertThat(
            topology.getAffectedResources(
                SCOPE_USER_10,
                listOf(PolicyPropagationRule.SESSION_ACTIVE),
            )
        )
            .isEmpty()

        assertThat(dirtyEdges)
            .containsExactly(
                PolicyTopology.Path(
                    SCOPE_USER_10,
                    PolicyPropagationRule.SESSION_ACTIVE,
                    RESOURCE_DEVICE,
                )
            )
    }

    @Test
    fun getAffectingScopes_returnsExpectedScopes() {
        topology.processEvent(Event.UserCreated(USER_10))

        assertThat(
            topology.getAffectingScopes(RESOURCE_USER_10, listOf(PolicyPropagationRule.SELF))
        )
            .containsExactly(SCOPE_USER_10)
        assertThat(
            topology.getAffectingScopes(
                RESOURCE_USER_10,
                listOf(PolicyPropagationRule.DEVICE_TO_USER),
            )
        )
            .containsExactly(SCOPE_DEVICE)
    }

    @Test
    fun evaluateEvent_userRemoved_nonExistentUser_returnsEmptyDirtyEdges() {
        val dirtyEdges = topology.processEvent(Event.UserRemoved(USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_userCreated_duplicate_returnsEmptyDirtyEdgesOnSecondCall() {
        topology.processEvent(Event.UserCreated(USER_10))
        val dirtyEdges = topology.processEvent(Event.UserCreated(USER_10))

        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_userStopped_duplicate_returnsEmptyDirtyEdgesOnSecondCall() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserStarted(USER_10))
        topology.processEvent(Event.UserStopped(USER_10))

        val dirtyEdges = topology.processEvent(Event.UserStopped(USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_userStarted_duplicate_returnsEmptyDirtyEdgesOnSecondCall() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserStarted(USER_10))

        val dirtyEdges = topology.processEvent(Event.UserStarted(USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_inheritableProfile_duplicate_returnsEmptyDirtyEdgesOnSecondCall() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserCreated(USER_20))
        topology.processEvent(Event.InheritableProfile(USER_20, USER_10))

        val dirtyEdges = topology.processEvent(Event.InheritableProfile(USER_20, USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun getAffectedResources_maintainsRuleOrder() {
        topology.processEvent(Event.UserCreated(USER_10))

        val rules1 =
            listOf(PolicyPropagationRule.DEVICE_TO_DEVICE, PolicyPropagationRule.DEVICE_TO_USER)
        val result1 = topology.getAffectedResources(SCOPE_DEVICE, rules1)
        assertThat(result1).containsExactly(RESOURCE_DEVICE, RESOURCE_USER_10).inOrder()

        val rules2 =
            listOf(PolicyPropagationRule.DEVICE_TO_USER, PolicyPropagationRule.DEVICE_TO_DEVICE)
        val result2 = topology.getAffectedResources(SCOPE_DEVICE, rules2)
        assertThat(result2).containsExactly(RESOURCE_USER_10, RESOURCE_DEVICE).inOrder()
    }

    @Test
    fun getAffectingScopes_maintainsRuleOrder() {
        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserStarted(USER_10))

        val rules1 =
            listOf(PolicyPropagationRule.DEVICE_TO_DEVICE, PolicyPropagationRule.SESSION_ACTIVE)
        val result1 = topology.getAffectingScopes(RESOURCE_DEVICE, rules1)
        assertThat(result1).containsExactly(SCOPE_DEVICE, SCOPE_USER_10).inOrder()

        val rules2 =
            listOf(PolicyPropagationRule.SESSION_ACTIVE, PolicyPropagationRule.DEVICE_TO_DEVICE)
        val result2 = topology.getAffectingScopes(RESOURCE_DEVICE, rules2)
        assertThat(result2).containsExactly(SCOPE_USER_10, SCOPE_DEVICE).inOrder()
    }

    @Test
    fun evaluateEvent_inheritableProfile_nonExistentUsers_returnsEmptyDirtyEdges() {
        // Do NOT call UserCreated first
        val dirtyEdges = topology.processEvent(Event.InheritableProfile(USER_20, USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_inheritableProfile_missingParent_returnsEmptyDirtyEdges() {
        // Only child exists
        topology.processEvent(Event.UserCreated(USER_20))

        val dirtyEdges = topology.processEvent(Event.InheritableProfile(USER_20, USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_inheritableProfile_missingChild_returnsEmptyDirtyEdges() {
        // Only parent exists
        topology.processEvent(Event.UserCreated(USER_10))

        val dirtyEdges = topology.processEvent(Event.InheritableProfile(USER_20, USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_userStarted_nonExistentUser_returnsEmptyDirtyEdges() {
        // Do NOT call UserCreated first
        val dirtyEdges = topology.processEvent(Event.UserStarted(USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test
    fun evaluateEvent_userStopped_nonExistentUser_returnsEmptyDirtyEdges() {
        // Do NOT call UserCreated first
        val dirtyEdges = topology.processEvent(Event.UserStopped(USER_10))
        assertThat(dirtyEdges).isEmpty()
    }

    @Test(expected = IllegalArgumentException::class)
    fun getAffectingScopes_nonExistentResource_throwsException() {
        topology.getAffectingScopes(RESOURCE_USER_10, listOf(PolicyPropagationRule.SELF))
    }

    @Test(expected = IllegalArgumentException::class)
    fun getAffectedResources_nonExistentScope_throwsException() {
        topology.getAffectedResources(SCOPE_USER_10, listOf(PolicyPropagationRule.SELF))
    }

    @Test
    fun getScopes_returnsAllScopesInTopology() {
        assertThat(topology.scopes).containsExactly(SCOPE_DEVICE)

        topology.processEvent(Event.UserCreated(USER_10))
        topology.processEvent(Event.UserCreated(USER_20))
        assertThat(topology.scopes).containsExactly(SCOPE_DEVICE, SCOPE_USER_10, SCOPE_USER_20)

        topology.processEvent(Event.UserRemoved(USER_10))
        assertThat(topology.scopes).containsExactly(SCOPE_DEVICE, SCOPE_USER_20)
    }
}
