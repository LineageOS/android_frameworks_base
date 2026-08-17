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

package com.android.server.devicepolicy

import android.app.admin.DevicePolicyManager
import android.app.admin.LockTaskPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockTaskPolicySerializerTest {

    private val serializer = LockTaskPolicySerializer()

    @Test
    fun makePolicyValue_returnsExpectedValue() {
        val policy = LockTaskPolicy(
            setOf("com.android.test1", "com.android.test2"),
            DevicePolicyManager.LOCK_TASK_FEATURE_HOME
        )
        val result = serializer.makePolicyValue(policy)
        assertThat(result.value).isEqualTo(policy)
    }
}

