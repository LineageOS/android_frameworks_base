/*
 * Copyright (C) 2014 The Android Open Source Project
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

package com.android.server.devicepolicy;

import static android.app.admin.DevicePolicyManager.DEVICE_OWNER_TYPE_DEFAULT;
import static android.app.admin.DevicePolicyManager.DEVICE_OWNER_TYPE_FINANCED;
import static android.app.admin.DevicePolicyManager.MULTIUSER_MANAGED_DEVICE_PROVISIONING_STATE_STARTED;
import static android.app.admin.SystemUpdatePolicy.TYPE_INSTALL_WINDOWED;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import android.app.admin.flags.Flags;
import android.content.ComponentName;
import android.os.IpcDataCache;
import android.os.Process;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the DeviceOwner object that saves & loads device and policy owner information.
 *
 * <p>Run this test with:
 *
 * <p>{@code atest FrameworksServicesTests:com.android.server.devicepolicy.OwnersTest}
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class OwnersTest extends DpmTestBase {

    private static final int TEST_PO_USER = 10;
    private static final String TESTDPC_PACKAGE = "com.afwsamples.testdpc";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final DeviceStateCache mDeviceStateCache = new DeviceStateCache();

    @Before
    public void setUp() throws Exception {
        // Disable caches in this test process. This must happen early, since some of the
        // following initialization steps invalidate caches.
        IpcDataCache.disableForTestMode();
    }

    @Test
    public void loadProfileOwner() throws Exception {
        getServices().addUsers(TEST_PO_USER);

        final Owners owners = makeOwners();

        DpmTestUtils.writeToFile(
                owners.getProfileOwnerFile(TEST_PO_USER),
                DpmTestUtils.readAsset(mRealTestContext, "OwnersTest/profile_owner_1.xml"));

        owners.load();

        assertThat(owners.hasDeviceOwner()).isFalse();
        assertThat(owners.getSystemUpdatePolicy()).isNull();

        assertThat(owners.getProfileOwnerKeys()).hasSize(1);
        assertThat(owners.getProfileOwnerComponent(10))
                .isEqualTo(
                        new ComponentName(
                                TESTDPC_PACKAGE, "com.afwsamples.testdpc.DeviceAdminReceiver"));

        assertWithMessage("Profile owner data in DeviceStateCache wasn't populated")
                .that(mDeviceStateCache.isUserOrganizationManaged(TEST_PO_USER))
                .isTrue();
    }

    @Test
    public void loadDeviceOwner() throws Exception {
        final Owners owners = makeOwners();

        DpmTestUtils.writeToFile(
                owners.getDeviceOwnerFile(),
                DpmTestUtils.readAsset(mRealTestContext, "OwnersTest/device_owner_1.xml"));

        owners.load();

        assertThat(owners.hasDeviceOwner()).isTrue();
        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        assertThat(owners.getProfileOwnerKeys()).hasSize(0);
        assertThat(owners.getDeviceOwnerComponent())
                .isEqualTo(
                        new ComponentName(
                                TESTDPC_PACKAGE, "com.afwsamples.testdpc.DeviceAdminReceiver"));

        assertThat(owners.getSystemUpdatePolicy().getPolicyType()).isEqualTo(TYPE_INSTALL_WINDOWED);

        assertWithMessage("Device owner data in DeviceStateCache wasn't populated")
                .that(mDeviceStateCache.isUserOrganizationManaged(owners.getDeviceOwnerUserId()))
                .isTrue();

        owners.clearDeviceOwner();
        assertThat(owners.hasDeviceOwner()).isFalse();
        assertThat(mDeviceStateCache.isDeviceManaged()).isFalse();
    }

    @Test
    public void testDeviceOwnerType() throws Exception {
        final Owners owners = makeOwners();

        DpmTestUtils.writeToFile(
                owners.getDeviceOwnerFile(),
                DpmTestUtils.readAsset(mRealTestContext, "OwnersTest/device_owner_1.xml"));

        owners.load();

        assertThat(owners.getDeviceOwnerType(TESTDPC_PACKAGE)).isEqualTo(DEVICE_OWNER_TYPE_DEFAULT);

        // Should be able to set DO type to "financed".
        owners.setDeviceOwnerType(
                TESTDPC_PACKAGE, DEVICE_OWNER_TYPE_FINANCED, /* isAdminTestOnly= */ false);
        assertThat(owners.getDeviceOwnerType(TESTDPC_PACKAGE))
                .isEqualTo(DEVICE_OWNER_TYPE_FINANCED);

        // Once set, DO type cannot be changed.
        owners.setDeviceOwnerType(
                TESTDPC_PACKAGE, DEVICE_OWNER_TYPE_DEFAULT, /* isAdminTestOnly= */ false);
        assertThat(owners.getDeviceOwnerType(TESTDPC_PACKAGE))
                .isEqualTo(DEVICE_OWNER_TYPE_FINANCED);
    }

    @Test
    @EnableFlags(Flags.FLAG_MULTI_USER_MANAGEMENT_DEVICE_PROVISIONING)
    public void testDeviceControllerPackage() throws Exception {
        final Owners owners = makeOwners();
        owners.load(); // Load empty

        assertThat(owners.getDeviceControllerPackage()).isNull();

        owners.setDeviceControllerPackageName("com.example.controller");
        assertThat(owners.getDeviceControllerPackage()).isEqualTo("com.example.controller");

        // Reload to verify persistence
        final Owners owners2 = makeOwners();
        owners2.load();
        assertThat(owners2.getDeviceControllerPackage()).isEqualTo("com.example.controller");

        // Clear it
        owners2.setDeviceControllerPackageName(null);
        assertThat(owners2.getDeviceControllerPackage()).isNull();

        // Reload to verify cleared
        final Owners owners3 = makeOwners();
        owners3.load();
        assertThat(owners3.getDeviceControllerPackage()).isNull();
    }

    @Test
    public void testPushDeviceDpcUidToActivityManagerLocked_deviceOwnerOnly() throws Exception {
        final Owners owners = makeOwners();
        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        int deviceOwnerUid = 12345;

        setDeviceOwner(owners, admin, deviceOwnerUid);

        verify(getServices().activityManagerInternal).setDeviceDpcUid(eq(deviceOwnerUid));
    }

    @Test
    @EnableFlags(Flags.FLAG_MULTI_USER_MANAGEMENT_DEVICE_PROVISIONING)
    public void testPushDeviceDpcUidToActivityManagerLocked_deviceControllerOnly()
            throws Exception {
        final Owners owners = makeOwners();
        String deviceControllerPackage = "com.example.controller";
        int deviceControllerUid = 54321;

        setDeviceController(deviceControllerPackage, deviceControllerUid);

        owners.setDeviceControllerPackageName(deviceControllerPackage);
        owners.setDeviceManaged(true);

        verify(getServices().activityManagerInternal).setDeviceDpcUid(eq(deviceControllerUid));
    }

    @Test
    @EnableFlags(Flags.FLAG_MULTI_USER_MANAGEMENT_DEVICE_PROVISIONING)
    public void testPushDeviceDpcUidToActivityManagerLocked_neitherPresent() throws Exception {
        verifyNeitherPresent();
    }

    @Test
    @EnableFlags(Flags.FLAG_MULTI_USER_MANAGEMENT_DEVICE_PROVISIONING)
    public void testPushDeviceDpcUidToActivityManagerLocked_bothPresent() throws Exception {
        final Owners owners = makeOwners();
        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        int deviceOwnerUid = 12345;

        String controllerPackage = "com.example.controller";
        int deviceControllerUid = 54321;

        setDeviceOwner(owners, admin, deviceOwnerUid);
        setDeviceController(controllerPackage, deviceControllerUid);

        reset(getServices().activityManagerInternal);

        owners.setDeviceControllerPackageName(controllerPackage);
        owners.setDeviceManaged(true);

        verify(getServices().activityManagerInternal).setDeviceDpcUid(eq(deviceControllerUid));
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGED_DEVICE_DEFINITION_EXTENDED)
    public void testSetProfileOwnerOfOrganizationOwnedDevice() throws Exception {
        getServices().addUsers(TEST_PO_USER);
        final Owners owners = makeOwners();
        owners.load();

        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        owners.setProfileOwner(admin, TEST_PO_USER);

        assertThat(owners.isProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER)).isFalse();

        owners.setProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER, true);
        assertThat(owners.isProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER)).isTrue();
        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        // Reload to verify persistence
        final Owners owners2 = makeOwners();
        owners2.load();
        assertThat(owners2.isProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER)).isTrue();
    }

    @Test
    public void testSetDeviceManaged_updatesCache() throws Exception {
        final Owners owners = makeOwners();
        owners.load();

        assertThat(owners.isDeviceManaged()).isFalse();
        assertThat(mDeviceStateCache.isDeviceManaged()).isFalse();

        owners.setDeviceManaged(true);
        assertThat(owners.isDeviceManaged()).isTrue();
        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        owners.setDeviceManaged(false);
        assertThat(owners.isDeviceManaged()).isFalse();
        assertThat(mDeviceStateCache.isDeviceManaged()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGED_DEVICE_DEFINITION_EXTENDED)
    public void testSetDeviceManaged_withOrganizationOwnedDeviceProfile_staysManagedInCache()
            throws Exception {
        getServices().addUsers(TEST_PO_USER);
        final Owners owners = makeOwners();
        owners.load();

        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        owners.setProfileOwner(admin, TEST_PO_USER);
        owners.setProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER, true);

        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        owners.setDeviceManaged(false);

        // Raw internal component should be false.
        assertThat(owners.isDeviceManaged()).isFalse();
        // However, the overall device managed state should remain true due to the COPE profile
        // owner.
        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGED_DEVICE_DEFINITION_EXTENDED)
    public void testClearDeviceOwner_withOrganizationOwnedDeviceProfile_staysManagedInCache()
            throws Exception {
        getServices().addUsers(TEST_PO_USER);
        final Owners owners = makeOwners();
        owners.load();

        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        setDeviceOwner(owners, admin, 12345);
        owners.setProfileOwner(admin, TEST_PO_USER);
        owners.setProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER, true);

        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        owners.clearDeviceOwner();

        assertThat(owners.hasDeviceOwner()).isFalse();
        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGED_DEVICE_DEFINITION_EXTENDED)
    public void testRemoveProfileOwner_withOrganizationOwnedDeviceProfile_updatesCache()
            throws Exception {
        getServices().addUsers(TEST_PO_USER);
        final Owners owners = makeOwners();
        owners.load();

        ComponentName admin = new ComponentName("com.example.admin", "Receiver");
        owners.setProfileOwner(admin, TEST_PO_USER);
        owners.setProfileOwnerOfOrganizationOwnedDevice(TEST_PO_USER, true);

        assertThat(mDeviceStateCache.isDeviceManaged()).isTrue();

        owners.removeProfileOwner(TEST_PO_USER);

        assertThat(mDeviceStateCache.isDeviceManaged()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_MULTI_USER_MANAGEMENT_DEVICE_PROVISIONING)
    public void testSetMultiuserManagedDeviceProvisioningState() throws Exception {
        final Owners owners = makeOwners();
        owners.load();

        int expectedState = MULTIUSER_MANAGED_DEVICE_PROVISIONING_STATE_STARTED;
        owners.setMultiuserManagedDeviceProvisioningState(expectedState);

        assertThat(owners.getMultiuserManagedDeviceProvisioningState()).isEqualTo(expectedState);

        // Reload to verify persistence
        final Owners owners2 = makeOwners();
        owners2.load();
        assertThat(owners2.getMultiuserManagedDeviceProvisioningState()).isEqualTo(expectedState);
    }

    // Helper methods
    private Owners makeOwners() {
        final MockSystemServices services = getServices();
        return new Owners(
                services.userManager,
                services.packageManagerInternal,
                services.activityTaskManagerInternal,
                services.activityManagerInternal,
                services.userManagerInternal,
                mDeviceStateCache,
                services.pathProvider);
    }

    private void setDeviceOwner(Owners owners, ComponentName admin, int deviceOwnerUid) {
        doReturn(deviceOwnerUid)
                .when(getServices().packageManagerInternal)
                .getPackageUid(eq(admin.getPackageName()), anyLong(), anyInt());
        owners.setDeviceOwner(admin, 0);
    }

    private void setDeviceController(String deviceControllerPackageName, int deviceControllerUid) {
        doReturn(deviceControllerUid)
                .when(getServices().packageManagerInternal)
                .getPackageUid(eq(deviceControllerPackageName), anyLong(), anyInt());
    }

    private void verifyNeitherPresent() throws Exception {
        final Owners owners = makeOwners();

        owners.systemReady();

        verify(getServices().activityManagerInternal).setDeviceDpcUid(eq(Process.INVALID_UID));
    }
}
