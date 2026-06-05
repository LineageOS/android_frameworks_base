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

package com.android.systemui.media.dialog.util

import android.media.AudioManager
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import dagger.Lazy
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class InputRouteManagerFactoryTest : SysuiTestCase() {

    private val audioManager: AudioManager = mock()
    private val localBluetoothManager: LocalBluetoothManager = mock()

    private lateinit var factory: InputRouteManagerFactory

    @Before
    fun setUp() {
        mContext.testablePermissions.setPermission(
            android.Manifest.permission.MEDIA_CONTENT_CONTROL,
            android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
        val lazyBluetoothManager =
            object : dagger.Lazy<LocalBluetoothManager?> {
                override fun get(): LocalBluetoothManager = localBluetoothManager
            }
        factory = InputRouteManagerFactory(mContext, audioManager, lazyBluetoothManager)
    }

    @Test
    fun create_returnsInputRouteManager() {
        val userHandle = UserHandle.of(0)

        val inputRouteManager =
            factory.create(packageName = "com.test.package", token = null, userHandle = userHandle)

        assertThat(inputRouteManager).isNotNull()
    }
}
