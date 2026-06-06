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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ResourceTest {

    /**
     * Tests that requesting a User resource for a new user ID creates and stores a new instance in
     * the cache.
     */
    @Test
    fun user_cacheMiss_createsAndStoresNewInstance() {
        val userId = 1001
        val resource1 = Resource.perUser(userId)

        assertEquals(userId, resource1.userId)
    }

    /**
     * Tests that requesting a User resource for an existing user ID returns the exact same instance
     * from the cache.
     */
    @Test
    fun user_cacheHit_returnsExistingInstance() {
        val userId = 1002
        val resource1 = Resource.perUser(userId)
        val resource2 = Resource.perUser(userId)

        assertSame(resource1, resource2)
    }
}
