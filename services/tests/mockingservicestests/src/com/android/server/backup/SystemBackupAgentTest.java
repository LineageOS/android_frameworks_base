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

package com.android.server.backup;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.backup.BackupAnnotations.OperationType;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupHelper;
import android.app.backup.BackupHelperInternal;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Set;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SystemBackupAgentTest {
    private static final int NON_SYSTEM_USER_ID = 10;

    private TestableSystemBackupAgent mSystemBackupAgent;

    @Mock
    private Context mContextMock;
    @Mock
    private UserManager mUserManagerMock;
    @Mock
    private PackageManager mPackageManagerMock;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mSystemBackupAgent = new TestableSystemBackupAgent();
        when(mContextMock.getSystemService(UserManager.class)).thenReturn(mUserManagerMock);
        when(mPackageManagerMock.hasSystemFeature(
                PackageManager.FEATURE_SLICES_DISABLED)).thenReturn(false);
    }

    @Test
    public void onCreate_systemUser_addsAllHelpers() {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        when(mUserManagerMock.isProfile()).thenReturn(false);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .containsExactly(
                        "account_sync_settings",
                        "preferred_activities",
                        "notifications",
                        "permissions",
                        "usage_stats",
                        "shortcut_manager",
                        "account_manager",
                        "slices",
                        "people",
                        "app_locales",
                        "app_gender",
                        "companion",
                        "system_gender",
                        "display",
                        "input",
                        "display_window");
    }

    @Test
    public void onCreate_systemUser_slicesDisabled_addsAllNonSlicesHelpers() {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        when(mUserManagerMock.isProfile()).thenReturn(false);
        when(mPackageManagerMock.hasSystemFeature(
                PackageManager.FEATURE_SLICES_DISABLED)).thenReturn(true);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .containsExactly(
                        "account_sync_settings",
                        "preferred_activities",
                        "notifications",
                        "permissions",
                        "usage_stats",
                        "shortcut_manager",
                        "account_manager",
                        "people",
                        "app_locales",
                        "app_gender",
                        "companion",
                        "system_gender",
                        "display",
                        "input",
                        "display_window");
    }

    @Test
    public void onCreate_profileUser_addsProfileEligibleHelpers() {
        UserHandle userHandle = new UserHandle(NON_SYSTEM_USER_ID);
        when(mUserManagerMock.isProfile()).thenReturn(true);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .containsExactly(
                        "account_sync_settings",
                        "notifications",
                        "permissions",
                        "app_locales",
                        "companion",
                        "app_gender",
                        "system_gender",
                        "display",
                        "display_window");
    }

    @Test
    public void onCreate_nonSystemUser_addsNonSystemEligibleHelpers() {
        UserHandle userHandle = new UserHandle(NON_SYSTEM_USER_ID);
        when(mUserManagerMock.isProfile()).thenReturn(false);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .containsExactly(
                        "account_sync_settings",
                        "preferred_activities",
                        "notifications",
                        "permissions",
                        "app_locales",
                        "account_manager",
                        "usage_stats",
                        "shortcut_manager",
                        "companion",
                        "app_gender",
                        "system_gender",
                        "display",
                        "input",
                        "display_window");
    }

    @Test
    public void onAddHelperIfEligibleForUser_flagIsOff_helpersHaveNoLogger() {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        when(mUserManagerMock.isProfile()).thenReturn(false);
        mSetFlagsRule.disableFlags(Flags.FLAG_ENABLE_METRICS_SYSTEM_BACKUP_AGENTS);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        for (BackupHelperInternal helper : mSystemBackupAgent.mAddedHelpers) {
            assertThat(helper.isLoggerSet()).isFalse();
        }
    }

    @Test
    public void onAddHelperIfEligibleForUser_flagIsOn_helpersHaveLogger() {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        when(mUserManagerMock.isProfile()).thenReturn(false);
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_METRICS_SYSTEM_BACKUP_AGENTS);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0,
                OperationType.UNKNOWN);

        for (BackupHelperInternal helper : mSystemBackupAgent.mAddedHelpers) {
            assertThat(helper.isLoggerSet()).isTrue();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onCreate_restoreOp_restoreAnyVersionFlagOn_doesNotAddHelpers() throws Exception {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0, OperationType.RESTORE);

        assertThat(mSystemBackupAgent.mAddedHelpersKey).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onCreate_restoreOp_restoreAnyVersionFlagOff_addsHelpers() throws Exception {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0, OperationType.RESTORE);

        assertThat(mSystemBackupAgent.mAddedHelpersKey).isNotEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_notDowngrade_restoreAnyVersionFlagOn_addsHelpers() throws Exception {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0, OperationType.RESTORE);
        assertThat(mSystemBackupAgent.mAddedHelpersKey).isEmpty();
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup

        mSystemBackupAgent.onRestore(backupDataInput, Build.VERSION.SDK_INT, null);

        assertThat(mSystemBackupAgent.mAddedHelpersKey).isNotEmpty();
        // Specifically verify the restore-only helpers
        assertThat(mSystemBackupAgent.mAddedHelpersKey).containsAtLeast("wallpaper",
                "system_files");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_downgrade_restoreAnyVersionFlagOn_addsAllowlistedHelpers()
            throws Exception {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0, OperationType.RESTORE);
        assertThat(mSystemBackupAgent.mAddedHelpersKey).isEmpty();
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup

        mSystemBackupAgent.onRestore(backupDataInput, Integer.MAX_VALUE, null);

        // Currently none are allowlisted
        assertThat(mSystemBackupAgent.mAddedHelpersKey).containsExactly();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOn_startsRestore() throws Exception {
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup

        mSystemBackupAgent.onRestore(backupDataInput, Integer.MAX_VALUE, null);

        // Verify we tried to read the data
        verify(backupDataInput).readNextHeader();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOff_downgrade_abortsRestore() throws Exception {
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup

        mSystemBackupAgent.onRestore(backupDataInput, Integer.MAX_VALUE, null);

        verifyNoInteractions(backupDataInput);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOn_setsSourceSdk() throws Exception {
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup
        int sourceSdkForTest = 5;

        mSystemBackupAgent.onRestore(backupDataInput, sourceSdkForTest, null);

        assertThat(mSystemBackupAgent.mAddedHelpers).isNotEmpty();
        for (BackupHelperInternal helper : mSystemBackupAgent.mAddedHelpers) {
            assertThat(helper.getSourceVersion()).isEqualTo(sourceSdkForTest);
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOff_doesNotSetSourceSdk() throws Exception {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        BackupDataInput backupDataInput = mock(BackupDataInput.class);
        when(backupDataInput.readNextHeader()).thenReturn(
                false); // For ease, simulate an empty backup
        int sourceSdkForTest = 5;
        int unsetSourceSdk = -1;

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0, OperationType.RESTORE);
        mSystemBackupAgent.onRestore(backupDataInput, sourceSdkForTest, null);

        assertThat(mSystemBackupAgent.mAddedHelpers).isNotEmpty();
        for (BackupHelperInternal helper : mSystemBackupAgent.mAddedHelpers) {
            assertThat(helper.getSourceVersion()).isEqualTo(unsetSourceSdk);
        }
    }

    private class TestableSystemBackupAgent extends SystemBackupAgent {
        final Set<String> mAddedHelpersKey = new ArraySet<>();
        final Set<BackupHelperInternal> mAddedHelpers = new ArraySet<>();

        @Override
        public void addHelper(String keyPrefix, BackupHelper helper) {
            mAddedHelpersKey.add(keyPrefix);
            if (helper instanceof BackupHelperInternal) {
                mAddedHelpers.add((BackupHelperInternal) helper);
            }
        }

        @Override
        public Context createContextAsUser(UserHandle user, @CreatePackageOptions int flags) {
            return mContextMock;
        }

        @Override
        public Object getSystemService(@ServiceName @NonNull String name) {
            return null;
        }

        @Override
        public PackageManager getPackageManager() {
            return mPackageManagerMock;
        }
    }
}
