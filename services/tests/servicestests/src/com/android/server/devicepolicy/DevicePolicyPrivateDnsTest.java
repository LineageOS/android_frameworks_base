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

package com.android.server.devicepolicy;

import static android.app.admin.DevicePolicyManager.PRIVATE_DNS_MODE_OFF;
import static android.app.admin.DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR;

import static com.android.server.devicepolicy.DpmMockContext.CALLER_USER_HANDLE;

import static com.google.common.truth.Truth.assertThat;

import static org.testng.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.UserInfo;
import android.os.IpcDataCache;
import android.os.UserHandle;
import android.app.admin.flags.Flags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import org.junit.Rule;

import androidx.test.filters.SmallTest;

import com.android.server.SystemService;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@SmallTest
public class DevicePolicyPrivateDnsTest extends DpmTestBase {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private DevicePolicyManagerServiceTestable dpms;
    private DevicePolicyManagerTestable dpm;

    @org.junit.Before
    public void setUp() throws Exception {
        IpcDataCache.disableForTestMode();
        dpms = new DevicePolicyManagerServiceTestable(getServices(), mMockContext);
        final long ident = mMockContext.binder.clearCallingIdentity();
        try {
            dpms.systemReady(SystemService.PHASE_LOCK_SETTINGS_READY);
            dpms.systemReady(SystemService.PHASE_BOOT_COMPLETED);
        } finally {
            mMockContext.binder.restoreCallingIdentity(ident);
        }

        dpm = new DevicePolicyManagerTestable(mMockContext, dpms);

        setUpPackageManagerForAdmin(admin1, DpmMockContext.CALLER_UID);
        mMockContext.binder.callingUid = DpmMockContext.CALLER_UID;

    }

    private void configureProfileOwnerOfOrgOwnedDevice(ComponentName who, int userId)
            throws Exception {
        final long ident = mMockContext.binder.clearCallingIdentity();
        mMockContext.binder.callingUid = UserHandle.getUid(userId, DpmMockContext.SYSTEM_UID);

        when(mMockContext.spiedContext.checkCallingPermission(
                "android.permission.MARK_DEVICE_ORGANIZATION_OWNED"))
                .thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        when(getServices().userManager.getProfileParent(any()))
                .thenReturn(UserHandle.SYSTEM);

        runAsCaller(mMockContext, dpms, dpm -> {
            dpm.setProfileOwnerOnOrganizationOwnedDevice(who, true);
        });
        mMockContext.binder.restoreCallingIdentity(ident);
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private void setupSecondaryUser() {
        when(getServices().userManagerInternal.getUserIds()).thenReturn(new int[]{0,
                DpmMockContext.CALLER_USER_HANDLE});
        when(getServices().userManager.isUserRunning(any(UserHandle.class))).thenReturn(true);
        getServices().addUser(DpmMockContext.CALLER_USER_HANDLE, UserInfo.FLAG_ADMIN,
                "android.os.usertype.profile.MANAGED");
    }

    private void removeSecondaryUser() {
        when(getServices().userManagerInternal.getUserIds()).thenReturn(new int[]{0});
    }

    private void runAsDeviceOwner(ThrowingRunnable action) throws Exception {
        removeSecondaryUser();
        mMockContext.binder.callingUid = DpmMockContext.CALLER_SYSTEM_USER_UID;
        setUpPackageManagerForAdmin(admin1, DpmMockContext.CALLER_SYSTEM_USER_UID);
        setupDeviceOwner(dpm);
        try {
            action.run();
        } finally {
            // Cleanup DO specific state if needed
        }
    }

    private void runAsProfileOwnerUnmanaged(ThrowingRunnable action) throws Exception {
        try {
            setupSecondaryUser();
            setupProfileOwner(dpm);
            action.run();
        } finally {
            removeSecondaryUser();
        }
    }

    private void runAsOrganizationOwnedProfileOwner(ThrowingRunnable action) throws Exception {
        try {
            setupSecondaryUser();
            setupProfileOwner(dpm);
            configureProfileOwnerOfOrgOwnedDevice(admin1, DpmMockContext.CALLER_USER_HANDLE);
            action.run();
        } finally {
            removeSecondaryUser();
        }
    }

    @Test
    public void testSetGlobalPrivateDns_opportunisticMode_success() throws Exception {
        runAsDeviceOwner(() -> {
            // Act
            int result = dpm.setGlobalPrivateDnsModeOpportunistic(admin1);

            // Assert
            assertThat(result).isEqualTo(DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR);
            assertThat(Settings.Global.getString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE)).isEqualTo("opportunistic");
            assertThat(Settings.Global.getString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER)).isNull();
        });
    }

    @Test
    public void testSetGlobalPrivateDns_offMode_throwsIllegalArgumentException() throws Exception {
        runAsDeviceOwner(() -> {
            assertThrows(IllegalArgumentException.class, () -> dpms.setGlobalPrivateDns(admin1,
                    DevicePolicyManager.PRIVATE_DNS_MODE_OFF, null));
        });
    }

    @Test
    public void testSetGlobalPrivateDns_specifiedHost_success() throws Exception {
        runAsDeviceOwner(() -> {
            // Act
            int setHostResult = dpm.setGlobalPrivateDnsModeSpecifiedHost(admin1, "dns.google");

            // Assert
            assertThat(setHostResult).isEqualTo(DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR);
            assertThat(Settings.Global.getString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE)).isEqualTo("hostname");
            assertThat(Settings.Global.getString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER)).isEqualTo("dns.google");
        });
    }

    @Test
    public void testGetGlobalPrivateDns_asRegularProfileOwner_throwsException() throws Exception {
        runAsProfileOwnerUnmanaged(() -> {
            assertThrows(SecurityException.class, () -> dpm.getGlobalPrivateDnsMode(admin1));
            assertThrows(SecurityException.class, () -> dpm.getGlobalPrivateDnsHost(admin1));
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testSetGlobalPrivateDnsModeOpportunistic_asCopeProfileOwner_success()
            throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            int result = dpm.setGlobalPrivateDnsModeOpportunistic(admin1);
            assertThat(result).isEqualTo(DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testSetGlobalPrivateDnsModeOff_asCopeProfileOwner_throwsIllegalArgumentException()
            throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            assertThrows(IllegalArgumentException.class, () -> dpms.setGlobalPrivateDns(admin1,
                    PRIVATE_DNS_MODE_OFF, null));
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testSetGlobalPrivateDnsModeSpecifiedHost_asCopePO_throwsSecurityException()
            throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            assertThrows(SecurityException.class, () -> dpms.setGlobalPrivateDns(admin1,
                    DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME, "dns.example.com"));
        });
    }

    @Test
    public void testSetGlobalPrivateDns_asRegularProfileOwner_throwsException() throws Exception {
        runAsProfileOwnerUnmanaged(() -> {
            assertThrows(SecurityException.class,
                    () -> dpms.setGlobalPrivateDns(admin1,
                            DevicePolicyManager.PRIVATE_DNS_MODE_OPPORTUNISTIC, null));

            assertThrows(SecurityException.class,
                    () -> dpms.setGlobalPrivateDns(admin1, DevicePolicyManager.PRIVATE_DNS_MODE_OFF,
                            null));

            assertThrows(SecurityException.class,
                    () -> dpms.setGlobalPrivateDns(admin1,
                            DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME,
                            "dns.example.com"));
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testGetGlobalPrivateDnsMode_asCopePO_Opportunistic_Success() throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            dpms.setGlobalPrivateDns(admin1, DevicePolicyManager.PRIVATE_DNS_MODE_OPPORTUNISTIC,
                    null);

            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE, "opportunistic");
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER, null);

            assertThat(dpm.getGlobalPrivateDnsMode(admin1))
                    .isEqualTo(DevicePolicyManager.PRIVATE_DNS_MODE_OPPORTUNISTIC);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testGetGlobalPrivateDnsMode_asCopePO_Off_Success() throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE, "off");

            assertThat(dpm.getGlobalPrivateDnsMode(admin1))
                    .isEqualTo(DevicePolicyManager.PRIVATE_DNS_MODE_OFF);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testGetGlobalPrivateDnsMode_asCopePO_SpecificHost_Success()
            throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE, "hostname");
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER, "dns.example.com");

            assertThat(dpm.getGlobalPrivateDnsMode(admin1))
                    .isEqualTo(DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_GLOBAL_PRIVATE_DNS_PROFILE_OWNER)
    public void testGetGlobalPrivateDnsHost_asCopeProfileOwner_throwsException() throws Exception {
        runAsOrganizationOwnedProfileOwner(() -> {
            assertThrows(SecurityException.class, () -> dpm.getGlobalPrivateDnsHost(admin1));
        });
    }

    @Test
    public void testGetGlobalPrivateDnsMode_asDeviceOwner_specifiedHost_success() throws Exception {
        runAsDeviceOwner(() -> {
            when(getServices().settings.settingsGlobalGetString(
                    eq(Settings.Global.PRIVATE_DNS_MODE))).thenReturn("hostname");

            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE, "hostname");
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER, "dns.google");

            assertThat(dpm.getGlobalPrivateDnsMode(admin1))
                    .isEqualTo(DevicePolicyManager.PRIVATE_DNS_MODE_PROVIDER_HOSTNAME);
            assertThat(dpm.getGlobalPrivateDnsHost(admin1)).isEqualTo("dns.google");
        });
    }

    @Test
    public void testGetGlobalPrivateDnsMode_asDeviceOwner_opportunisticMode_success()
            throws Exception {
        runAsDeviceOwner(() -> {
            when(getServices().settings.settingsGlobalGetString(
                    eq(Settings.Global.PRIVATE_DNS_MODE))).thenReturn("opportunistic");

            when(getServices().settings.settingsGlobalGetString(
                    eq(Settings.Global.PRIVATE_DNS_SPECIFIER))).thenReturn(null);

            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_MODE, "opportunistic");
            Settings.Global.putString(mMockContext.getContentResolver(),
                    Settings.Global.PRIVATE_DNS_SPECIFIER, null);

            assertThat(dpm.getGlobalPrivateDnsMode(admin1))
                    .isEqualTo(DevicePolicyManager.PRIVATE_DNS_MODE_OPPORTUNISTIC);
            assertThat(dpm.getGlobalPrivateDnsHost(admin1)).isNull();
        });
    }
}
