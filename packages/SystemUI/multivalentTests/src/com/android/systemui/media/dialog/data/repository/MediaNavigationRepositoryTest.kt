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

package com.android.systemui.media.dialog.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.packageManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.testableContext
import android.media.RouteListingPreference
import android.os.UserHandle
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaNavigationRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testScope = kosmos.testScope
    private val packageManager = kosmos.packageManager

    private val context = kosmos.testableContext
    private val userContext = mock<Context>()

    private val userHandle = UserHandle.of(10)

    private lateinit var repository: MediaNavigationRepository

    @Before
    fun setUp() {
        context.setMockPackageManager(packageManager)
        context.prepareCreateContextAsUser(userHandle, userContext)
        userContext.stub { on { packageManager } doReturn packageManager }
        repository = MediaNavigationRepository(context, testDispatcher)
    }

    @Test
    fun getAppLaunchIntent_returnsIntentFromPackageManager() =
        testScope.runTest {
            val packageName = "com.test.app"
            val expectedIntent = mock<Intent>()
            packageManager.stub {
                on { getLaunchIntentForPackage(packageName) } doReturn expectedIntent
            }

            val result = repository.getAppLaunchIntent(packageName, userHandle)

            verify(expectedIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            assertThat(result).isSameInstanceAs(expectedIntent)
        }

    @Test
    fun getInAppRoutingIntent_returnsCorrectIntent() {
        val componentName = ComponentName("com.test", "com.test.Activity")
        val routeId = "test_route_id"

        val intent = repository.getInAppRoutingIntent(componentName, routeId)

        assertThat(intent.action).isEqualTo(RouteListingPreference.ACTION_TRANSFER_MEDIA)
        assertThat(intent.component).isEqualTo(componentName)
        assertThat(intent.getStringExtra(RouteListingPreference.EXTRA_ROUTE_ID)).isEqualTo(routeId)
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun getResolveMissingPermissionsIntent_returnsCorrectIntent() {
        val componentName = ComponentName("com.test", "com.test.Activity")
        val permissions = listOf("permission_1", "permission_2")

        val intent = repository.getResolveMissingPermissionsIntent(componentName, permissions)

        assertThat(intent.action)
            .isEqualTo(RouteListingPreference.ACTION_RESOLVE_MISSING_PERMISSIONS)
        assertThat(intent.component).isEqualTo(componentName)
        assertThat(intent.getStringArrayListExtra(RouteListingPreference.EXTRA_MISSING_PERMISSIONS))
            .isEqualTo(ArrayList(permissions))
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun getBluetoothSettingsIntent_deepLinkSupported_returnsEmbeddedIntent() =
        testScope.runTest {
            val resolveInfo =
                ResolveInfo().apply {
                    activityInfo =
                        ActivityInfo().apply {
                            packageName = "com.android.settings"
                            name = "SettingsActivity"
                            applicationInfo =
                                ApplicationInfo().apply { packageName = "com.android.settings" }
                        }
                }
            packageManager.stub { on { resolveActivity(any(), any<Int>()) } doReturn resolveInfo }

            val intent = repository.getBluetoothSettingsIntent()

            assertThat(intent.action).isEqualTo(Settings.ACTION_SETTINGS_EMBED_DEEP_LINK_ACTIVITY)
            assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
            assertThat(intent.getStringExtra(Settings.EXTRA_SETTINGS_EMBEDDED_DEEP_LINK_INTENT_URI))
                .contains(Settings.ACTION_BLUETOOTH_SETTINGS)
            assertThat(
                    intent.getStringExtra(
                        Settings.EXTRA_SETTINGS_EMBEDDED_DEEP_LINK_HIGHLIGHT_MENU_KEY
                    )
                )
                .isEqualTo("top_level_connected_devices")
        }

    @Test
    fun getBluetoothSettingsIntent_deepLinkNotSupported_returnsDirectIntent() =
        testScope.runTest {
            packageManager.stub { on { resolveActivity(any(), any<Int>()) } doReturn null }

            val intent = repository.getBluetoothSettingsIntent()

            assertThat(intent.action).isEqualTo(Settings.ACTION_BLUETOOTH_SETTINGS)
            assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
            assertThat(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP).isNotEqualTo(0)
        }

    @Test
    fun getAudioSharingIntent_returnsCorrectIntent() {
        val intent = repository.getAudioSharingIntent()

        assertThat(intent.action).isEqualTo("com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS")
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
        assertThat(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP).isNotEqualTo(0)

        val bundle = intent.getBundleExtra(":settings:show_fragment_args")
        assertThat(bundle).isNotNull()
        assertThat(bundle!!.getBoolean("START_LE_AUDIO_SHARING")).isTrue()
    }
}
