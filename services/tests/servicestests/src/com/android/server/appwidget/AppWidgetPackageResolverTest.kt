/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget

import android.appwidget.flags.Flags
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.IPackageManager
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ParceledListSlice
import android.content.pm.ResolveInfo
import android.os.RemoteException
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppWidgetPackageResolverTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private lateinit var context: Context
    private lateinit var contextPackageManager: PackageManager
    private lateinit var packageManager: IPackageManager
    private lateinit var resolver: AppWidgetPackageResolver

    @Before
    fun setUp() {
        context = mock<Context>()
        contextPackageManager = mock<PackageManager>()
        whenever(context.packageManager).thenReturn(contextPackageManager)
        packageManager = mock<IPackageManager>()
        resolver = AppWidgetPackageResolver(context, packageManager)
    }

    @Test
    fun getUidForPackage() {
        val info = PackageInfo().apply { applicationInfo = ApplicationInfo().apply { uid = 10042 } }
        whenever(packageManager.getPackageInfo("com.example.app", 0L, 0)).thenReturn(info)

        assertThat(resolver.getUidForPackage("com.example.app", 0)).isEqualTo(10042)
        assertThat(resolver.getUidForPackage("com.missing.app", 0)).isEqualTo(-1)
        assertThat(resolver.getUidForPackage(null, 0)).isEqualTo(-1)
    }

    @Test
    fun queryIntentReceiversAndGetProviderInfo() {
        val ri =
            ResolveInfo().apply {
                activityInfo =
                    ActivityInfo().apply {
                        packageName = "com.example.app"
                        name = "com.example.app.WidgetProvider"
                    }
            }

        val slice = ParceledListSlice(listOf(ri))
        whenever(packageManager.queryIntentReceivers(any(), anyOrNull(), any(), eq(0)))
            .thenReturn(slice)

        val cn = ComponentName("com.example.app", "com.example.app.WidgetProvider")
        val ai = resolver.getProviderInfo(cn, 0)
        assertThat(ai).isNotNull()
        assertThat(ai!!.packageName).isEqualTo("com.example.app")

        whenever(packageManager.queryIntentReceivers(any(), anyOrNull(), any(), eq(1)))
            .thenThrow(RemoteException())
        assertThat(resolver.getProviderInfo(cn, 1)).isNull()
    }

    @Test
    fun getCanonicalPackageName() {
        whenever(
                packageManager.getReceiverInfo(
                    eq(ComponentName("com.example.app", "com.example.app.Receiver")),
                    any(),
                    eq(0),
                )
            )
            .thenReturn(ActivityInfo())

        assertThat(
                resolver.getCanonicalPackageName("com.example.app", "com.example.app.Receiver", 0)
            )
            .isEqualTo("com.example.app")

        whenever(
                packageManager.getReceiverInfo(
                    eq(ComponentName("com.old.app", "com.old.app.Receiver")),
                    any(),
                    eq(0),
                )
            )
            .thenThrow(RemoteException())
        whenever(contextPackageManager.currentToCanonicalPackageNames(arrayOf("com.old.app")))
            .thenReturn(arrayOf("com.new.app"))

        assertThat(resolver.getCanonicalPackageName("com.old.app", "com.old.app.Receiver", 0))
            .isEqualTo("com.new.app")
        assertThat(resolver.getCanonicalPackageName(null, "Receiver", 0)).isNull()
    }

    @Test
    fun isPackageStoppedForUser() {
        whenever(packageManager.isPackageStoppedForUser("com.example.app", 0)).thenReturn(true)
        whenever(packageManager.isPackageStoppedForUser("com.running.app", 0)).thenReturn(false)

        assertThat(resolver.isPackageStoppedForUser("com.example.app", 0)).isTrue()
        assertThat(resolver.isPackageStoppedForUser("com.running.app", 0)).isFalse()
        assertThat(resolver.isPackageStoppedForUser(null, 0)).isFalse()

        whenever(packageManager.isPackageStoppedForUser("com.error.app", 0))
            .thenThrow(RuntimeException("error"))
        assertThat(resolver.isPackageStoppedForUser("com.error.app", 0)).isFalse()
    }

    @Test
    fun isPackageSuspendedForUser() {
        whenever(packageManager.isPackageSuspendedForUser("com.example.app", 0)).thenReturn(true)
        whenever(packageManager.isPackageSuspendedForUser("com.active.app", 0)).thenReturn(false)

        assertThat(resolver.isPackageSuspendedForUser("com.example.app", 0)).isTrue()
        assertThat(resolver.isPackageSuspendedForUser("com.active.app", 0)).isFalse()
        assertThat(resolver.isPackageSuspendedForUser(null, 0)).isFalse()

        whenever(packageManager.isPackageSuspendedForUser("com.error.app", 0))
            .thenThrow(RuntimeException("error"))
        assertThat(resolver.isPackageSuspendedForUser("com.error.app", 0)).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LOCK_WIDGET_REMOVAL)
    fun isPackageAppLockEnabled_flagEnabled() {
        whenever(packageManager.isPackageAppLockEnabled("com.example.app", 0)).thenReturn(true)
        whenever(packageManager.isPackageAppLockEnabled("com.other.app", 0)).thenReturn(false)

        val providerId1 =
            AppWidgetServiceImpl.ProviderId(
                10042,
                ComponentName("com.example.app", "com.example.app.Provider"),
                0,
            )
        val providerId2 =
            AppWidgetServiceImpl.ProviderId(
                10042,
                ComponentName("com.other.app", "com.other.app.Provider"),
                0,
            )

        assertThat(resolver.isPackageAppLockEnabled(providerId1)).isTrue()
        assertThat(resolver.isPackageAppLockEnabled(providerId2)).isFalse()
        assertThat(resolver.isPackageAppLockEnabled(null)).isFalse()

        val errorProviderId =
            AppWidgetServiceImpl.ProviderId(
                10042,
                ComponentName("com.error.app", "com.error.app.Provider"),
                0,
            )
        whenever(packageManager.isPackageAppLockEnabled("com.error.app", 0))
            .thenThrow(RemoteException())
        assertThat(resolver.isPackageAppLockEnabled(errorProviderId)).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_APP_LOCK_WIDGET_REMOVAL)
    fun isPackageAppLockEnabled_flagDisabled() {
        whenever(packageManager.isPackageAppLockEnabled("com.example.app", 0)).thenReturn(true)
        val providerId =
            AppWidgetServiceImpl.ProviderId(
                10042,
                ComponentName("com.example.app", "com.example.app.Provider"),
                0,
            )
        assertThat(resolver.isPackageAppLockEnabled(providerId)).isFalse()
    }

    @Test
    fun isInstantApp() {
        whenever(packageManager.isInstantApp("com.instant.app", 0)).thenReturn(true)
        whenever(packageManager.isInstantApp("com.regular.app", 0)).thenReturn(false)

        assertThat(resolver.isInstantApp("com.instant.app", 0)).isTrue()
        assertThat(resolver.isInstantApp("com.regular.app", 0)).isFalse()
        assertThat(resolver.isInstantApp(null, 0)).isFalse()

        whenever(packageManager.isInstantApp("com.error.app", 0)).thenThrow(RemoteException())
        assertThat(resolver.isInstantApp("com.error.app", 0)).isFalse()
    }

    @Test
    fun isCallerInstantApp() {
        whenever(packageManager.getPackagesForUid(10042)).thenReturn(arrayOf("com.instant.app"))
        whenever(packageManager.isInstantApp("com.instant.app", 0)).thenReturn(true)

        whenever(packageManager.getPackagesForUid(10043)).thenReturn(arrayOf("com.regular.app"))
        whenever(packageManager.isInstantApp("com.regular.app", 0)).thenReturn(false)

        whenever(packageManager.getPackagesForUid(10044)).thenReturn(null)

        assertThat(resolver.isCallerInstantApp(10042)).isTrue()
        assertThat(resolver.isCallerInstantApp(10043)).isFalse()
        assertThat(resolver.isCallerInstantApp(10044)).isFalse()
    }

    @Test
    fun getApplicationInfo() {
        val appInfo = ApplicationInfo().apply { packageName = "com.example.app" }
        whenever(packageManager.getApplicationInfo(eq("com.example.app"), any(), eq(0)))
            .thenReturn(appInfo)

        assertThat(resolver.getApplicationInfo("com.example.app", 0, 0)).isEqualTo(appInfo)
        assertThat(resolver.getApplicationInfo(null, 0, 0)).isNull()

        whenever(packageManager.getApplicationInfo(eq("com.error.app"), any(), eq(0)))
            .thenThrow(RemoteException())
        assertThat(resolver.getApplicationInfo("com.error.app", 0, 0)).isNull()
    }
}
