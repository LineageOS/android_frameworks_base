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

package com.android.server.devicepolicy

import android.app.admin.DeviceAdminAuthority
import android.app.admin.DpcAuthority
import android.app.admin.RoleAuthority
import android.app.admin.SystemAuthority
import android.app.admin.UnknownAuthority
import android.content.ComponentName
import android.os.UserHandle
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.role.RoleManagerLocal
import com.android.server.devicepolicy.EnforcingAdmin.ROLE_AUTHORITY_PREFIX
import com.android.server.testutils.LocalManagerRegistryKeeperRule
import com.android.testutils.assertNotEqualEitherWay
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
class EnforcingAdminTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @get:Rule
    val localManagerRegistryKeeperRule = LocalManagerRegistryKeeperRule()

    private val roleManagerLocal = mock<RoleManagerLocal>()

    @Before
    fun setUp() {
        localManagerRegistryKeeperRule.overrideLocalManager(
            RoleManagerLocal::class.java,
            roleManagerLocal,
        )
    }

    @Test
    fun createEnforcingAdmin() {
        val enforcingAdmin = EnforcingAdmin.createRoleEnforcingAdmin(PACKAGE_NAME, SYSTEM_USER_ID)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
    }

    @Test
    fun createEnterpriseEnforcingAdmin() {
        val enforcingAdmin =
            EnforcingAdmin.createEnterpriseEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
        assertEquals(COMPONENT_NAME, enforcingAdmin.componentName)
        assertTrue(enforcingAdmin.hasAuthority(EnforcingAdmin.DPC_AUTHORITY))
    }

    @Test
    fun createDeviceAdminEnforcingAdmin() {
        val enforcingAdmin =
            EnforcingAdmin.createDeviceAdminEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
        assertEquals(COMPONENT_NAME, enforcingAdmin.componentName)
        assertTrue(enforcingAdmin.hasAuthority(EnforcingAdmin.DEVICE_ADMIN_AUTHORITY))
    }

    @Test
    fun createSystemEnforcingAdmin() {
        val enforcingAdmin = EnforcingAdmin.createSystemEnforcingAdmin(SYSTEM_ENTITY)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertTrue(enforcingAdmin.isSystemAuthority)
    }

    @Test
    fun createEnforcingAdmin_fromParcelable_dpcAuthority() {
        val parcelableAdmin =
            android.app.admin.EnforcingAdmin(
                PACKAGE_NAME,
                DpcAuthority.DPC_AUTHORITY,
                SYSTEM_USER_HANDLE,
                COMPONENT_NAME,
            )

        val enforcingAdmin = EnforcingAdmin.createEnforcingAdmin(parcelableAdmin)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
        assertEquals(COMPONENT_NAME, enforcingAdmin.componentName)
        assertTrue(enforcingAdmin.hasAuthority(EnforcingAdmin.DPC_AUTHORITY))
    }

    @Test
    fun createEnforcingAdmin_fromParcelable_deviceAdminAuthority() {
        val parcelableAdmin =
            android.app.admin.EnforcingAdmin(
                PACKAGE_NAME,
                DeviceAdminAuthority.DEVICE_ADMIN_AUTHORITY,
                SYSTEM_USER_HANDLE,
                COMPONENT_NAME,
            )

        val enforcingAdmin = EnforcingAdmin.createEnforcingAdmin(parcelableAdmin)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
        assertEquals(COMPONENT_NAME, enforcingAdmin.componentName)
        assertTrue(enforcingAdmin.hasAuthority(EnforcingAdmin.DEVICE_ADMIN_AUTHORITY))
    }

    @Test
    fun createEnforcingAdmin_fromParcelable_roleAuthority() {
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn
                mapOf(ROLE_NAME to setOf(PACKAGE_NAME))

        val parcelableAdmin =
            android.app.admin.EnforcingAdmin(
                PACKAGE_NAME,
                RoleAuthority(setOf(ROLE_NAME)),
                SYSTEM_USER_HANDLE,
                COMPONENT_NAME,
            )

        val enforcingAdmin = EnforcingAdmin.createEnforcingAdmin(parcelableAdmin)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertEquals(PACKAGE_NAME, enforcingAdmin.packageName)
        assertTrue(enforcingAdmin.hasAuthority(ROLE_AUTHORITY_PREFIX + ROLE_NAME))
    }

    @Test
    fun createEnforcingAdmin_fromParcelable_systemAuthority() {
        val parcelableAdmin =
            android.app.admin.EnforcingAdmin(
                PACKAGE_NAME,
                SystemAuthority(SYSTEM_ENTITY),
                SYSTEM_USER_HANDLE,
                COMPONENT_NAME,
            )

        val enforcingAdmin = EnforcingAdmin.createEnforcingAdmin(parcelableAdmin)

        assertEquals(SYSTEM_USER_ID, enforcingAdmin.userId)
        assertTrue(enforcingAdmin.hasAuthority(SYSTEM_AUTHORITY_NAME))
        assertTrue(enforcingAdmin.isSystemAuthority)
    }

    @Test
    fun getParcelableAdmin_dpcAuthority() {
        val enforcingAdmin =
            EnforcingAdmin.createEnterpriseEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)

        val parcelableAdmin = enforcingAdmin.parcelableAdmin

        assertEquals(SYSTEM_USER_HANDLE, parcelableAdmin.userHandle)
        assertEquals(PACKAGE_NAME, parcelableAdmin.packageName)
        assertEquals(COMPONENT_NAME, parcelableAdmin.componentName)
        assertEquals(parcelableAdmin.authority, DpcAuthority.DPC_AUTHORITY)
    }

    @Test
    fun getParcelableAdmin_deviceAdminAuthority() {
        val enforcingAdmin =
            EnforcingAdmin.createDeviceAdminEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)

        val parcelableAdmin = enforcingAdmin.parcelableAdmin

        assertEquals(SYSTEM_USER_HANDLE, parcelableAdmin.userHandle)
        assertEquals(PACKAGE_NAME, parcelableAdmin.packageName)
        assertEquals(COMPONENT_NAME, parcelableAdmin.componentName)
        assertEquals(parcelableAdmin.authority, DeviceAdminAuthority.DEVICE_ADMIN_AUTHORITY)
    }

    @Test
    fun getParcelableAdmin_roleAuthority() {
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn
            mapOf(ROLE_NAME to setOf(PACKAGE_NAME))
        val enforcingAdmin = EnforcingAdmin.createRoleEnforcingAdmin(PACKAGE_NAME, SYSTEM_USER_ID)
        enforcingAdmin.reloadRoleAuthorities()

        val parcelableAdmin = enforcingAdmin.parcelableAdmin

        assertEquals(SYSTEM_USER_HANDLE, parcelableAdmin.userHandle)
        assertEquals(PACKAGE_NAME, parcelableAdmin.packageName)
        assertEquals(RoleAuthority(setOf(ROLE_NAME)), parcelableAdmin.authority)
    }

    @Test
    fun getParcelableAdmin_systemAuthority() {
        val enforcingAdmin = EnforcingAdmin.createSystemEnforcingAdmin(SYSTEM_ENTITY)

        val parcelableAdmin = enforcingAdmin.parcelableAdmin

        assertEquals(SYSTEM_USER_HANDLE, parcelableAdmin.userHandle)
        assertEquals(SYSTEM_AUTHORITY, parcelableAdmin.authority)
        assertEquals(SYSTEM_ENTITY, (parcelableAdmin.authority as SystemAuthority).systemEntity)
    }

    @Test
    fun getParcelableAdmin_roleAuthority_noRoles() {
        // Verifies getParcelableAdmin returns an admin with UnknownAuthority when no roles are held.
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn emptyMap()
        val enforcingAdmin = EnforcingAdmin.createRoleEnforcingAdmin(PACKAGE_NAME, SYSTEM_USER_ID)

        // Execution: get the parcelable admin.
        val parcelableAdmin = enforcingAdmin.parcelableAdmin

        // Verification: The authority should be UnknownAuthority.
        assertEquals(SYSTEM_USER_HANDLE, parcelableAdmin.userHandle)
        assertEquals(PACKAGE_NAME, parcelableAdmin.packageName)
        assertEquals(UnknownAuthority.UNKNOWN_AUTHORITY, parcelableAdmin.authority)
    }

    @Test
    fun reloadRoleAuthorities_removesAuthorityWhenRoleIsRevoked() {
        // Verifies that reloading authorities correctly removes an authority when a role is revoked.
        // Setup: Initially, the package holds a role.
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn
                mapOf(ROLE_NAME to setOf(PACKAGE_NAME))
        val enforcingAdmin = EnforcingAdmin.createRoleEnforcingAdmin(PACKAGE_NAME, SYSTEM_USER_ID)

        // Verification: Initially has the role authority. This also loads them for the first time.
        assertTrue(enforcingAdmin.hasAuthority(ROLE_AUTHORITY_PREFIX + ROLE_NAME))

        // Setup: Now, the package holds no roles.
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn emptyMap()

        // Execution: Reload authorities.
        enforcingAdmin.reloadRoleAuthorities()

        // Verification: The authority should be gone, and no default authority should be present.
        assertFalse(enforcingAdmin.hasAuthority(ROLE_AUTHORITY_PREFIX + ROLE_NAME))
    }

    @Test
    fun reloadRoleAuthorities_addsAuthorityWhenRoleIsGranted() {
        // Verifies that reloading authorities correctly adds an authority when a role is granted.
        // Setup: Initially, the package holds no roles.
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn emptyMap()
        val enforcingAdmin = EnforcingAdmin.createRoleEnforcingAdmin(PACKAGE_NAME, SYSTEM_USER_ID)

        // Verification: Initially has no authorities. This also loads them for the first time.
        assertFalse(enforcingAdmin.hasAuthority(ROLE_AUTHORITY_PREFIX + ROLE_NAME))

        // Setup: Now, the package is granted a role.
        whenever(roleManagerLocal.getRolesAndHolders(SYSTEM_USER_ID)) doReturn
                mapOf(ROLE_NAME to setOf(PACKAGE_NAME))

        // Execution: Reload authorities.
        enforcingAdmin.reloadRoleAuthorities()

        // Verification: The authority should now be present.
        assertTrue(enforcingAdmin.hasAuthority(ROLE_AUTHORITY_PREFIX + ROLE_NAME))
    }

    @Test
    fun DpcAndDaAdmins_notEquals() {
        val daAdmin = EnforcingAdmin.createDeviceAdminEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)
        val dpcAdmin = EnforcingAdmin.createEnterpriseEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)

        assertNotEqualEitherWay(daAdmin, dpcAdmin)
    }

    @Test
    fun RoleAndDaAdmins_notEquals() {
        val daAdmin = EnforcingAdmin.createDeviceAdminEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)
        val roleAdmin =
            EnforcingAdmin.createRoleEnforcingAdmin(COMPONENT_NAME.packageName, SYSTEM_USER_ID)

        assertNotEqualEitherWay(daAdmin, roleAdmin)
    }

    @Test
    fun DpcAndRoleAdmins_equals() {
        val dpcAdmin = EnforcingAdmin.createEnterpriseEnforcingAdmin(COMPONENT_NAME, SYSTEM_USER_ID)
        val roleAdmin =
            EnforcingAdmin.createRoleEnforcingAdmin(COMPONENT_NAME.packageName, SYSTEM_USER_ID)

        assertEquals(dpcAdmin, roleAdmin)
        assertEquals(dpcAdmin.hashCode(), roleAdmin.hashCode())
    }

    companion object {
        private const val PACKAGE_NAME = "package-name"
        private const val PACKAGE_CLASS = "package-name-class"
        private const val SYSTEM_USER_ID = UserHandle.USER_SYSTEM
        private val SYSTEM_USER_HANDLE = UserHandle.SYSTEM
        private val COMPONENT_NAME = ComponentName(PACKAGE_NAME, PACKAGE_CLASS)
        private const val SYSTEM_ENTITY = "android-platform"
        private const val SYSTEM_AUTHORITY_NAME =
            EnforcingAdmin.SYSTEM_AUTHORITY_PREFIX + SYSTEM_ENTITY
        private val SYSTEM_AUTHORITY = SystemAuthority(SYSTEM_ENTITY)
        private const val ROLE_NAME = "role-authority"
    }
}
