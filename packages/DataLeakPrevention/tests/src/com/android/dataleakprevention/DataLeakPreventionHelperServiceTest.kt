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

package com.android.dataleakprevention

import android.app.dataleakprevention.flags.Flags
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.service.dataleakprevention.DataLeakPreventionHelperService as BaseDataLeakPreventionHelperService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.ServiceTestRule
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests for [DataLeakPreventionHelperService]. */
@RunWith(AndroidJUnit4::class)
class DataLeakPreventionHelperServiceTest {

    @get:Rule
    val setFlagsRule = SetFlagsRule()

    @get:Rule
    val serviceRule = ServiceTestRule()

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    @Throws(TimeoutException::class)
    fun onBind_returnsBinder() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val serviceIntent =
            Intent(BaseDataLeakPreventionHelperService.SERVICE_INTERFACE)
                .setClass(context, DataLeakPreventionHelperService::class.java)
        val binder: IBinder? = serviceRule.bindService(serviceIntent)
        assertNotNull(binder)
    }
}
