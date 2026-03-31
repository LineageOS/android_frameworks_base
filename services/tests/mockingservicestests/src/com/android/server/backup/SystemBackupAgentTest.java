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

import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.backup.BackupHelper;
import android.app.backup.BackupHelperWithLogger;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.backup.Flags;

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

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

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

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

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

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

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

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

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

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

        for (BackupHelperWithLogger helper:mSystemBackupAgent.mAddedHelpers){
            assertThat(helper.isLoggerSet()).isFalse();
        }
    }

    @Test
    public void onAddHelperIfEligibleForUser_flagIsOn_helpersHaveLogger() {
        UserHandle userHandle = new UserHandle(UserHandle.USER_SYSTEM);
        when(mUserManagerMock.isProfile()).thenReturn(false);
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_METRICS_SYSTEM_BACKUP_AGENTS);

        mSystemBackupAgent.onCreate(userHandle, /* backupDestination= */ 0);

        for (BackupHelperWithLogger helper:mSystemBackupAgent.mAddedHelpers){
            assertThat(helper.isLoggerSet()).isTrue();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOn_downgrade_restores() throws Exception {
        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .doesNotContain("system_files");
        mSystemBackupAgent.onRestore(null, Integer.MAX_VALUE, null);

        // For now, lets rely on the helpers that get added. In the future, these tests can be
        // more interesting
        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .contains("system_files");
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_RESTORE_ANY_VERSION_SYSTEM_BACKUP_AGENT)
    public void onRestore_restoreAnyVersionFlagOff_downgrade_abortsRestore() throws Exception {
        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .doesNotContain("system_files");
        mSystemBackupAgent.onRestore(null, Integer.MAX_VALUE, null);

        // For now, lets rely on the helpers that get added. In the future, these tests can be
        // more interesting
        assertThat(mSystemBackupAgent.mAddedHelpersKey)
                .doesNotContain("system_files");
    }

    private class TestableSystemBackupAgent extends SystemBackupAgent {
        final Set<String> mAddedHelpersKey = new ArraySet<>();
        final Set<BackupHelperWithLogger> mAddedHelpers = new ArraySet<>();

        @Override
        public void addHelper(String keyPrefix, BackupHelper helper) {
            mAddedHelpersKey.add(keyPrefix);
            if (helper instanceof BackupHelperWithLogger) {
                mAddedHelpers.add((BackupHelperWithLogger) helper);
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
