/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.pm

import android.app.AppLockInternal
import android.app.StatsManager
import android.app.admin.DevicePolicyManagerInternal
import android.app.supervision.SupervisionManagerInternal
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.PackageManagerInternal
import android.content.pm.ResolveInfo
import android.content.pm.Signature
import android.content.pm.SigningDetails
import android.content.pm.UserInfo
import android.os.Binder
import android.os.Process
import android.os.UserHandle
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.security.Flags
import android.util.ArrayMap
import android.util.ArraySet
import android.util.StatsEvent
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity
import com.android.internal.pm.parsing.pkg.AndroidPackageInternal
import com.android.internal.pm.pkg.component.ParsedActivity
import com.android.internal.pm.pkg.component.ParsedActivityImpl
import com.android.internal.pm.pkg.component.ParsedIntentInfoImpl
import com.android.internal.util.FrameworkStatsLog
import com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_DEVICE_CREDENTIAL_CHANGED as REASON_CREDENTIAL_CHANGED
import com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_LOCKED_APP_REINSTALLED as REASON_LOCKED_APP_REINSTALLED
import com.android.internal.util.FrameworkStatsLog.APP_LOCK_ENABLED_STATE_CHANGED__CHANGE_REASON__CHANGE_REASON_USER_SETTINGS as REASON_USER_SETTINGS
import com.android.server.LocalServices
import com.android.server.extendedtestutils.wheneverStatic
import com.android.server.pm.pkg.PackageStateInternal
import com.android.server.pm.pkg.PackageUserStateInternal
import com.android.server.testutils.mock
import com.android.server.testutils.nullable
import com.android.server.testutils.whenever
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import com.google.testing.junit.testparameterinjector.TestParameterValuesProvider
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

/**
 * Build/Install/Run:
 * atest FrameworksMockingServicesTests:com.android.server.pm.AppLockPackageHelperTest
 */
@RunWith(TestParameterInjector::class)
class AppLockPackageHelperTest : PackageHelperTestBase() {
    @get:Rule val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()
    private lateinit var appLockPackageHelper: AppLockPackageHelper
    private val testInjector = TestInjector()
    private val testLauncherIntentFilter =
        IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
    private val testLauncherIntentFilters: Array<IntentFilter> = arrayOf(testLauncherIntentFilter)
    private val activities =
        listOf<ParsedActivity>(createActivity(TEST_PACKAGE_NAME, testLauncherIntentFilters))
    private val mockSnapshot: Computer = mock()
    private val mockPackageStateInternal1: PackageStateInternal = mock()
    private val mockPackageStateInternal2: PackageStateInternal = mock()
    private val packageStates = ArrayMap<String, PackageStateInternal>()
    private val mockPackageUserStateInternal1: PackageUserStateInternal = mock()
    private val mockPackageUserStateInternal2: PackageUserStateInternal = mock()
    private val mockAndroidPackage: AndroidPackageInternal = mock()
    private val mockAndroidPackage2: AndroidPackageInternal = mock()
    private val mockStatsManager: StatsManager = mock()

    val userInfo: UserInfo = mock()
    val smInternal: SupervisionManagerInternal = mock()
    val dpmInternal: DevicePolicyManagerInternal = mock()
    val mockContext: Context = mock()
    val appLockInternal: AppLockInternal = mock()
    val mockPackageManagerInternal: PackageManagerInternal = mock()

    @Before
    @Throws(Exception::class)
    override fun setup() {
        super.setup()
        AppLockPackageHelper.resetAppLockInternalForTesting()

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation
            .adoptShellPermissionIdentity("android.permission.GET_INTENT_SENDER_INTENT")

        appLockPackageHelper =
            AppLockPackageHelper(mockContext, pms, broadcastHelper, testInjector)
        whenever(appLockInternal.isAppLockSupportedForDevice()).thenReturn(true)

        whenever(mockContext.getSystemService(StatsManager::class.java))
            .thenReturn(mockStatsManager)
        // Test package name is required to prevent SecurityException in
        // PendingIntent.getActivityAsUser due to mockContext returning null for getPackageName(),
        // and to match the test process UID so that ActivityManagerService allows it.
        whenever(mockContext.packageName).thenReturn(instrumentation.context.packageName)

        whenever(mockSnapshot.getPackageStateInternal(eq(EXEMPT_PACKAGE_NAME)))
            .thenReturn(mockPackageStateInternal1)
        whenever(mockSnapshot.getPackageStateInternal(eq(TEST_PACKAGE_NAME)))
            .thenReturn(mockPackageStateInternal1)
        whenever(mockSnapshot.getPackageStateInternal(eq(TEST_PACKAGE_NAME_2)))
            .thenReturn(mockPackageStateInternal2)
        packageStates.put(TEST_PACKAGE_NAME, mockPackageStateInternal1)
        packageStates.put(TEST_PACKAGE_NAME_2, mockPackageStateInternal2)
        whenever(mockSnapshot.packageStates).thenReturn(packageStates)
        whenever(mockPackageStateInternal1.getUserStateOrDefault(
            eq(TEST_USER_ID_1))).thenReturn(mockPackageUserStateInternal1)
        whenever(mockPackageStateInternal2.getUserStateOrDefault(
            eq(TEST_USER_ID_1))).thenReturn(mockPackageUserStateInternal2)

        whenever(mockPackageStateInternal1.appId).thenReturn(TEST_APP_ID_1)
        whenever(mockPackageStateInternal2.appId).thenReturn(TEST_APP_ID_2)
        whenever(mockSnapshot.getPackageStateFiltered(any(), anyInt(), anyInt()))
            .thenReturn(mockPackageStateInternal1)
        whenever(mockPackageStateInternal1.pkg).thenReturn(mockAndroidPackage)
        whenever(mockPackageStateInternal2.pkg).thenReturn(mockAndroidPackage2)
        whenever(mockAndroidPackage.packageName).thenReturn(TEST_PACKAGE_NAME)
        whenever(mockAndroidPackage2.packageName).thenReturn(TEST_PACKAGE_NAME_2)
        whenever(mockAndroidPackage.activities).thenReturn(activities)
        whenever(rule.mocks().systemConfig.appLockExemptPackages).thenReturn(
            ArraySet<String>().apply { add(EXEMPT_PACKAGE_NAME) })
        whenever(userInfo.isFull).thenReturn(true)
        whenever(smInternal.isSupervisionEnabledForUser(anyInt())).thenReturn(false)
        whenever(rule.mocks().userManagerInternal.getUserInfo(TEST_USER_ID_1))
            .thenReturn(userInfo)
        whenever(dpmInternal.isUserOrganizationManaged(
            eq(TEST_USER_ID_1))).thenReturn(false)
        setDynamicHeadlessStatus(headless = false, fromSnapshot = true)
        setDynamicHeadlessStatus(headless = false, fromSnapshot = false)
        wheneverStatic { LocalServices.getService(UserManagerInternal::class.java) }
            .thenReturn(rule.mocks().userManagerInternal)
        wheneverStatic { LocalServices.getService(SupervisionManagerInternal::class.java) }
            .thenReturn(smInternal)
        wheneverStatic { LocalServices.getService(DevicePolicyManagerInternal::class.java) }
            .thenReturn(dpmInternal)
        whenever(appLockInternal.isAppLockSupportedForUser(anyInt())).thenReturn(true)
        wheneverStatic { LocalServices.getService(AppLockInternal::class.java) }
            .thenReturn(appLockInternal)
        wheneverStatic { LocalServices.getService(PackageManagerInternal::class.java) }
            .thenReturn(mockPackageManagerInternal)

        whenever(mockSnapshot.checkUidSignatures(anyInt(), anyInt())).thenAnswer { invocation ->
            val uid1 = invocation.arguments[0] as Int
            val uid2 = invocation.arguments[1] as Int
            if (uid2 == Process.SYSTEM_UID) {
                val appId1 = UserHandle.getAppId(uid1)
                if (appId1 == Process.SYSTEM_UID || uid1 == PLATFORM_SIGNED_APP_UID) {
                    PackageManager.SIGNATURE_MATCH
                } else {
                    PackageManager.SIGNATURE_NO_MATCH
                }
            } else {
                PackageManager.SIGNATURE_NO_MATCH
            }
        }
    }

    @After
    fun tearDown() {
        AppLockPackageHelper.resetAppLockInternalForTesting()
        // Flush handlers to execute pending background tasks synchronously. This prevents
        // background threads from calling mocked methods after the Mockito session is finished,
        // which can cause ConcurrentModificationException.
        testHandler.flush()
        rule.mocks().backgroundHandler.flush()
    }

    @Test
    fun getAppLockEnabledPackages_returnsAppLockEnabledPackages() {
        val enabledPackagesMap = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, "digest1".toByteArray())
            put(TEST_PACKAGE_NAME_2, "digest2".toByteArray())
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackagesMap
        )
        whenever(mockSnapshot.getPackageStateInternal(eq(TEST_PACKAGE_NAME))).thenReturn(
            mockPackageStateInternal1
        )
        whenever(mockPackageStateInternal1.pkg).thenReturn(mockAndroidPackage)
        whenever(mockPackageStateInternal2.pkg).thenReturn(mockAndroidPackage2)
        whenever(mockPackageStateInternal1.getUserStateOrDefault(eq(TEST_USER_ID_1))).thenReturn(
            mockPackageUserStateInternal1
        )
        whenever(mockPackageStateInternal2.getUserStateOrDefault(eq(TEST_USER_ID_1))).thenReturn(
            mockPackageUserStateInternal2
        )
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(
            true
        )
        whenever(mockPackageUserStateInternal2.isAppLockEnabled).thenReturn(
            true
        )

        assertThat(
            appLockPackageHelper.getAppLockEnabledPackages(
                mockSnapshot,
                TEST_USER_ID_1
            )
        ).containsExactly(TEST_PACKAGE_NAME, TEST_PACKAGE_NAME_2)
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_systemConfigExemptApp(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
    ) {
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                EXEMPT_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SYSTEM_UID,
                Binder.getCallingPid(),
            )
        ).isEqualTo(!newEnabledState)
        // Disk write occurs only if the current state was true, as exempt apps cannot have App Lock
        // enabled.
        if (currentEnabledState) {
            verifyDiskWriteAndPackageUpdate(stateToWrite = false, EXEMPT_PACKAGE_NAME)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_headlessApp(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
    ) {
        setDynamicHeadlessStatus(headless = true)
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SYSTEM_UID,
                        Binder.getCallingPid(),
            )
        ).isEqualTo(!newEnabledState)
        // Disk write occurs only if the current state was true, as headless apps cannot have App
        // Lock enabled.
        if (currentEnabledState) {
            verifyDiskWriteAndPackageUpdate(stateToWrite = false)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_noUser_false(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
    ) {
        whenever(rule.mocks().userManagerInternal.getUserInfo(TEST_USER_ID_1))
            .thenReturn(null)
        whenever(appLockInternal.isAppLockSupportedForUser(eq(TEST_USER_ID_1))).thenReturn(false)
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SYSTEM_UID,
                Binder.getCallingPid(),
            )
        ).isEqualTo(!newEnabledState)
        // Disk write occurs only if the current state was true, as profile users cannot have App
        // Lock enabled.
        if (currentEnabledState) {
            verifyDiskWriteAndPackageUpdate(stateToWrite = false)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_appLockNotSupportedForUser(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
    ) {
        whenever(appLockInternal.isAppLockSupportedForUser(eq(TEST_USER_ID_1)))
            .thenReturn(false)

        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SYSTEM_UID,
                Binder.getCallingPid(),
            )
        ).isEqualTo(!newEnabledState)
        if (currentEnabledState) {
            verifyDiskWriteAndPackageUpdate(stateToWrite = false)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_deviceNotSecure_false(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
    ) {
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = false,
            currentEnabledState
        )

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SYSTEM_UID,
                Binder.getCallingPid(),
            )
        ).isEqualTo(!newEnabledState)
        // Disk write occurs only if the current state was true, as App Lock is not supported on
        // insecure devices.
        if (currentEnabledState) {
            verifyDiskWriteAndPackageUpdate(stateToWrite = false)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    // @RequiresFlagsEnabled must be used instead of @EnableFlags here because TEST_LOCK_APPS,
    // which is gated by the flag, is a signature permission, and thus cannot be granted at runtime.
    // @RequiresFlagsEnabled therefore ensures this only runs on devices with the flag enabled.
    @Test
    @Throws(Exception::class)
    @RequiresFlagsEnabled(Flags.FLAG_APP_LOCK_APIS)
    fun setPackageAppLockEnabled_unauthorizedUidWithTestPermission_noSecurityException_success() {
        val currentEnabledState = false
        val newEnabledState = true
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        runWithShellPermissionIdentity {
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                Process.SHELL_UID,
                Binder.getCallingPid(),
            )
        }
        verifyDiskWriteAndPackageUpdate(newEnabledState)

        val packageUid = UserHandle.getUid(TEST_USER_ID_1, TEST_APP_ID_1)
        verify(testInjector.mockFrameworkStatsLogger).logEnabledStateChanged(
            eq(packageUid),
            eq(true),
            eq(REASON_USER_SETTINGS)
        )
    }

    @Test
    @Throws(Exception::class)
    fun setPackageAppLockEnabled_unauthorizedUidNoPermission_throwsSecurityException_noDiskWrite(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
        @TestParameter(valuesProvider = UnauthorizedUidProvider::class) callingUid: Int,
    ) {
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )
        // Stub mockContext to throw SecurityException for unauthorized UIDs, since a mock
        // context does not naturally enforce permissions.
        doThrow(SecurityException("Permission Denial"))
            .`when`(mockContext).enforcePermission(
                eq(android.Manifest.permission.TEST_LOCK_APPS),
                anyInt(),
                eq(callingUid),
                any()
            )

        assertFailsWith<SecurityException> {
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                callingUid,
                Binder.getCallingPid(),
            )
        }
        verifyNoWriteOrPackageUpdate()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_APP_LOCK_APIS)
    fun setPackageAppLockEnabled_callerWithPermission_packageNotVisible_returnsFalse() {
        val callingUid = Process.SHELL_UID
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState = false
        )

        // Mock package not visible to the shell caller
        whenever(mockSnapshot.getPackageStateFiltered(
            eq(TEST_PACKAGE_NAME),
            eq(callingUid),
            eq(TEST_USER_ID_1)
        )).thenReturn(null)

        // Run with shell permissions so the TEST_LOCK_APPS permission check passes
        runWithShellPermissionIdentity {
            assertThat(
                appLockPackageHelper.setPackageAppLockEnabled(
                    this::mockSnapshot,
                    TEST_PACKAGE_NAME,
                    TEST_USER_ID_1,
                    true,
                    callingUid,
                    Binder.getCallingPid(),
                )
            ).isFalse()
        }

        // Verify that no disk write or package update was attempted
        verifyNoWriteOrPackageUpdate()
    }

    @Test
    fun setPackageAppLockEnabled(
        @TestParameter currentEnabledState: Boolean,
        @TestParameter newEnabledState: Boolean,
        @TestParameter appLockSupportedForSecureDevice: Boolean,
        @TestParameter(valuesProvider = AuthorizedUidProvider::class) callingUid: Int,
    ) {
        val targetState = appLockSupportedForSecureDevice && newEnabledState
        val expectDiskWrite = currentEnabledState != targetState
        // The value gets successfully set to the desired state if the desired state is false, or if
        // the desired state is true for a supported, secure device
        val successfullySet = !newEnabledState || appLockSupportedForSecureDevice
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState
        )

        if (appLockSupportedForSecureDevice) {
            whenever(mockAndroidPackage.activities).thenReturn(activities)
        } else {
            whenever(mockAndroidPackage.activities)
                .thenReturn(mutableListOf<ParsedActivity?>())
            setDynamicHeadlessStatus(headless = true)
        }

        assertThat(
            appLockPackageHelper.setPackageAppLockEnabled(
                this::mockSnapshot,
                TEST_PACKAGE_NAME,
                TEST_USER_ID_1,
                newEnabledState,
                callingUid,
                Binder.getCallingPid(),
            )
        ).isEqualTo(successfullySet)
        if (expectDiskWrite) {
            verifyDiskWriteAndPackageUpdate(targetState)
        } else {
            verifyNoWriteOrPackageUpdate()
        }
    }

    @Test
    @Throws(Exception::class)
    fun isPackageAppLockEnabled_appLockIsEnabled_true(
        @TestParameter(valuesProvider = AuthorizedUidProvider::class) callingUid: Int,
    ) {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)

        assertThat(
            appLockPackageHelper.isPackageAppLockEnabled(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, callingUid
            )
        ).isTrue()
    }

    @Test
    @Throws(Exception::class)
    fun isPackageAppLockEnabled_platformSignedAppUid_true() {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)

        assertThat(
            appLockPackageHelper.isPackageAppLockEnabled(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, PLATFORM_SIGNED_APP_UID
            )
        ).isTrue()
    }

    @Test
    @Throws(Exception::class)
    fun isPackageAppLockEnabled_notSystemOrRootUid_throwsException(
        @TestParameter(valuesProvider = UnauthorizedUidProvider::class) callingUid: Int,
    ) {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)

        assertFailsWith<SecurityException> {
            appLockPackageHelper.isPackageAppLockEnabled(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, callingUid
            )
        }
    }

    @Test
    @Throws(Exception::class)
    fun isPackageAppLockEnabled_appLockIsDisabled_false(
        @TestParameter(valuesProvider = AuthorizedUidProvider::class) callingUid: Int,
    ) {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(false)

        assertThat(
            appLockPackageHelper.isPackageAppLockEnabled(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, callingUid

            )
        ).isFalse()
    }

    @Test
    @Throws(Exception::class)
    fun getEnableAppLockIntentForPackage_appLockIsNotSupported_nullIntent() {
        setDynamicHeadlessStatus(headless = true)

        assertThat(
            appLockPackageHelper.getEnableAppLockIntentForPackage(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, /* enabled= */ true
            )
        ).isNull()
    }

    @Test
    @Throws(Exception::class)
    fun getEnableAppLockIntentForPackage_appLockAlreadySetToTargetState_nullIntent() {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(false)

        assertThat(
            appLockPackageHelper.getEnableAppLockIntentForPackage(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, /* enabled= */ false,
            )
        ).isNull()
    }

    @Test
    @Throws(Exception::class)
    fun getEnableAppLockIntentForPackage_pendingIntent(@TestParameter newEnabledState: Boolean) {
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(!newEnabledState)
        testInjector.setDeviceSecure(true)

        val intent = assertNotNull(
            appLockPackageHelper.getEnableAppLockIntentForPackage(
                mockSnapshot, TEST_PACKAGE_NAME, TEST_USER_ID_1, newEnabledState
            ), "Pending intent was expected to not be null"
        ).intent

        assertThat(intent.action).isEqualTo(PackageManager.ACTION_SET_APP_LOCK)
        assertThat(intent.hasExtra(PackageManager.EXTRA_APP_LOCK_NEW_STATE)).isTrue()
        assertThat(
            intent.getBooleanExtra(
                PackageManager.EXTRA_APP_LOCK_NEW_STATE,
                false
            )
        ).isEqualTo(newEnabledState)
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(TEST_PACKAGE_NAME)
    }

    private fun verifyDiskWriteAndPackageUpdate(
        stateToWrite: Boolean,
        packageName: String = TEST_PACKAGE_NAME
    ) {
        verify(pms).commitPackageStateMutation(any(), any())
        verify(pms).scheduleWritePackageRestrictions(eq(TEST_USER_ID_1))
        verify(broadcastHelper).sendPackageAppLockStateChangedForUser(
            eq(packageName),
            eq(TEST_USER_ID_1),
            eq(stateToWrite)
        )
    }

    private fun verifyNoWriteOrPackageUpdate() {
        verify(pms, never()).commitPackageStateMutation(any(), any())
        verify(pms, never()).scheduleWritePackageRestrictions(anyInt())
        verify(broadcastHelper, never()).sendPackageAppLockStateChangedForUser(
            any(),
            anyInt(),
            anyBoolean()
        )
    }

    @Test
    fun isAppLockSupported_true() {
        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                TEST_PACKAGE_NAME, TEST_USER_ID_1, activities, mockSnapshot
            )
        ).isTrue()

        val intentCaptor = ArgumentCaptor.forClass(Intent::class.java)
        verify(mockSnapshot).queryIntentActivitiesInternal(
            intentCaptor.capture(),
            isNull(), // matchIntent.getType() is null
            anyLong(),
            anyInt(),
            eq(TEST_USER_ID_1)
        )

        val intent = intentCaptor.value
        assertThat(intent.action).isEqualTo(Intent.ACTION_MAIN)
        assertThat(intent.hasCategory(Intent.CATEGORY_LAUNCHER)).isTrue()
        assertThat(intent.`package`).isEqualTo(TEST_PACKAGE_NAME)
    }

    @Test
    fun isAppLockSupported_appLockNotSupportedForDevice_false() {
        whenever(appLockInternal.isAppLockSupportedForDevice()).thenReturn(false)

        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                TEST_PACKAGE_NAME, TEST_USER_ID_1, activities, mockSnapshot
            )
        ).isFalse()
    }

    @Test
    fun isAppLockSupported_appLockExempt_false() {
        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                EXEMPT_PACKAGE_NAME, TEST_USER_ID_1, activities, mockSnapshot
            )
        ).isFalse()
    }

    @Test
    fun isAppLockSupported_snapshotAndPackageManagerInternalIsNull_true() {
        try {
            wheneverStatic { LocalServices.getService(PackageManagerInternal::class.java) }
                .thenReturn(null)
            assertThat(
                AppLockPackageHelper.isAppLockSupported(
                    TEST_PACKAGE_NAME,
                    TEST_USER_ID_1,
                    activities, // Non-empty launcher activities
                    /* snapshot= */ null,
                )
            ).isTrue()
        } finally {
            wheneverStatic { LocalServices.getService(PackageManagerInternal::class.java) }
                .thenReturn(mockPackageManagerInternal)
        }
    }

    @Test
    fun isAppLockSupported_staticHeadlessAppSnapshotAndPackageManagerInternalIsNull_false() {
        try {
            wheneverStatic { LocalServices.getService(PackageManagerInternal::class.java) }
                .thenReturn(null)
            assertThat(
                AppLockPackageHelper.isAppLockSupported(
                    TEST_PACKAGE_NAME,
                    TEST_USER_ID_1,
                    ArrayList<ParsedActivity?>(),
                    /* snapshot= */ null,
                )
            ).isFalse()
        } finally {
            wheneverStatic { LocalServices.getService(PackageManagerInternal::class.java) }
                .thenReturn(mockPackageManagerInternal)
        }
    }

    @Test
    fun isAppLockSupported_appLockNotSupportedForUser_false() {
        whenever(appLockInternal.isAppLockSupportedForUser(eq(TEST_USER_ID_1)))
            .thenReturn(false)

        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                TEST_PACKAGE_NAME, TEST_USER_ID_1, ArrayList<ParsedActivity?>(), mockSnapshot
            )
        ).isFalse()
    }

    @Test
    fun isAppLockSupported_dynamicHeadlessApp_nullSnapshot_false() {
        // 1. Setup the mock (using any() here is fine for the stub)
        setDynamicHeadlessStatus(headless = true, fromSnapshot = false)

        // 2. Call the method under test
        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                TEST_PACKAGE_NAME, TEST_USER_ID_1, activities, /* snapshot= */ null,
            )
        ).isFalse()
    }

    @Test
    fun isAppLockSupported_dynamicHeadlessApp_false() {
        // 1. Setup the mock (using any() here is fine for the stub)
        setDynamicHeadlessStatus(headless = true)

        // 2. Call the method under test
        assertThat(
            AppLockPackageHelper.isAppLockSupported(
                TEST_PACKAGE_NAME, TEST_USER_ID_1, activities, mockSnapshot
            )
        ).isFalse()
    }

    @Test
    fun onPackageRemoved_multipleUsers_removesOnlyForLockedUsers() {
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(TEST_USER_ID_1, ArrayMap())
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(TEST_USER_ID_2, ArrayMap())

        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)
        val mockUser2State: PackageUserStateInternal = mock()
        whenever(mockPackageStateInternal1.getUserStateOrDefault(eq(TEST_USER_ID_2))).thenReturn(
            mockUser2State
        )
        whenever(mockPackageStateInternal1.getUserStateOrDefault(eq(TEST_USER_ID_1))).thenReturn(
            mockPackageUserStateInternal1
        )
        whenever(mockUser2State.isAppLockEnabled).thenReturn(false)
        whenever(mockPackageStateInternal1.packageName).thenReturn(TEST_PACKAGE_NAME)
        whenever(mockSnapshot.getPackageStateInternal(eq(TEST_PACKAGE_NAME))).thenReturn(
            mockPackageStateInternal1
        )

        val signingDetails1: SigningDetails = mock()
        val signature1: Signature = mock()
        whenever(mockPackageStateInternal1.signingDetails).thenReturn(signingDetails1)
        whenever(signingDetails1.signatures).thenReturn(arrayOf(signature1))
        whenever(signature1.toByteArray()).thenReturn("cert-data1".toByteArray())

        appLockPackageHelper.onPackageRemoved(
            TEST_PACKAGE_NAME,
            intArrayOf(TEST_USER_ID_1, TEST_USER_ID_2)
        )

        val cachedPackages1 =
            appLockPackageHelper.uninstalledPackagesWithAppLockEnabled.get(TEST_USER_ID_1)
        assertThat(cachedPackages1).isNotNull()
        assertThat(cachedPackages1!!.keys).containsExactly(TEST_PACKAGE_NAME)

        val cachedPackages2 =
            appLockPackageHelper.uninstalledPackagesWithAppLockEnabled.get(TEST_USER_ID_2)
        assertThat(cachedPackages2).isNotNull()
        assertThat(cachedPackages2!!.keys).isEmpty()
    }

    @Test
    fun reportLockCredentialChanged_deviceSecure_doesNothing() {
        setupTestForSetPackageAppLockEnabled(
            deviceSecure = true,
            currentEnabledState = true,
        )

        appLockPackageHelper.reportLockCredentialChanged(mockSnapshot, TEST_USER_ID_1)

        verifyNoWriteOrPackageUpdate()
    }

    @Test
    fun reportLockCredentialChanged_deviceNotSecure_appLockDisabledForUser() {
        val enabledPackagesMap = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, "digest1".toByteArray())
            put(TEST_PACKAGE_NAME_2, "digest2".toByteArray())
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackagesMap
        )
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)
        whenever(mockPackageUserStateInternal2.isAppLockEnabled).thenReturn(true)
        whenever(mockPackageStateInternal1.packageName).thenReturn(TEST_PACKAGE_NAME)
        whenever(mockPackageStateInternal2.packageName).thenReturn(TEST_PACKAGE_NAME_2)

        val signingDetails1: SigningDetails = mock()
        val signature1: Signature = mock()
        whenever(mockPackageStateInternal1.signingDetails).thenReturn(signingDetails1)
        whenever(signingDetails1.signatures).thenReturn(arrayOf(signature1))
        whenever(signature1.toByteArray()).thenReturn("cert-data1".toByteArray())

        val signingDetails2: SigningDetails = mock()
        val signature2: Signature = mock()
        whenever(mockPackageStateInternal2.signingDetails).thenReturn(signingDetails2)
        whenever(signingDetails2.signatures).thenReturn(arrayOf(signature2))
        whenever(signature2.toByteArray()).thenReturn("cert-data2".toByteArray())

        testInjector.setDeviceSecure(false)
        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(true)
        whenever(mockPackageUserStateInternal2.isAppLockEnabled).thenReturn(true)

        appLockPackageHelper.reportLockCredentialChanged(mockSnapshot, TEST_USER_ID_1)

        verify(pms).commitPackageStateMutation(any(), any())
        verify(pms).scheduleWritePackageRestrictions(eq(TEST_USER_ID_1))
        verify(broadcastHelper).sendPackageAppLockStateChangedForUser(
            eq(TEST_PACKAGE_NAME),
            eq(TEST_USER_ID_1),
            eq(false)
        )
        verify(broadcastHelper).sendPackageAppLockStateChangedForUser(
            eq(TEST_PACKAGE_NAME_2),
            eq(TEST_USER_ID_1),
            eq(false)
        )

        val packageUid1 = UserHandle.getUid(TEST_USER_ID_1, TEST_APP_ID_1)
        val packageUid2 = UserHandle.getUid(TEST_USER_ID_1, TEST_APP_ID_2)
        verify(testInjector.mockFrameworkStatsLogger).logEnabledStateChanged(
            eq(packageUid1),
            eq(false),
            eq(REASON_CREDENTIAL_CHANGED)
        )
        verify(testInjector.mockFrameworkStatsLogger).logEnabledStateChanged(
            eq(packageUid2),
            eq(false),
            eq(REASON_CREDENTIAL_CHANGED)
        )
    }

    @Test
    fun onPackageAdded_signaturesMatch_appLockRestored() {
        val certDigest = "test_digest".toByteArray()
        val enabledPackages = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, certDigest)
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackages
        )
        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(
            mockSnapshot.hasSigningCertificate(
                eq(TEST_PACKAGE_NAME),
                eq(certDigest),
                eq(PackageManager.CERT_INPUT_SHA256)
            )
        ).thenReturn(true)
        // Simulate reinstall where app lock is not yet restored
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(false)
        whenever(mockPackageStateInternal1.packageName).thenReturn(TEST_PACKAGE_NAME)
        val signingDetails: SigningDetails = mock()
        val signature: Signature = mock()
        whenever(mockPackageStateInternal1.signingDetails).thenReturn(signingDetails)
        whenever(signingDetails.signatures).thenReturn(arrayOf(signature))
        whenever(signature.toByteArray()).thenReturn("cert-data".toByteArray())
        testInjector.setDeviceSecure(true) // Device is secure

        appLockPackageHelper.onPackageAdded(TEST_PACKAGE_NAME, intArrayOf(TEST_USER_ID_1))

        verifyDiskWriteAndPackageUpdate(stateToWrite = true)

        val packageUid = UserHandle.getUid(TEST_USER_ID_1, TEST_APP_ID_1)
        verify(testInjector.mockFrameworkStatsLogger).logEnabledStateChanged(
            eq(packageUid),
            eq(true),
            eq(REASON_LOCKED_APP_REINSTALLED)
        )
    }

    @Test
    fun onPackageAdded_signaturesMatch_deviceInsecure_skipsRestoreButEvicts() {
        val certDigest = "test_digest".toByteArray()
        val enabledPackages = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, certDigest)
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackages
        )
        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(
            mockSnapshot.hasSigningCertificate(
                eq(TEST_PACKAGE_NAME),
                eq(certDigest),
                eq(PackageManager.CERT_INPUT_SHA256)
            )
        ).thenReturn(true)
        // Simulate reinstall where app lock is not yet restored
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(false)
        whenever(mockPackageStateInternal1.packageName).thenReturn(TEST_PACKAGE_NAME)
        val signingDetails: SigningDetails = mock()
        val signature: Signature = mock()
        whenever(mockPackageStateInternal1.signingDetails).thenReturn(signingDetails)
        whenever(signingDetails.signatures).thenReturn(arrayOf(signature))
        whenever(signature.toByteArray()).thenReturn("cert-data".toByteArray())

        testInjector.setDeviceSecure(false) // Device is NOT secure

        appLockPackageHelper.onPackageAdded(TEST_PACKAGE_NAME, intArrayOf(TEST_USER_ID_1))

        verifyNoWriteOrPackageUpdate()
        val cachedPackages =
            appLockPackageHelper.uninstalledPackagesWithAppLockEnabled.get(TEST_USER_ID_1)
        assertThat(cachedPackages).isNotNull()
        assertThat(cachedPackages!!).doesNotContainKey(TEST_PACKAGE_NAME)
    }

    @Test
    fun onPackageAdded_signaturesMismatch_appLockNotRestored() {
        testInjector.setDeviceSecure(true)
        val certDigest = "test_digest".toByteArray()
        val enabledPackages = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, certDigest)
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackages
        )
        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(
            mockSnapshot.hasSigningCertificate(
                eq(TEST_PACKAGE_NAME),
                eq(certDigest),
                eq(PackageManager.CERT_INPUT_SHA256)
            )
        ).thenReturn(false)

        appLockPackageHelper.onPackageAdded(TEST_PACKAGE_NAME, intArrayOf(TEST_USER_ID_1))

        verifyNoWriteOrPackageUpdate()
        val cachedPackages =
            appLockPackageHelper.uninstalledPackagesWithAppLockEnabled.get(TEST_USER_ID_1)
        assertThat(cachedPackages).isNotNull()
        assertThat(cachedPackages!!).containsKey(TEST_PACKAGE_NAME)
    }

    @Test
    fun onPackageAdded_notPreviouslyLocked_doesNothing() {
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(TEST_USER_ID_1, ArrayMap())

        appLockPackageHelper.onPackageAdded(TEST_PACKAGE_NAME, intArrayOf(TEST_USER_ID_1))

        verifyNoWriteOrPackageUpdate()
    }

    @Test
    fun onPackageAdded_multipleUsers_restoresOnlyForLockedUsers() {
        // Setup
        val certDigest = "test_digest".toByteArray()
        val enabledPackagesUser1 = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, certDigest)
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackagesUser1
        )
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(TEST_USER_ID_2, ArrayMap())

        whenever(pms.snapshotComputer()).thenReturn(mockSnapshot)
        whenever(
            mockSnapshot.hasSigningCertificate(
                eq(TEST_PACKAGE_NAME),
                eq(certDigest),
                eq(PackageManager.CERT_INPUT_SHA256)
            )
        ).thenReturn(true)

        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(false)
        whenever(mockPackageStateInternal1.packageName).thenReturn(TEST_PACKAGE_NAME)
        val signingDetails: SigningDetails = mock()
        val signature: Signature = mock()
        whenever(mockPackageStateInternal1.signingDetails).thenReturn(signingDetails)
        whenever(signingDetails.signatures).thenReturn(arrayOf(signature))
        whenever(signature.toByteArray()).thenReturn("cert-data".toByteArray())
        whenever(mockSnapshot.getPackageStateInternal(eq(TEST_PACKAGE_NAME))).thenReturn(
            mockPackageStateInternal1
        )
        whenever(mockPackageStateInternal1.getUserStateOrDefault(eq(TEST_USER_ID_1))).thenReturn(
            mockPackageUserStateInternal1
        )

        testInjector.setDeviceSecure(true) // Device is secure for user 1

        // Action
        appLockPackageHelper.onPackageAdded(
            TEST_PACKAGE_NAME,
            intArrayOf(TEST_USER_ID_1, TEST_USER_ID_2)
        )

        // Verification
        // Verify write for user 1
        verify(pms).commitPackageStateMutation(any(), any())
        verify(pms).scheduleWritePackageRestrictions(eq(TEST_USER_ID_1))
        verify(broadcastHelper).sendPackageAppLockStateChangedForUser(
            eq(TEST_PACKAGE_NAME),
            eq(TEST_USER_ID_1),
            eq(true)
        )

        // Verify no write for user 2
        verify(pms, never()).scheduleWritePackageRestrictions(eq(TEST_USER_ID_2))
        verify(broadcastHelper, never()).sendPackageAppLockStateChangedForUser(
            eq(TEST_PACKAGE_NAME),
            eq(TEST_USER_ID_2),
            anyBoolean()
        )
    }


    @Test
    fun onUserRemoved_removesUserFromCache() {
        // Setup
        val enabledPackagesMap = ArrayMap<String, ByteArray>().apply {
            put(TEST_PACKAGE_NAME, "digest1".toByteArray())
        }
        appLockPackageHelper.addUninstalledPackagesWithAppLockEnabled(
            TEST_USER_ID_1,
            enabledPackagesMap
        )

        // Action
        appLockPackageHelper.onUserRemoved(TEST_USER_ID_1)

        // Verification
        val cachedPackages =
            appLockPackageHelper.uninstalledPackagesWithAppLockEnabled.get(TEST_USER_ID_1)
        assertThat(cachedPackages).isNull()
    }

    @Test
    fun onPullAtom_returnsDailySnapshotEvents() {
        // Trigger systemReady to register and capture the StatsPullAtomCallback
        appLockPackageHelper.systemReady()
        val callbackCaptor = ArgumentCaptor.forClass(StatsManager.StatsPullAtomCallback::class.java)

        verify(mockStatsManager).setPullAtomCallback(
            eq(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT),
            nullable(),
            any(),
            callbackCaptor.capture()
        )

        val callback = callbackCaptor.value
        assertThat(callback).isNotNull()

        // Mock two users (IDs 1 and 2)
        val mockUmInternal: UserManagerInternal = mock()
        whenever(mockUmInternal.userIds).thenReturn(intArrayOf(1, 2))
        wheneverStatic { LocalServices.getService(UserManagerInternal::class.java) }
            .thenReturn(mockUmInternal)

        whenever(appLockInternal.isAppLockSupportedForUser(eq(1))).thenReturn(true)
        // User 2 is not App Lock supported, and should be skipped
        whenever(appLockInternal.isAppLockSupportedForUser(eq(2))).thenReturn(false)

        // Mock package states: User 1 has 3 enabled apps
        val mockUserStatePkg1User1: PackageUserStateInternal =
            mock { whenever(isAppLockEnabled) { true } }
        val mockUserStatePkg2User1: PackageUserStateInternal =
            mock { whenever(isAppLockEnabled) { true } }
        val mockUserStatePkg3User1: PackageUserStateInternal =
            mock { whenever(isAppLockEnabled) { true } }

        val apk1: AndroidPackageInternal = mock { whenever(packageName) { "pkg1" } }
        val apk2: AndroidPackageInternal = mock { whenever(packageName) { "pkg2" } }
        val apk3: AndroidPackageInternal = mock { whenever(packageName) { "pkg3" } }

        val pkg1: PackageStateInternal = mock {
            whenever(packageName) { "pkg1" }
            whenever(pkg) { apk1 }
            whenever(getUserStateOrDefault(1)) { mockUserStatePkg1User1 }
        }
        val pkg2: PackageStateInternal = mock {
            whenever(packageName) { "pkg2" }
            whenever(pkg) { apk2 }
            whenever(getUserStateOrDefault(1)) { mockUserStatePkg2User1 }
        }
        val pkg3: PackageStateInternal = mock {
            whenever(packageName) { "pkg3" }
            whenever(pkg) { apk3 }
            whenever(getUserStateOrDefault(1)) { mockUserStatePkg3User1 }
        }

        val testPackageStates = ArrayMap<String, PackageStateInternal>().apply {
            put("pkg1", pkg1)
            put("pkg2", pkg2)
            put("pkg3", pkg3)
        }

        val pullSnapshot: Computer = mock {
            whenever(packageStates) { testPackageStates }
        }
        whenever(pms.snapshotComputer()).thenReturn(pullSnapshot)

        // Stub logger to return mock events for the expected counts (User 1: 3)
        val mockEvent1: StatsEvent = mock()
        whenever(testInjector.mockFrameworkStatsLogger.buildDailySnapshotEvent(eq(1), eq(3)))
            .thenReturn(mockEvent1)

        // Trigger the pull and verify success and the populated events
        val events = ArrayList<StatsEvent>()
        val result = callback.onPullAtom(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT, events)

        assertThat(result).isEqualTo(StatsManager.PULL_SUCCESS)
        assertThat(events).containsExactly(mockEvent1)
    }

    @Test
    fun onPullAtom_nullUserManagerInternal_returnsPullSkip() {
        appLockPackageHelper.systemReady()
        val callbackCaptor = ArgumentCaptor.forClass(StatsManager.StatsPullAtomCallback::class.java)

        verify(mockStatsManager).setPullAtomCallback(
            eq(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT),
            nullable(),
            any(),
            callbackCaptor.capture()
        )

        val callback = callbackCaptor.value
        wheneverStatic { LocalServices.getService(UserManagerInternal::class.java) }
            .thenReturn(null)

        val events = ArrayList<StatsEvent>()
        val result = callback.onPullAtom(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT, events)

        assertThat(result).isEqualTo(StatsManager.PULL_SKIP)
        assertThat(events).isEmpty()
    }

    @Test
    fun onPullAtom_nullAppLockInternal_returnsPullSkip() {
        appLockPackageHelper.systemReady()
        val callbackCaptor = ArgumentCaptor.forClass(StatsManager.StatsPullAtomCallback::class.java)

        verify(mockStatsManager).setPullAtomCallback(
            eq(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT),
            nullable(),
            any(),
            callbackCaptor.capture()
        )

        val callback = callbackCaptor.value
        wheneverStatic { LocalServices.getService(AppLockInternal::class.java) }
            .thenReturn(null)
        AppLockPackageHelper.resetAppLockInternalForTesting()

        val events = ArrayList<StatsEvent>()
        val result = callback.onPullAtom(FrameworkStatsLog.APP_LOCK_DAILY_SNAPSHOT, events)

        assertThat(result).isEqualTo(StatsManager.PULL_SKIP)
        assertThat(events).isEmpty()
    }

    private fun setDynamicHeadlessStatus(headless: Boolean, fromSnapshot: Boolean = true) {
        val result = if (headless) emptyList() else {
            val resolveInfo: ResolveInfo = mock()
            listOf(resolveInfo)
        }
        if (fromSnapshot) {
            whenever(
                mockSnapshot.queryIntentActivitiesInternal(
                    any(),
                    any(),
                    anyLong(),
                    anyInt(),
                    anyInt()
                )
            ).thenReturn(result)
        } else {
            whenever(
                mockPackageManagerInternal.queryIntentActivities(
                    any(),
                    any(),
                    anyLong(),
                    anyInt(),
                    anyInt()
                )
            ).thenReturn(result)
        }
    }

    private fun setupTestForSetPackageAppLockEnabled(
        deviceSecure: Boolean,
        currentEnabledState: Boolean,
    ) {
        testInjector.setDeviceSecure(deviceSecure)
        whenever(mockPackageUserStateInternal1.isAppLockEnabled).thenReturn(currentEnabledState)
    }

    private class TestInjector : AppLockPackageHelper.Injector {
        private var mIsDeviceSecure = false
        val mockFrameworkStatsLogger: AppLockPackageHelper.AppLockFrameworkStatsLogger = mock()

        fun setDeviceSecure(isDeviceSecure: Boolean) {
            mIsDeviceSecure = isDeviceSecure
        }

        override fun isDeviceSecure(context: Context?, userId: Int): Boolean {
            if (userId == TEST_USER_ID_2) {
                return false
            }
            return mIsDeviceSecure
        }

        override fun getAppLockFrameworkStatsLogger():
            AppLockPackageHelper.AppLockFrameworkStatsLogger {
            return mockFrameworkStatsLogger
        }

        override fun getBackgroundExecutor(pms: PackageManagerService?): Executor {
            return Executor { it.run() }
        }
    }

    private class UnauthorizedUidProvider : TestParameterValuesProvider() {
        override fun provideValues(context: Context): List<Int> {
            return listOf(Process.INVALID_UID, APP_UID, UserHandle.getUid(TEST_USER_ID_1, APP_UID))
        }
    }

    private class AuthorizedUidProvider : TestParameterValuesProvider() {
        override fun provideValues(context: Context): List<Int> {
            return listOf(
                Process.SYSTEM_UID,
                Process.ROOT_UID,
                UserHandle.getUid(TEST_USER_ID_1, Process.SYSTEM_UID),
                UserHandle.getUid(TEST_USER_ID_1, Process.ROOT_UID),
            )
        }
    }

    companion object {
        private const val TEST_PACKAGE_NAME = "testpackagename"
        private const val TEST_PACKAGE_NAME_2 = "testpackagename2"
        private const val EXEMPT_PACKAGE_NAME = "exempt.package.name"
        private const val TEST_USER_ID_1 = 1
        private const val TEST_USER_ID_2 = 2
        private const val APP_UID = 12345
        private const val PLATFORM_SIGNED_APP_UID = 23456
        private const val TEST_APP_ID_1 = 10100
        private const val TEST_APP_ID_2 = 10101
        private fun createActivity(
            packageName: String, filters: Array<IntentFilter>
        ): ParsedActivity {
            val activity = ParsedActivityImpl()
            activity.packageName = packageName
            for (filter in filters) {
                val info = ParsedIntentInfoImpl()
                val intentInfoFilter = info.intentFilter
                if (filter.countActions() > 0) {
                    filter.actionsIterator().forEachRemaining(Consumer { action: String? ->
                        intentInfoFilter.addAction(action)
                    })
                }
                if (filter.countCategories() > 0) {
                    filter.categoriesIterator().forEachRemaining(Consumer { category: String? ->
                        intentInfoFilter.addCategory(category)
                    })
                }
                if (filter.countDataAuthorities() > 0) {
                    filter.authoritiesIterator()
                        .forEachRemaining(Consumer { ent: IntentFilter.AuthorityEntry? ->
                            intentInfoFilter.addDataAuthority(ent)
                        })
                }
                if (filter.countDataSchemes() > 0) {
                    filter.schemesIterator().forEachRemaining(Consumer { scheme: String? ->
                        intentInfoFilter.addDataScheme(scheme)
                    })
                }
                activity.addIntent(info)
                activity.isExported = true
                activity.isEnabled = true
            }
            return activity
        }
    }
}
