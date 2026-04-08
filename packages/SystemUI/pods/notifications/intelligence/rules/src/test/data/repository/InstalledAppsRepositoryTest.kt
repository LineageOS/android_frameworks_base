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

package com.android.systemui.notifications.intelligence.rules.data.repository

import android.content.applicationContext
import android.content.packageManager
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.PackageManager
import android.content.pm.UserInfo
import android.os.userManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.apps.data.repository.FakeUserVisibleAppsRepository.Companion.toLauncherActivityInfo
import com.android.systemui.apps.data.repository.fakeUserVisibleAppsRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.notifications.intelligence.rules.shared.model.AppModel
import com.android.systemui.testKosmosNew
import com.android.systemui.user.data.model.SelectedUserModel
import com.android.systemui.user.data.model.SelectionStatus
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class InstalledAppsRepositoryTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { realInstalledAppsRepository }

    @Before
    fun setUp() {
        kosmos.fakeUserRepository.selectedUser.value =
            SelectedUserModel(SELECTED_USER_INFO, SelectionStatus.SELECTION_COMPLETE)
        kosmos.fakeUserVisibleAppsRepository.appsByUserId.value =
            mapOf(
                SELECTED_USER_ID to listOf(kosmos.createAppInfo1(), kosmos.createAppInfo2()),
                OTHER_USER_ID to listOf(kosmos.createAppInfo3()),
            )
    }

    @Test
    fun lookupApp_packagesNotAvailable_emptyList() =
        kosmos.runTest {
            whenever(packageManager.getPackagesForUid(any())).thenReturn(null)

            val result = underTest.lookupApp(uid = 1, applicationContext)

            assertThat(result).isEmpty()
        }

    @Test
    fun lookupApp_exceptionWhenFetching_emptyList() =
        kosmos.runTest {
            val uid = 1
            val packageName = "app.1"
            whenever(packageManager.getPackagesForUid(uid))
                .thenReturn(listOf(packageName).toTypedArray())
            whenever(
                    packageManager.getApplicationInfoAsUser(eq(packageName), any<Int>(), any<Int>())
                )
                .thenThrow(PackageManager.NameNotFoundException::class.java)

            val result = underTest.lookupApp(uid, applicationContext)

            assertThat(result).isEmpty()
        }

    @Test
    fun lookupApp_hasSingleApp_returnsModel() =
        kosmos.runTest {
            val uid = 1
            val packageName = "app.1"
            whenever(packageManager.getPackagesForUid(uid))
                .thenReturn(listOf(packageName).toTypedArray())

            val appInfo1 =
                mock<ApplicationInfo>().apply {
                    this.uid = uid
                    whenever(this.loadLabel(eq(packageManager))).thenReturn("App 1")
                    this.packageName = packageName
                }
            whenever(
                    packageManager.getApplicationInfoAsUser(eq(packageName), any<Int>(), any<Int>())
                )
                .thenReturn(appInfo1)

            val result = underTest.lookupApp(uid, applicationContext)

            assertThat(result)
                .containsExactly(AppModel(uid = uid, label = "App 1", packageName = packageName))
        }

    @Test
    fun lookupApp_hasMultipleApps_returnsAll() =
        kosmos.runTest {
            val uid = 1
            val packageName1 = "app.1"
            val packageName2 = "app.2"
            whenever(packageManager.getPackagesForUid(uid))
                .thenReturn(listOf(packageName1, packageName2).toTypedArray())

            val appInfo1 =
                mock<ApplicationInfo>().apply {
                    this.uid = uid
                    whenever(this.loadLabel(eq(packageManager))).thenReturn("App 1")
                    this.packageName = packageName1
                }
            val appInfo2 =
                mock<ApplicationInfo>().apply {
                    this.uid = uid
                    whenever(this.loadLabel(eq(packageManager))).thenReturn("App 2")
                    this.packageName = packageName2
                }
            whenever(
                    packageManager.getApplicationInfoAsUser(
                        eq(packageName1),
                        any<Int>(),
                        any<Int>(),
                    )
                )
                .thenReturn(appInfo1)
            whenever(
                    packageManager.getApplicationInfoAsUser(
                        eq(packageName2),
                        any<Int>(),
                        any<Int>(),
                    )
                )
                .thenReturn(appInfo2)

            val result = underTest.lookupApp(uid, applicationContext)

            assertThat(result)
                .containsExactly(
                    AppModel(uid = uid, label = "App 1", packageName = packageName1),
                    AppModel(uid = uid, label = "App 2", packageName = packageName2),
                )
                .inOrder()
        }

    @Test
    fun fetchInstalledApps_getsAll_forUser_noProfiles() =
        kosmos.runTest {
            whenever(userManager.userProfiles).thenReturn(listOf(SELECTED_USER_INFO.userHandle))

            val result = underTest.fetchInstalledApps(applicationContext)

            assertThat(result.personalApps)
                .containsExactly(SELECTED_USER_APP_1, SELECTED_USER_APP_2)
                .inOrder()
            assertThat(result.workApps).isEmpty()
        }

    @Test
    fun fetchInstalledApps_singlePersonalProfile_andSingleWorkProfile() =
        kosmos.runTest {
            whenever(userManager.userProfiles)
                .thenReturn(listOf(SELECTED_USER_INFO.userHandle, OTHER_USER_INFO.userHandle))
            // SELECTED_USER is personal, OTHER_USER is work
            whenever(userManager.isManagedProfile(SELECTED_USER_ID)).thenReturn(false)
            whenever(userManager.isManagedProfile(OTHER_USER_ID)).thenReturn(true)

            val result = underTest.fetchInstalledApps(applicationContext)

            assertThat(result.personalApps)
                .containsExactly(SELECTED_USER_APP_1, SELECTED_USER_APP_2)
                .inOrder()
            assertThat(result.workApps).containsExactly(OTHER_USER_APP)
        }

    @Test
    fun fetchInstalledApps_multiplePersonalProfiles() =
        kosmos.runTest {
            whenever(userManager.userProfiles)
                .thenReturn(listOf(SELECTED_USER_INFO.userHandle, OTHER_USER_INFO.userHandle))
            // WHEN there's 2 personal profiles
            whenever(userManager.isManagedProfile(SELECTED_USER_ID)).thenReturn(false)
            whenever(userManager.isManagedProfile(OTHER_USER_ID)).thenReturn(false)

            val result = underTest.fetchInstalledApps(applicationContext)

            // THEN the two lists of apps are concatenated
            assertThat(result.personalApps)
                .containsExactly(SELECTED_USER_APP_1, SELECTED_USER_APP_2, OTHER_USER_APP)
                .inOrder()
            assertThat(result.workApps).isEmpty()
        }

    @Test
    fun fetchInstalledApps_multipleWorkProfiles() =
        kosmos.runTest {
            whenever(userManager.userProfiles)
                .thenReturn(listOf(SELECTED_USER_INFO.userHandle, OTHER_USER_INFO.userHandle))
            // WHEN there's 2 work profiles
            whenever(userManager.isManagedProfile(SELECTED_USER_ID)).thenReturn(true)
            whenever(userManager.isManagedProfile(OTHER_USER_ID)).thenReturn(true)

            val result = underTest.fetchInstalledApps(applicationContext)

            // THEN the two lists of apps are concatenated
            assertThat(result.workApps)
                .containsExactly(SELECTED_USER_APP_1, SELECTED_USER_APP_2, OTHER_USER_APP)
                .inOrder()
            assertThat(result.personalApps).isEmpty()
        }

    private fun Kosmos.createAppInfo1(): LauncherActivityInfo {
        return mock<ApplicationInfo>()
            .apply {
                this.uid = 1
                whenever(this.loadLabel(eq(packageManager))).thenReturn("App 1")
                this.packageName = "app.1"
            }
            .toLauncherActivityInfo()
    }

    private fun Kosmos.createAppInfo2(): LauncherActivityInfo {
        return mock<ApplicationInfo>()
            .apply {
                this.uid = 2
                whenever(this.loadLabel(eq(packageManager))).thenReturn("App 2")
                this.packageName = "app.2"
            }
            .toLauncherActivityInfo()
    }

    private fun Kosmos.createAppInfo3(): LauncherActivityInfo {
        return mock<ApplicationInfo>()
            .apply {
                this.uid = 3
                whenever(this.loadLabel(eq(packageManager))).thenReturn("App 3")
                this.packageName = "app.3"
            }
            .toLauncherActivityInfo()
    }

    companion object {
        private const val SELECTED_USER_ID = 12
        private val SELECTED_USER_INFO = UserInfo(SELECTED_USER_ID, "selected user", 0)
        private const val OTHER_USER_ID = SELECTED_USER_ID + 2
        private val OTHER_USER_INFO = UserInfo(OTHER_USER_ID, "other user", 0)

        private val SELECTED_USER_APP_1 = AppModel(uid = 1, label = "App 1", packageName = "app.1")
        private val SELECTED_USER_APP_2 = AppModel(uid = 2, label = "App 2", packageName = "app.2")
        private val OTHER_USER_APP = AppModel(uid = 3, label = "App 3", packageName = "app.3")
    }
}
