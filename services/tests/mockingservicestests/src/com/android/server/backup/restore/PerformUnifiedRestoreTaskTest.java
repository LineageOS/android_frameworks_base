/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.server.backup.restore;

import static android.content.pm.Flags.FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.backup.BackupAnnotations;
import android.app.backup.BackupDataInput;
import android.app.backup.BackupDataOutput;
import android.app.backup.BackupTransport;
import android.app.backup.IBackupManagerMonitor;
import android.app.backup.IRestoreObserver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutServiceInternal;
import android.os.Build;
import android.os.Message;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.modules.utils.testing.TestableDeviceConfig;
import com.android.server.LocalServices;
import com.android.server.backup.BackupAgentConnectionManager;
import com.android.server.backup.BackupAgentTimeoutParameters;
import com.android.server.backup.Flags;
import com.android.server.backup.OperationStorage;
import com.android.server.backup.UserBackupManagerService;
import com.android.server.backup.internal.BackupHandler;
import com.android.server.backup.internal.OnTaskFinishedListener;
import com.android.server.backup.transport.BackupTransportClient;
import com.android.server.backup.transport.TransportConnection;
import com.android.server.backup.transport.TransportNotAvailableException;
import com.android.server.backup.utils.BackupEligibilityRules;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class PerformUnifiedRestoreTaskTest {
    private static final String PACKAGE_NAME = "package";
    private static final String INCLUDED_KEY = "included_key";
    private static final String EXCLUDED_KEY_1 = "excluded_key_1";
    private static final String EXCLUDED_KEY_2 = "excluded_key_2";
    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String NON_SYSTEM_PACKAGE_NAME = "package";

    private static final String V_TO_U_ALLOWLIST = "pkg1";
    private static final String V_TO_U_DENYLIST = "pkg2";

    @Mock
    private BackupDataInput mBackupDataInput;
    @Mock
    private BackupDataOutput mBackupDataOutput;
    @Mock
    private UserBackupManagerService mBackupManagerService;
    @Mock
    private TransportConnection mTransportConnection;
    @Mock
    private BackupTransportClient mBackupTransportClient;
    @Mock
    private BackupAgentConnectionManager mBackupAgentConnectionManager;

    private Set<String> mExcludedkeys = new HashSet<>();
    private Map<String, String> mBackupData = new HashMap<>();
    // Mock BackupDataInput reads backup data from here.
    private Queue<String> mBackupDataSource;
    // Mock BackupDataOutput will write backup data here.
    private Set<String> mBackupDataDump;
    private PerformUnifiedRestoreTask mRestoreTask;

    @Rule
    public TestableDeviceConfig.TestableDeviceConfigRule mDeviceConfigRule =
            new TestableDeviceConfig.TestableDeviceConfigRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();


    private Context mContext;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        populateTestData();

        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        when(mBackupManagerService.getBackupAgentConnectionManager()).thenReturn(
                mBackupAgentConnectionManager);

        mBackupDataSource = new ArrayDeque<>(mBackupData.keySet());
        when(mBackupDataInput.readNextHeader())
                .then((Answer<Boolean>) invocation -> !mBackupDataSource.isEmpty());
        when(mBackupDataInput.getKey())
                .then((Answer<String>) invocation -> mBackupDataSource.poll());
        when(mBackupDataInput.getDataSize()).thenReturn(0);

        mBackupDataDump = new HashSet<>();
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        when(mBackupDataOutput.writeEntityHeader(keyCaptor.capture(), anyInt()))
                .then(
                        (Answer<Void>)
                                invocation -> {
                                    mBackupDataDump.add(keyCaptor.getValue());
                                    return null;
                                });

        mRestoreTask = new PerformUnifiedRestoreTask(mBackupManagerService, mTransportConnection,
                V_TO_U_ALLOWLIST, V_TO_U_DENYLIST);
    }

    private void populateTestData() {
        mBackupData = new HashMap<>();
        mBackupData.put(INCLUDED_KEY, "1");
        mBackupData.put(EXCLUDED_KEY_1, "2");
        mBackupData.put(EXCLUDED_KEY_2, "3");

        mExcludedkeys = new HashSet<>();
        mExcludedkeys.add(EXCLUDED_KEY_1);
        mExcludedkeys.add(EXCLUDED_KEY_2);
    }

    @Test
    public void setNoRestrictedModePackages_callsTransportAndSetsValue() throws Exception {
        PackageInfo packageInfo1 = new PackageInfo();
        packageInfo1.packageName = "package1";
        PackageInfo packageInfo2 = new PackageInfo();
        packageInfo2.packageName = "package2";
        when(mBackupTransportClient.getPackagesThatShouldNotUseRestrictedMode(any(),
                anyInt())).thenReturn(Set.of("package1"));

        mRestoreTask.setNoRestrictedModePackages(mBackupTransportClient,
                new PackageInfo[]{packageInfo1, packageInfo2});

        verify(mBackupAgentConnectionManager).setNoRestrictedModePackages(
                eq(Set.of("package1")),
                eq(BackupAnnotations.OperationType.RESTORE));
    }

    @Test
    public void testFilterExcludedKeys() throws Exception {
        when(mBackupManagerService.getExcludedRestoreKeys(eq(PACKAGE_NAME)))
                .thenReturn(mExcludedkeys);

        mRestoreTask.filterExcludedKeys(PACKAGE_NAME, mBackupDataInput, mBackupDataOutput);

        // Verify only the correct were written into BackupDataOutput object.
        Set<String> allowedBackupKeys = new HashSet<>(mBackupData.keySet());
        allowedBackupKeys.removeAll(mExcludedkeys);
        assertEquals(allowedBackupKeys, mBackupDataDump);
    }

    @Test
    public void testGetExcludedKeysForPackage_alwaysReturnsLatestKeys() {
        Set<String> firstExcludedKeys = new HashSet<>(Collections.singletonList(EXCLUDED_KEY_1));
        when(mBackupManagerService.getExcludedRestoreKeys(eq(PACKAGE_NAME)))
                .thenReturn(firstExcludedKeys);
        assertEquals(firstExcludedKeys, mRestoreTask.getExcludedKeysForPackage(PACKAGE_NAME));

        Set<String> secondExcludedKeys =
                new HashSet<>(Arrays.asList(EXCLUDED_KEY_1, EXCLUDED_KEY_2));
        when(mBackupManagerService.getExcludedRestoreKeys(eq(PACKAGE_NAME)))
                .thenReturn(secondExcludedKeys);
        assertEquals(secondExcludedKeys, mRestoreTask.getExcludedKeysForPackage(PACKAGE_NAME));
    }

    @Test
    public void testStageBackupData_stageForNonSystemPackageWithKeysToExclude() {
        when(mBackupManagerService.getExcludedRestoreKeys(eq(NON_SYSTEM_PACKAGE_NAME)))
                .thenReturn(mExcludedkeys);

        assertTrue(mRestoreTask.shouldStageBackupData(NON_SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testStageBackupData_stageForNonSystemPackageWithNoKeysToExclude() {
        when(mBackupManagerService.getExcludedRestoreKeys(any()))
                .thenReturn(Collections.emptySet());

        assertTrue(mRestoreTask.shouldStageBackupData(NON_SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testStageBackupData_doNotStageForSystemPackageWithNoKeysToExclude() {
        when(mBackupManagerService.getExcludedRestoreKeys(any()))
                .thenReturn(Collections.emptySet());

        assertFalse(mRestoreTask.shouldStageBackupData(SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testStageBackupData_stageForSystemPackageWithKeysToExclude() {
        when(mBackupManagerService.getExcludedRestoreKeys(eq(SYSTEM_PACKAGE_NAME)))
                .thenReturn(mExcludedkeys);

        assertTrue(mRestoreTask.shouldStageBackupData(SYSTEM_PACKAGE_NAME));
    }

    @Test
    public void testFailedKeyValueRestore_continueAfterFeatureEnabled_nextStateIsRunningQueue()
            throws TransportNotAvailableException, RemoteException {
        DeviceConfig.setProperty(
                "backup_and_restore",
                "unified_restore_continue_after_transport_failure_in_kv_restore",
                "true",
                false);

        setupForRestoreKeyValueState(BackupTransport.TRANSPORT_ERROR);

        mRestoreTask.setCurrentUnifiedRestoreStateForTesting(UnifiedRestoreState.RESTORE_KEYVALUE);
        mRestoreTask.setStateDirForTesting(mContext.getCacheDir());

        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "test.package.name";
        mRestoreTask.initiateOneRestoreForTesting(testPackageInfo, 0L);
        assertTrue(
                mRestoreTask.getCurrentUnifiedRestoreStateForTesting()
                        == UnifiedRestoreState.RUNNING_QUEUE);
    }

    @Test
    public void testFailedKeyValueRestore_continueAfterFeatureDisabled_nextStateIsFinal()
            throws RemoteException, TransportNotAvailableException {
        DeviceConfig.setProperty(
                "backup_and_restore",
                "unified_restore_continue_after_transport_failure_in_kv_restore",
                "false",
                false);

        setupForRestoreKeyValueState(BackupTransport.TRANSPORT_ERROR);

        mRestoreTask.setCurrentUnifiedRestoreStateForTesting(UnifiedRestoreState.RESTORE_KEYVALUE);
        mRestoreTask.setStateDirForTesting(mContext.getCacheDir());

        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "test.package.name";
        mRestoreTask.initiateOneRestoreForTesting(testPackageInfo, 0L);
        assertTrue(
                mRestoreTask.getCurrentUnifiedRestoreStateForTesting()
                        == UnifiedRestoreState.FINAL);
    }

    @Test
    public void testCreateVToUList_listSettingIsNull_returnEmptyList() {
        List<String> expectedEmptyList = new ArrayList<>();

        List<String> list = mRestoreTask.createVToUList(null);

        assertEquals(list, expectedEmptyList);
    }

    @Test
    public void testCreateVToUList_listIsNotNull_returnCorrectList() {
        List<String> expectedList = Arrays.asList("a", "b", "c");
        String listString = "a,b,c";

        List<String> list = mRestoreTask.createVToUList(listString);

        assertEquals(list, expectedList);
    }

    @Test
    public void testIsVToUDowngrade_vToUFlagIsOffAndTargetIsUSourceIsV_returnFalse() {
        mSetFlagsRule.disableFlags(
                Flags.FLAG_ENABLE_V_TO_U_RESTORE_FOR_SYSTEM_COMPONENTS_IN_ALLOWLIST);

        boolean isVToUDowngrade = mRestoreTask.isVToUDowngrade(
                Build.VERSION_CODES.VANILLA_ICE_CREAM, Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        assertFalse(isVToUDowngrade);
    }

    @Test
    public void testIsVToUDowngrade_vToUFlagIsOnAndTargetIsUSourceIsV_returnTrue() {
        mSetFlagsRule.enableFlags(
                Flags.FLAG_ENABLE_V_TO_U_RESTORE_FOR_SYSTEM_COMPONENTS_IN_ALLOWLIST);

        boolean isVToUDowngrade = mRestoreTask.isVToUDowngrade(
                Build.VERSION_CODES.VANILLA_ICE_CREAM, Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        assertTrue(isVToUDowngrade);
    }

    @Test
    public void testIsVToUDowngrade_vToUFlagIsOnAndSourceIsNotV_returnFalse() {
        mSetFlagsRule.enableFlags(
                Flags.FLAG_ENABLE_V_TO_U_RESTORE_FOR_SYSTEM_COMPONENTS_IN_ALLOWLIST);

        boolean isVToUDowngrade = mRestoreTask.isVToUDowngrade(Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                Build.VERSION_CODES.UPSIDE_DOWN_CAKE);

        assertFalse(isVToUDowngrade);
    }

    @Test
    public void testIsVToUDowngrade_vToUFlagIsOnAndTargetIsNotU_returnFalse() {
        mSetFlagsRule.enableFlags(
                Flags.FLAG_ENABLE_V_TO_U_RESTORE_FOR_SYSTEM_COMPONENTS_IN_ALLOWLIST);

        boolean isVToUDowngrade = mRestoreTask.isVToUDowngrade(
                Build.VERSION_CODES.VANILLA_ICE_CREAM, Build.VERSION_CODES.VANILLA_ICE_CREAM);

        assertFalse(isVToUDowngrade);
    }


    @Test
    public void testIsEligibleForVToUDowngrade_pkgIsNotOnAllowlist_returnFalse() {
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "pkg";
        testPackageInfo.applicationInfo = new ApplicationInfo();
        // restoreAnyVersion flag is off
        testPackageInfo.applicationInfo.flags = 0;

        boolean eligibilityCriteria = mRestoreTask.isPackageEligibleForVToURestore(testPackageInfo);

        assertFalse(eligibilityCriteria);
    }

    @Test
    public void testIsEligibleForVToUDowngrade_pkgIsOnAllowlist_returnTrue() {
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "pkg1";
        testPackageInfo.applicationInfo = new ApplicationInfo();
        // restoreAnyVersion flag is off
        testPackageInfo.applicationInfo.flags = 0;

        boolean eligibilityCriteria = mRestoreTask.isPackageEligibleForVToURestore(testPackageInfo);

        assertTrue(eligibilityCriteria);
    }

    @Test
    public void testIsEligibleForVToUDowngrade_pkgIsNotOnDenyList_returnTrue() {
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "pkg";
        testPackageInfo.applicationInfo = new ApplicationInfo();
        // restoreAnyVersion flag is on
        testPackageInfo.applicationInfo.flags = ApplicationInfo.FLAG_RESTORE_ANY_VERSION;

        boolean eligibilityCriteria = mRestoreTask.isPackageEligibleForVToURestore(testPackageInfo);

        assertTrue(eligibilityCriteria);
    }

    @Test
    public void testIsEligibleForVToUDowngrade_pkgIsOnDenyList_returnFalse() {
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "pkg2";
        testPackageInfo.applicationInfo = new ApplicationInfo();
        // restoreAnyVersion flag is on
        testPackageInfo.applicationInfo.flags = ApplicationInfo.FLAG_RESTORE_ANY_VERSION;

        boolean eligibilityCriteria = mRestoreTask.isPackageEligibleForVToURestore(testPackageInfo);

        assertFalse(eligibilityCriteria);
    }

    @Test
    @EnableFlags({Flags.FLAG_ENABLE_SKIP_RESTORE_FINISHED_WHEN_NULL_AGENT})
    public void restoreFinished_nullAgent_skipFlagOn_doesNotThrow() throws Exception {
        setupForRestoreKeyValueState(BackupTransport.TRANSPORT_ERROR);
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "test.package.name";
        mRestoreTask.setCurrentPackageForTesting(testPackageInfo);
        mRestoreTask.setStateDirForTesting(mContext.getCacheDir());
        mRestoreTask.initiateOneRestoreForTesting(testPackageInfo, 0L);

        mRestoreTask.restoreFinished();

        assertEquals(
                UnifiedRestoreState.RUNNING_QUEUE,
                mRestoreTask.getCurrentUnifiedRestoreStateForTesting());
    }

    @Test
    @DisableFlags({Flags.FLAG_ENABLE_SKIP_RESTORE_FINISHED_WHEN_NULL_AGENT})
    public void restoreFinished_nullAgent_skipFlagOff_callsCleanupAfterFailure() throws Exception {
        setupForRestoreKeyValueState(BackupTransport.TRANSPORT_ERROR);
        PackageInfo testPackageInfo = new PackageInfo();
        testPackageInfo.packageName = "test.package.name";
        mRestoreTask.setCurrentPackageForTesting(testPackageInfo);
        mRestoreTask.setStateDirForTesting(mContext.getCacheDir());
        mRestoreTask.initiateOneRestoreForTesting(testPackageInfo, 0L);

        mRestoreTask.restoreFinished();

        verify(mBackupManagerService)
                .clearApplicationDataAfterRestoreFailure(eq(testPackageInfo.packageName));
    }

    @Test
    public void testConstructor_preservesPackageOrder() throws Exception {
        String[] packagesToRestore = new String[] {
                "package.c",
                SYSTEM_PACKAGE_NAME,
                "package.a",
                UserBackupManagerService.SETTINGS_PACKAGE,
                "package.b"
        };

        PackageManager packageManager = Mockito.mock(PackageManager.class);
        when(mBackupManagerService.getPackageManager()).thenReturn(packageManager);
        when(mBackupManagerService.getUserId()).thenReturn(0);

        BackupEligibilityRules eligibilityRules = Mockito.mock(BackupEligibilityRules.class);
        when(eligibilityRules.appIsEligibleForBackup(any())).thenReturn(true);
        // Ensure packages aren't skipped if the Flag.enableSkippingRestoreLaunchedApps() is on.
        when(eligibilityRules.isAppEligibleForRestore(any())).thenReturn(true);

        for (String pkg : packagesToRestore) {
            PackageInfo pi = new PackageInfo();
            pi.packageName = pkg;
            pi.applicationInfo = new ApplicationInfo();
            pi.applicationInfo.packageName = pkg;
            when(packageManager.getPackageInfoAsUser(eq(pkg), anyInt(), anyInt())).thenReturn(pi);
        }

        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(BackupAgentTimeoutParameters.class));

        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L,   /* restoreSetToken */
                null,   /* targetPackage */
                0,      /* pmToken */
                false,  /* isFullSystemRestore */
                packagesToRestore,
                Mockito.mock(OnTaskFinishedListener.class),
                eligibilityRules
        );

        List<String> actualPackageNames = new ArrayList<>();
        for (PackageInfo info : task.getAcceptedPackagesForTesting()) {
            actualPackageNames.add(info.packageName);
        }
        assertEquals(Arrays.asList(packagesToRestore), actualPackageNames);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_initialState_notifiesShortcutService() throws Exception {
        BackupEligibilityRules eligibilityRules = Mockito.mock(BackupEligibilityRules.class);
        when(eligibilityRules.appIsEligibleForBackup(any())).thenReturn(true);
        when(eligibilityRules.isAppEligibleForRestore(any())).thenReturn(true);

        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));

        PackageManager pm = Mockito.mock(PackageManager.class);
        when(mBackupManagerService.getPackageManager()).thenReturn(pm);

        PackageInfo info1 = new PackageInfo();
        info1.packageName = "package.one";
        info1.applicationInfo = new ApplicationInfo();
        when(pm.getPackageInfoAsUser(eq("package.one"), anyInt(), anyInt())).thenReturn(info1);

        PackageInfo info2 = new PackageInfo();
        info2.packageName = "package.two";
        info2.applicationInfo = new ApplicationInfo();
        when(pm.getPackageInfoAsUser(eq("package.two"), anyInt(), anyInt())).thenReturn(info2);

        String[] packagesToRestore = new String[] {"package.one", "package.two"};

        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L,   /* restoreSetToken */
                null,   /* targetPackage */
                0,      /* pmToken */
                true,   /* isFullSystemRestore */
                packagesToRestore,
                Mockito.mock(OnTaskFinishedListener.class),
                eligibilityRules
        );

        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);

        try {
            task.notifyShortcutServiceForSystemRestore();
            verify(shortcutService).systemRestoreStarting(
                    eq(Arrays.asList("package.one", "package.two")), anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testNotSystemRestore_initialState_doesNotNotifyShortcutService() throws Exception {
        BackupEligibilityRules eligibilityRules = Mockito.mock(BackupEligibilityRules.class);
        when(eligibilityRules.appIsEligibleForBackup(any())).thenReturn(true);
        when(eligibilityRules.isAppEligibleForRestore(any())).thenReturn(true);

        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PackageInfo targetPkg = new PackageInfo();
        targetPkg.packageName = "test.package";
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L,   /* restoreSetToken */
                targetPkg,   /* targetPackage */
                0,      /* pmToken */
                false,   /* isFullSystemRestore */
                null,
                Mockito.mock(OnTaskFinishedListener.class),
                eligibilityRules
        );

        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);

        try {
            task.notifyShortcutServiceForSystemRestore();
            verify(shortcutService, never()).systemRestoreStarting(any(), anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_initialState_flagDisabled_doesNotNotifyShortcutService()
            throws Exception {
        BackupEligibilityRules eligibilityRules = Mockito.mock(BackupEligibilityRules.class);
        when(eligibilityRules.appIsEligibleForBackup(any())).thenReturn(true);
        when(eligibilityRules.isAppEligibleForRestore(any())).thenReturn(true);

        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PackageInfo targetPkg = new PackageInfo();
        targetPkg.packageName = "test.package";
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L,   /* restoreSetToken */
                targetPkg,   /* targetPackage */
                0,      /* pmToken */
                true,   /* isFullSystemRestore */
                null,
                Mockito.mock(OnTaskFinishedListener.class),
                eligibilityRules
        );

        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);

        try {
            task.notifyShortcutServiceForSystemRestore();
            verify(shortcutService, never()).systemRestoreStarting(any(), anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }
    @Test
    @EnableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_finished_notifiesShortcutService() throws Exception {
        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L, null, 0, true, new String[] {},
                Mockito.mock(OnTaskFinishedListener.class),
                null
        );
        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);
        try {
            task.notifyShortcutServiceForSystemRestoreFinished();
            verify(shortcutService).systemRestoreFinished(anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_finished_flagDisabled_doesNotNotifyShortcutService()
            throws Exception {
        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L, null, 0, true, new String[] {},
                Mockito.mock(OnTaskFinishedListener.class),
                null
        );
        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);
        try {
            task.notifyShortcutServiceForSystemRestoreFinished();
            verify(shortcutService, never()).systemRestoreFinished(anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_packageRestoreFinished_notifiesShortcutService()
            throws Exception {
        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L, null, 0, true, new String[] {},
                Mockito.mock(OnTaskFinishedListener.class),
                null
        );
        PackageInfo pkgInfo = new PackageInfo();
        pkgInfo.packageName = "test.package";
        task.setCurrentPackageForTesting(pkgInfo);

        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);
        try {
            task.notifyShortcutServiceForPackageRestoreFinished();
            verify(shortcutService).packageRestoreFinished(eq("test.package"), anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PENDING_RESTORE_SHORTCUT_SYNC_SUPPRESSION)
    public void testSystemRestore_packageRestoreFinished_flagDisabled_doesNotNotifyShortcutService()
            throws Exception {
        when(mBackupManagerService.getAgentTimeoutParameters())
                .thenReturn(Mockito.mock(
                        com.android.server.backup.BackupAgentTimeoutParameters.class));
        PerformUnifiedRestoreTask task = new PerformUnifiedRestoreTask(
                mBackupManagerService,
                Mockito.mock(OperationStorage.class),
                mTransportConnection,
                Mockito.mock(IRestoreObserver.class),
                Mockito.mock(IBackupManagerMonitor.class),
                123L, null, 0, true, new String[] {},
                Mockito.mock(OnTaskFinishedListener.class),
                null
        );
        PackageInfo pkgInfo = new PackageInfo();
        pkgInfo.packageName = "test.package";
        task.setCurrentPackageForTesting(pkgInfo);

        ShortcutServiceInternal shortcutService = Mockito.mock(ShortcutServiceInternal.class);
        LocalServices.addService(ShortcutServiceInternal.class, shortcutService);
        try {
            task.notifyShortcutServiceForPackageRestoreFinished();
            verify(shortcutService, never()).packageRestoreFinished(any(), anyInt());
        } finally {
            LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        }
    }
    private void setupForRestoreKeyValueState(int transportStatus)
            throws RemoteException, TransportNotAvailableException {
        // Mock BackupHandler to do nothing when executeNextState() is called
        BackupHandler backupHandler = Mockito.mock(BackupHandler.class);
        when(backupHandler.obtainMessage(anyInt(), any())).thenReturn(new Message());
        when(backupHandler.sendMessage(any())).thenReturn(true);

        // Return cache directory for any bookkeeping or maintaining persistent state.
        when(mBackupManagerService.getDataDir()).thenReturn(mContext.getCacheDir());
        when(mBackupManagerService.getBackupHandler()).thenReturn(backupHandler);

        BackupTransportClient transport = Mockito.mock(BackupTransportClient.class);
        when(transport.getRestoreData(any())).thenReturn(transportStatus);
        when(mTransportConnection.connectOrThrow(any())).thenReturn(transport);
    }
}
