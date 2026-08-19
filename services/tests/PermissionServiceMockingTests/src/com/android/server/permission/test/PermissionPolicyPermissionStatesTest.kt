/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.permission.test

import android.Manifest
import android.content.pm.PermissionInfo
import android.os.Build
import android.permission.flags.Flags
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.RequiresFlagsEnabled
import com.android.internal.pm.pkg.component.ParsedUsesPermission
import com.android.server.permission.access.MutableAccessState
import com.android.server.permission.access.MutateStateScope
import com.android.server.permission.access.immutable.IndexedListSet
import com.android.server.permission.access.immutable.MutableIndexedListSet
import com.android.server.permission.access.immutable.MutableIndexedMap
import com.android.server.permission.access.permission.PermissionFlags
import com.android.server.permission.access.util.hasBits
import com.android.server.pm.permission.PermissionAllowlist
import com.android.server.pm.pkg.PackageState
import com.android.server.testutils.mock
import com.android.server.testutils.whenever
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * A parameterized test for testing evaluating permission states and inheriting implicit permission
 * states for onUserAdded(), onStorageVolumeAdded() and onPackageAdded() in PermissionPolicy
 */
@RunWith(Parameterized::class)
class PermissionPolicyPermissionStatesTest : BasePermissionPolicyTest() {
    @Parameterized.Parameter(0) lateinit var action: Action

    @Before
    fun setUp() {
        if (action == Action.ON_USER_ADDED) {
            createUserState(USER_ID_NEW)
        }
    }

    @Test
    fun testEvaluatePermissionState_normalPermissionAlreadyGranted_remainsUnchanged() {
        val oldFlags = PermissionFlags.INSTALL_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_NORMAL) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests a normal permission" +
                    " with an existing INSTALL_GRANTED flag, the actual permission flags $actualFlags" +
                    " should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_normalPermissionNotInstallRevoked_getsGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_NORMAL,
            isNewInstall = true,
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.INSTALL_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a normal permission" +
                    " with no existing flags, the actual permission flags $actualFlags" +
                    " should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_normalAppOpPermission_getsRoleAndUserSetFlagsPreserved() {
        val oldFlags = PermissionFlags.ROLE or PermissionFlags.USER_SET
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_NORMAL or PermissionInfo.PROTECTION_FLAG_APPOP,
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.INSTALL_GRANTED or oldFlags
        assertWithMessage(
                "After $action is called for a package that requests a normal app op" +
                    " permission with existing ROLE and USER_SET flags, the actual permission flags" +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_internalWasGrantedWithMissingPackage_getsProtectionGranted() {
        val oldFlags = PermissionFlags.PROTECTION_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_INTERNAL) {
            val packageStateWithMissingPackage = mockPackageState(APP_ID_1, MISSING_ANDROID_PACKAGE)
            addPackageState(packageStateWithMissingPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests an internal permission" +
                    " with missing android package and $oldFlags flag, the actual permission flags" +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_internalAppOpPermission_getsRoleAndUserSetFlagsPreserved() {
        val oldFlags =
            PermissionFlags.PROTECTION_GRANTED or PermissionFlags.ROLE or PermissionFlags.USER_SET
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_INTERNAL or PermissionInfo.PROTECTION_FLAG_APPOP,
        ) {
            val packageStateWithMissingPackage = mockPackageState(APP_ID_1, MISSING_ANDROID_PACKAGE)
            addPackageState(packageStateWithMissingPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests an internal permission" +
                    " with missing android package and $oldFlags flag and the permission isAppOp," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_internalDevelopmentPermission_getsRuntimeGrantedPreserved() {
        val oldFlags = PermissionFlags.PROTECTION_GRANTED or PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_INTERNAL or PermissionInfo.PROTECTION_FLAG_DEVELOPMENT,
        ) {
            val packageStateWithMissingPackage = mockPackageState(APP_ID_1, MISSING_ANDROID_PACKAGE)
            addPackageState(packageStateWithMissingPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests an internal permission" +
                    " with missing android package and $oldFlags flag and permission isDevelopment," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_internalRolePermission_getsRoleAndRuntimeGrantedPreserved() {
        val oldFlags =
            PermissionFlags.PROTECTION_GRANTED or
                PermissionFlags.ROLE or
                PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_INTERNAL or PermissionInfo.PROTECTION_FLAG_ROLE,
        ) {
            val packageStateWithMissingPackage = mockPackageState(APP_ID_1, MISSING_ANDROID_PACKAGE)
            addPackageState(packageStateWithMissingPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests an internal permission" +
                    " with missing android package and $oldFlags flag and the permission isRole," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_signaturePrivilegedPermissionNotAllowlisted_isNotGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_SIGNATURE or PermissionInfo.PROTECTION_FLAG_PRIVILEGED,
            isInstalledPackageSystem = true,
            isInstalledPackagePrivileged = true,
            isInstalledPackageProduct = true,
            // To mock the return value of shouldGrantPrivilegedOrOemPermission()
            isInstalledPackageVendor = true,
            isNewInstall = true,
        ) {
            val platformPackage =
                mockPackageState(PLATFORM_APP_ID, mockAndroidPackage(PLATFORM_PACKAGE_NAME))
            setupAllowlist(PACKAGE_NAME_1, allowlistStateForProductApp = false)
            addPackageState(platformPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests a signature privileged" +
                    " permission that's not allowlisted, the actual permission" +
                    " flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_nonPrivilegedShouldGrantBySignature_getsProtectionGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_SIGNATURE,
            isInstalledPackageSystem = true,
            isInstalledPackagePrivileged = true,
            isInstalledPackageProduct = true,
            isInstalledPackageSignatureMatching = true,
            isInstalledPackageVendor = true,
            isNewInstall = true,
        ) {
            val platformPackage =
                mockPackageState(
                    PLATFORM_APP_ID,
                    mockAndroidPackage(PLATFORM_PACKAGE_NAME, isSignatureMatching = true),
                )
            setupAllowlist(PACKAGE_NAME_1, allowlistStateForProductApp = false)
            addPackageState(platformPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a signature" +
                    " non-privileged permission, the actual permission" +
                    " flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_privilegedAllowlistShouldGrantByProtectionFlags_getsGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_SIGNATURE or PermissionInfo.PROTECTION_FLAG_PRIVILEGED,
            isInstalledPackageSystem = true,
            isInstalledPackagePrivileged = true,
            isInstalledPackageProduct = true,
            isNewInstall = true,
        ) {
            val platformPackage =
                mockPackageState(PLATFORM_APP_ID, mockAndroidPackage(PLATFORM_PACKAGE_NAME))
            setupAllowlist(PACKAGE_NAME_1, allowlistStateForProductApp = true)
            addPackageState(platformPackage)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a signature privileged" +
                    " permission that's allowlisted and should grant by protection flags, the actual" +
                    " permission flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    private fun setupAllowlist(
        packageName: String,
        allowlistStateForSystemExtApp: Boolean? = null,
        allowlistStateForProductApp: Boolean? = null,
        allowlistStateForVendorApp: Boolean? = null,
        allowlistStateForOtherApp: Boolean? = null,
        allowlistStateForApkInApex: Boolean? = null,
        state: MutableAccessState = oldState,
    ) {
        state
            .mutateExternalState()
            .setPrivilegedPermissionAllowlistPackages(
                MutableIndexedListSet<String>().apply { add(packageName) }
            )
        val mockAllowlist =
            mock<PermissionAllowlist> {
                whenever(getPrivilegedAppAllowlistState(packageName, PERMISSION_NAME_0))
                    .thenReturn(allowlistStateForOtherApp)
                whenever(getProductPrivilegedAppAllowlistState(packageName, PERMISSION_NAME_0))
                    .thenReturn(allowlistStateForProductApp)
                whenever(getSystemExtPrivilegedAppAllowlistState(packageName, PERMISSION_NAME_0))
                    .thenReturn(allowlistStateForSystemExtApp)
                whenever(getVendorPrivilegedAppAllowlistState(packageName, PERMISSION_NAME_0))
                    .thenReturn(allowlistStateForVendorApp)
                whenever(
                        getApexPrivilegedAppAllowlistState(
                            APEX_MODULE_ID,
                            packageName,
                            PERMISSION_NAME_0,
                        )
                    )
                    .thenReturn(allowlistStateForApkInApex)
            }
        state.mutateExternalState().setPermissionAllowlist(mockAllowlist)
    }

    @Test
    fun testEvaluatePermissionState_nonRuntimeFlagsOnRuntimePermissions_getsCleared() {
        val oldFlags =
            PermissionFlags.INSTALL_GRANTED or
                PermissionFlags.PREGRANT or
                PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.PREGRANT or PermissionFlags.RUNTIME_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " with existing $oldFlags flags, the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_newPermissionsForPreM_requiresUserReview() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            installedPackageTargetSdkVersion = Build.VERSION_CODES.LOLLIPOP,
            isNewInstall = true,
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.LEGACY_GRANTED or PermissionFlags.IMPLICIT
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " with no existing flags in pre M, actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_legacyOrImplicitGrantedPreviouslyRevoked_getsAppOpRevoked() {
        val oldFlags = PermissionFlags.USER_FIXED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            installedPackageTargetSdkVersion = Build.VERSION_CODES.LOLLIPOP,
        ) {
            setPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0, oldFlags)
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags =
            PermissionFlags.LEGACY_GRANTED or
                PermissionFlags.USER_FIXED or
                PermissionFlags.APP_OP_REVOKED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " that should be LEGACY_GRANTED or IMPLICIT_GRANTED that was previously revoked," +
                    " the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_legacyGrantedForPostM_userReviewRequirementRemoved() {
        val oldFlags = PermissionFlags.LEGACY_GRANTED or PermissionFlags.IMPLICIT
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " that used to require user review, the user review requirement should be removed" +
                    " if it's upgraded to post M. The actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_legacyGrantedPermissionsAlreadyReviewedForPostM_getsGranted() {
        val oldFlags = PermissionFlags.LEGACY_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.RUNTIME_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " that was already reviewed by the user, the permission should be RUNTIME_GRANTED" +
                    " if it's upgraded to post M. The actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_leanbackNotificationPermissionsForPostM_getsImplicitGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_POST_NOTIFICATIONS,
            isNewInstall = true,
        ) {
            oldState.mutateExternalState().setLeanback(true)
        }

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_POST_NOTIFICATIONS)
        val expectedNewFlags = PermissionFlags.IMPLICIT_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a runtime notification" +
                    " permission when isLeanback, the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_implicitSourceFromNonRuntime_getsImplicitGranted() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            implicitPermissions = setOf(PERMISSION_NAME_0),
            isNewInstall = true,
        ) {
            oldState
                .mutateExternalState()
                .setImplicitToSourcePermissions(
                    MutableIndexedMap<String, IndexedListSet<String>>().apply {
                        put(
                            PERMISSION_NAME_0,
                            MutableIndexedListSet<String>().apply { add(PERMISSION_NAME_1) },
                        )
                    }
                )
            addPermission(mockParsedPermission(PERMISSION_NAME_1, PACKAGE_NAME_0))
        }

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.IMPLICIT_GRANTED or PermissionFlags.IMPLICIT
        assertWithMessage(
                "After $action is called for a package that requests a runtime implicit" +
                    " permission that's source from a non-runtime permission, the actual permission" +
                    " flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * For a legacy granted or implicit permission during the app upgrade, when the permission
     * should no longer be legacy or implicit granted, we want to remove the APP_OP_REVOKED flag so
     * that the app can request the permission.
     */
    @Test
    fun testEvaluatePermissionState_noLongerLegacyGranted_canBeRequested() {
        val oldFlags =
            PermissionFlags.LEGACY_GRANTED or
                PermissionFlags.APP_OP_REVOKED or
                PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission that is" +
                    " no longer LEGACY_GRANTED, the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicitGranted_canBeRequested() {
        val oldFlags =
            PermissionFlags.IMPLICIT_GRANTED or
                PermissionFlags.APP_OP_REVOKED or
                PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission that is" +
                    " no longer IMPLICIT_GRANTED, the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicit_getsRuntimeAndImplicitFlagsRemoved() {
        val oldFlags =
            PermissionFlags.IMPLICIT or
                PermissionFlags.RUNTIME_GRANTED or
                PermissionFlags.USER_SET or
                PermissionFlags.USER_FIXED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " that is no longer implicit and we shouldn't retain as nearby device" +
                    " permissions, the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicitNearbyWasGranted_getsRuntimeGranted() {
        val oldFlags = PermissionFlags.IMPLICIT_GRANTED or PermissionFlags.IMPLICIT
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BLUETOOTH_CONNECT,
            requestedPermissions =
                setOf(PERMISSION_BLUETOOTH_CONNECT, PERMISSION_ACCESS_BACKGROUND_LOCATION),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_ACCESS_BACKGROUND_LOCATION,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BLUETOOTH_CONNECT)
        val expectedNewFlags = PermissionFlags.RUNTIME_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a runtime nearby device" +
                    " permission that was granted by implicit, the actual permission flags" +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicitWithoutImplicit_getsRuntimeGranted() {
        val oldFlags = PermissionFlags.IMPLICIT_GRANTED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.RUNTIME_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission that is" +
                    " no longer implicit but wasn't IMPLICIT, the actual permission flags " +
                    "$actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicitSystemFixed_getsRuntimeGranted() {
        val oldFlags =
            PermissionFlags.IMPLICIT_GRANTED or
                PermissionFlags.IMPLICIT or
                PermissionFlags.SYSTEM_FIXED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.SYSTEM_FIXED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission that is" +
                    " no longer implicit but is SYSTEM_FIXED, the actual permission flags " +
                    "$actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /** Setup: BODY_SENSORS: granted, READ_HEART_RATE: not granted Result: BODY_SENSORS: revoked */
    @Test
    fun testEvaluatePermissionState_bodySensorReadHrOutOfSync_revokesGrantedBodySensor() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS,
            requestedPermissions = setOf(PERMISSION_BODY_SENSORS, PERMISSION_READ_HEART_RATE),
        ) {}

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " permission that was granted while read hr was not, the actual permission" +
                    " flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS: not granted, READ_HEART_RATE: granted Result: READ_HEART_RATE: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorReadHrOutOfSync_revokesGrantedReadHr() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS,
            requestedPermissions = setOf(PERMISSION_BODY_SENSORS, PERMISSION_READ_HEART_RATE),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEART_RATE,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_READ_HEART_RATE)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " permission that was not granted while read hr was, the actual permission" +
                    "flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS: granted, READ_HEART_RATE: not granted Result: nothing revoked since the
     * targetSdk is Baklava
     */
    @Test
    fun testEvaluatePermissionState_bodySensorReadHrOutOfSync_baklavaTargetSdk_nothingRevoked() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS,
            installedPackageTargetSdkVersion = Build.VERSION_CODES.BAKLAVA,
            requestedPermissions = setOf(PERMISSION_BODY_SENSORS, PERMISSION_READ_HEART_RATE),
        ) {}

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " permission that was granted while read hr was not targeting Baklava," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS_BACKGROUND: granted, BODY_SENSORS: not granted Result:
     * BODY_SENSORS_BACKGROUND: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorBackgroundGrantMismatch_revokesBackground() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS,
            requestedPermissions =
                setOf(PERMISSION_BODY_SENSORS, PERMISSION_BODY_SENSORS_BACKGROUND),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " permission that was not granted while body sensors background was," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS_BACKGROUND: granted, BODY_SENSORS: not requested Result:
     * BODY_SENSORS_BACKGROUND: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorBackgroundMissingForeground_baklavaTargetSdk_revokesBackground() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS_BACKGROUND,
            requestedPermissions = setOf(PERMISSION_BODY_SENSORS_BACKGROUND),
        ) {}

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that has runtime body sensors background" +
                    " permission granted but is not requesting the body sensors foreground" +
                    " permission, the actual permission flags $actualFlags should match the" +
                    " expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS_BACKGROUND: granted, BODY_SENSORS: granted, READ_HEART_RATE: not granted
     * Result: BODY_SENSORS_BACKGROUND: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorHeartRateOutOfSync_revokesGrantedBodySensorBackground() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS,
            installedPackageTargetSdkVersion = Build.VERSION_CODES.BAKLAVA,
            requestedPermissions =
                setOf(PERMISSION_BODY_SENSORS, PERMISSION_READ_HEART_RATE, PERMISSION_BODY_SENSORS),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " permission that was granted while read hr was not targeting Baklava," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS_BACKGROUND: granted, READ_HEALTH_DATA_IN_BACKGROUND: not granted Result:
     * BODY_SENSORS_BACKGROUND: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorReadHealthBackgroundOutOfSync_revokesGrantedBodySensorBackground() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS_BACKGROUND,
            requestedPermissions =
                setOf(PERMISSION_BODY_SENSORS_BACKGROUND, PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val actualFlags =
            getPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
            )
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " background permission that was not granted while read health data in" +
                    " background was, the actual permission flags $actualFlags should match" +
                    " the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Setup: BODY_SENSORS_BACKGROUND: not granted, READ_HEALTH_DATA_IN_BACKGROUND: granted Result:
     * READ_HEALTH_DATA_IN_BACKGROUND: revoked
     */
    @Test
    fun testEvaluatePermissionState_bodySensorReadHealthBackgroundOutOfSync_revokesGrantedReadHealthBackground() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = PermissionFlags.RUNTIME_GRANTED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_BODY_SENSORS_BACKGROUND,
            requestedPermissions =
                setOf(PERMISSION_BODY_SENSORS_BACKGROUND, PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND),
        ) {}

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that requests a runtime body sensors" +
                    " background permission that was granted while read health data in" +
                    " background was not, the actual permission flags $actualFlags should match" +
                    " the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * The sequence of events here is:
     *
     * Starting:
     * - READ_HR=not granted
     * - BODY_SENSORS=granted
     * - BODY_SENSORS_BACKGROUND=granted,
     * - READ_HEALTH_DATA_IN_BACKGROUND=granted
     *
     * Actions:
     * - BODY_SENSORS->revoked (due to READ_HR mismatch)
     * - BODY_SENSORS_BACKGROUND->revoked (due to new BODY_SENSORS mismatch)
     * - READ_HEALTH_DATA_IN_BACKGROUND->revoked (due to new BODY_SENSORS_BACKGROUND mismatch)
     *
     * End result: All permissions revoked.
     */
    @Test
    fun testEvaluatePermissionState_healthPermissionsSync_revocationChain() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_READ_HEART_RATE,
            requestedPermissions =
                setOf(
                    PERMISSION_READ_HEART_RATE,
                    PERMISSION_BODY_SENSORS,
                    PERMISSION_BODY_SENSORS_BACKGROUND,
                    PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
                ),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS,
                PermissionFlags.RUNTIME_GRANTED,
            )
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val bodySensorsFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS)
        val bodySensorsBackgroundFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val readHealthDataInBackgroundFlags =
            getPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
            )
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    " the actual permission flags for body sensors $bodySensorsFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(bodySensorsFlags)
            .isEqualTo(expectedNewFlags)
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    " the actual permission flags for body sensors background" +
                    " $bodySensorsBackgroundFlags should match the expected flags" +
                    " $expectedNewFlags"
            )
            .that(bodySensorsBackgroundFlags)
            .isEqualTo(expectedNewFlags)
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    " the actual permission flags for read health data in background" +
                    " $readHealthDataInBackgroundFlags" +
                    " should match the expected flags $expectedNewFlags"
            )
            .that(readHealthDataInBackgroundFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * Similar to test case above but this time the READ_HR permission is going implicitly to
     * explicitly granted (which causes it's grant to be revoked).
     *
     * Starting:
     * - READ_HR=imlpicitly granted
     * - BODY_SENSORS=granted
     * - BODY_SENSORS_BACKGROUND=granted,
     * - READ_HEALTH_DATA_IN_BACKGROUND=granted
     *
     * Actions:
     * - READ_HR->revoked (due to implicit permission being explicitly requested)
     * - BODY_SENSORS->revoked (due to READ_HR mismatch)
     * - BODY_SENSORS_BACKGROUND->revoked (due to new BODY_SENSORS mismatch)
     * - READ_HEALTH_DATA_IN_BACKGROUND->revoked (due to new BODY_SENSORS_BACKGROUND mismatch)
     *
     * End result: All permissions revoked.
     */
    @Test
    fun testEvaluatePermissionState_implicitHealthPermissionRequested_causesRevocationChain() {
        assumeTrue(action != Action.ON_USER_ADDED)
        val oldFlags =
            PermissionFlags.IMPLICIT or
                PermissionFlags.RUNTIME_GRANTED or
                PermissionFlags.USER_SET or
                PermissionFlags.USER_FIXED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionName = PERMISSION_READ_HEART_RATE,
            requestedPermissions =
                setOf(
                    PERMISSION_READ_HEART_RATE,
                    PERMISSION_BODY_SENSORS,
                    PERMISSION_BODY_SENSORS_BACKGROUND,
                    PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
                ),
        ) {
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS,
                PermissionFlags.RUNTIME_GRANTED,
            )
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_BODY_SENSORS_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
            setPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
                PermissionFlags.RUNTIME_GRANTED,
            )
        }

        val bodySensorsFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS)
        val bodySensorsBackgroundFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_BODY_SENSORS_BACKGROUND)
        val readHealthDataInBackgroundFlags =
            getPermissionFlags(
                APP_ID_1,
                getUserIdEvaluated(),
                PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND,
            )
        val expectedNewFlags = 0
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    "the actual permission flags for body sensors $bodySensorsFlags should match the" +
                    "expected flags $expectedNewFlags"
            )
            .that(bodySensorsFlags)
            .isEqualTo(expectedNewFlags)
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    "the actual permission flags for body sensors background $bodySensorsBackgroundFlags should" +
                    "match the expected flags $expectedNewFlags"
            )
            .that(bodySensorsBackgroundFlags)
            .isEqualTo(expectedNewFlags)
        assertWithMessage(
                "After $action is called for a package that has mismatching health permissions," +
                    "the actual permission flags for read health data in background $readHealthDataInBackgroundFlags" +
                    "should match the expected flags $expectedNewFlags"
            )
            .that(readHealthDataInBackgroundFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ACCESS_LOCAL_NETWORK_PERMISSION_ENABLED)
    fun testUpgradePackageState_nearbyDevicesPermissionsRevoked_userFlagsCleared() {
        val packageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(
                    PACKAGE_NAME_0,
                    requestedPermissions = NEARBY_DEVICES_PERMISSIONS,
                ),
            )
        addPackageState(packageState)
        NEARBY_DEVICES_PERMISSIONS.forEachIndexed { _, permissionName ->
            setPermissionFlags(
                APP_ID_0,
                USER_ID_0,
                permissionName,
                PermissionFlags.USER_SET or PermissionFlags.USER_FIXED,
            )
        }

        mutateState {
            with(permissionPolicy) { upgradePermissionPackageState(packageState, USER_ID_0, 18) }
        }

        NEARBY_DEVICES_PERMISSIONS.forEachIndexed { _, permissionName ->
            val actualFlags = getPermissionFlags(APP_ID_0, USER_ID_0, permissionName)
            val userFlags = actualFlags and (PermissionFlags.USER_SET or PermissionFlags.USER_FIXED)
            assertWithMessage("User flags for $permissionName should be cleared")
                .that(userFlags)
                .isEqualTo(0)
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ACCESS_LOCAL_NETWORK_PERMISSION_ENABLED)
    fun testOnPackageAdded_nearbyDevicesPermissionsRevoked_userFlagsCleared() {
        val oldPackage =
            mockAndroidPackage(PACKAGE_NAME_0, requestedPermissions = NEARBY_DEVICES_PERMISSIONS)
        addPackageState(mockPackageState(APP_ID_0, oldPackage), oldState)

        NEARBY_DEVICES_PERMISSIONS.forEachIndexed { _, permissionName ->
            val permissionFlags =
                if (permissionName == Manifest.permission.ACCESS_LOCAL_NETWORK) {
                    PermissionFlags.IMPLICIT or
                        PermissionFlags.USER_SET or
                        PermissionFlags.USER_FIXED
                } else {
                    PermissionFlags.USER_SET or PermissionFlags.USER_FIXED
                }
            setPermissionFlags(APP_ID_0, USER_ID_0, permissionName, permissionFlags, oldState)
        }

        val newPackage =
            mockAndroidPackage(PACKAGE_NAME_0, requestedPermissions = NEARBY_DEVICES_PERMISSIONS)
        val newPackageState = mockPackageState(APP_ID_0, newPackage)

        mutateState { with(permissionPolicy) { onPackageAdded(newPackageState) } }

        NEARBY_DEVICES_PERMISSIONS.forEachIndexed { _, permissionName ->
            val actualFlags = getPermissionFlags(APP_ID_0, USER_ID_0, permissionName)
            val userFlags = actualFlags and (PermissionFlags.USER_SET or PermissionFlags.USER_FIXED)
            assertWithMessage("User flags for $permissionName should be cleared")
                .that(userFlags)
                .isEqualTo(0)
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun testUpgradePackageState_locationButtonRevokesPreciseLocation() {
        val packageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(
                    PACKAGE_NAME_0,
                    requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
                ),
            )
        addPackageState(packageState)
        setPermissionFlags(
            APP_ID_0,
            USER_ID_0,
            Manifest.permission.ACCESS_FINE_LOCATION,
            PermissionFlags.RUNTIME_GRANTED,
        )
        val parsedUsesPermission =
            mockParsedUsesPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                ParsedUsesPermission.FLAG_ONLY_FOR_LOCATION_BUTTON,
            )
        val newPackageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(
                    PACKAGE_NAME_0,
                    requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
                    usesPermissionMapping =
                        mapOf(Manifest.permission.ACCESS_FINE_LOCATION to parsedUsesPermission),
                ),
            )

        mutateState {
            addPackageState(newPackageState, newState)
            with(permissionPolicy) { upgradePermissionPackageState(newPackageState, USER_ID_0, 18) }
        }

        val actualFlags =
            getPermissionFlags(APP_ID_0, USER_ID_0, Manifest.permission.ACCESS_FINE_LOCATION)
        assertWithMessage("ACCESS_FINE_LOCATION should be revoked")
            .that(PermissionFlags.isAppOpGranted(actualFlags))
            .isFalse()
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun testOnPackageAdded_locationButtonRevokesPreciseLocation() {
        val oldPackage =
            mockAndroidPackage(
                PACKAGE_NAME_0,
                requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            )
        addPackageState(mockPackageState(APP_ID_0, oldPackage), oldState)

        setPermissionFlags(
            APP_ID_0,
            USER_ID_0,
            Manifest.permission.ACCESS_FINE_LOCATION,
            PermissionFlags.RUNTIME_GRANTED,
        )

        val parsedUsesPermission =
            mockParsedUsesPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                ParsedUsesPermission.FLAG_ONLY_FOR_LOCATION_BUTTON,
            )
        val newPackageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(
                    PACKAGE_NAME_0,
                    requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
                    usesPermissionMapping =
                        mapOf(Manifest.permission.ACCESS_FINE_LOCATION to parsedUsesPermission),
                ),
            )

        mutateState {
            addPackageState(newPackageState, newState)
            with(permissionPolicy) { onPackageAdded(newPackageState) }
        }

        val actualFlags =
            getPermissionFlags(APP_ID_0, USER_ID_0, Manifest.permission.ACCESS_FINE_LOCATION)
        assertWithMessage("ACCESS_FINE_LOCATION should be revoked")
            .that(PermissionFlags.isAppOpGranted(actualFlags))
            .isFalse()
    }

    @Test
    fun testEvaluatePermissionState_noLongerImplicitSystemOrPolicyFixedWasGranted_runtimeGranted() {
        val oldFlags =
            PermissionFlags.IMPLICIT_GRANTED or
                PermissionFlags.IMPLICIT or
                PermissionFlags.SYSTEM_FIXED
        testEvaluatePermissionState(oldFlags, PermissionInfo.PROTECTION_DANGEROUS) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.SYSTEM_FIXED
        assertWithMessage(
                "After $action is called for a package that requests a runtime permission" +
                    " that was granted and is no longer implicit and is SYSTEM_FIXED or POLICY_FIXED," +
                    " the actual permission flags $actualFlags should match the expected" +
                    " flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_restrictedPermissionsNotExempt_getsRestrictionFlags() {
        val oldFlags = PermissionFlags.RESTRICTION_REVOKED
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionInfoFlags = PermissionInfo.FLAG_HARD_RESTRICTED,
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a package that requests a runtime hard" +
                    " restricted permission that is not exempted, the actual permission flags" +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_restrictedPermissionsIsExempted_clearsRestrictionFlags() {
        val oldFlags = 0
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_DANGEROUS,
            permissionInfoFlags = PermissionInfo.FLAG_SOFT_RESTRICTED,
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.UPGRADE_EXEMPT
        assertWithMessage(
                "After $action is called for a package that requests a runtime soft" +
                    " restricted permission that is exempted, the actual permission flags" +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testInheritImplicitPermissionStates_runtimeExistingImplicit_sourceFlagsNotInherited() {
        val oldImplicitPermissionFlags = PermissionFlags.USER_FIXED
        testInheritImplicitPermissionStates(
            implicitPermissionFlags = oldImplicitPermissionFlags,
            isNewInstallAndNewPermission = false,
        )

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags =
            oldImplicitPermissionFlags or
                PermissionFlags.IMPLICIT_GRANTED or
                PermissionFlags.APP_OP_REVOKED
        assertWithMessage(
                "After $action is called for a package that requests a permission that is" +
                    " implicit, existing and runtime, it should not inherit the runtime flags from" +
                    " the source permission. Hence the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testInheritImplicitPermissionStates_nonRuntimeNewImplicit_sourceFlagsNotInherited() {
        testInheritImplicitPermissionStates(
            implicitPermissionProtectionLevel = PermissionInfo.PROTECTION_NORMAL
        )

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = PermissionFlags.INSTALL_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a permission that is" +
                    " implicit, new and non-runtime, it should not inherit the runtime flags from" +
                    " the source permission. Hence the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testInheritImplicitPermissionStates_runtimeNewImplicitPermissions_sourceFlagsInherited() {
        val sourceRuntimeFlags = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.USER_SET
        testInheritImplicitPermissionStates(sourceRuntimeFlags = sourceRuntimeFlags)

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags =
            sourceRuntimeFlags or PermissionFlags.IMPLICIT_GRANTED or PermissionFlags.IMPLICIT
        assertWithMessage(
                "After $action is called for a package that requests a permission that is" +
                    " implicit, new and runtime, it should inherit the runtime flags from" +
                    " the source permission. Hence the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testInheritImplicitPermissionStates_grantingNewFromRevokeImplicit_onlyInheritFromSource() {
        val sourceRuntimeFlags = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.USER_SET
        testInheritImplicitPermissionStates(
            implicitPermissionFlags = PermissionFlags.POLICY_FIXED,
            sourceRuntimeFlags = sourceRuntimeFlags,
            isAnySourcePermissionNonRuntime = false,
        )

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        val expectedNewFlags = sourceRuntimeFlags or PermissionFlags.IMPLICIT
        assertWithMessage(
                "After $action is called for a package that requests a permission that is" +
                    " implicit, existing, runtime and revoked, it should only inherit runtime flags" +
                    " from source permission. Hence the actual permission flags $actualFlags should" +
                    " match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    /**
     * If it's a media implicit permission (one of RETAIN_IMPLICIT_FLAGS_PERMISSIONS), we want to
     * remove the IMPLICIT flag so that they will be granted when they are no longer implicit.
     * (instead of revoking it)
     */
    @Test
    fun testInheritImplicitPermissionStates_mediaImplicitPermissions_getsImplicitFlagRemoved() {
        val sourceRuntimeFlags = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.USER_SET
        testInheritImplicitPermissionStates(
            implicitPermissionName = PERMISSION_ACCESS_MEDIA_LOCATION,
            sourceRuntimeFlags = sourceRuntimeFlags,
        )

        val actualFlags =
            getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_ACCESS_MEDIA_LOCATION)
        val expectedNewFlags = sourceRuntimeFlags or PermissionFlags.IMPLICIT_GRANTED
        assertWithMessage(
                "After $action is called for a package that requests a media permission that" +
                    " is implicit, new and runtime, it should inherit the runtime flags from" +
                    " the source permission and have the IMPLICIT flag removed. Hence the actual" +
                    " permission flags $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    private fun testInheritImplicitPermissionStates(
        implicitPermissionName: String = PERMISSION_NAME_0,
        implicitPermissionFlags: Int = 0,
        implicitPermissionProtectionLevel: Int = PermissionInfo.PROTECTION_DANGEROUS,
        sourceRuntimeFlags: Int = PermissionFlags.RUNTIME_GRANTED or PermissionFlags.USER_SET,
        isAnySourcePermissionNonRuntime: Boolean = true,
        isNewInstallAndNewPermission: Boolean = true,
    ) {
        val userId = getUserIdEvaluated()
        val implicitPermission =
            mockParsedPermission(
                implicitPermissionName,
                PACKAGE_NAME_0,
                protectionLevel = implicitPermissionProtectionLevel,
            )
        // For source from non-runtime in order to grant by implicit
        val sourcePermission1 =
            mockParsedPermission(
                PERMISSION_NAME_1,
                PACKAGE_NAME_0,
                protectionLevel =
                    if (isAnySourcePermissionNonRuntime) {
                        PermissionInfo.PROTECTION_NORMAL
                    } else {
                        PermissionInfo.PROTECTION_DANGEROUS
                    },
            )
        // For inheriting runtime flags
        val sourcePermission2 =
            mockParsedPermission(
                PERMISSION_NAME_2,
                PACKAGE_NAME_0,
                protectionLevel = PermissionInfo.PROTECTION_DANGEROUS,
            )
        val permissionOwnerPackageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(
                    PACKAGE_NAME_0,
                    permissions = listOf(implicitPermission, sourcePermission1, sourcePermission2),
                ),
            )
        val installedPackageState =
            mockPackageState(
                APP_ID_1,
                mockAndroidPackage(
                    PACKAGE_NAME_1,
                    requestedPermissions =
                        setOf(implicitPermissionName, PERMISSION_NAME_1, PERMISSION_NAME_2),
                    implicitPermissions = setOf(implicitPermissionName),
                ),
            )
        oldState
            .mutateExternalState()
            .setImplicitToSourcePermissions(
                MutableIndexedMap<String, IndexedListSet<String>>().apply {
                    put(
                        implicitPermissionName,
                        MutableIndexedListSet<String>().apply {
                            add(PERMISSION_NAME_1)
                            add(PERMISSION_NAME_2)
                        },
                    )
                }
            )
        addPackageState(permissionOwnerPackageState)
        addPermission(implicitPermission)
        addPermission(sourcePermission1)
        addPermission(sourcePermission2)
        if (!isNewInstallAndNewPermission) {
            addPackageState(installedPackageState)
            setPermissionFlags(APP_ID_1, userId, implicitPermissionName, implicitPermissionFlags)
        }
        setPermissionFlags(APP_ID_1, userId, PERMISSION_NAME_2, sourceRuntimeFlags)

        mutateState {
            if (isNewInstallAndNewPermission) {
                addPackageState(installedPackageState)
                setPermissionFlags(
                    APP_ID_1,
                    userId,
                    implicitPermissionName,
                    implicitPermissionFlags,
                    newState,
                )
            }
            testAction(installedPackageState)
        }
    }

    @Test
    fun testEvaluatePermissionState_apkInProductApex_privilegedPermissionAllowlistedForApex_isGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageProduct = true,
                allowlistStateForProductApp = null,
                allowlistStateForApkInApex = true,
            )

        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for an APK-in-APEX package that requests a privileged" +
                    " permission that's allowlisted in the APEX, the actual permission flags " +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_apkInProductApex_privilegedPermissionAllowlistedForProduct_isGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageProduct = true,
                allowlistStateForProductApp = true,
                allowlistStateForApkInApex = null,
            )

        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for an APK-in-APEX package that requests a privileged" +
                    " permission that's allowlisted in the /product partition, the actual" +
                    " permission flags $actualFlags should match the expected flags" +
                    " $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_apkInSystemExtApex_privilegedPermissionAllowlistedForApex_isGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageSystemExt = true,
                allowlistStateForSystemExtApp = null,
                allowlistStateForApkInApex = true,
            )

        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for an APK-in-APEX package that requests a privileged" +
                    " permission that's allowlisted in the APEX, the actual permission flags " +
                    " $actualFlags should match the expected flags $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_apkInSystemExtApex_privilegedPermissionAllowlistedForSystemExt_isGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageSystemExt = true,
                allowlistStateForSystemExtApp = true,
                allowlistStateForApkInApex = null,
            )

        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for a system_ext APK-in-APEX package that requests a" +
                    " privileged permission that's allowlisted in the /system_ext partition, the" +
                    " actual permission flags $actualFlags should match the expected flags" +
                    " $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_apkInVendorApex_privilegedPermissionAllowlistedForApex_isNotGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageVendor = true,
                allowlistStateForVendorApp = null,
                allowlistStateForApkInApex = true,
            )

        val expectedNewFlags = oldFlags
        assertWithMessage(
                "After $action is called for a vendor APK-in-APEX package that requests a" +
                    " privileged permission that's allowlisted in the APEX, the actual" +
                    " permission flags $actualFlags should match the expected flags" +
                    " $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    @Test
    fun testEvaluatePermissionState_apkInVendorApex_privilegedPermissionAllowlistedForVendor_isGranted() {
        val oldFlags = 0

        val actualFlags =
            testEvaluatePermissionStateForApkInApex(
                oldFlags,
                isInstalledPackageVendor = true,
                allowlistStateForVendorApp = true,
                allowlistStateForApkInApex = false,
            )

        val expectedNewFlags = PermissionFlags.PROTECTION_GRANTED
        assertWithMessage(
                "After $action is called for a vendor APK-in-APEX package that requests a" +
                    " privileged permission that's allowlisted in the /vendor partition, the" +
                    " actual permission flags $actualFlags should match the expected flags" +
                    " $expectedNewFlags"
            )
            .that(actualFlags)
            .isEqualTo(expectedNewFlags)
    }

    private fun testEvaluatePermissionStateForApkInApex(
        oldFlags: Int,
        isInstalledPackageSystemExt: Boolean = false,
        isInstalledPackageProduct: Boolean = false,
        isInstalledPackageVendor: Boolean = false,
        allowlistStateForSystemExtApp: Boolean? = null,
        allowlistStateForProductApp: Boolean? = null,
        allowlistStateForVendorApp: Boolean? = null,
        allowlistStateForApkInApex: Boolean? = null,
        state: MutableAccessState = oldState,
    ): Int {
        testEvaluatePermissionState(
            oldFlags,
            PermissionInfo.PROTECTION_SIGNATURE or
                PermissionInfo.PROTECTION_FLAG_PRIVILEGED or
                PermissionInfo.PROTECTION_FLAG_VENDOR_PRIVILEGED,
            isInstalledPackageSystem = true,
            isInstalledPackagePrivileged = true,
            isInstalledPackageSystemExt = isInstalledPackageSystemExt,
            isInstalledPackageProduct = isInstalledPackageProduct,
            isInstalledPackageVendor = isInstalledPackageVendor,
            isInstalledPackageApkInApex = true,
        ) {
            val platformPackage =
                mockPackageState(PLATFORM_APP_ID, mockAndroidPackage(PLATFORM_PACKAGE_NAME))
            setupAllowlist(
                PACKAGE_NAME_1,
                allowlistStateForSystemExtApp = allowlistStateForSystemExtApp,
                allowlistStateForProductApp = allowlistStateForProductApp,
                allowlistStateForVendorApp = allowlistStateForVendorApp,
                allowlistStateForApkInApex = allowlistStateForApkInApex,
                state = state,
            )
            // testEvaluatePermissionState() assigns ownership of the permission to APP_ID_0,
            // so it must also be included in the allowlist.
            state
                .mutateExternalState()
                .setPrivilegedPermissionAllowlistPackages(
                    MutableIndexedListSet<String>().apply { add(PACKAGE_NAME_0) }
                )
            addPackageState(platformPackage)
        }

        return getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
    }

    /**
     * Setup simple package states for testing evaluatePermissionState().
     * permissionOwnerPackageState is definer of permissionName with APP_ID_0. installedPackageState
     * is the installed package that requests permissionName with APP_ID_1.
     *
     * @param oldFlags the existing permission flags for APP_ID_1, userId, permissionName
     * @param protectionLevel the protectionLevel for the permission
     * @param permissionName the name of the permission (1) being defined (2) of the oldFlags, and
     *   (3) requested by installedPackageState
     * @param requestedPermissions the permissions requested by installedPackageState
     * @param implicitPermissions the implicit permissions of installedPackageState
     * @param permissionInfoFlags the flags for the permission itself
     * @param isInstalledPackageSystem whether installedPackageState is a system package
     * @return installedPackageState
     */
    private fun testEvaluatePermissionState(
        oldFlags: Int,
        protectionLevel: Int,
        permissionName: String = PERMISSION_NAME_0,
        requestedPermissions: Set<String> = setOf(permissionName),
        implicitPermissions: Set<String> = emptySet(),
        usesPermissionFlags: Map<String, Int> = emptyMap(),
        permissionInfoFlags: Int = 0,
        isInstalledPackageSystem: Boolean = false,
        isInstalledPackagePrivileged: Boolean = false,
        isInstalledPackageSystemExt: Boolean = false,
        isInstalledPackageProduct: Boolean = false,
        isInstalledPackageVendor: Boolean = false,
        isInstalledPackageApkInApex: Boolean = false,
        isInstalledPackageSignatureMatching: Boolean = false,
        installedPackageTargetSdkVersion: Int = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        isNewInstall: Boolean = false,
        additionalSetup: () -> Unit,
    ) {
        val userId = getUserIdEvaluated()
        val parsedPermission =
            mockParsedPermission(
                permissionName,
                PACKAGE_NAME_0,
                protectionLevel = protectionLevel,
                flags = permissionInfoFlags,
            )
        val permissionOwnerPackageState =
            mockPackageState(
                APP_ID_0,
                mockAndroidPackage(PACKAGE_NAME_0, permissions = listOf(parsedPermission)),
            )
        val usesPermissionMapping = usesPermissionFlags.mapValues { (name, flags) ->
            mockParsedUsesPermission(name, flags = flags)
        }
        val installedPackageState =
            mockPackageState(
                APP_ID_1,
                mockAndroidPackage(
                    PACKAGE_NAME_1,
                    requestedPermissions = requestedPermissions,
                    implicitPermissions = implicitPermissions,
                    targetSdkVersion = installedPackageTargetSdkVersion,
                    isSignatureMatching = isInstalledPackageSignatureMatching,
                    usesPermissionMapping = usesPermissionMapping,
                ),
                isSystem = isInstalledPackageSystem,
                isPrivileged = isInstalledPackagePrivileged,
                isSystemExt = isInstalledPackageSystemExt,
                isProduct = isInstalledPackageProduct,
                isVendor = isInstalledPackageVendor,
                apexModuleName = if (isInstalledPackageApkInApex) APEX_MODULE_ID else null,
            )
        addPackageState(permissionOwnerPackageState)
        if (!isNewInstall) {
            addPackageState(installedPackageState)
            setPermissionFlags(APP_ID_1, userId, permissionName, oldFlags)
        }
        addPermission(parsedPermission)

        additionalSetup()

        mutateState {
            if (isNewInstall) {
                addPackageState(installedPackageState, newState)
                setPermissionFlags(APP_ID_1, userId, permissionName, oldFlags, newState)
            }
            testAction(installedPackageState)
        }
    }

    private fun getUserIdEvaluated(): Int =
        when (action) {
            Action.ON_USER_ADDED -> USER_ID_NEW
            Action.ON_STORAGE_VOLUME_ADDED,
            Action.ON_PACKAGE_ADDED -> USER_ID_0
        }

    private fun MutateStateScope.testAction(packageState: PackageState) {
        with(permissionPolicy) {
            when (action) {
                Action.ON_USER_ADDED -> onUserAdded(getUserIdEvaluated())
                Action.ON_STORAGE_VOLUME_ADDED ->
                    onStorageVolumeMounted(null, listOf(packageState.packageName), true)
                Action.ON_PACKAGE_ADDED -> onPackageAdded(packageState)
            }
        }
    }

    enum class Action {
        ON_USER_ADDED,
        ON_STORAGE_VOLUME_ADDED,
        ON_PACKAGE_ADDED,
    }

    companion object {
        @Parameterized.Parameters(name = "{0}")
        @JvmStatic
        fun data(): Array<Action> = Action.values()

        private val NEARBY_DEVICES_PERMISSIONS =
            setOf(
                    Manifest.permission.BLUETOOTH_ADVERTISE,
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                )
                .let {
                    if (Flags.accessLocalNetworkPermissionEnabled()) {
                        it + Manifest.permission.ACCESS_LOCAL_NETWORK
                    } else {
                        it
                    }
                }
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_PCC_PERMISSION_CHANGES_V2)
    fun testEvaluatePermissionState_pccOnlyRequested_setsPccOnlyFlag() {
        // AppOpService.getPackageModeWithPermissionState relies on this flag being set
        // to return MODE_ERRORED for non-PCC UIDs, or MODE_ALLOWED for PCC UIDs.
        // We cannot easily instantiate AppOpService here without AccessCheckingService,
        // but the flag is correctly populated for it to read later.
        testEvaluatePermissionState(
            oldFlags = 0,
            protectionLevel = PermissionInfo.PROTECTION_NORMAL,
            isNewInstall = true,
            usesPermissionFlags =
                mapOf(PERMISSION_NAME_0 to ParsedUsesPermission.FLAG_PRIVATE_COMPUTE_CORE_ONLY),
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        assertWithMessage("PRIVATE_COMPUTE_CORE_ONLY flag should be set")
            .that(actualFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY))
            .isTrue()
    }

    @Test
    @EnableFlags(android.app.privatecompute.flags.Flags.FLAG_PCC_PERMISSION_CHANGES_V2)
    fun testEvaluatePermissionState_pccOnlyNotRequested_doesNotSetPccOnlyFlag() {
        testEvaluatePermissionState(
            oldFlags = 0,
            protectionLevel = PermissionInfo.PROTECTION_NORMAL,
            isNewInstall = true,
            usesPermissionFlags = mapOf(PERMISSION_NAME_0 to 0),
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        assertWithMessage("PRIVATE_COMPUTE_CORE_ONLY flag should NOT be set")
            .that(actualFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY))
            .isFalse()
    }

    @Test
    @DisableFlags(android.app.privatecompute.flags.Flags.FLAG_PCC_PERMISSION_CHANGES_V2)
    fun testEvaluatePermissionState_flagDisabled_doesNotSetPccOnlyFlag() {
        testEvaluatePermissionState(
            oldFlags = 0,
            protectionLevel = PermissionInfo.PROTECTION_NORMAL,
            isNewInstall = true,
            usesPermissionFlags =
                mapOf(PERMISSION_NAME_0 to ParsedUsesPermission.FLAG_PRIVATE_COMPUTE_CORE_ONLY),
        ) {}

        val actualFlags = getPermissionFlags(APP_ID_1, getUserIdEvaluated(), PERMISSION_NAME_0)
        assertWithMessage("PRIVATE_COMPUTE_CORE_ONLY flag should NOT be set when flag is disabled")
            .that(actualFlags.hasBits(PermissionFlags.PRIVATE_COMPUTE_CORE_ONLY))
            .isFalse()
    }
}
