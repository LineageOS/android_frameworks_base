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
 * limitations under the License
 */

package com.android.server.supervision

import android.Manifest.permission.BYPASS_ROLE_QUALIFICATION
import android.Manifest.permission.MANAGE_ROLE_HOLDERS
import android.Manifest.permission.MANAGE_SUPERVISION
import android.Manifest.permission.MANAGE_USERS
import android.Manifest.permission.QUERY_USERS
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PropertyInvalidatedCache
import android.app.StatsManager
import android.app.admin.DevicePolicyManager
import android.app.admin.DevicePolicyManagerInternal
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.app.supervision.ISupervisionListener
import android.app.supervision.PackageUsagePolicy
import android.app.supervision.Policy
import android.app.supervision.SupervisionManager
import android.app.supervision.SupervisionRecoveryInfo
import android.app.supervision.SupervisionRecoveryInfo.STATE_PENDING
import android.app.supervision.SupervisionRecoveryInfo.STATE_VERIFIED
import android.app.supervision.flags.Flags
import android.app.usage.UsageStatsManagerInternal
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.PERMISSION_DENIED
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.PackageManagerInternal
import android.content.pm.ResolveInfo
import android.content.pm.SuspendDialogInfo
import android.content.pm.UserInfo
import android.content.pm.UserInfo.FLAG_ADMIN
import android.content.pm.UserInfo.FLAG_FOR_TESTING
import android.content.pm.UserInfo.FLAG_FULL
import android.content.pm.UserInfo.FLAG_MAIN
import android.content.pm.UserInfo.FLAG_SYSTEM
import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.PersistableBundle
import android.os.Process
import android.os.UserHandle
import android.os.UserHandle.MIN_SECONDARY_USER_ID
import android.os.UserHandle.USER_SYSTEM
import android.os.UserManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.platform.test.flag.junit.SetFlagsRule
import android.provider.Settings
import android.provider.Settings.Secure.BROWSER_CONTENT_FILTERS_ENABLED
import android.provider.Settings.Secure.SEARCH_CONTENT_FILTERS_ENABLED
import android.test.mock.MockContentResolver
import android.util.StatsEvent
import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.frameworks.mockingservicestests.R as ServicestestsR
import com.android.internal.R as R
import com.android.internal.util.FrameworkStatsLog
import com.android.internal.util.test.FakeSettingsProvider
import com.android.server.LocalServices
import com.android.server.SystemService
import com.android.server.SystemService.TargetUser
import com.android.server.appbinding.AppBindingConstants
import com.android.server.appbinding.AppBindingService
import com.android.server.appbinding.AppServiceConnection
import com.android.server.appbinding.finders.SupervisionAppServiceFinder
import com.android.server.pm.UserFilter
import com.android.server.pm.UserManagerInternal
import com.android.server.pm.UserRestrictionsUtils
import com.android.server.supervision.SupervisionService.ACTION_CONFIRM_SUPERVISION_CREDENTIALS
import com.android.server.supervision.SupervisionService.SETTINGS_PACKAGE_NAME
import com.android.server.supervision.SupervisionUserData.PolicyData
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Duration
import java.util.Locale
import java.util.function.Consumer
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.timeout
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Unit tests for [SupervisionService].
 *
 * Run with `atest SupervisionServiceTest`.
 */
@RunWith(AndroidJUnit4::class)
class SupervisionServiceTest {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    @get:Rule val mocks: MockitoRule = MockitoJUnit.rule()
    @get:Rule val setFlagsRule = SetFlagsRule()
    @get:Rule val serviceThreadRule = ServiceThreadRule()

    @Mock private lateinit var mockDpmInternal: DevicePolicyManagerInternal
    @Mock private lateinit var mockKeyguardManager: KeyguardManager
    @Mock private lateinit var mockPackageManager: PackageManager
    @Mock private lateinit var mockPackageManagerInternal: PackageManagerInternal
    @Mock private lateinit var mockUserManagerInternal: UserManagerInternal
    @Mock private lateinit var mockAppBindingService: AppBindingService
    @Mock private lateinit var mockNotificationManager: NotificationManager
    @Mock private lateinit var mockDpm: DevicePolicyManager
    @Mock private lateinit var mockRoleManager: RoleManager
    @Mock private lateinit var mockStatsManager: StatsManager
    @Mock private lateinit var mockUsageStatsManagerInternal: UsageStatsManagerInternal

    private lateinit var context: SupervisionContextWrapper
    private lateinit var injector: TestInjector
    private lateinit var lifecycle: SupervisionService.Lifecycle
    private lateinit var service: SupervisionService
    private lateinit var mResources: Resources
    private lateinit var roleHoldersChangedListener: OnRoleHoldersChangedListener
    private lateinit var spyServiceThreadHandler: Handler

    @Before
    fun setUp() {

        PropertyInvalidatedCache.setTestMode(true)
        mResources = InstrumentationRegistry.getInstrumentation().getContext().getResources()
        context =
            SupervisionContextWrapper(
                InstrumentationRegistry.getInstrumentation().context,
                mockKeyguardManager,
                mockPackageManager,
                mockNotificationManager,
                mockDpm,
                mockRoleManager,
                mockStatsManager,
            )

        LocalServices.removeServiceForTest(DevicePolicyManagerInternal::class.java)
        LocalServices.addService(DevicePolicyManagerInternal::class.java, mockDpmInternal)

        LocalServices.removeServiceForTest(UserManagerInternal::class.java)
        LocalServices.addService(UserManagerInternal::class.java, mockUserManagerInternal)

        LocalServices.removeServiceForTest(PackageManagerInternal::class.java)
        LocalServices.addService(PackageManagerInternal::class.java, mockPackageManagerInternal)

        LocalServices.removeServiceForTest(AppBindingService::class.java)
        LocalServices.addService(AppBindingService::class.java, mockAppBindingService)

        LocalServices.removeServiceForTest(UsageStatsManagerInternal::class.java)
        LocalServices.addService(
            UsageStatsManagerInternal::class.java,
            mockUsageStatsManagerInternal,
        )

        // Creating a temporary folder to enable access to SupervisionSettings.
        SupervisionSettings.getInstance()
            .changeDirForTesting(Files.createTempDirectory("tempSupervisionFolder").toFile())

        // Simulate that this test has the BYPASS_ROLE_QUALIFICATION permission. This is needed to
        // bypass the system uid check in setSupervisionEnabled. This is the permission the
        // supervision CTS tests use to enable supervision.
        context.permissions[BYPASS_ROLE_QUALIFICATION] = PERMISSION_GRANTED
        // Manage supervision permission is needed for policy related APIs.
        context.permissions[MANAGE_SUPERVISION] = PERMISSION_GRANTED

        spyServiceThreadHandler = spy(serviceThreadRule.serviceThread.threadHandler)
        injector = TestInjector(context, spyServiceThreadHandler)
        service = SupervisionService(injector)
        lifecycle = SupervisionService.Lifecycle(context, service)
        // lifecycle.registerProfileOwnerListener()
        triggerSystemServicesReady()
        roleHoldersChangedListener = captureRoleHoldersChangedListener()

        // TODO: b/427453821 Remove after converting SupervisionSettings from being a singleton.
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        service.setSupervisionRecoveryInfo(null)
        service.stopAllSupervisionSessions(USER_ID)

        whenever(mockUserManagerInternal.getUserInfo(USER_ID))
            .thenReturn(
                UserInfo(
                    USER_ID,
                    "user_system",
                    null,
                    FLAG_SYSTEM or FLAG_MAIN or FLAG_FULL or FLAG_ADMIN,
                    UserManager.USER_TYPE_FULL_SYSTEM,
                )
            )
        whenever(mockUserManagerInternal.getUserInfo(USER_ID_SECONDARY))
            .thenReturn(UserInfo(USER_ID_SECONDARY, "user_secondary", FLAG_FULL))
        mockApplicationInfo(PACKAGE_NAME)
    }

    @After
    @Throws(Exception::class)
    fun tearDown() {
        FakeSettingsProvider.clearSettingsProvider()
        PropertyInvalidatedCache.setTestMode(false)
    }

    @Test
    fun onUserStarting_supervisionAppIsProfileOwner_enablesSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName(systemSupervisionPackage, "MainActivity"))

        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID))
            .isEqualTo(systemSupervisionPackage)
    }

    @Test
    @Ignore("Failing because supervisionProfileOwnerComponent is returning null")
    fun onUserStarting_legacyProfileOwnerComponent_enablesSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(supervisionProfileOwnerComponent)

        simulateUserStarting(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID))
            .isEqualTo(supervisionProfileOwnerComponent?.packageName)
    }

    @Test
    fun onUserStarting_userPreCreated_doesNotEnableSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName(systemSupervisionPackage, "MainActivity"))

        simulateUserStarting(USER_ID, preCreated = true)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID)).isNull()
    }

    @Test
    fun onUserStarting_supervisionAppIsNotProfileOwner_doesNotEnableSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName("other.package", "MainActivity"))

        simulateUserStarting(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID)).isNull()
    }

    @Test
    fun onUserStarting_supervisionNotEnabled_doesNotApplyRestriction() {
        // Sets supervision not enabled.
        setSupervisionEnabledForUserInternal(USER_ID, false)

        // Starts the user.
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verifies restriction not enabled.
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    fun onUserStarting_supervisionEnabled_hasPendingRecoveryInfo_doesNotRestrictFactoryReset() {
        // Sets supervision recovery info to pending.
        setSupervisionRecoveryInfo(state = STATE_PENDING)
        setSupervisionEnabledForUserInternal(USER_ID, true)
        clearInvocations(mockDpmInternal)

        // Starts the user.
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verifies restriction not enabled.
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun onUserStarting_enabled_hasRoleHolders_allowsFactoryReset_flagOff() {
        // Sets supervision recovery info and supervision role holders.
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        setSupervisionEnabledForUserInternal(USER_ID, true)
        clearInvocations(mockDpmInternal)

        // Starts the user.
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verifies restriction not enabled.
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun onUserStarting_enabled_hasRoleHolders_restrictsFactoryReset_flagOn() {
        // Sets supervision recovery info and supervision role holders.
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        setSupervisionEnabledForUserInternal(USER_ID, true)
        clearInvocations(mockDpmInternal)

        // Starts the user.
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verifies restriction is enabled.
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ true,
                USER_ID,
            )
    }

    @Test
    fun onUserStarting_supervisionEnabled_hasVerifiedRecoveryInfo_restrictsFactoryReset() {
        // Sets supervision recovery info.
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        setSupervisionEnabledForUserInternal(USER_ID, true)
        clearInvocations(mockDpmInternal)

        // Starts the user.
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verifies restriction is enabled.
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ true,
                USER_ID,
            )
    }

    @Test
    fun profileOwnerChanged_supervisionAppIsProfileOwner_enablesSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName(systemSupervisionPackage, "MainActivity"))

        broadcastProfileOwnerChanged(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID))
            .isEqualTo(systemSupervisionPackage)
    }

    @Test
    @Ignore("Failing because supervisionProfileOwnerComponent is returning null")
    fun profileOwnerChanged_legacyProfileOwnerComponent_enablesSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(supervisionProfileOwnerComponent)

        broadcastProfileOwnerChanged(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID))
            .isEqualTo(supervisionProfileOwnerComponent?.packageName)
    }

    @Test
    fun profileOwnerChanged_supervisionAppIsNotProfileOwner_doesNotDisableSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName("other.package", "MainActivity"))

        broadcastProfileOwnerChanged(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
    }

    @Test
    fun profileOwnerChanged_supervisionAppIsNotProfileOwner_doesNotEnableSupervision() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        whenever(mockDpmInternal.getProfileOwnerAsUser(USER_ID))
            .thenReturn(ComponentName("other.package", "MainActivity"))

        broadcastProfileOwnerChanged(USER_ID)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        assertThat(service.getActiveSupervisionAppPackage(USER_ID)).isNull()
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_ROLE_HOLDERS_FOR_IS_ACTIVE_SUPERVISION_APP)
    fun isActiveSupervisionApp_supervisionUid_supervisionEnabled_returnsTrue() {
        whenever(mockPackageManager.getPackagesForUid(APP_UID))
            .thenReturn(arrayOf(systemSupervisionPackage))
        setSupervisionEnabledForUser(USER_ID, true)

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_ROLE_HOLDERS_FOR_IS_ACTIVE_SUPERVISION_APP)
    fun isActiveSupervisionApp_flagEnabled_systemSupervisionPackageIsRoleHolder_returnsTrue() {
        whenever(mockPackageManager.getPackagesForUid(APP_UID))
            .thenReturn(arrayOf(systemSupervisionPackage))
        setSupervisionEnabledForUser(USER_ID, true)
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(systemSupervisionPackage),
        )

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_ROLE_HOLDERS_FOR_IS_ACTIVE_SUPERVISION_APP)
    fun isActiveSupervisionApp_flagEnabled_customRoleHolder_returnsTrue() {
        val customPackage = "com.example.customholder"
        whenever(mockPackageManager.getPackagesForUid(APP_UID)).thenReturn(arrayOf(customPackage))
        setSupervisionEnabledForUser(USER_ID, true)
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(customPackage),
        )

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_ROLE_HOLDERS_FOR_IS_ACTIVE_SUPERVISION_APP)
    fun isActiveSupervisionApp_flagEnabled_notRoleHolder_returnsFalse() {
        val nonRoleHolderPackage = "com.example.nonholder"
        whenever(mockPackageManager.getPackagesForUid(APP_UID))
            .thenReturn(arrayOf(nonRoleHolderPackage))
        setSupervisionEnabledForUser(USER_ID, true)
        // Empty role holders

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isFalse()
    }

    @Test
    fun isActiveSupervisionApp_supervisionUid_supervisionNotEnabled_returnsFalse() {
        whenever(mockPackageManager.getPackagesForUid(APP_UID))
            .thenReturn(arrayOf(systemSupervisionPackage))
        setSupervisionEnabledForUser(USER_ID, false)

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isFalse()
    }

    @Test
    fun isActiveSupervisionApp_notSupervisionUid_returnsFalse() {
        whenever(mockPackageManager.getPackagesForUid(APP_UID)).thenReturn(arrayOf())

        assertThat(service.mInternal.isActiveSupervisionApp(APP_UID)).isFalse()
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun setSupervisionEnabledForUser_clearsContentFilters() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        putSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED, 1)
        putSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED, 1)

        setSupervisionEnabledForUser(USER_ID, true)
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(1)

        setSupervisionEnabledForUser(USER_ID, false)
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(-1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(-1)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun setSupervisionEnabledForUser_permanentlyClearsContentFilters() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        putSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED, 1)
        putSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED, 1)

        setSupervisionEnabledForUser(USER_ID, true)
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(1)

        setSupervisionEnabledForUser(USER_ID, false)
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)

        setSupervisionEnabledForUser(USER_ID, true)
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
    }

    @Test
    fun setSupervisionEnabledForUser_noPermission_throwsException() {
        injector.setCallingUid(1234)
        context.permissions[BYPASS_ROLE_QUALIFICATION] = PERMISSION_DENIED
        assertFailsWith<SecurityException> { setSupervisionEnabledForUser(USER_ID, false) }
    }

    @Test
    fun setSupervisionEnabledForUser_removesPoliciesWhenDisabling() {
        for ((role, packageName) in supervisionRoleHolders) {
            setRoleHoldersAsUser(role, UserHandle.of(USER_ID), listOf(packageName))
        }

        setSupervisionEnabledForUser(USER_ID, false)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        verify(mockDpmInternal)
            .removePoliciesForAdmins(
                eq(USER_ID),
                argThat { toSet() == supervisionRoleHolders.values.toSet() },
            )
        verify(mockDpmInternal)
            .removeLocalPoliciesForSystemEntities(
                eq(USER_ID),
                eq(SupervisionService.SYSTEM_ENTITIES),
            )
        for (packageName in supervisionRoleHolders.values) {
            verify(mockPackageManagerInternal)
                .unsuspendForSuspendingPackage(eq(packageName), eq(USER_ID), eq(USER_ID))
        }
        if (Flags.enableSupervisionPackageUsageApis()) {
            verify(mockPackageManagerInternal)
                .unsuspendForSuspendingPackage(
                    eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                    eq(USER_ID),
                    eq(USER_ID),
                )
        }
    }

    @Test
    fun setSupervisionEnabledForUser_doesntRemovePoliciesWhenEnabling() {
        setSupervisionEnabledForUser(USER_ID, true)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        verify(mockDpmInternal, never()).removePoliciesForAdmins(any(), any())
        verify(mockDpmInternal, never()).removeLocalPoliciesForSystemEntities(any(), any())
    }

    @Test
    fun setSupervisionEnabledForUser_hasVerifiedRecoveryInfo_restrictsFactoryResetWhenEnabling() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()

        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        setSupervisionEnabledForUser(USER_ID, true)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ true,
                USER_ID,
            )
    }

    @Test
    fun setSupervisionEnabledForUser_hasPendingRecoveryInfo_doesNotRestrictFactoryReset() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()

        setSupervisionRecoveryInfo(state = STATE_PENDING)
        setSupervisionEnabledForUser(USER_ID, true)

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    fun setSupervisionEnabledForUser_hasSupervisionRoleHolders_doesNotRestrictFactoryReset() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        awaitServiceThreadIdle()

        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun setSupervisionEnabledForUser_internal_clearsContentFilters() {
        putSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED, 1)
        putSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED, 0)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()

        setSupervisionEnabledForUserInternal(USER_ID, true)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)

        setSupervisionEnabledForUserInternal(USER_ID, false)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(-1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun setSupervisionEnabledForUser_internal_permanentlyClearsContentFilters() {
        putSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED, 1)
        putSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED, 0)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()

        setSupervisionEnabledForUserInternal(USER_ID, true)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(1)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)

        setSupervisionEnabledForUserInternal(USER_ID, false)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)

        setSupervisionEnabledForUserInternal(USER_ID, true)
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isTrue()
        assertThat(getSecureSetting(BROWSER_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
        assertThat(getSecureSetting(SEARCH_CONTENT_FILTERS_ENABLED)).isEqualTo(0)
    }

    @Test
    fun setSupervisionLockscreenEnabledForUser() {
        var userData = service.getUserDataLocked(USER_ID)
        assertThat(userData.supervisionLockScreenEnabled).isFalse()
        assertThat(userData.supervisionLockScreenOptions).isNull()

        service.mInternal.setSupervisionLockscreenEnabledForUser(USER_ID, true, PersistableBundle())
        userData = service.getUserDataLocked(USER_ID)
        assertThat(userData.supervisionLockScreenEnabled).isTrue()
        assertThat(userData.supervisionLockScreenOptions).isNotNull()

        service.mInternal.setSupervisionLockscreenEnabledForUser(USER_ID, false, null)
        userData = service.getUserDataLocked(USER_ID)
        assertThat(userData.supervisionLockScreenEnabled).isFalse()
        assertThat(userData.supervisionLockScreenOptions).isNull()
    }

    @Test
    fun isEscrowTokenRequired() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        assertThat(service.mInternal.isEscrowTokenRequired(USER_ID)).isFalse()

        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        assertThat(service.mInternal.isEscrowTokenRequired(USER_ID)).isTrue()
    }

    @Test
    fun createConfirmSupervisionCredentialsIntent() {
        service.mInternal.setSupervisionEnabledForUser(context.getUserId(), true)
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(true)

        val intent =
            checkNotNull(service.createConfirmSupervisionCredentialsIntent(context.getUserId()))
        assertThat(intent.getAction()).isEqualTo(ACTION_CONFIRM_SUPERVISION_CREDENTIALS)
        assertThat(intent.getPackage()).isEqualTo(SETTINGS_PACKAGE_NAME)
    }

    @Test
    fun createConfirmSupervisionCredentialsIntent_supervisionNotEnabled_returnsNull() {
        service.mInternal.setSupervisionEnabledForUser(context.getUserId(), false)
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(true)

        assertThat(service.createConfirmSupervisionCredentialsIntent(context.getUserId())).isNull()
    }

    @Test
    fun createConfirmSupervisionCredentialsIntent_noSupervisingUserOrSupervisionApps_returnsNull() {
        service.mInternal.setSupervisionEnabledForUser(context.getUserId(), true)
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(UserHandle.USER_NULL)

        assertThat(service.createConfirmSupervisionCredentialsIntent(context.getUserId())).isNull()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun createConfirmSupervisionCredentialsIntent_hasSupervisionAppApprovalActivity_returnsValidIntent() {
        val userId = context.getUserId()
        service.mInternal.setSupervisionEnabledForUser(userId, true)
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(UserHandle.USER_NULL)
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(userId),
            listOf(PACKAGE_NAME),
        )
        mockSupervisionApprovalActivity(PACKAGE_NAME)

        val intent = checkNotNull(service.createConfirmSupervisionCredentialsIntent(userId))

        assertThat(intent.getAction()).isEqualTo(ACTION_CONFIRM_SUPERVISION_CREDENTIALS)
        assertThat(intent.getPackage()).isEqualTo(SETTINGS_PACKAGE_NAME)
    }

    @Test
    fun createConfirmSupervisionCredentialsIntent_supervisingUserMissingSecureLock_noSupervisionApps_returnsNull() {
        service.mInternal.setSupervisionEnabledForUser(context.getUserId(), true)
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(false)

        assertThat(service.createConfirmSupervisionCredentialsIntent(context.getUserId())).isNull()
    }

    @Test
    fun shouldAllowBypassingSupervisionRoleQualification_noPermission_throwsException() {
        injector.setCallingUid(1234)
        context.permissions[MANAGE_ROLE_HOLDERS] = PERMISSION_DENIED
        assertFailsWith<SecurityException> {
            service.shouldAllowBypassingSupervisionRoleQualification()
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setShouldAllowBypassingSupervisionRoleQualification_succeeds() {
        context.permissions[MANAGE_ROLE_HOLDERS] = PERMISSION_GRANTED

        service.setShouldAllowBypassingSupervisionRoleQualification(true)
        assertThat(service.shouldAllowBypassingSupervisionRoleQualification()).isTrue()

        service.setShouldAllowBypassingSupervisionRoleQualification(false)
        assertThat(service.shouldAllowBypassingSupervisionRoleQualification()).isFalse()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setShouldAllowBypassingSupervisionRoleQualification_noPermission_throwsException() {
        injector.setCallingUid(1234)
        context.permissions[BYPASS_ROLE_QUALIFICATION] = PERMISSION_DENIED
        assertFailsWith<SecurityException> {
            service.setShouldAllowBypassingSupervisionRoleQualification(true)
        }
    }

    @Test
    fun setSupervisionRecoveryInfo() {
        addDefaultAndTestUsers()
        assertThat(service.supervisionRecoveryInfo).isNull()

        val recoveryInfo =
            SupervisionRecoveryInfo(
                "email",
                "default",
                STATE_PENDING,
                PersistableBundle().apply { putString("id", "id") },
            )
        service.setSupervisionRecoveryInfo(recoveryInfo)

        assertThat(service.supervisionRecoveryInfo).isNotNull()
        assertThat(service.supervisionRecoveryInfo.accountType).isEqualTo(recoveryInfo.accountType)
        assertThat(service.supervisionRecoveryInfo.accountName).isEqualTo(recoveryInfo.accountName)
        assertThat(service.supervisionRecoveryInfo.accountData.getString("id"))
            .isEqualTo(recoveryInfo.accountData.getString("id"))
        assertThat(service.supervisionRecoveryInfo.state).isEqualTo(recoveryInfo.state)
    }

    @Test
    fun setSupervisionRecoveryInfo_supervisionEnabled_restrictsFactoryReset() {
        addDefaultAndTestUsers()
        setSupervisionEnabledForUser(USER_ID, true)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ true,
                USER_ID,
            )
    }

    @Test
    fun setSupervisionRecoveryInfo_toNull_supervisionEnabled_unrestrictsFactoryReset() {
        addDefaultAndTestUsers()
        setSupervisionEnabledForUser(USER_ID, true)

        service.setSupervisionRecoveryInfo(null)

        // Once for the initial setSupervisionEnabledForUser, once for the
        // setSupervisionRecoveryInfo(null).
        verify(mockDpmInternal, times(2))
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun setSupervisionRecoveryInfo_enabled_hasRole_allowsFactoryReset_flagOff() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        awaitServiceThreadIdle()

        // Once for the initial setSupervisionEnabledForUser, again for the
        // setSupervisionRecoveryInfo, and a third time for onRoleHoldersChanged
        verify(mockDpmInternal, times(2))
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun setSupervisionRecoveryInfo_enabled_hasRole_allowsFactoryReset_flagOn() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.example.supervisionapp1"),
        )
        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                /* enabled= */ false,
                USER_ID,
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun maybeApplyUserRestrictions_flagEnabled_supervisedWithRecoveryInfo_appliesAllRestrictions() {
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.google.android.gms.supervision"),
        )

        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        awaitServiceThreadIdle()

        UserRestrictionsUtils.getDefaultSupervisionRestrictions().forEach { restriction ->
            verify(mockDpmInternal)
                .setUserRestrictionForUser(
                    SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                    restriction,
                    /* enabled= */ true,
                    USER_ID,
                )
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun maybeApplyUserRestrictions_flagEnabled_supervisedNoRecoveryInfo_skipsFactoryReset() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.google.android.gms.supervision"),
        )

        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_FACTORY_RESET),
                eq(false),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_ADD_USER),
                eq(true),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(true),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_REMOVE_USER),
                eq(true),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES,
        Flags.FLAG_ENABLE_DEV_OPTIONS_RESTRICTION_OVERRIDE,
    )
    fun maybeApplyUserRestrictions_flagDevOptionsOverrideEnabled_devSettingsEnabled_disallowDebuggingFalse() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.google.android.gms.supervision"),
        )
        setSupervisionEnabledForUser(USER_ID, true)

        clearInvocations(mockDpmInternal)
        Settings.Global.putInt(
            context.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            1,
        )
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES),
                eq(false),
                eq(USER_ID),
            )

        Settings.Global.putInt(
            context.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            0,
        )
    }

    @Test
    @EnableFlags(
        Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES,
        Flags.FLAG_ENABLE_DEV_OPTIONS_RESTRICTION_OVERRIDE,
    )
    fun maybeApplyUserRestrictions_flagDevOptionsOverrideEnabled_devSettingsDisabled_disallowDebuggingTrue() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.google.android.gms.supervision"),
        )
        Settings.Global.putInt(
            context.contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
            0,
        )

        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES),
                eq(true),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    @DisableFlags(Flags.FLAG_ENABLE_DEV_OPTIONS_RESTRICTION_OVERRIDE)
    fun maybeApplyUserRestrictions_flagDevOptionsOverrideDisabled_doesNotSetDisallowDebugging() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf("com.google.android.gms.supervision"),
        )

        clearInvocations(mockDpmInternal)
        setSupervisionEnabledForUser(USER_ID, true)
        awaitServiceThreadIdle()

        verify(mockDpmInternal, never())
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_DEBUGGING_FEATURES),
                any<Boolean>(),
                any<Int>(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun maybeApplyUserRestrictions_flagEnabled_supervisedSecondaryUser_skipsMainUserRestrictions() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID_SECONDARY),
            listOf("com.google.android.gms.supervision"),
        )

        clearInvocations(mockDpmInternal)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        setSupervisionEnabledForUser(USER_ID_SECONDARY, true)
        awaitServiceThreadIdle()

        UserRestrictionsUtils.getDefaultSupervisionRestrictions().forEach { restriction ->
            if (UserRestrictionsUtils.isMainUserOnly(restriction)) {
                verify(mockDpmInternal, never())
                    .setUserRestrictionForUser(
                        eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                        eq(restriction),
                        any(),
                        eq(USER_ID_SECONDARY),
                    )
            } else {
                verify(mockDpmInternal)
                    .setUserRestrictionForUser(
                        eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                        eq(restriction),
                        eq(true),
                        eq(USER_ID_SECONDARY),
                    )
            }
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun maybeApplyUserRestrictions_flagEnabled_unsupervised_clearsAllRestrictions() {
        addDefaultAndTestUsers()
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), emptyList())

        clearInvocations(mockDpmInternal)
        setSupervisionRecoveryInfo(state = STATE_PENDING)
        awaitServiceThreadIdle()

        UserRestrictionsUtils.getDefaultSupervisionRestrictions().forEach { restriction ->
            verify(mockDpmInternal)
                .setUserRestrictionForUser(
                    eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                    eq(restriction),
                    eq(false),
                    eq(USER_ID),
                )
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun setUserRestriction_callerIsSystem_succeeds() {
        setUserRestriction()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun setUserRestriction_callerIsNotSystem_throwsException() {
        injector.setCallingUid(9876)
        assertFailsWith<SecurityException> { setUserRestriction() }
    }

    @Test
    fun setSupervisionRecoveryInfo_noPermission_throwsException() {
        injector.setCallingUid(9876)
        assertFailsWith<SecurityException> { service.setSupervisionRecoveryInfo(null) }
    }

    @Test
    fun getSupervisionRecoveryInfo_noPermission_throwsException() {
        injector.setCallingUid(9876)
        assertFailsWith<SecurityException> { service.getSupervisionRecoveryInfo() }
    }

    @Test
    fun hasSupervisionCredentials() {
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(true)

        assertThat(service.hasSupervisionCredentials()).isTrue()
    }

    @Test
    fun hasSupervisionCredentials_noSupervisingUser_returnsFalse() {
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(UserHandle.USER_NULL)

        assertThat(service.hasSupervisionCredentials()).isFalse()
    }

    @Test
    fun hasSupervisionCredentials_supervisingUserMissingSecureLock_returnsFalse() {
        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(false)

        assertThat(service.hasSupervisionCredentials()).isFalse()
    }

    @Test
    fun registerAndUnregisteSupervisionListener() {
        val (listener, binder) = registerSupervisionListenerForUser(USER_ID)
        unregisterSupervisionListener(listener, binder)
    }

    @Test
    fun setSupervisionEnabledForUser_notifiesSupervisionListeners_multipleUsers() {
        val listeners = buildMap {
            userData.keys.forEach { userId ->
                put(userId, registerSupervisionListenerForUser(userId))
            }
        }

        // Ensure that listeners registered for USER_ALL are notified
        val anyUserListeners = buildMap {
            put(UserHandle.USER_ALL, registerSupervisionListenerForUser(UserHandle.USER_ALL))
        }

        listeners.forEach { userId, (listener, binder) ->
            setSupervisionEnabledForUser(userId, true, listeners + anyUserListeners)
            setSupervisionEnabledForUser(userId, false, listeners + anyUserListeners)
            clearInvocations(listener)
        }

        listeners.forEach { userId, (listener, binder) ->
            unregisterSupervisionListener(listener, binder)
        }
    }

    @Test
    fun onRoleHoldersChanged_removesPackageSuspensionForRemovedRoleHolder() {
        val packageName = "com.example.supervisionapp"
        val roleName = RoleManager.ROLE_SUPERVISION
        setRoleHoldersAsUser(
            roleName,
            UserHandle.of(USER_ID),
            listOf(packageName, "com.example.supervisionapp2", "com.example.supervisionapp3"),
        )

        setRoleHoldersAsUser(roleName, UserHandle.of(USER_ID), emptyList())

        verify(mockPackageManagerInternal)
            .unsuspendForSuspendingPackage(eq(packageName), eq(USER_ID), eq(USER_ID))
    }

    @Test
    fun clearPackageSuspensions_unsuspendsSupervisionPackages() {
        assertThat(service.isSupervisionEnabledForUser(USER_ID)).isFalse()
        for ((role, packageName) in supervisionRoleHolders) {
            setRoleHoldersAsUser(role, UserHandle.of(USER_ID), listOf(packageName))
        }

        setSupervisionEnabledForUser(USER_ID, false)

        for (packageName in supervisionRoleHolders.values) {
            verify(mockPackageManagerInternal)
                .unsuspendForSuspendingPackage(eq(packageName), eq(USER_ID), eq(USER_ID))
        }
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    fun clearPackageSuspensions_noSupervisionPackages_doesNothing() {
        setSupervisionEnabledForUser(USER_ID, false)

        verify(mockPackageManagerInternal, never())
            .unsuspendForSuspendingPackage(any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun clearPackageSuspensions_noSupervisionPackages_unsuspendsSystemEntityPackages() {
        setSupervisionEnabledForUser(USER_ID, false)

        verify(mockPackageManagerInternal)
            .unsuspendForSuspendingPackage(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(USER_ID),
                eq(USER_ID),
            )
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun canLaunchPinRecovery_noEmailAndAlternativeRecoveryMethods_returnsFalse() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        assertThat(service.canLaunchPinRecovery(USER_ID)).isFalse()
    }

    @Test
    fun canLaunchPinRecovery_hasPendingEmailButNoAlternativeRecoveryMethods_returnsTrue() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        setSupervisionRecoveryInfo(state = STATE_PENDING)
        assertThat(service.canLaunchPinRecovery(USER_ID)).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun canLaunchPinRecovery_hasVerifiedEmailButNoAlternativeRecoveryMethods_returnsTrue() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        assertThat(service.canLaunchPinRecovery(USER_ID)).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun canLaunchPinRecovery_noEmailButHasAlternativeRecoveryMethods_returnsTrue() {
        val supervisionPackage = "com.example.supervisionapp"
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage),
        )
        mockSupervisionApprovalActivity(supervisionPackage)

        assertThat(service.canLaunchPinRecovery(USER_ID)).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun setPolicy_packagePolicyTypeBlocked_unsuspendsAndHidesPackage() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_BLOCKED,
            expectedSuspended = false,
            expectedHidden = true,
        )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun setPolicy_packagePolicyTypeAllowed_unsuspendsAndUnhidesPackage() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_ALLOWED,
            expectedSuspended = false,
            expectedHidden = false,
        )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun setPolicy_packagePolicyTypeTimeLimit_suspendsAndUnhidesPackage() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), any()))
            .thenReturn(Duration.ofHours(2).toMillis())
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_TIME_LIMIT_BUILDER.setTimeLimit(Duration.ofHours(1)).build(),
            expectedSuspended = true,
            expectedHidden = false,
        )
        verifyApplicationTimeLimitSetNotification(Duration.ofHours(1))
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    fun setPolicy_packagePolicyTypeBlocked_withoutPackageUsageApis_doesNotUnsuspendPackage() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_BLOCKED,
            expectedSuspended = false,
            expectedHidden = true,
        )
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    @RequiresFlagsDisabled(Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS)
    fun setPolicy_packagePolicyTypeAllowed_withoutPackageUsageApis_doesNotUnsuspendPackage() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_ALLOWED,
            expectedSuspended = false,
            expectedHidden = false,
        )
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyBlocked_sendsNotification() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // The app will be hidden after the policy is set.
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = true)

        // The policy is set to blocked.
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_BLOCKED,
            expectedSuspended = false,
            expectedHidden = true,
        )

        // After the policy is set, the app is hidden.
        simulatePackageDisappeared(PACKAGE_NAME, USER_ID)

        // A notification is sent since the app is hidden.
        verifyApplicationHiddenNotification(
            PACKAGE_NAME,
            hidden = true,
            expectedIntent = getSupervisionSettingsIntent(),
        )
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyBlocked_noPendingNotification_doesNotSendNotification() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // The app will be hidden after the policy is set.
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = true)

        // The policy is set to blocked.
        val policy =
            setAndVerifyPackagePolicy(
                PACKAGE_POLICY_BLOCKED,
                expectedSuspended = false,
                expectedHidden = true,
            )

        // Verify that hasPendingNotification is true, then manually set it to false.
        val policyData = getPolicyData(policy)
        assertThat(policyData?.hasPendingNotification).isTrue()
        policyData?.hasPendingNotification = false
        // After the policy is set, the app is hidden.
        simulatePackageDisappeared(PACKAGE_NAME, USER_ID)

        // No notification is sent.
        verify(mockNotificationManager, never())
            .notifyAsUser(any(), any<Int>(), any<Notification>(), eq(UserHandle.of(USER_ID)))
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyUnblocked_sendsNotification() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // The app will not be hidden after the policy is set.
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = false)
        val launchIntent = mockPackageLaunchIntent(PACKAGE_NAME)

        // The policy is set to unblocked.
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_ALLOWED,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // After the policy is set, the app is unhidden.
        simulatePackageAppeared(PACKAGE_NAME, USER_ID)

        // A notification is sent since the app is unhidden.
        verifyApplicationHiddenNotification(
            PACKAGE_NAME,
            hidden = false,
            expectedIntent = launchIntent,
        )
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyUnblocked_noAppIntent_notificationHasNoIntent() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // The app will not be hidden after the policy is set.
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = false)
        mockPackageLaunchIntent(PACKAGE_NAME, launchIntent = null)

        // The policy is set to unblocked.
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_ALLOWED,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // After the policy is set, the app is unhidden.
        simulatePackageAppeared(PACKAGE_NAME, USER_ID)

        // A notification is sent since the app is unhidden.
        verifyApplicationHiddenNotification(PACKAGE_NAME, hidden = false, expectedIntent = null)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyBlocked_packageNotFound_doesNotSendNotification() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // The app will be hidden after the policy is set.
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = true)
        // But then, the app is not found.
        whenever(
                mockPackageManager.getApplicationInfoAsUser(
                    PACKAGE_NAME,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES,
                    UserHandle.of(USER_ID),
                )
            )
            .thenThrow(PackageManager.NameNotFoundException())

        // The policy is set to blocked.
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_BLOCKED,
            expectedSuspended = false,
            expectedHidden = true,
        )

        // The package disappeared callback is received for some reason.
        simulatePackageDisappeared(PACKAGE_NAME, USER_ID)

        // No notification is sent since the app is not found.
        verify(mockNotificationManager, never())
            .notifyAsUser(any(), any<Int>(), any<Notification>(), eq(UserHandle.of(USER_ID)))
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_packagePolicyUnblocked_stillHidden_doesNotSendNotification() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // triggerBootCompleted() is required for the PackageMonitor to be registered.
        triggerBootCompleted()
        // Even after policy is set, the app will still be hidden
        setApplicationHiddenSetting(PACKAGE_NAME, hidden = true)

        // The policy is set to unblocked.
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_ALLOWED,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // The package disappeared callback is received for some reason.
        simulatePackageDisappeared(PACKAGE_NAME, USER_ID)

        // No notification is sent since the app is still hidden.
        verify(mockNotificationManager, never())
            .notifyAsUser(any(), any<Int>(), any<Notification>(), eq(UserHandle.of(USER_ID)))
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun getPolicies_returnsExpectedPolicies() {
        setSupervisionEnabledForUserInternal(USER_ID, true)

        // Verify that when no policies are set, an empty list is returned.
        val policies = service.getPolicies(USER_ID)
        assertThat(policies).isEmpty()

        val policy =
            setAndVerifyPackagePolicy(
                PACKAGE_POLICY_BLOCKED,
                expectedSuspended = false,
                expectedHidden = true,
            )

        val policiesAfterInsertion = service.getPolicies(USER_ID)
        assertThat(policiesAfterInsertion).containsExactly(policy)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_nonSystemCallerWithoutPermission_throwsSecurityException() {
        injector.setCallingUid(1234) // Non-system uid.
        context.permissions[MANAGE_SUPERVISION] = PERMISSION_DENIED

        assertFailsWith<SecurityException> { service.setPolicy(USER_ID, PACKAGE_POLICY_BLOCKED) }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun setPolicy_supervisionDisabled_throwsIllegalStateException() {
        setSupervisionEnabledForUserInternal(USER_ID, false)

        assertFailsWith<IllegalStateException> {
            service.setPolicy(USER_ID, PACKAGE_POLICY_BLOCKED)
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun getPolicies_nonSystemCallerWithoutPermission_throwsSecurityException() {
        injector.setCallingUid(1234) // Non-system uid.
        context.permissions[MANAGE_SUPERVISION] = PERMISSION_DENIED

        assertFailsWith<SecurityException> { service.getPolicies(USER_ID) }
    }

    @Test
    fun registerSupervisionListener_nonSystemCallerWithoutPermission_throwsSecurityException() {
        injector.setCallingUid(1234) // Non-system uid.
        context.permissions[QUERY_USERS] = PERMISSION_DENIED
        context.permissions[MANAGE_USERS] = PERMISSION_DENIED

        val listener = mock<ISupervisionListener>()
        assertFailsWith<SecurityException> {
            service.registerSupervisionListener(USER_ID, listener)
        }
    }

    @Test
    fun unregisterSupervisionListener_nonSystemCallerWithoutPermission_throwsSecurityException() {
        injector.setCallingUid(1234) // Non-system uid.
        context.permissions[QUERY_USERS] = PERMISSION_DENIED
        context.permissions[MANAGE_USERS] = PERMISSION_DENIED

        val listener = mock<ISupervisionListener>()
        assertFailsWith<SecurityException> { service.unregisterSupervisionListener(listener) }
    }

    @Test
    fun hasValidRecoveryMethod_noVerifiedEmailAndAlternativeRecoveryMethods_returnsFalse() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        setSupervisionRecoveryInfo(state = STATE_PENDING)
        assertThat(service.hasValidRecoveryMethod(USER_ID)).isFalse()
    }

    @Test
    fun hasValidRecoveryMethod_hasVerifiedEmailButNoAlternativeRecoveryMethods_returnsTrue() {
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), listOf())
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)
        assertThat(service.hasValidRecoveryMethod(USER_ID)).isTrue()
    }

    @Test
    fun hasValidRecoveryMethod_noVerifiedEmailButHasAlternativeRecoveryMethods_returnsTrue() {
        val supervisionPackage = "com.example.supervisionapp"
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage),
        )
        mockSupervisionApprovalActivity(supervisionPackage)
        whenever(mockPackageManager.getComponentEnabledSetting(any()))
            .thenReturn(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        setSupervisionRecoveryInfo(state = STATE_PENDING)

        assertThat(service.hasValidRecoveryMethod(USER_ID)).isTrue()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun onDisableSupervision_clearsPolicies() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setAndVerifyPackagePolicy(
            PACKAGE_POLICY_BLOCKED,
            expectedSuspended = false,
            expectedHidden = true,
        )

        assertThat(service.getUserDataLocked(USER_ID).policies).isNotEmpty()

        setSupervisionEnabledForUser(USER_ID, false)
    }

    @Test
    fun querySupervisionApprovalActivities_returnsEnabledActivities() {
        val supervisionPackage = "com.example.supervisionapp"
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage),
        )
        val resolveInfo1 =
            supervisionApprovalActivityResolveInfo(supervisionPackage, "Use supervision app")
        val resolveInfo2 =
            supervisionApprovalActivityResolveInfo(
                supervisionPackage,
                "Use another supervision app",
            )
        mockSupervisionApprovalActivities(supervisionPackage, listOf(resolveInfo1, resolveInfo2))

        val result = service.querySupervisionApprovalActivities(USER_ID)

        assertThat(result).containsExactly(resolveInfo1, resolveInfo2).inOrder()
    }

    @Test
    fun getUsersThatRequirePlatformCredential_usersHaveNoSupervisionRoleHolders_returnsUsers() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, true)
        setRoleHoldersAsUser(RoleManager.ROLE_SUPERVISION, UserHandle.of(USER_ID), emptyList())
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID_SECONDARY),
            emptyList(),
        )
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>()))
            .thenReturn(
                listOf(
                    UserInfo(USER_ID, "user0", USER_ICON, FLAG_FULL, USER_TYPE),
                    UserInfo(USER_ID_SECONDARY, "user1", USER_ICON, FLAG_FULL, USER_TYPE),
                )
            )

        val result = service.getUsersThatRequirePlatformCredential()

        assertThat(result).hasSize(2)
        assertThat(result.map { it.id }).containsExactly(USER_ID, USER_ID_SECONDARY)
    }

    @Test
    fun getUsersThatRequirePlatformCredential_multipleRoleHolders_onlyOneRoleHolderHasSupervisionActivity_returnsUser() {
        setSupervisionEnabledForUserInternal(USER_ID, true)

        val supervisionPackage = "com.example.supervisionapp"
        val supervisionPackage2 = "com.example.supervisionapp2"

        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage, supervisionPackage2),
        )
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>()))
            .thenReturn(listOf(UserInfo(USER_ID, "user0", USER_ICON, FLAG_FULL, USER_TYPE)))
        // Only return a supervision activity for one supervision package.
        mockSupervisionApprovalActivity(supervisionPackage)

        val result = service.getUsersThatRequirePlatformCredential()

        assertThat(result.map { it.id }).containsExactly(USER_ID)
    }

    @Test
    fun getUsersThatRequirePlatformCredential_returnsUsersWithNoSupervisionActivities() {
        val supervisionPackage = "com.example.supervisionapp"
        val supervisionPackage2 = "com.example.supervisionapp2"

        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, true)
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage),
        )
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID_SECONDARY),
            listOf(supervisionPackage2),
        )

        whenever(mockUserManagerInternal.getUsers(any<UserFilter>()))
            .thenReturn(
                listOf(
                    UserInfo(USER_ID, "user0", USER_ICON, FLAG_FULL, USER_TYPE),
                    UserInfo(USER_ID_SECONDARY, "user1", USER_ICON, FLAG_FULL, USER_TYPE),
                )
            )
        // Only return a supervision activity for one supervision package.
        mockSupervisionApprovalActivity(supervisionPackage)

        val result = service.getUsersThatRequirePlatformCredential()

        assertThat(result).hasSize(1)
        assertThat(result.map { it.id }).containsExactly(USER_ID_SECONDARY)
    }

    @Test
    fun getUsersThatRequirePlatformCredential_filtersOutUnsupervisedUsers() {
        val supervisionPackage = "com.example.supervisionapp"

        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, false)
        setRoleHoldersAsUser(
            RoleManager.ROLE_SUPERVISION,
            UserHandle.of(USER_ID),
            listOf(supervisionPackage),
        )

        // Set up 2 users on the device
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>()))
            .thenReturn(
                listOf(
                    UserInfo(USER_ID, "user0", USER_ICON, FLAG_FULL, USER_TYPE),
                    UserInfo(USER_ID_SECONDARY, "user1", USER_ICON, FLAG_FULL, USER_TYPE),
                )
            )
        // Return no supervision approval activity for supervised user
        whenever(
                mockPackageManager.queryIntentActivities(
                    argThat { intent: Intent ->
                        intent.action == SupervisionManager.ACTION_CONFIRM_SUPERVISION_APPROVAL &&
                            intent.`package` == supervisionPackage
                    },
                    any<Int>(),
                )
            )
            .thenReturn(emptyList<ResolveInfo>())

        val result = service.getUsersThatRequirePlatformCredential()

        assertThat(result).hasSize(1)
        assertThat(result.map { it.id }).containsExactly(USER_ID)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun onBootCompleted_upgradeFromVersion0_clearsHiddenApplications() {
        // Setup settings file with version 0
        val settings = loadSupervisionSettings(ServicestestsR.xml.supervision_settings_v0, 0)
        val userInfo = UserInfo(USER_ID, "testuser", 0)
        whenever(mockUserManagerInternal.getUsers(UserManagerInternal.USER_FILTER_WITH_DYING_USERS))
            .thenReturn(listOf(userInfo))

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_SUPERVISION), any()))
            .thenReturn(emptyList())
        whenever(
                mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_SYSTEM_SUPERVISION), any())
            )
            .thenReturn(emptyList())

        triggerBootCompleted()

        verify(mockDpmInternal)
            .clearHiddenApplicationsForRole(RoleManager.ROLE_SUPERVISION, USER_ID)
        verify(mockDpmInternal)
            .clearHiddenApplicationsForRole(RoleManager.ROLE_SYSTEM_SUPERVISION, USER_ID)
        assertThat(settings.version).isEqualTo(SupervisionSettings.getTargetVersion())
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onBootCompleted_upgradeFromVersion2_unsuspendsApps() {
        // Setup settings file with version 2
        val settings = loadSupervisionSettings(ServicestestsR.xml.supervision_settings_v2, 2)
        val userInfo = UserInfo(USER_ID, "testuser", 0)
        whenever(mockUserManagerInternal.getUsers(UserManagerInternal.USER_FILTER_WITH_DYING_USERS))
            .thenReturn(listOf(userInfo))

        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_SUPERVISION), any()))
            .thenReturn(listOf("com.example.supervisionapp1"))
        whenever(
                mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_SYSTEM_SUPERVISION), any())
            )
            .thenReturn(listOf("com.example.supervisionapp2"))

        triggerBootCompleted()

        verify(mockPackageManagerInternal)
            .unsuspendForSuspendingPackage(
                eq("com.example.supervisionapp1"),
                eq(USER_ID),
                eq(USER_ID),
            )
        verify(mockPackageManagerInternal)
            .unsuspendForSuspendingPackage(
                eq("com.example.supervisionapp2"),
                eq(USER_ID),
                eq(USER_ID),
            )
        assertThat(settings.version).isEqualTo(SupervisionSettings.getTargetVersion())
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onBootCompleted_sameVersion_doesNotUpgrade() {
        val settings =
            loadSupervisionSettings(
                ServicestestsR.xml.supervision_settings_current_version,
                SupervisionSettings.getTargetVersion(),
            )

        // Trigger boot phase
        triggerBootCompleted()

        // Verify upgrade did not happen
        verify(mockDpmInternal, never()).removePoliciesForAdmins(any(), any())
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS)
    fun dump_includesVersionInfo() {
        loadSupervisionSettings(ServicestestsR.xml.supervision_settings_dump, 5)

        val dumpOutput = dumpSupervisionService()

        assertThat(dumpOutput).contains("version: 5")
        assertThat(dumpOutput).contains("previousVersion: 2")
        assertThat(dumpOutput).contains("upgraded: true")
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_UI_UPDATES)
    fun onPullAtom_populatesData() {
        // Mock user info
        whenever(mockUserManagerInternal.getUserInfo(USER_ID))
            .thenReturn(UserInfo(USER_ID, "user0", FLAG_FULL))
        whenever(mockUserManagerInternal.getUserInfo(USER_ID_SECONDARY))
            .thenReturn(UserInfo(USER_ID_SECONDARY, "user1", FLAG_FULL))

        // Populate SupervisionSettings by enabling supervision
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, true)

        whenever(mockUserManagerInternal.getSupervisingProfileId()).thenReturn(SUPERVISING_USER_ID)
        whenever(mockKeyguardManager.isDeviceSecure(SUPERVISING_USER_ID)).thenReturn(true)
        setSupervisionRecoveryInfo(state = STATE_VERIFIED)

        val data = mutableListOf<StatsEvent>()
        val result = service.onPullAtom(FrameworkStatsLog.SUPERVISION_STATE, data)

        assertThat(result).isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(data).hasSize(2) // Expecting 2 atoms, one for each full user
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onUsageThresholdReached_affectsOnlyTargetUser() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, true)
        // 1. Set identical 1-hour time-limit policies for both USER_ID & USER_ID_SECONDARY
        val limitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        setAndVerifyPackagePolicy(
            limitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
            userId = USER_ID,
        )
        setAndVerifyPackagePolicy(
            limitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
            userId = USER_ID_SECONDARY,
        )

        // 3. Capture the registered AppUsageLimitListener
        val listener = captureAppUsageLimitListener()

        // 4. Stub getDailyUsageMillis to reflect limit exhaustion only for USER_ID
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), eq(PACKAGE_NAME)))
            .thenReturn(Duration.ofHours(1).toMillis())
        whenever(
                mockUsageStatsManagerInternal.getDailyUsageMillis(
                    eq(USER_ID_SECONDARY),
                    eq(PACKAGE_NAME),
                )
            )
            .thenReturn(Duration.ofMinutes(10).toMillis())

        clearInvocations(mockPackageManagerInternal)

        // 5. Trigger threshold exhaustion event for USER_ID
        listener.onUsageThresholdReached(USER_ID, PACKAGE_NAME, Duration.ofHours(1).toMillis(), 0L)
        awaitServiceThreadIdle()

        // 6. Assert USER_ID is suspended
        verify(mockPackageManagerInternal)
            .setPackagesSuspendedBySystemEntity(
                eq(USER_ID),
                eq(arrayOf(PACKAGE_NAME)),
                eq(true), // Suspended
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                any(),
            )

        // 7. Assert USER_ID_SECONDARY is NOT suspended
        verify(mockPackageManagerInternal, never())
            .setPackagesSuspendedBySystemEntity(eq(USER_ID_SECONDARY), any(), any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onUsageThresholdReached_warningTime_doesNotSuspend() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // 1. Set a 10-minute time-limit policy
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofMinutes(10))
                .build()

        setAndVerifyPackagePolicy(
            timeLimitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // 2. Capture the registered AppUsageLimitListener
        val listener = captureAppUsageLimitListener()

        // 3. Clear existing mock invocations from setup phase
        clearInvocations(mockPackageManagerInternal)
        clearInvocations(mockNotificationManager)

        // 4. Simulate a threshold of 5 minutes warning remaining
        val warningRemainingMillis = Duration.ofMinutes(5).toMillis()
        listener.onUsageThresholdReached(USER_ID, PACKAGE_NAME, 0L, warningRemainingMillis)
        awaitServiceThreadIdle()

        // 5. Assert that no package suspension occurred and warning notification sent
        verifyPackageSuspendedBySystemNotCalled()
        verifyApplicationTimeLimitWarningNotification(Duration.ofMinutes(5))
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onUsageThresholdReached_zeroRemaining_suspendsApp() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // 1. Set a 1-hour time-limit policy
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        setAndVerifyPackagePolicy(
            timeLimitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // 2. Capture the registered AppUsageLimitListener
        val listener = captureAppUsageLimitListener()

        // Mock that daily usage has reached the 1-hour limit
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), any()))
            .thenReturn(Duration.ofHours(1).toMillis())

        clearInvocations(mockPackageManagerInternal)

        // 3. Trigger limit reached event (0 ms remaining)
        listener.onUsageThresholdReached(USER_ID, PACKAGE_NAME, Duration.ofHours(1).toMillis(), 0L)
        awaitServiceThreadIdle()

        // 4. Assert that the package is correctly suspended
        verifyPackageSuspendedBySystem(suspended = true)
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onDailyUsageReset_unsuspendsAndRegistersLimits() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        setSupervisionEnabledForUserInternal(USER_ID_SECONDARY, true)
        // 1. Set identical 1-hour time-limit policies for both USER_ID & USER_ID_SECONDARY
        val limitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        setAndVerifyPackagePolicy(
            limitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
            userId = USER_ID,
        )
        setAndVerifyPackagePolicy(
            limitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
            userId = USER_ID_SECONDARY,
        )

        // 2. Capture the listener
        val listener = captureAppUsageLimitListener()

        // 3. Force both apps into a suspended state by exhausting their time limits
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), any()))
            .thenReturn(Duration.ofHours(1).toMillis())
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID_SECONDARY), any()))
            .thenReturn(Duration.ofHours(1).toMillis())

        listener.onUsageThresholdReached(USER_ID, PACKAGE_NAME, Duration.ofHours(1).toMillis(), 0L)
        listener.onUsageThresholdReached(
            USER_ID_SECONDARY,
            PACKAGE_NAME,
            Duration.ofHours(1).toMillis(),
            0L,
        )
        awaitServiceThreadIdle()
        verifyPackageSuspendedBySystem(suspended = true, userId = USER_ID)
        verifyPackageSuspendedBySystem(suspended = true, userId = USER_ID_SECONDARY)

        // 4. Simulate a new day where USER_ID is running but USER_ID_SECONDARY is not running
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), any()))
            .thenReturn(0L)
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID_SECONDARY), any()))
            .thenReturn(0L)

        // 5. Mock that USER_ID is running but USER_ID_SECONDARY is not running
        whenever(mockUserManagerInternal.isUserRunning(eq(USER_ID))).thenReturn(true)
        whenever(mockUserManagerInternal.isUserRunning(eq(USER_ID_SECONDARY))).thenReturn(false)

        clearInvocations(mockPackageManagerInternal)
        clearInvocations(mockUsageStatsManagerInternal)
        clearInvocations(mockNotificationManager)

        listener.onDailyUsageReset()
        awaitServiceThreadIdle()

        // 6. Verify that USER_ID (running) is unsuspended and its limit re-registered
        verifyPackageSuspendedBySystem(suspended = false, userId = USER_ID)
        verifyAppUsageLimitAdded(USER_ID, Duration.ofHours(1))

        // 7. Verify that re-applying policies during a daily reset does not trigger redundant UI
        // notifications
        verifyNoNotificationPosted()

        // 8. Verify that USER_ID_SECONDARY (not running) is NOT unsuspended or re-registered
        verify(mockPackageManagerInternal, never())
            .setPackagesSuspendedBySystemEntity(eq(USER_ID_SECONDARY), any(), any(), any(), any())
        verify(mockUsageStatsManagerInternal, never())
            .addAppUsageLimit(eq(USER_ID_SECONDARY), any(), any(), any(), any())
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onSupervisionDisabled_ensuresUsageLimitsAreRemoved() {
        // 1. Set a time-limit policy
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        setAndVerifyPackagePolicy(
            timeLimitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // 2. Disable supervision for the user
        clearInvocations(mockUsageStatsManagerInternal)
        setSupervisionEnabledForUserInternal(USER_ID, false)
        awaitServiceThreadIdle()

        // 3. Verify that the app usage limit is cleaned up
        verify(mockUsageStatsManagerInternal)
            .removeAppUsageLimit(
                eq(USER_ID),
                eq(PACKAGE_NAME),
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
            )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onPackageUsagePolicyUpdate_updatesUsageLimits() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // 1. Set first time-limit policy (1 hour)
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        val storedTimeLimitPolicy =
            setAndVerifyPackagePolicy(
                timeLimitPolicy,
                expectedSuspended = false,
                expectedHidden = false,
            )

        verifyAppUsageLimitAdded(USER_ID, Duration.ofHours(1))
        verifyApplicationTimeLimitSetNotification(Duration.ofHours(1))

        // 2. Update to a new time-limit policy (2 hours)
        val timeLimitPolicyUpdated =
            PackageUsagePolicy.Builder(storedTimeLimitPolicy)
                .setTimeLimit(Duration.ofHours(2))
                .build()

        clearInvocations(mockUsageStatsManagerInternal)
        clearInvocations(mockNotificationManager)
        service.setPolicy(USER_ID, timeLimitPolicyUpdated)
        awaitServiceThreadIdle()

        // 3. Verify that the app usage limit is updated
        verifyAppUsageLimitAdded(USER_ID, Duration.ofHours(2))
        verifyApplicationTimeLimitSetNotification(Duration.ofHours(2))
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onUserUnlocked_appUsage_suspendsAppIfLimitReached() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        // 1. Set up a time limit policy before user is logged on
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()

        setAndVerifyPackagePolicy(
            timeLimitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // 2. Mock that daily usage has already reached the 1-hour limit
        whenever(mockUsageStatsManagerInternal.getDailyUsageMillis(eq(USER_ID), any()))
            .thenReturn(Duration.ofHours(1).toMillis())

        clearInvocations(mockPackageManagerInternal)
        clearInvocations(mockUsageStatsManagerInternal)
        clearInvocations(mockNotificationManager)

        // 3. Simulate user starting lifecycle (before unlock)
        simulateUserStarting(USER_ID)
        awaitServiceThreadIdle()

        // Verify UsageStatsManagerInternal is not queried and package is not suspended yet
        verify(mockUsageStatsManagerInternal, never()).getDailyUsageMillis(eq(USER_ID), any())
        verifyPackageSuspendedBySystemNotCalled()

        // 4. Simulate user unlocked lifecycle
        simulateUserUnlocked(USER_ID)
        awaitServiceThreadIdle()

        // 5. Verify that user unlocked suspends the package and removes the app usage limit
        verifyPackageSuspendedBySystem(suspended = true)
        verify(mockUsageStatsManagerInternal)
            .removeAppUsageLimit(
                eq(USER_ID),
                eq(PACKAGE_NAME),
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
            )
        // 6. Verify that re-applying policies during user unlock does not trigger redundant UI
        // notifications
        verifyNoNotificationPosted()
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun onUsageThresholdReached_unknownPackageOrUser_noOp() {
        // 1. Enable supervision & set up policy for USER_ID and PACKAGE_NAME.
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val timeLimitPolicy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(Duration.ofHours(1))
                .build()
        setAndVerifyPackagePolicy(
            timeLimitPolicy,
            expectedSuspended = false,
            expectedHidden = false,
        )

        // 2. Capture the listener
        val listener = captureAppUsageLimitListener()

        clearInvocations(mockPackageManagerInternal)

        // 3. Trigger callback with an unknown package name
        listener.onUsageThresholdReached(USER_ID, "com.unknown.app", 0L, 0L)
        awaitServiceThreadIdle()
        verifyPackageSuspendedBySystemNotCalled()

        // 4. Trigger callback with an unsupervised/unknown user ID
        listener.onUsageThresholdReached(USER_ID_SECONDARY, PACKAGE_NAME, 0L, 0L)
        awaitServiceThreadIdle()
        verifyPackageSuspendedBySystemNotCalled()
    }

    private fun setUserRestriction() {
        service.setUserRestrictionForUser(
            USER_ID,
            UserManager.DISALLOW_ADD_USER,
            /* enabled= */ false,
        )

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_ADD_USER),
                eq(false),
                eq(USER_ID),
            )
    }

    /**
     * Awaits for the service thread to become idle, ensuring all pending tasks are completed.
     *
     * This method uses `runWithScissors` with a timeout to wait for the service thread's handler to
     * process all queued tasks. It asserts that the operation completes successfully within the
     * timeout.
     *
     * @see android.os.Handler.runWithScissors
     */
    private fun awaitServiceThreadIdle() {
        val timeout = 1.seconds.inWholeMilliseconds
        val success = serviceThreadRule.serviceThread.threadHandler.runWithScissors({}, timeout)
        assertWithMessage("Waiting on the service thread timed out").that(success).isTrue()
    }

    private fun registerSupervisionListenerForUser(
        userId: Int
    ): Pair<ISupervisionListener, IBinder> {
        val listener = mock<ISupervisionListener>()
        val binder = mock<IBinder>()

        whenever(listener.asBinder()).thenReturn(binder)

        assertThat(service.mSupervisionListeners).doesNotContainKey(binder)

        service.registerSupervisionListener(userId, listener)
        assertThat(service.mSupervisionListeners).containsKey(binder)

        return Pair(listener, binder)
    }

    private fun unregisterSupervisionListener(listener: ISupervisionListener, binder: IBinder) {
        service.unregisterSupervisionListener(listener)
        assertThat(service.mSupervisionListeners).doesNotContainKey(binder)
    }

    /**
     * Sets the supervision enabled state for a specific user and verifies that the listeners are
     * notified.
     */
    private fun setSupervisionEnabledForUser(
        userId: Int,
        enabled: Boolean,
        listeners: SupervisionListenerMap = emptyMap(),
    ) {
        service.setSupervisionEnabledForUser(userId, enabled)
        assertThat(service.isSupervisionEnabledForUser(userId)).isEqualTo(enabled)

        awaitServiceThreadIdle()

        if (!enabled) {
            assertThat(service.getUserDataLocked(userId).policies).isEmpty()
        }
        verifySupervisionListeners(userId, enabled, listeners)
    }

    /**
     * Using `mInternal`, sets the supervision enabled state for a specific user and verifies that
     * the listeners are notified.
     */
    private fun setSupervisionEnabledForUserInternal(
        userId: Int,
        enabled: Boolean,
        listeners: SupervisionListenerMap = emptyMap(),
    ) {
        service.mInternal.setSupervisionEnabledForUser(userId, enabled)
        assertThat(service.isSupervisionEnabledForUser(userId)).isEqualTo(enabled)

        awaitServiceThreadIdle()

        if (!enabled) {
            assertThat(service.getUserDataLocked(userId).policies).isEmpty()
        }
        verifySupervisionListeners(userId, enabled, listeners)
    }

    private fun setSupervisionRecoveryInfo(
        @SupervisionRecoveryInfo.State state: Int,
        accountData: PersistableBundle? = null,
    ) {
        val recoveryInfo = SupervisionRecoveryInfo("email", "default", state, accountData)
        service.setSupervisionRecoveryInfo(recoveryInfo)
    }

    private fun verifySupervisionListeners(
        expectedUserId: Int,
        enabled: Boolean,
        listeners: SupervisionListenerMap,
    ) {
        val timeoutMillis = 10.seconds.inWholeMilliseconds
        listeners.forEach { userId, (listener, binder) ->
            when (userId) {
                expectedUserId,
                UserHandle.USER_ALL -> {
                    verify(listener, timeout(timeoutMillis))
                        .onSetSupervisionEnabled(eq(expectedUserId), eq(enabled))
                }
                else -> {
                    verify(listener, never()).onSetSupervisionEnabled(any(), any())
                }
            }
        }
    }

    private fun setAndVerifyPackagePolicy(
        policy: PackageUsagePolicy,
        expectedSuspended: Boolean,
        expectedHidden: Boolean,
        userId: Int = USER_ID,
    ): PackageUsagePolicy {
        service.setPolicy(userId, policy)
        awaitServiceThreadIdle()

        if (Flags.enableSupervisionPackageUsageApis()) {
            verifyPackageSuspendedBySystem(expectedSuspended, userId)
            if (
                expectedSuspended ||
                    (policy.type == PackageUsagePolicy.TYPE_ALLOWED ||
                        policy.type == PackageUsagePolicy.TYPE_BLOCKED)
            ) {
                verify(mockUsageStatsManagerInternal)
                    .removeAppUsageLimit(
                        eq(userId),
                        eq(policy.packageName),
                        eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                    )
            }
        } else {
            verifyPackageSuspendedBySystemNotCalled()
        }

        verify(mockDpmInternal)
            .setApplicationHiddenBySystem(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(policy.packageName),
                eq(userId),
                eq(expectedHidden),
            )
        val persistedPolicy = policy.toBuilder().setVersion(policy.version + 1).build()
        verifySupervisionAppServiceEvent(userId) {
            // Supervision apps are notified of the policy change.
            verify(it).onPolicyChanged(eq(persistedPolicy))
        }
        return persistedPolicy
    }

    private fun verifyPackageSuspendedBySystem(suspended: Boolean, userId: Int = USER_ID) {
        val captor = argumentCaptor<SuspendDialogInfo>()
        verify(mockPackageManagerInternal)
            .setPackagesSuspendedBySystemEntity(
                eq(userId),
                eq(arrayOf(PACKAGE_NAME)),
                eq(suspended),
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                captor.capture(),
            )

        if (suspended) {
            val dialogInfo = captor.firstValue
            assertThat(dialogInfo).isNotNull()
            assertThat(dialogInfo.title).isNotNull()
            assertThat(dialogInfo.dialogMessage).isNotNull()
            assertThat(dialogInfo.neutralButtonText).isNotNull()
        }
    }

    private fun captureAppUsageLimitListener(): UsageStatsManagerInternal.AppUsageLimitListener {
        val listenerCaptor = argumentCaptor<UsageStatsManagerInternal.AppUsageLimitListener>()
        verify(mockUsageStatsManagerInternal)
            .registerAppUsageLimitListener(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                listenerCaptor.capture(),
            )
        return listenerCaptor.firstValue
    }

    private fun verifyAppUsageLimitAdded(
        userId: Int,
        timeLimit: Duration,
        thresholds: LongArray =
            longArrayOf(
                SupervisionService.LIMIT_REACHED_MS,
                SupervisionService.WARNING_THRESHOLD_MS,
            ),
    ) {
        verify(mockUsageStatsManagerInternal)
            .addAppUsageLimit(
                eq(userId),
                eq(PACKAGE_NAME),
                eq(timeLimit.toMillis()),
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(thresholds),
            )
    }

    private fun verifyPackageSuspendedBySystemNotCalled() {
        verify(mockPackageManagerInternal, never())
            .setPackagesSuspendedBySystemEntity(any(), any(), any(), any(), any())
    }

    private fun verifyNoNotificationPosted() {
        verify(mockNotificationManager, never())
            .notifyAsUser(any(), any<Int>(), any<Notification>(), any())
    }

    private fun verifyApplicationHiddenNotification(
        packageName: String,
        hidden: Boolean,
        expectedIntent: Intent?,
    ) {
        val expectedTitle = context.getString(R.string.supervision_policy_update_title)
        val expectedText =
            if (hidden) {
                context.getString(R.string.supervision_blocked_app_content, "Test App")
            } else {
                context.getString(R.string.supervision_unblocked_app_content, "Test App")
            }
        verifySupervisionNotification(
            SupervisionNotificationHelper.NOTIFICATION_ID_POLICY_UPDATE,
            expectedTitle,
            expectedText,
            expectedIntent,
        )
    }

    private fun verifyApplicationTimeLimitSetNotification(timeLimit: Duration) {
        val expectedTitle = context.getString(R.string.supervision_policy_update_title)
        val mf = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
        val measures = mutableListOf<Measure>()
        if (timeLimit.toHours() > 0) {
            measures.add(Measure(timeLimit.toHours(), MeasureUnit.HOUR))
        }
        if (timeLimit.toMinutes() % 60 > 0 || measures.isEmpty()) {
            measures.add(Measure(timeLimit.toMinutes() % 60, MeasureUnit.MINUTE))
        }
        val expectedDuration = mf.formatMeasures(*measures.toTypedArray())
        val expectedText =
            context.getString(
                R.string.supervision_app_time_limit_set_content,
                expectedDuration,
                "Test App",
            )
        val expectedIntent =
            Intent(SupervisionNotificationHelper.ACTION_MANAGE_SUPERVISION_APP_LIMITS)
                .setPackage(SupervisionService.SETTINGS_PACKAGE_NAME)
        verifySupervisionNotification(
            SupervisionNotificationHelper.NOTIFICATION_ID_POLICY_UPDATE,
            expectedTitle,
            expectedText,
            expectedIntent,
        )
    }

    private fun verifyApplicationTimeLimitWarningNotification(remainingUsage: Duration) {
        val expectedTitle =
            context.getString(R.string.supervision_app_time_limit_warning_title, "Test App")
        val expectedMinutes = remainingUsage.toMinutes()
        val expectedText =
            context.getString(R.string.supervision_app_time_limit_warning_content, expectedMinutes)
        val expectedIntent =
            Intent(SupervisionNotificationHelper.ACTION_MANAGE_SUPERVISION_APP_LIMITS)
                .setPackage(SupervisionService.SETTINGS_PACKAGE_NAME)
        verifySupervisionNotification(
            SupervisionNotificationHelper.NOTIFICATION_ID_TIME_LIMIT_WARNING,
            expectedTitle,
            expectedText,
            expectedIntent,
        )
    }

    private fun verifySupervisionNotification(
        expectedNotificationId: Int,
        expectedTitle: String,
        expectedText: String,
        expectedIntent: Intent?,
    ) {
        val notificationCaptor = argumentCaptor<Notification>()
        verify(mockNotificationManager)
            .notifyAsUser(
                any(),
                eq(expectedNotificationId),
                notificationCaptor.capture(),
                eq(UserHandle.of(USER_ID)),
            )
        val notification = notificationCaptor.firstValue
        assertThat(notification.channelId)
            .isEqualTo(
                com.android.internal.notification.SystemNotificationChannels.PARENTAL_CONTROLS
            )
        assertThat(notification.extras.getString(Notification.EXTRA_TITLE)).isEqualTo(expectedTitle)
        assertThat(notification.extras.getString(Notification.EXTRA_TEXT)).isEqualTo(expectedText)
        assertThat(notification.extras.getString(Notification.EXTRA_SUBSTITUTE_APP_NAME))
            .isEqualTo(context.getString(R.string.notification_channel_parental_controls))

        if (expectedIntent == null) {
            assertThat(notification.contentIntent).isNull()
        } else {
            val expectedPendingIntent =
                PendingIntent.getActivityAsUser(
                    context,
                    0,
                    expectedIntent,
                    PendingIntent.FLAG_IMMUTABLE,
                    null,
                    UserHandle.of(USER_ID),
                )
            assertThat(notification.contentIntent).isEqualTo(expectedPendingIntent)
        }
    }

    private fun mockPackageLaunchIntent(
        packageName: String,
        launchIntent: Intent? = Intent("android.intent.action.MAIN").setPackage(packageName),
    ): Intent? {
        whenever(mockPackageManager.getLaunchIntentForPackage(packageName)).thenReturn(launchIntent)
        return launchIntent
    }

    private fun getSupervisionSettingsIntent(): Intent {
        return Intent(Settings.ACTION_SUPERVISION_SETTINGS).setPackage(SETTINGS_PACKAGE_NAME)
    }

    private fun simulatePackageAppeared(packageName: String, userId: Int) {
        val intent =
            Intent(Intent.ACTION_PACKAGE_ADDED).apply {
                data = Uri.fromParts("package", packageName, null)
                putExtra(Intent.EXTRA_USER_HANDLE, userId)
            }
        service.mPackageMonitor.onReceive(context, intent)
        awaitServiceThreadIdle()
    }

    private fun simulatePackageDisappeared(packageName: String, userId: Int) {
        val intent =
            Intent(Intent.ACTION_PACKAGE_REMOVED).apply {
                data = Uri.fromParts("package", packageName, null)
                putExtra(Intent.EXTRA_USER_HANDLE, userId)
            }
        service.mPackageMonitor.onReceive(context, intent)
        awaitServiceThreadIdle()
    }

    private fun mockApplicationInfo(packageName: String): ApplicationInfo {
        val appInfo = mock<ApplicationInfo>()
        whenever(
                mockPackageManager.getApplicationInfoAsUser(
                    eq(packageName),
                    any<Int>(),
                    any<UserHandle>(),
                )
            )
            .thenReturn(appInfo)
        whenever(appInfo.loadLabel(any<PackageManager>())).thenReturn("Test App")
        return appInfo
    }

    private fun setApplicationHiddenSetting(packageName: String, hidden: Boolean) {
        whenever(
                mockPackageManager.getApplicationHiddenSettingAsUser(
                    packageName,
                    UserHandle.of(USER_ID),
                )
            )
            .thenReturn(hidden)
    }

    private fun verifySupervisionAppServiceEvent(
        userId: Int,
        verifyListener: (ISupervisionListener) -> Unit,
    ) {
        val mockAppServiceFinder = mock<SupervisionAppServiceFinder>()
        val mockSupervisionListener = mock<ISupervisionListener>()
        val mockBinder = mock<IBinder>()
        // Associate the listener with the binder.
        whenever(mockSupervisionListener.asBinder()).thenReturn(mockBinder)
        // The finder returns the listener when asked for the interface.
        whenever(mockAppServiceFinder.asInterface(mockBinder)).thenReturn(mockSupervisionListener)
        val fakeComponentName = ComponentName(PACKAGE_NAME, "FooClass")
        val fakeServiceConnection =
            AppServiceConnection(
                /* context= */ context,
                /* userId= */ userId,
                /* constants= */ AppBindingConstants.initializeFromString(""),
                /* handler= */ serviceThreadRule.serviceThread.threadHandler,
                /* finder= */ mockAppServiceFinder,
                /* packageName= */ PACKAGE_NAME,
                /* componentName= */ fakeComponentName,
            )
        // Simulate the service connection being bound.
        fakeServiceConnection.bind()
        // Simulate the service connection callback, making the listener available.
        fakeServiceConnection
            .getServiceConnectionForTest()
            .onServiceConnected(fakeComponentName, mockBinder)

        // Verify the app binding service was called correctly.
        val consumerCaptor = argumentCaptor<Consumer<AppServiceConnection>>()
        verify(mockAppBindingService, atLeastOnce())
            .dispatchAppServiceEvent(
                eq(SupervisionAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
            )
        // Simulate the app binding service callback for all captured dispatches.
        consumerCaptor.allValues.forEach { it.accept(fakeServiceConnection) }

        // Verify the listener was called correctly.
        verifyListener(mockSupervisionListener)
    }

    private val systemSupervisionPackage: String
        get() = context.getResources().getString(R.string.config_systemSupervision)

    private val supervisionProfileOwnerComponent: ComponentName?
        get() =
            context
                .getResources()
                .getString(R.string.config_defaultSupervisionProfileOwnerComponent)
                .let(ComponentName::unflattenFromString)

    private fun captureRoleHoldersChangedListener(): OnRoleHoldersChangedListener {
        val listenerCaptor = argumentCaptor<OnRoleHoldersChangedListener>()
        verify(mockRoleManager)
            .addOnRoleHoldersChangedListenerAsUser(any(), listenerCaptor.capture(), any())
        return listenerCaptor.firstValue
    }

    private fun setRoleHoldersAsUser(roleName: String, user: UserHandle, packages: List<String>) {
        whenever(mockRoleManager.getRoleHoldersAsUser(roleName, user)).thenReturn(packages)
        roleHoldersChangedListener.onRoleHoldersChanged(roleName, user)
        awaitServiceThreadIdle()
    }

    private fun simulateUserStarting(userId: Int, preCreated: Boolean = false) {
        val userInfo = UserInfo(userId, "tempUser", 0)
        userInfo.preCreated = preCreated
        lifecycle.onUserStarting(TargetUser(userInfo))
    }

    private fun simulateUserUnlocked(userId: Int) {
        val userInfo = UserInfo(userId, "tempUser", 0)
        lifecycle.onUserUnlocked(TargetUser(userInfo))
    }

    private fun broadcastProfileOwnerChanged(userId: Int) {
        val intent = Intent(DevicePolicyManager.ACTION_PROFILE_OWNER_CHANGED)
        context.sendBroadcastAsUser(intent, UserHandle.of(userId))
    }

    private fun addDefaultAndTestUsersHsum() {
        whenever(mockUserManagerInternal.isHeadlessSystemUserMode()).thenReturn(true)
        val userInfos = userData.map { (userId, flags) ->
            UserInfo(userId, "user$userId", USER_ICON, flags, USER_TYPE)
        }
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>())).thenReturn(userInfos)
    }

    private fun addDefaultAndTestUsers() {
        whenever(mockUserManagerInternal.isHeadlessSystemUserMode()).thenReturn(false)
        val userInfos =
            mapOf(
                    USER_SYSTEM to (FLAG_SYSTEM or FLAG_MAIN or FLAG_FULL or FLAG_ADMIN),
                    MIN_SECONDARY_USER_ID to (FLAG_FULL or FLAG_FOR_TESTING),
                )
                .map { (userId, flags) ->
                    UserInfo(userId, "user$userId", USER_ICON, flags, USER_TYPE)
                }
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>())).thenReturn(userInfos)
    }

    private fun supervisionApprovalActivityResolveInfo(
        supervisionPackageName: String,
        label: String = "Generic label",
    ): ResolveInfo {
        val activityInfo =
            ActivityInfo().apply {
                packageName = supervisionPackageName
                applicationInfo = ApplicationInfo()
            }
        return ResolveInfo().apply {
            this.activityInfo = activityInfo
            nonLocalizedLabel = label
        }
    }

    private fun mockSupervisionApprovalActivity(packageName: String) {
        mockSupervisionApprovalActivities(
            packageName,
            listOf(supervisionApprovalActivityResolveInfo(packageName)),
        )
    }

    private fun mockSupervisionApprovalActivities(
        packageName: String,
        activities: List<ResolveInfo>,
    ) {
        whenever(
                mockPackageManager.queryIntentActivities(
                    argThat { intent: Intent ->
                        intent.action == SupervisionManager.ACTION_CONFIRM_SUPERVISION_APPROVAL &&
                            intent.`package` == packageName
                    },
                    any<Int>(),
                )
            )
            .thenReturn(activities)
    }

    private fun addDefaultAndFullUsers() {
        val userInfos =
            userData.map { (userId, flags) ->
                UserInfo(userId, "user$userId", USER_ICON, flags, USER_TYPE)
            } + UserInfo(USER_ID, "user$USER_ID", USER_ICON, FLAG_FULL, USER_TYPE)
        whenever(mockUserManagerInternal.getUsers(any<UserFilter>())).thenReturn(userInfos)
    }

    private fun putSecureSetting(name: String, value: Int) {
        Settings.Secure.putIntForUser(context.contentResolver, name, value, USER_ID)
    }

    private fun getSecureSetting(name: String): Int {
        return Settings.Secure.getIntForUser(context.contentResolver, name, USER_ID)
    }

    private fun dumpSupervisionService(): String {
        val stringWriter = StringWriter()
        val printWriter = PrintWriter(stringWriter)
        // Check dump permission.
        context.permissions[android.Manifest.permission.DUMP] = PERMISSION_GRANTED
        service.dump(FileDescriptor(), printWriter, null)
        printWriter.flush()
        return stringWriter.toString()
    }

    private fun triggerSystemServicesReady() {
        lifecycle.onBootPhase(SystemService.PHASE_SYSTEM_SERVICES_READY)
        awaitServiceThreadIdle()
    }

    private fun triggerBootCompleted() {
        lifecycle.onBootPhase(SystemService.PHASE_BOOT_COMPLETED)
        awaitServiceThreadIdle()
    }

    private fun getPolicyData(policy: Policy): PolicyData? {
        return service.getUserDataLocked(USER_ID).policies[policy.policyKey]
    }

    private fun loadSupervisionSettings(resId: Int, expectedVersion: Int): SupervisionSettings {
        val tempDir = Files.createTempDirectory("tempSupervisionFolder").toFile()
        val settingsFile = File(tempDir, "supervision_settings.xml")
        settingsFile.outputStream().use { fileOutputStream ->
            val dataOutputStream = DataOutputStream(fileOutputStream)
            val xmlIn = mResources.getXml(resId)
            val xmlOut = Xml.newBinarySerializer()

            xmlOut.setOutput(dataOutputStream, StandardCharsets.UTF_8.name())
            Xml.copy(xmlIn, xmlOut)
            xmlOut.flush()
        }

        val settings = SupervisionSettings.getInstance()
        settings.changeDirForTesting(tempDir)
        settings.loadUserData()
        assertThat(settings.version).isEqualTo(expectedVersion)
        return settings
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun startSupervisionSession_supervisionDisabled_throwsException() {
        setSupervisionEnabledForUserInternal(USER_ID, false)
        val token = mock<IBinder>()
        assertFailsWith<IllegalStateException> {
            service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun startSupervisionSession_liftsRestriction() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(false),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun stopAllSupervisionSessions_reappliesRestrictions() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_FACTORY_RESET, token)
        awaitServiceThreadIdle()

        clearInvocations(mockDpmInternal)

        service.stopAllSupervisionSessions(USER_ID)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(true),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_FACTORY_RESET),
                eq(true),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun startSupervisionSession_addUser_liftsGrantAdminAsWell() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_ADD_USER, token)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_ADD_USER),
                eq(false),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_GRANT_ADMIN),
                eq(false),
                eq(USER_ID),
            )

        clearInvocations(mockDpmInternal)

        service.stopAllSupervisionSessions(USER_ID)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_ADD_USER),
                eq(true),
                eq(USER_ID),
            )
        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_GRANT_ADMIN),
                eq(true),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun supervisionSession_screenOff_reappliesRestriction() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()
        val runnableCaptor = argumentCaptor<Runnable>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        awaitServiceThreadIdle()

        verify(spyServiceThreadHandler).postDelayed(runnableCaptor.capture(), eq(10 * 60 * 1000L))
        val capturedRunnable = runnableCaptor.firstValue
        assertThat(capturedRunnable).isNotNull()

        clearInvocations(mockDpmInternal)

        // Simulate screen off
        val intent = Intent(Intent.ACTION_SCREEN_OFF)
        context.sendBroadcastAsUser(intent, UserHandle.of(USER_ID))
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(true),
                eq(USER_ID),
            )
        verify(spyServiceThreadHandler).removeCallbacks(eq(capturedRunnable))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun supervisionSession_binderDied_reappliesRestriction() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()
        val runnableCaptor = argumentCaptor<Runnable>()
        val deathRecipientCaptor = argumentCaptor<IBinder.DeathRecipient>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        awaitServiceThreadIdle()

        verify(spyServiceThreadHandler).postDelayed(runnableCaptor.capture(), eq(10 * 60 * 1000L))
        val capturedRunnable = runnableCaptor.firstValue
        assertThat(capturedRunnable).isNotNull()
        verify(token).linkToDeath(deathRecipientCaptor.capture(), eq(0))

        clearInvocations(mockDpmInternal)

        // Simulate binder death
        deathRecipientCaptor.firstValue.binderDied()
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(true),
                eq(USER_ID),
            )
        verify(spyServiceThreadHandler).removeCallbacks(eq(capturedRunnable))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun supervisionSession_timeoutElapses_reappliesRestriction() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val token = mock<IBinder>()
        val runnableCaptor = argumentCaptor<Runnable>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, token)
        awaitServiceThreadIdle()

        verify(spyServiceThreadHandler).postDelayed(runnableCaptor.capture(), eq(10 * 60 * 1000L))
        val timeoutRunnable = runnableCaptor.firstValue
        assertThat(timeoutRunnable).isNotNull()

        clearInvocations(mockDpmInternal)

        serviceThreadRule.serviceThread.threadHandler.post(timeoutRunnable)
        awaitServiceThreadIdle()

        verify(mockDpmInternal)
            .setUserRestrictionForUser(
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_CONFIG_DATE_TIME),
                eq(true),
                eq(USER_ID),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SUPERVISION_SETTINGS_SESSION_UPDATES)
    fun disableSupervision_clearsSupervisionSessions() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val mockToken = mock<IBinder>()
        val runnableCaptor = argumentCaptor<Runnable>()

        service.startSupervisionSession(USER_ID, UserManager.DISALLOW_CONFIG_DATE_TIME, mockToken)
        awaitServiceThreadIdle()

        verify(spyServiceThreadHandler).postDelayed(runnableCaptor.capture(), eq(10 * 60 * 1000L))
        val capturedRunnable = runnableCaptor.firstValue
        assertThat(capturedRunnable).isNotNull()

        setSupervisionEnabledForUserInternal(USER_ID, false)
        awaitServiceThreadIdle()

        verify(mockToken).unlinkToDeath(any(), eq(0))
        verify(spyServiceThreadHandler).removeCallbacks(eq(capturedRunnable))
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun setPolicy_timeLimitLessThanWarningThreshold_registersLimitWithoutWarningThreshold() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val timeLimit = Duration.ofMinutes(2)
        val policy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(timeLimit)
                .build()

        setAndVerifyPackagePolicy(policy, expectedSuspended = false, expectedHidden = false)

        verifyAppUsageLimitAdded(
            USER_ID,
            timeLimit,
            longArrayOf(SupervisionService.LIMIT_REACHED_MS),
        )
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENABLE_SUPERVISION_MANAGER_POLICY_APIS,
        Flags.FLAG_ENABLE_SUPERVISION_PACKAGE_USAGE_APIS,
    )
    fun setPolicy_addAppUsageLimitThrowsException_doesNotCrash() {
        setSupervisionEnabledForUserInternal(USER_ID, true)
        val timeLimit = Duration.ofMinutes(2)
        val policy =
            PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)
                .setTimeLimit(timeLimit)
                .build()

        whenever(mockUsageStatsManagerInternal.addAppUsageLimit(any(), any(), any(), any(), any()))
            .thenThrow(IllegalArgumentException("Invalid threshold"))

        service.setPolicy(USER_ID, policy)
        awaitServiceThreadIdle()

        verify(mockUsageStatsManagerInternal)
            .addAppUsageLimit(
                eq(USER_ID),
                eq(PACKAGE_NAME),
                eq(timeLimit.toMillis()),
                eq(SupervisionManager.SUPERVISION_SYSTEM_ENTITY),
                eq(longArrayOf(SupervisionService.LIMIT_REACHED_MS)),
            )
    }

    private companion object {
        const val USER_ID = 0
        const val USER_ID_SECONDARY = 1
        const val APP_UID = USER_ID * UserHandle.PER_USER_RANGE
        const val SUPERVISING_USER_ID = 10
        const val USER_ICON = "user_icon"
        const val USER_TYPE = "fake_user_type"
        const val PACKAGE_NAME = "com.example.supervisionapp"
        const val ROLE_HOLDER_PACKAGE = "com.some.role.holder"
        const val HIDDEN_PACKAGE = "com.some.hidden.app"
        val PACKAGE_POLICY_BLOCKED
            get() =
                PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_BLOCKED).build()

        val PACKAGE_POLICY_ALLOWED
            get() =
                PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_ALLOWED).build()

        val PACKAGE_POLICY_TIME_LIMIT_BUILDER
            get() = PackageUsagePolicy.Builder(PACKAGE_NAME, PackageUsagePolicy.TYPE_TIME_LIMIT)

        val supervisionRoleHolders =
            mapOf(
                RoleManager.ROLE_SYSTEM_SUPERVISION to "com.example.supervisionapp1",
                RoleManager.ROLE_SUPERVISION to "com.example.supervisionapp2",
            )
        val userData: Map<Int, Int> =
            mapOf(
                USER_SYSTEM to FLAG_SYSTEM,
                MIN_SECONDARY_USER_ID to FLAG_MAIN,
                (MIN_SECONDARY_USER_ID + 1) to (FLAG_FULL or FLAG_FOR_TESTING),
            )
    }
}

typealias SupervisionListenerMap = Map<Int, Pair<ISupervisionListener, IBinder>>

private class TestInjector(context: Context, handler: Handler) :
    SupervisionService.Injector(context, handler) {
    private var callingUid = Process.SYSTEM_UID

    override fun getCallingUid(): Int {
        return callingUid
    }

    fun setCallingUid(callingUid: Int) {
        this.callingUid = callingUid
    }
}

/**
 * A context wrapper that allows broadcast intents to immediately invoke the receivers without
 * performing checks on the sending user.
 */
private class SupervisionContextWrapper(
    val context: Context,
    val keyguardManager: KeyguardManager,
    val pkgManager: PackageManager,
    val notificationManager: NotificationManager,
    val devicePolicyManager: DevicePolicyManager,
    val roleManager: RoleManager,
    val statsManager: StatsManager,
) : ContextWrapper(context) {
    val interceptors = mutableListOf<Pair<BroadcastReceiver, IntentFilter>>()
    val permissions = mutableMapOf<String, Int>()
    val mockContentResolver = MockContentResolver(context)

    init {
        FakeSettingsProvider.clearSettingsProvider()
        mockContentResolver.addProvider(Settings.AUTHORITY, FakeSettingsProvider())
    }

    override fun getContentResolver(): android.content.ContentResolver {
        return mockContentResolver
    }

    override fun getSystemService(name: String): Any? {
        var ret =
            when (name) {
                Context.KEYGUARD_SERVICE -> keyguardManager
                Context.NOTIFICATION_SERVICE -> notificationManager
                Context.DEVICE_POLICY_SERVICE -> devicePolicyManager
                Context.ROLE_SERVICE -> roleManager
                Context.STATS_MANAGER -> statsManager
                else -> super.getSystemService(name)
            }
        return ret
    }

    override fun createContextAsUser(userHandle: UserHandle, flags: Int): Context {
        return this
    }

    override fun getPackageManager() = pkgManager

    override fun createAttributionContext(attributionTag: String?) = this

    override fun registerReceiverForAllUsers(
        receiver: BroadcastReceiver?,
        filter: IntentFilter,
        broadcastPermission: String?,
        scheduler: Handler?,
    ): Intent? {
        if (receiver != null) {
            interceptors.add(Pair(receiver, filter))
        }
        return null
    }

    override fun registerReceiver(
        receiver: BroadcastReceiver?,
        filter: IntentFilter,
        broadcastPermission: String?,
        scheduler: Handler?,
    ): Intent? {
        if (receiver != null) {
            interceptors.add(Pair(receiver, filter))
        }
        return null
    }

    override fun unregisterReceiver(receiver: BroadcastReceiver?) {
        if (receiver != null) {
            interceptors.removeIf { it.first == receiver }
        }
    }

    override fun sendBroadcastAsUser(intent: Intent, user: UserHandle) {
        val pendingResult =
            BroadcastReceiver.PendingResult(
                Activity.RESULT_OK,
                /* resultData= */ "",
                /* resultExtras= */ null,
                /* type= */ 0,
                /* ordered= */ true,
                /* sticky= */ false,
                /* token= */ null,
                user.identifier,
                /* flags= */ 0,
            )
        for ((receiver, filter) in interceptors) {
            if (filter.match(contentResolver, intent, false, "") > 0) {
                receiver.setPendingResult(pendingResult)
                receiver.onReceive(context, intent)
            }
        }
    }

    override fun checkCallingOrSelfPermission(permission: String): Int {
        return permissions[permission] ?: super.checkCallingOrSelfPermission(permission)
    }
}
