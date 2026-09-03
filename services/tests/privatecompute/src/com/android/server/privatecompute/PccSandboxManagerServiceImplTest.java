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

package com.android.server.privatecompute;

import static android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES;
import static android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_AUDIT_LOG_PCC_TO_PCS_LOGGING;

import static com.google.common.util.concurrent.MoreExecutors.newDirectExecutorService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.ondeviceintelligence.OnDeviceIntelligenceManager;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.AuditLogDataQuery;
import android.app.privatecompute.AuditLogMetadata;
import android.app.privatecompute.DataMigrationToPccService;
import android.app.privatecompute.EgressResponse;
import android.app.privatecompute.IAuditLogDataCallback;
import android.app.privatecompute.IAuditLogMetadataCallback;
import android.app.privatecompute.IAuditModeStatusListener;
import android.app.privatecompute.IDataMigrationToPccService;
import android.app.privatecompute.IEgressCallback;
import android.app.privatecompute.IEgressReceiver;
import android.app.privatecompute.IMigrationRequestResultReceiver;
import android.app.privatecompute.IMigrationRequestResultSender;
import android.app.privatecompute.IPccSandboxManagerNative;
import android.app.privatecompute.IResultCallback;
import android.app.privatecompute.MigrationException;
import android.app.privatecompute.MigrationRequestResult;
import android.app.privatecompute.PccEgressException;
import android.app.privatecompute.PccSandboxManager;
import android.app.privatecompute.flags.Flags;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.os.PermissionEnforcer;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.permission.PermissionCheckerManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;
import com.android.server.privatecompute.PccSandboxManagerServiceImpl.Injector;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.File;
import java.io.FileDescriptor;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/** Unit tests for {@link PccSandboxManagerServiceImpl}. */
@RunWith(AndroidJUnit4.class)
@DisableFlags(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public class PccSandboxManagerServiceImplTest {
    private static final int TEST_UID = 10123;
    private static final int TEST_TARGET_UID = 10456;
    private static final String TEST_PACKAGE_NAME = "com.example.foo";
    private static final String ANOTHER_PACKAGE_NAME = "com.example.bar";
    private static final String TEST_SERVICE_CLASS = "com.example.foo.MigrationService";
    private static final long TEST_ELAPSED_REALTIME = 1000L;
    private static final String TEST_SESSION_ID = "test-session-id";
    private static final String TEST_QUERY_STRING = "query";
    private static final String TEST_QUERY_REQUEST = "Test Query Request";
    private static final String TEST_QUERY_RESPONSE = "Test Query Response";

    @Rule(order = 0)
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule(order = 1)
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule(order = 2) public MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Rule(order = 3) public TemporaryFolder mLogFolderUser1 = new TemporaryFolder();
    @Rule(order = 4) public TemporaryFolder mLogFolderUser2 = new TemporaryFolder();

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;

    @Mock private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private Handler mHandler;
    @Mock
    private IMigrationRequestResultReceiver mCallback;
    @Mock private AlarmManager mAlarmManager;
    @Mock private Looper mBackgroundLooper;

    @Mock private Injector mInjector;
    @Mock private PccSandboxManagerInternal mInternal;
    @Mock private EgressValidationHelper mEgressValidationHelperInternal;
    @Mock private EgressReminderHandler mEgressReminderHandler;
    @Mock private EgressReminderDatabaseHandler mEgressReminderDatabaseHandler;
    @Mock private EgressReminderNotifier mEgressReminderNotifier;
    @Mock private RoleManager mRoleManager;
    @Mock private KeyguardManager mKeyguardManager;
    private AuditLogDatabaseManager mDatabaseManager;

    private File mAuditLogDirUser1;
    private File mAuditLogDirUser2;
    private FakePermissionEnforcer mPermissionEnforcer;
    private PccSandboxManagerServiceImpl mService;

    @Before
    public void setUp() throws Exception {
        mAuditLogDirUser1 = mLogFolderUser1.newFolder();
        mAuditLogDirUser2 = mLogFolderUser2.newFolder();
        mPermissionEnforcer =
                new FakePermissionEnforcer() {
                    @Override
                    @SuppressWarnings("DirectInvocationOnMock")
                    protected int checkPermission(String permission, int pid, int uid) {
                        if (uid == Process.SYSTEM_UID
                                || uid == Process.ROOT_UID
                                || uid == Process.SHELL_UID) {
                            return PermissionCheckerManager.PERMISSION_GRANTED;
                        }
                        String[] pkgs =
                                mPackageManager.getPackagesForUid(mInjector.getCallingUid());
                        if (pkgs != null) {
                            for (String pkg : pkgs) {
                                if (mPackageManager.checkPermission(permission, pkg)
                                        == PackageManager.PERMISSION_GRANTED) {
                                    return PermissionCheckerManager.PERMISSION_GRANTED;
                                }
                            }
                        }
                        return super.checkPermission(permission, pid, uid);
                    }
                };
        when(mContext.getSystemServiceName(PermissionEnforcer.class))
                .thenReturn(Context.PERMISSION_ENFORCER_SERVICE);
        when(mContext.getSystemService(Context.PERMISSION_ENFORCER_SERVICE))
                .thenReturn(mPermissionEnforcer);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mPackageManager.getPackageUidAsUser(anyString(), anyInt(), anyInt()))
                .thenReturn(TEST_TARGET_UID);
        when(mContext.getSystemService(RoleManager.class)).thenReturn(mRoleManager);

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = TEST_PACKAGE_NAME;
        resolveInfo.serviceInfo.name = "TestService";
        resolveInfo.serviceInfo.applicationInfo = new ApplicationInfo();
        resolveInfo.serviceInfo.applicationInfo.uid = TEST_TARGET_UID;
        when(mPackageManager.resolveServiceAsUser(any(), anyInt(), anyInt()))
                .thenReturn(resolveInfo);
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mContext.getSystemService(KeyguardManager.class)).thenReturn(mKeyguardManager);
        when(mKeyguardManager.isKeyguardLocked()).thenReturn(false);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
        LocalServices.addService(
                EgressValidationHelperInternal.class, mEgressValidationHelperInternal);
        when(mPackageManagerInternal.getPackageUid(anyString(), anyLong(), anyInt()))
                .thenReturn(TEST_TARGET_UID);
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mInjector.getHandler(any())).thenReturn(mHandler);
        when(mInjector.getAlarmManager(any())).thenReturn(mAlarmManager);
        when(mInjector.getBackgroundLooper()).thenReturn(mBackgroundLooper);
        when(mInjector.getElapsedRealtime()).thenReturn(TEST_ELAPSED_REALTIME);
        when(mInjector.getExecutorService()).thenAnswer(inv -> newDirectExecutorService());
        when(mInjector.getIoExecutorService()).thenAnswer(inv -> newDirectExecutorService());
        when(mInjector.getAuditLogFilesDirectory(anyInt())).thenReturn(mAuditLogDirUser1);
        when(mInjector.getAuditLogFilesDirectory(eq(10))).thenReturn(mAuditLogDirUser2);
        doCallRealMethod().when(mInjector).deleteAuditLogFilesFlatFiles(anyInt());
        when(mInjector.getUnlockedUserIds()).thenReturn(new int[] {0});
        when(mInjector.getPermissionEnforcer(any())).thenReturn(mPermissionEnforcer);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mInjector.getCurrentUser()).thenReturn(0);

        AuditLogDatabaseManager.Injector dbManagerInjector =
                new AuditLogDatabaseManager.Injector() {
                    @Override
                    File getAuditLogFilesDirectory(int userId) {
                        if (userId == 10) {
                            return mAuditLogDirUser2;
                        }
                        return mAuditLogDirUser1;
                    }

                    @Override
                    ExecutorService createExecutor() {
                        return newDirectExecutorService();
                    }
                };
        mDatabaseManager =
                org.mockito.Mockito.spy(new AuditLogDatabaseManager(mContext, dbManagerInjector));
        when(mInjector.getDatabaseManager(any())).thenReturn(mDatabaseManager);
        when(mEgressReminderHandler.getDatabaseHandler())
                .thenReturn(mEgressReminderDatabaseHandler);
        when(mEgressReminderHandler.getNotifier())
                .thenReturn(mEgressReminderNotifier);
        mService =
                new PccSandboxManagerServiceImpl(
                        mContext,
                        mEgressValidationHelperInternal,
                        mEgressReminderHandler,
                        mInjector);
        mService.setPccSandboxManagerInternal(mInternal);
    }

    @After
    public void tearDown() throws Exception {
        EgressReceiverServiceConnection.clearActiveConnections();
        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWhenUserUnlocked_logsAreDeleted() throws Exception {
        mAuditLogDirUser1.mkdirs();
        mAuditLogDirUser2.mkdirs();
        File file1 = new File(mAuditLogDirUser1, "audit_log.0.bin");
        File file2 = new File(mAuditLogDirUser2, "audit_log.0.bin");
        file1.createNewFile();
        file2.createNewFile();
        assertTrue(mAuditLogDirUser1.exists());
        assertTrue(mAuditLogDirUser2.exists());
        assertTrue(file1.exists());
        assertTrue(file2.exists());
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(
                receiverCaptor.capture(),
                argThat(filter -> filter != null
                        && filter.hasAction(Intent.ACTION_USER_UNLOCKED)),
                any(),
                any(Handler.class));
        BroadcastReceiver receiver = receiverCaptor.getValue();

        // Act: User 10 is unlocked.
        Intent intent = new Intent(Intent.ACTION_USER_UNLOCKED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, 10);
        receiver.onReceive(mContext, intent);
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        verify(mInjector).deleteAuditLogFilesFlatFiles(10);
        // Folders are not deleted
        assertTrue(mAuditLogDirUser1.exists());
        assertTrue(mAuditLogDirUser2.exists());
        assertTrue(file1.exists());  // User 0's file is not deleted
        assertFalse(file2.exists()); // User 10's file is deleted
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWhenUserStopped_databaseIsClosed() throws Exception {
        // Arrange: Mock audit mode enabled and getCallingUid for user 10.
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        int targetUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        when(mInjector.getCallingUid()).thenReturn(targetUidForUser10);
        when(mPackageManager.getPackagesForUid(targetUidForUser10))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManagerInternal.isSameApp(
                TEST_PACKAGE_NAME, targetUidForUser10, 10)).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetUidForUser10);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);

        // Act: Trigger write to audit log to create AuditModeContext
        // and database handler for user 10.
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_UNKNOWN);
        mService.writeToAuditLog(bundle, TEST_PACKAGE_NAME);

        // Verify that database manager was called to get database handler for user 10.
        verify(mDatabaseManager).getUserDatabaseHandler(eq(10));

        // Act: Trigger onUserStopped for user 10.
        mService.onUserStopped(10);

        // Wait for executor service to finish.
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        // Verify that database manager was called to remove user 10.
        verify(mDatabaseManager).removeUser(10);
    }

    @Test
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @EnableFlags({
        FLAG_ENABLE_PCC_AUDITABILITY_UPDATES,
        "android.app.privatecompute.flags.enable_intent_classification"
    })
    public void testWhenUserUnlocked_callsContentProtectionHandler() throws Exception {
        OnDeviceIntelligenceManager odim =
                mock(OnDeviceIntelligenceManager.class);
        when(mContext.getSystemService(OnDeviceIntelligenceManager.class))
                .thenReturn(odim);

        // Verify receiver is NOT registered when flag is enabled.
        verify(mContext, never()).registerReceiverForAllUsers(
                any(),
                argThat(filter -> filter != null
                        && filter.hasAction(Intent.ACTION_USER_UNLOCKED)),
                any(),
                any(Handler.class));

        // Act: User SYSTEM (0) is unlocked via SystemService.
        mService.onUserUnlocked(UserHandle.USER_SYSTEM);

        // Wait for the executor to finish.
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        // Verify that ContentProtectionHandler tried to fetch the model, which means it was called!
        verify(mContext).getSystemService(OnDeviceIntelligenceManager.class);
        verify(odim).fetchContentProtectionModel(any(), any());

        // Verify that no cleanup was called on unlock when flag is enabled!
        verify(mDatabaseManager, never()).deleteNonLimitedDataAndVacuumAsync(anyInt());
        verify(mInjector, never()).deleteAuditLogFilesFlatFiles(anyInt());
    }

    @Test
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    @EnableFlags("android.app.privatecompute.flags.enable_intent_classification")
    public void testWhenUserUnlocked_callsContentProtectionHandler_flagDisabled() throws Exception {
        OnDeviceIntelligenceManager odim =
                mock(OnDeviceIntelligenceManager.class);
        when(mContext.getSystemService(OnDeviceIntelligenceManager.class))
                .thenReturn(odim);

        // Capture receiver registered when flag is disabled.
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(
                receiverCaptor.capture(),
                argThat(filter -> filter != null
                        && filter.hasAction(Intent.ACTION_USER_UNLOCKED)),
                any(),
                any(Handler.class));
        BroadcastReceiver receiver = receiverCaptor.getValue();

        // Act: User SYSTEM (0) is unlocked via broadcast.
        Intent intent = new Intent(Intent.ACTION_USER_UNLOCKED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_SYSTEM);
        receiver.onReceive(mContext, intent);

        // Wait for the executor to finish.
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        // Verify that ContentProtectionHandler tried to fetch the model, which means it was called!
        verify(mContext).getSystemService(OnDeviceIntelligenceManager.class);
        verify(odim).fetchContentProtectionModel(any(), any());

        // Verify that clearAuditFlatFilesForUser was called
        // (which calls deleteAuditLogFilesFlatFiles)!
        verify(mInjector).deleteAuditLogFilesFlatFiles(eq(UserHandle.USER_SYSTEM));

        // Verify that deleteNonLimitedDataAndVacuumAsync was NOT called!
        verify(mDatabaseManager, never()).deleteNonLimitedDataAndVacuumAsync(anyInt());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testEnableTrustInstrumentedClients_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"enable-trust-instrumented-clients"}, null, null);
        verify(mInternal).setTrustInstrumentedClients(true);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testDisableTrustInstrumentedClients_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"disable-trust-instrumented-clients"}, null, null);
        verify(mInternal).setTrustInstrumentedClients(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testEnableTrustInstrumentedClients_withArg_trustsPackage() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"enable-trust-instrumented-clients", "com.example.test"}, null, null);
        verify(mInternal).addTrustedInstrumentedPackage("com.example.test");
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testDisableTrustInstrumentedClients_withArg_removesPackage() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"disable-trust-instrumented-clients", "com.example.test"}, null, null);
        verify(mInternal).removeTrustedInstrumentedPackage("com.example.test");
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testEnableTrustInstrumentedClients_withArg_flagDisabled_globallyTrusts() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"enable-trust-instrumented-clients", "com.example.test"}, null, null);
        verify(mInternal).setTrustInstrumentedClients(true);
        verify(mInternal, never()).addTrustedInstrumentedPackage(anyString());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testDisableTrustInstrumentedClients_withArg_flagDisabled_globallyDisables() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"disable-trust-instrumented-clients", "com.example.test"}, null, null);
        verify(mInternal).setTrustInstrumentedClients(false);
        verify(mInternal, never()).removeTrustedInstrumentedPackage(anyString());
    }

    @Test
    public void testTriggerEgressReminder_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getCurrentUser()).thenReturn(10);
        String customFeature = "Custom Feature";
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"trigger-egress-reminder", customFeature}, null, null);

        verify(mEgressReminderNotifier).showNotification(eq(10), eq(customFeature));
    }

    @Test
    public void testTriggerEgressReminder_withUserId_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"trigger-egress-reminder",
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE, "10"},
                null, null);
        verify(mEgressReminderNotifier).showNotification(
                eq(10), eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE));
    }

    @Test
    public void testGetEgressReminderState_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        EgressReminderState state = new EgressReminderState(
                10, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                true, false, 1000L, 2000L);
        when(mEgressReminderDatabaseHandler.getReminderStates(
                eq(10),
                eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)))
                .thenReturn(List.of(state));

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"get-egress-reminder-state",
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE, "10"},
                null, null);
        verify(mEgressReminderDatabaseHandler).getReminderStates(
                eq(10),
                eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE));
    }

    @Test
    public void testGetEgressReminderState_withCustomFeature_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getCurrentUser()).thenReturn(0);
        String customFeature = "Custom Feature";
        EgressReminderState state =
                new EgressReminderState(0, customFeature, true, false, 1000L, 2000L);
        when(mEgressReminderDatabaseHandler.getReminderStates(eq(0), eq(customFeature)))
                .thenReturn(List.of(state));

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"get-egress-reminder-state", customFeature}, null, null);
        verify(mEgressReminderDatabaseHandler).getReminderStates(eq(0), eq(customFeature));
    }

    @Test
    public void testSetEgressReminderTimestamps_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-egress-reminder-timestamps",
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                        "1000", "2000", "10"}, null, null);
        verify(mEgressReminderDatabaseHandler).recordEgress(
                eq(10),
                eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE),
                eq(2000L),
                eq(PccSandboxManagerServiceImpl.DEFAULT_ASSISTANT));
        verify(mEgressReminderDatabaseHandler).recordReminderShown(
                eq(10),
                eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE),
                eq(1000L));
    }

    @Test
    public void testSetEgressReminderTimestamps_withCustomFeature_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getCurrentUser()).thenReturn(0);
        String customFeature = "Custom Feature";

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-egress-reminder-timestamps", customFeature, "1000", "2000"},
                null, null);
        verify(mEgressReminderDatabaseHandler).recordEgress(
                eq(0),
                eq(customFeature),
                eq(2000L),
                eq(PccSandboxManagerServiceImpl.DEFAULT_ASSISTANT));
        verify(mEgressReminderDatabaseHandler).recordReminderShown(
                eq(0),
                eq(customFeature),
                eq(1000L));
    }

    @Test
    public void testClearEgressReminderState_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"clear-egress-reminder-state", "10"}, null, null);
        verify(mEgressReminderDatabaseHandler).deleteUser(eq(10));
    }

    @Test
    public void testRunReminderEvaluation_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"run-reminder-evaluation"}, null, null);
        verify(mEgressReminderHandler).evaluateReminders();
    }

    @Test
    public void testSimulateUserPresent_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getCurrentUser()).thenReturn(0);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"simulate-user-present"},
                null,
                null);
        verify(mEgressReminderHandler).handleUserUnlocked(eq(0));
    }

    @Test
    public void testSimulateUserPresent_withUserId_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"simulate-user-present", "10"},
                null,
                null);
        verify(mEgressReminderHandler).handleUserUnlocked(eq(10));
    }

    @Test
    public void testSimulateUserPresent_invalidUserId_returnsError() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"simulate-user-present", "invalid_id"},
                null,
                null);
        verify(mEgressReminderHandler, never()).handleUserUnlocked(anyInt());
    }

    @Test
    public void testSimulateUserPresent_nullHandler_failsGracefully() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        PccSandboxManagerServiceImpl serviceWithoutHandler =
                new PccSandboxManagerServiceImpl(
                        mContext,
                        mEgressValidationHelperInternal,
                        /* egressReminderHandler= */ null,
                        mInjector);
        serviceWithoutHandler.setPccSandboxManagerInternal(mInternal);

        serviceWithoutHandler.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"simulate-user-present"},
                null,
                null);
    }

    @Test
    public void testOnPeriodicCleanup_evaluatesRemindersAndPrunesValidation() {
        mService.onPeriodicCleanup();
        verify(mEgressValidationHelperInternal).pruneStaleData();
        verify(mEgressReminderHandler).evaluateReminders();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testSetupEgressValidationSession_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mEgressValidationHelperInternal.startSession()).thenReturn("session-1", "session-2");

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"setup-egress-validation-session", "10", "2"}, null, null);

        verify(mEgressValidationHelperInternal, times(2)).startSession();
        verify(mEgressValidationHelperInternal).streamHints(eq(10), eq("session-1"), any());
        verify(mEgressValidationHelperInternal).streamHints(eq(10), eq("session-2"), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEndEgressValidationSession_single_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"end-egress-validation-session", "session-1", "10"}, null, null);

        verify(mEgressValidationHelperInternal).endSession(eq(10), eq("session-1"));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEndEgressValidationSession_batchCommaSeparated_shellCommand() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"end-egress-validation-session", "sess1,sess2,sess3", "10"},
                null, null);

        verify(mEgressValidationHelperInternal).endSession(eq(10), eq("sess1"));
        verify(mEgressValidationHelperInternal).endSession(eq(10), eq("sess2"));
        verify(mEgressValidationHelperInternal).endSession(eq(10), eq("sess3"));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testEnableTrustInstrumentedClients_noArg_flagEnabled_fails() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"enable-trust-instrumented-clients"}, null, null);
        verify(mInternal, never()).addTrustedInstrumentedPackage(anyString());
        verify(mInternal, never()).setTrustInstrumentedClients(anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testDisableTrustInstrumentedClients_noArg_flagEnabled_fails() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"disable-trust-instrumented-clients"}, null, null);
        verify(mInternal, never()).removeTrustedInstrumentedPackage(anyString());
        verify(mInternal, never()).setTrustInstrumentedClients(anyBoolean());
    }

    @Test
    public void testEnableTrustInstrumentedClients_notRootOrShell_denied() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"enable-trust-instrumented-clients"}, null, null);
        verify(mInternal, never()).setTrustInstrumentedClients(anyBoolean());
        verify(mInternal, never()).addTrustedInstrumentedPackage(anyString());
    }

    @Test
    public void testAuditStart_notRootOrShell_denied() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        ResultReceiver resultReceiver = mock(ResultReceiver.class);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-start"}, null, resultReceiver);
        verify(resultReceiver).send(eq(-1), any());
    }

    @Test
    public void testAuditStop_notRootOrShell_denied() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        ResultReceiver resultReceiver = mock(ResultReceiver.class);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-stop"}, null, resultReceiver);
        verify(resultReceiver).send(eq(-1), any());
    }

    @Test
    public void testReadIntelligenceAuditLog_notRootOrShell_denied() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        ResultReceiver resultReceiver = mock(ResultReceiver.class);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"read-intelligence-audit-log"}, null, resultReceiver);
        verify(resultReceiver).send(eq(-1), any());
        verify(mContext, never()).getSystemService(KeyguardManager.class);
    }

    @Test
    public void testHelp_notRootOrShell_allowed() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        ResultReceiver resultReceiver = mock(ResultReceiver.class);
        mService.onShellCommand(FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"help"}, null, resultReceiver);
        verify(resultReceiver).send(eq(0), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testAlarmListener_runsCleanupTaskAndReschedules() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());
        // Trigger the first write, which schedules the cleanup task.
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        // Capture the listener.
        ArgumentCaptor<AlarmManager.OnAlarmListener> listenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        // It was called once in writeToAuditLogInternal.
        verify(mAlarmManager, times(1))
                .set(anyInt(), anyLong(), anyString(), listenerCaptor.capture(), any());
        AlarmManager.OnAlarmListener listener = listenerCaptor.getValue();

        // Clear invocations to verify the next run.
        clearInvocations(mAlarmManager);

        // Trigger the alarm.
        listener.onAlarm();

        // Verify alarm is rescheduled.
        verify(mAlarmManager).cancel(any(AlarmManager.OnAlarmListener.class));
        verify(mAlarmManager)
                .set(
                        eq(AlarmManager.ELAPSED_REALTIME),
                        anyLong(),
                        anyString(),
                        eq(listener),
                        any());
    }

    @Test
    public void testIsPrivateComputeServicesUid_uidInPccRange_returnsFalse() throws Exception {
        assertFalse(mService.isPrivateComputeServicesUid(Process.FIRST_PCC_UID));
    }

    @Test
    public void testIsPrivateComputeServicesUid_uidOutsideApplicationUidRange_returnsFalse()
            throws Exception {
        assertFalse(mService.isPrivateComputeServicesUid(Process.FIRST_APPLICATION_UID - 1));
        assertFalse(mService.isPrivateComputeServicesUid(Process.LAST_APPLICATION_UID + 1));
    }

    @Test
    public void testIsPrivateComputeServicesUid_packageDoesNotHavePermission_returnsFalse() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertFalse(mService.isPrivateComputeServicesUid(TEST_UID));
    }

    @Test
    public void testIsPrivateComputeServicesUid_noPackagesForUid_returnsFalse() throws Exception {
        when(mPackageManager.getPackagesForUid(TEST_UID)).thenReturn(null);

        assertFalse(mService.isPrivateComputeServicesUid(TEST_UID));
    }

    @Test
    public void testIsPrivateComputeServicesUid_packageHasPermission_returnsTrue() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        assertTrue(mService.isPrivateComputeServicesUid(TEST_UID));
    }

    @Test
    public void testIsPrivateComputeServicesUid_multiplePackages_oneHasPermission_returnsTrue() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {TEST_PACKAGE_NAME, ANOTHER_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        ANOTHER_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        assertTrue(mService.isPrivateComputeServicesUid(TEST_UID));
    }

    @Test
    public void testIsPrivateComputeServicesUid_multiplePackages_noneHavePermission_returnsFalse() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {TEST_PACKAGE_NAME, ANOTHER_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        ANOTHER_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertFalse(mService.isPrivateComputeServicesUid(TEST_UID));
    }

    @Test
    public void testWriteToAuditLogInternal_packageNameDoesNotMatchUid_throwsSecurityException() {
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        ANOTHER_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(false);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertThrows(
                SecurityException.class,
                () ->
                        mService.writeToAuditLogInternal(data, ANOTHER_PACKAGE_NAME));
    }

    @Test
    public void testWriteToAuditLogInternal_packageNameMatchesUid_doesNotThrowSecurityException() {
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        ANOTHER_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(false);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        // No exception thrown.
    }

    @Test
    public void testWriteToAuditLogInternal_nonPccNonPcsUid_returnsFalse() {
        int nonPccNonPcsUid = Process.FIRST_APPLICATION_UID;
        when(mInjector.getCallingUid()).thenReturn(nonPccNonPcsUid);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, nonPccNonPcsUid, UserHandle.getUserId(nonPccNonPcsUid)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(nonPccNonPcsUid, TEST_PACKAGE_NAME))
                .thenReturn(false);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    public void testWriteToAuditLogInternal_explicitNonPcsUid_returnsFalse() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        int nonPccUid = Process.FIRST_APPLICATION_UID + 1;
        when(mInjector.getCallingUid()).thenReturn(nonPccUid);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, nonPccUid, UserHandle.getUserId(nonPccUid)))
                .thenReturn(true);
        // Explicitly mock that it is NOT a PCC UID
        when(mInternal.isPccTrustedSystemComponent(nonPccUid, TEST_PACKAGE_NAME))
                .thenReturn(false);
        // Explicitly mock that it is NOT a PCS UID
        when(mPackageManager.getPackagesForUid(nonPccUid))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    public void testWriteToAuditLogInternal_sysPropDisabled_returnsFalse() {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_OFF);
        when(mInjector.auditModeEnabled()).thenReturn(false);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME))
                .thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    public void testWriteToAuditLogInternal_sysPropEnabled_returnsTrue() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME))
                .thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertTrue(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_multipleUsers_cleansUpOnlyOnce() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt()))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        // Call for user 0
        when(mInjector.getCallingUid()).thenReturn(0);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        // Call for user 10
        when(mInjector.getCallingUid()).thenReturn(UserHandle.PER_USER_RANGE * 10);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        // Verify this is called only once for the first user.
        verify(mInjector, times(1)).deleteAuditLogFilesFlatFiles(anyInt());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testAuditStop_clearsAllPreviousLogs() {
        // This tests that when auditing is on for two users, then turned off via shell command,
        // the cleanup is rescheduled and then clears logs.
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt()))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());
        when(mInjector.getCallingUid()).thenReturn(0);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        when(mInjector.getCallingUid()).thenReturn(UserHandle.PER_USER_RANGE * 10);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        // deleteAuditLogFiles is called once so far (when creating the audit mode context
        // for the first user).
        verify(mInjector, times(1)).deleteAuditLogFilesFlatFiles(anyInt());

        clearInvocations(mAlarmManager);

        // Run "audit-off"
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-off"},
                null,
                null);

        // Verify that deletion is deferred via a scheduled alarm instead of executing immediately.
        // The total number of deletion calls should remain at 1 (no additional calls made).
        verify(mInjector, times(1)).deleteAuditLogFilesFlatFiles(anyInt());

        // Capture the alarm listener and trigger it to simulate cleanup after 12h.
        ArgumentCaptor<AlarmManager.OnAlarmListener> listenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager).set(
                anyInt(), anyLong(), anyString(), listenerCaptor.capture(), any());
        AlarmManager.OnAlarmListener listener = listenerCaptor.getValue();
        listener.onAlarm();

        // Now it should be called again (Call 2)
        verify(mInjector, times(2)).deleteAuditLogFilesFlatFiles(anyInt());

        // Enable audit mode (and trigger the write call again): This should clear all past logs.
        when(mInjector.auditModeEnabled()).thenReturn(true);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testAuditStop_withUpdatesFlag_doesNotScheduleAlarm() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-off"},
                null,
                null);

        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testTransitionFromStatusAllToLimited_schedules12hAlarm() {
        long currentTime = 100000L;
        when(mInjector.getElapsedRealtime()).thenReturn(currentTime);
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-limited"},
                null,
                null);

        long expectedTriggerTime =
                currentTime
                        + PccSandboxManagerServiceImpl.POST_FULL_AUDIT_CLEANUP_DELAY_MS;

        verify(mAlarmManager)
                .set(
                        eq(AlarmManager.ELAPSED_REALTIME),
                        eq(expectedTriggerTime),
                        anyString(),
                        any(),
                        any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testRunAuditLogCleanupTask_withUpdatesFlag_callsDeleteNonLimitedDataAndVacuum()
            throws Exception {
        when(mInjector.getUnlockedUserIds()).thenReturn(new int[] {UserHandle.USER_SYSTEM});

        mService.mAuditLogCleanupListener.onAlarm();
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        verify(mDatabaseManager).deleteNonLimitedDataAndVacuumAsync(eq(UserHandle.USER_SYSTEM));
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testRunAuditLogCleanupTask_withUpdatesFlag_multipleUsers_callsDeleteForBothUsers()
            throws Exception {
        when(mInjector.getUnlockedUserIds()).thenReturn(new int[] {UserHandle.USER_SYSTEM, 10});

        mService.mAuditLogCleanupListener.onAlarm();
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        verify(mDatabaseManager).deleteNonLimitedDataAndVacuumAsync(eq(UserHandle.USER_SYSTEM));
        verify(mDatabaseManager).deleteNonLimitedDataAndVacuumAsync(eq(10));
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testRunAuditLogCleanupTask_withUpdatesFlag_noUnlockedUsers_doesNothing()
            throws Exception {
        when(mInjector.getUnlockedUserIds()).thenReturn(new int[0]);

        mService.mAuditLogCleanupListener.onAlarm();
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        verify(mDatabaseManager, never()).deleteNonLimitedDataAndVacuumAsync(anyInt());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testTransitionFromStatusOffToLimited_doesNotScheduleAlarm() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_OFF);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-limited"},
                null,
                null);

        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testTransitionFromStatusLimitedToAll_cancelsPendingAlarm() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-all"},
                null,
                null);

        verify(mAlarmManager).cancel(mService.mAuditLogCleanupListener);
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testTransitionFromStatusLimitedToOff_cancelsPendingAlarm() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-off"},
                null,
                null);

        verify(mAlarmManager).cancel(mService.mAuditLogCleanupListener);
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testTransitionToStatusOff_withUpdatesFlagDisabled_reschedulesCleanup() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);

        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[] {"audit-off"},
                null,
                null);

        verify(mAlarmManager).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testDeleteNonLimitedDataAndVacuum_flagDisabled_doesNothing() throws Exception {
        when(mInjector.getUnlockedUserIds()).thenReturn(new int[] {UserHandle.USER_SYSTEM});
        mService.mAuditLogCleanupListener.onAlarm();
        mService.getExecutorService().shutdown();
        assertTrue(mService.getExecutorService().awaitTermination(5, TimeUnit.SECONDS));

        verify(mDatabaseManager, never()).deleteNonLimitedDataAndVacuumAsync(anyInt());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_auditModeDisabled_withUpdatesFlag_returnsFalse() {
        when(mInjector.auditModeEnabled()).thenReturn(false);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
        verify(mInjector, never()).deleteAuditLogFilesFlatFiles(anyInt());
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    @EnableFlags(FLAG_ENABLE_PCC_AUDIT_LOG_PCC_TO_PCS_LOGGING)
    public void testAlarmListener_auditModeDisabled_withoutUpdatesFlag_doesNotReschedule() {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        ArgumentCaptor<AlarmManager.OnAlarmListener> listenerCaptor =
                ArgumentCaptor.forClass(AlarmManager.OnAlarmListener.class);
        verify(mAlarmManager, times(1))
                .set(anyInt(), anyLong(), anyString(), listenerCaptor.capture(), any());
        AlarmManager.OnAlarmListener listener = listenerCaptor.getValue();

        clearInvocations(mAlarmManager);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_OFF);
        when(mInjector.auditModeEnabled()).thenReturn(false);

        listener.onAlarm();

        verify(mInjector, times(2)).deleteAuditLogFilesFlatFiles(anyInt());
        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_withUpdatesFlag_doesNotScheduleAlarm() {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        verify(mAlarmManager, never()).set(anyInt(), anyLong(), anyString(), any(), any());
    }

    @Test
    @DisableFlags({
        FLAG_ENABLE_PCC_AUDIT_LOG_PCC_TO_PCS_LOGGING,
        FLAG_ENABLE_PCC_AUDITABILITY_UPDATES
    })
    public void testWriteToAuditLogInternal_auditModeToggledOff_clearsAllPreviousLogs_noFlag() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        eq(TEST_PACKAGE_NAME), anyInt(), anyInt()))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());
        when(mInjector.getCallingUid()).thenReturn(0);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        when(mInjector.getCallingUid()).thenReturn(UserHandle.PER_USER_RANGE * 10);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        // deleteAuditLogFiles is called once so far (when creating the audit mode context
        // for the first user).
        verify(mInjector, times(1)).deleteAuditLogFilesFlatFiles(anyInt());

        clearInvocations(mAlarmManager);

        // Disable audit mode - Logs are cleared immediately when flag is disabled.
        when(mInjector.auditModeEnabled()).thenReturn(false);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        // Now it should be called again (Call 2)
        verify(mInjector, times(2)).deleteAuditLogFilesFlatFiles(anyInt());
        // Verify that the alarm IS scheduled (old behavior).
        verify(mAlarmManager, times(1)).set(anyInt(), anyLong(), anyString(), any(), any());

        // Enable audit mode (and trigger the write call again): This should clear all past logs.
        when(mInjector.auditModeEnabled()).thenReturn(true);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        verify(mInjector, times(3)).deleteAuditLogFilesFlatFiles(anyInt());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_success() throws Exception {
        setupMigrationService(true);

        // Mock the binder interface
        IDataMigrationToPccService.Stub mockBinder = mock(IDataMigrationToPccService.Stub.class);
        IDataMigrationToPccService mockInterface = mock(IDataMigrationToPccService.class);
        when(mockBinder.queryLocalInterface(any())).thenReturn(mockInterface);

        // Capture the ServiceConnection
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any()))
                .thenReturn(true);

        mService.startNonPccProcessForDataMigration(mCallback);

        // Verify bind
        verify(mContext).bindServiceAsUser(any(), any(), eq(Context.BIND_AUTO_CREATE),
                eq(UserHandle.getUserHandleForUid(TEST_UID)));

        // Simulate connection
        connectionCaptor.getValue().onServiceConnected(new ComponentName(TEST_PACKAGE_NAME,
                TEST_SERVICE_CLASS), mockBinder);

        // Capture the completion callback passed to the service
        ArgumentCaptor<IMigrationRequestResultSender> completionCallbackCaptor =
                ArgumentCaptor.forClass(IMigrationRequestResultSender.class);
        verify(mockInterface).onMigrationRequested(completionCallbackCaptor.capture());

        // Simulate completion
        MigrationRequestResult result = new MigrationRequestResult(
                MigrationRequestResult.MIGRATION_REQUEST_ACCEPTED, PersistableBundle.EMPTY);
        completionCallbackCaptor.getValue().sendResult(result);

        // Verify callback called
        verify(mCallback).onResult(result);

        // Verify unbind
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_noPackageForUid() throws Exception {
        when(mPackageManager.getPackagesForUid(TEST_UID)).thenReturn(null);

        mService.startNonPccProcessForDataMigration(mCallback);

        verify(mCallback).onError(eq(MigrationException.ERROR_INVOCATION_FAILED),
                anyString());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_noService() throws Exception {
        when(mPackageManager.getPackagesForUid(TEST_UID)).thenReturn(
                new String[]{TEST_PACKAGE_NAME});
        when(mPackageManager.resolveService(any(), anyInt())).thenReturn(null);

        mService.startNonPccProcessForDataMigration(mCallback);

        verify(mCallback).onError(eq(MigrationException.ERROR_INVOCATION_FAILED),
                anyString());
        verify(mContext, never()).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_missingPermission() throws Exception {
        setupMigrationService(false);

        mService.startNonPccProcessForDataMigration(mCallback);

        verify(mCallback).onError(eq(MigrationException.ERROR_INVOCATION_FAILED),
                anyString());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_timeout() throws Exception {
        setupMigrationService(true);

        // Mock the binder interface
        IDataMigrationToPccService.Stub mockBinder = mock(IDataMigrationToPccService.Stub.class);
        IDataMigrationToPccService mockInterface = mock(IDataMigrationToPccService.class);
        when(mockBinder.queryLocalInterface(any())).thenReturn(mockInterface);

        // Capture the ServiceConnection
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any()))
                .thenReturn(true);

        // Capture the runnable passed to postDelayed
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        when(mHandler.postDelayed(runnableCaptor.capture(),
                eq(DataMigrationToPccService.MIGRATION_TIMEOUT_MS))).thenReturn(true);

        mService.startNonPccProcessForDataMigration(mCallback);

        // Simulate connection
        connectionCaptor.getValue().onServiceConnected(new ComponentName(TEST_PACKAGE_NAME,
                TEST_SERVICE_CLASS), mockBinder);

        // Run the timeout runnable
        runnableCaptor.getValue().run();

        // Verify onError called
        verify(mCallback).onError(eq(MigrationException.ERROR_TIMEOUT), anyString());

        // Verify unbind
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void testStartNonPccProcessForDataMigration_invalidBundle() throws Exception {
        setupMigrationService(true);

        IDataMigrationToPccService.Stub mockBinder = mock(IDataMigrationToPccService.Stub.class);
        IDataMigrationToPccService mockInterface = mock(IDataMigrationToPccService.class);
        when(mockBinder.queryLocalInterface(any())).thenReturn(mockInterface);

        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any()))
                .thenReturn(true);

        mService.startNonPccProcessForDataMigration(mCallback);

        verify(mContext).bindServiceAsUser(any(), any(), eq(Context.BIND_AUTO_CREATE),
                eq(UserHandle.getUserHandleForUid(TEST_UID)));

        connectionCaptor.getValue().onServiceConnected(new ComponentName(TEST_PACKAGE_NAME,
                TEST_SERVICE_CLASS), mockBinder);

        ArgumentCaptor<IMigrationRequestResultSender> completionCallbackCaptor =
                ArgumentCaptor.forClass(IMigrationRequestResultSender.class);
        verify(mockInterface).onMigrationRequested(completionCallbackCaptor.capture());

        PersistableBundle outerBundle = new PersistableBundle();
        PersistableBundle currentBundle = outerBundle;
        for (int i = 0; i < 101; i++) {
            PersistableBundle nextBundle = new PersistableBundle();
            currentBundle.putPersistableBundle("key", nextBundle);
            currentBundle = nextBundle;
        }

        MigrationRequestResult result = new MigrationRequestResult(
                MigrationRequestResult.MIGRATION_REQUEST_ACCEPTED, outerBundle);
        completionCallbackCaptor.getValue().sendResult(result);

        verify(mCallback).onError(eq(MigrationException.ERROR_INVOCATION_FAILED),
                anyString());

        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    private void setupMigrationService(boolean hasPermission) {
        when(mPackageManager.getPackagesForUid(TEST_UID)).thenReturn(
                new String[]{TEST_PACKAGE_NAME});

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = TEST_PACKAGE_NAME;
        resolveInfo.serviceInfo.name = TEST_SERVICE_CLASS;
        if (hasPermission) {
            resolveInfo.serviceInfo.permission =
                    "android.permission.BIND_DATA_MIGRATION_FOR_PRIVATECOMPUTE";
        }

        when(mPackageManager.resolveServiceAsUser(any(), anyInt(), anyInt())).thenReturn(
                resolveInfo);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_calledFromSystemServer_bypassesSameAppCheck()
            throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);

        when(mPackageManagerInternal.isSameApp(TEST_PACKAGE_NAME, Process.SYSTEM_UID, 10))
                .thenReturn(false);

        int targetUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetUidForUser10);

        when(mInternal.isPccTrustedSystemComponent(targetUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(true);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertTrue(
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID));

        mService.stopAudit();
        when(mInjector.getCallingUid()).thenReturn(targetUidForUser10);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManager.getPackagesForUid(targetUidForUser10))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE,
                entries.get(0).getEntryType());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_calledFromSystemServer_overwritesExistingEntryType()
            throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(TEST_PACKAGE_NAME, Process.SYSTEM_UID, 10))
                .thenReturn(false);
        int targetUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetUidForUser10);
        when(mInternal.isPccTrustedSystemComponent(targetUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(true);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);

        List<PersistableBundle> data = new ArrayList<>(1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        data.add(bundle);

        boolean result =
                mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID);

        assertTrue(result);

        mService.stopAudit();
        when(mInjector.getCallingUid()).thenReturn(targetUidForUser10);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManager.getPackagesForUid(targetUidForUser10))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE,
                entries.get(0).getEntryType());
        assertEquals(
                AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE,
                entries.get(0).getFeature());
    }

    @Test
    public void testWriteToAuditLogInternal_nonSystemProactiveAssistance_throwsSecurityException() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME)).thenReturn(true);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE);
        List<PersistableBundle> data = List.of(bundle);

        assertThrows(
                SecurityException.class,
                () -> mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogNative_setsBinderTransactionType() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mInjector.getNameForUid(mContext, TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME)).thenReturn(true);
        injectSyncAuditModeContextForUser(UserHandle.getUserId(TEST_UID), mAuditLogDirUser1);

        PersistableBundle bundle = new PersistableBundle();
        IPccSandboxManagerNative nativeService =
                IPccSandboxManagerNative.Stub.asInterface(mService.getNativeBinder());
        nativeService.writeToAuditLog(bundle);

        mService.stopAudit();
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION,
                entries.get(0).getEntryType());
        assertEquals(
                AuditLogDataEntry.FEATURE_UNSET,
                entries.get(0).getFeature());
    }

    @Test
    public void testWriteToAuditLogInternal_calledFromSystemServer_invalidPackage_returnsFalse() {
        when(mInjector.auditModeEnabled()).thenReturn(true);

        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(Process.INVALID_UID);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID));
    }

    @Test
    public void testWriteToAuditLogInternal_calledFromSystemServer_targetNotPcc_returnsFalse() {
        when(mInjector.auditModeEnabled()).thenReturn(true);

        int targetUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetUidForUser10);

        when(mInternal.isPccTrustedSystemComponent(targetUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(false);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertFalse(
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID));
    }

    @Test
    public void testWriteToAuditLogInternal_calledFromSystemServer_targetHasPccUid_returnsTrue() {
        when(mInjector.auditModeEnabled()).thenReturn(true);

        int targetAppUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        int targetPccUidForUser10 = UserHandle.getUid(10, Process.FIRST_PCC_UID + 10);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetAppUidForUser10);
        when(mPackageManagerInternal.getPccUidForPackage(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetPccUidForUser10);

        when(mInternal.isPccTrustedSystemComponent(targetAppUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(false);
        when(mInternal.isPccTrustedSystemComponent(targetPccUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(false);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);

        List<PersistableBundle> data = new ArrayList<>(1);
        data.add(new PersistableBundle());

        assertTrue(
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEgressData_validationFails_blocksEgress() throws Exception {
        AssistantQueryRequest mockRequest = createMockRequest(TEST_SESSION_ID, TEST_QUERY_STRING);
        IEgressCallback mockCallback = mock(IEgressCallback.class);

        when(mPackageManager.getNameForUid(TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        when(mInternal.isPccAllowedPackage(TEST_PACKAGE_NAME, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[]{TEST_PACKAGE_NAME});

        List<String> holders = new ArrayList<>();
        holders.add(TEST_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(holders);

        when(mEgressValidationHelperInternal.validateSession(anyInt(), eq(TEST_SESSION_ID)))
                .thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> mService.egressData(mockRequest, mockCallback));

        verify(mockCallback, never()).onError(any());
        verify(mContext, never()).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEgressData_validationSucceeds_allowsEgress() throws Exception {
        AssistantQueryRequest mockRequest = createMockRequest(TEST_SESSION_ID, TEST_QUERY_STRING);
        IEgressCallback mockCallback = mock(IEgressCallback.class);

        when(mPackageManager.getNameForUid(TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        when(mInternal.isPccAllowedPackage(TEST_PACKAGE_NAME, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[]{TEST_PACKAGE_NAME});

        List<String> holders = new ArrayList<>();
        holders.add(TEST_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(holders);

        when(mEgressValidationHelperInternal.validateSession(anyInt(), eq(TEST_SESSION_ID)))
                .thenReturn(true);
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);

        mService.egressData(mockRequest, mockCallback);

        verify(mContext).bindServiceAsUser(any(), any(), eq(Context.BIND_AUTO_CREATE), any());
        verify(mockCallback, never()).onError(any(PccEgressException.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEgressData_serviceConnected_dispatchesRequestAndAuditsResponse()
            throws Exception {
        AssistantQueryRequest mockRequest = createMockRequest(TEST_SESSION_ID, TEST_QUERY_STRING);
        IEgressCallback mockCallback = mock(IEgressCallback.class);

        when(mPackageManager.getNameForUid(TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        when(mInternal.isPccAllowedPackage(TEST_PACKAGE_NAME, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[]{TEST_PACKAGE_NAME});

        List<String> holders = new ArrayList<>();
        holders.add(TEST_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(holders);

        when(mEgressValidationHelperInternal.validateSession(anyInt(), eq(TEST_SESSION_ID)))
                .thenReturn(true);

        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        when(mContext.bindServiceAsUser(any(), connectionCaptor.capture(), anyInt(), any()))
                .thenReturn(true);

        mService.egressData(mockRequest, mockCallback);

        ServiceConnection connection = connectionCaptor.getValue();
        IEgressReceiver mockReceiver = mock(IEgressReceiver.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockReceiver);

        connection.onServiceConnected(
                new ComponentName(TEST_PACKAGE_NAME, "TestService"), mockBinder);

        ArgumentCaptor<IEgressCallback> receiverCallbackCaptor =
                ArgumentCaptor.forClass(IEgressCallback.class);
        verify(mockReceiver, timeout(3000))
                .requestReceived(eq(mockRequest), receiverCallbackCaptor.capture());
        verify(mEgressValidationHelperInternal, timeout(3000))
                .onEgressSuccess(
                        anyInt(),
                        anyInt(),
                        eq(TEST_TARGET_UID),
                        eq(TEST_PACKAGE_NAME),
                        eq(mockRequest));

        IEgressCallback receiverCallback = receiverCallbackCaptor.getValue();
        receiverCallback.onResult(null);

        ArgumentCaptor<EgressResponse> responseCaptor =
                ArgumentCaptor.forClass(EgressResponse.class);
        verify(mEgressValidationHelperInternal, timeout(3000))
                .onQueryResponseReceived(
                        anyInt(),
                        eq(TEST_UID),
                        eq(Process.myUid()),
                        eq(TEST_PACKAGE_NAME),
                        eq(mockRequest),
                        responseCaptor.capture());

        EgressResponse capturedResponse = responseCaptor.getValue();
        assertTrue(capturedResponse instanceof AssistantQueryResponse);
        AssistantQueryResponse assistantResponse = (AssistantQueryResponse) capturedResponse;
        assertEquals("", assistantResponse.getQueryResponse());
        assertNull(assistantResponse.getQueryId());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testEgressData_reportsEgressToReminderHelper() throws Exception {
        AssistantQueryRequest mockRequest = createMockRequest(TEST_SESSION_ID, TEST_QUERY_STRING);
        IEgressCallback mockCallback = mock(IEgressCallback.class);

        when(mPackageManager.getNameForUid(TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        when(mInternal.isPccAllowedPackage(TEST_PACKAGE_NAME, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[]{TEST_PACKAGE_NAME});

        List<String> holders = new ArrayList<>();
        holders.add(TEST_PACKAGE_NAME);
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(holders);

        when(mEgressValidationHelperInternal.validateSession(anyInt(), eq(TEST_SESSION_ID)))
                .thenReturn(true);
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);

        mService.egressData(mockRequest, mockCallback);

        verify(mEgressReminderHandler).reportEgress(
                eq(UserHandle.getUserId(TEST_UID)),
                eq(EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE),
                eq(TEST_PACKAGE_NAME));
    }

    private AssistantQueryRequest createMockRequest(String sessionId, String queryString) {
        AssistantQueryRequest.Query query =
                new AssistantQueryRequest.Query.Builder(queryString, sessionId).build();
        return new AssistantQueryRequest.Builder(query).build();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testClearAuditLogs_flagDisabled_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE);
        assertThrows(
                UnsupportedOperationException.class,
                () -> mService.clearAuditLogs(mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testClearAuditLogs_notSettings_throwsException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.example.other"});

        assertThrows(
                SecurityException.class,
                () -> mService.clearAuditLogs(mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testClearAuditLogs_success() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mAuditLogDirUser1.mkdirs();
        File logFile = new File(mAuditLogDirUser1, "audit_log.0.bin");
        logFile.createNewFile();
        assertTrue(logFile.exists());

        IResultCallback callback = mock(IResultCallback.class);
        mService.clearAuditLogs(callback);

        verify(callback).onSuccess();
        assertFalse(logFile.exists());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testClearAuditLogs_deviceLocked_throwsSecurityException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);

        assertThrows(
                SecurityException.class,
                () -> mService.clearAuditLogs(mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditModeStatus_success() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);

        assertEquals(PccSandboxManager.STATUS_ALL, mService.getAuditModeStatus());

        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        assertEquals(PccSandboxManager.STATUS_LIMITED, mService.getAuditModeStatus());

        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_OFF);
        assertEquals(PccSandboxManager.STATUS_OFF, mService.getAuditModeStatus());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditModeStatus_noPermission_throwsException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.example.other"});

        assertThrows(SecurityException.class, () -> mService.getAuditModeStatus());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testSetAuditModeStatus_success() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IResultCallback callback = mock(IResultCallback.class);
        mService.setAuditModeStatus(PccSandboxManager.STATUS_ALL, callback);

        verify(callback).onSuccess();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testSetAuditModeStatus_invalidStatus_throwsException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        assertThrows(
                IllegalArgumentException.class,
                () -> mService.setAuditModeStatus(99, mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testSetAuditModeStatus_noPermission_throwsException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.example.other"});

        assertThrows(
                SecurityException.class,
                () ->
                        mService.setAuditModeStatus(
                                PccSandboxManager.STATUS_ALL, mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testSetAuditModeStatus_deviceLocked_throwsSecurityException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);

        assertThrows(
                SecurityException.class,
                () ->
                        mService.setAuditModeStatus(
                                PccSandboxManager.STATUS_ALL, mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_success() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        injectSyncAuditModeContextForUser(UserHandle.getUserId(TEST_UID), mAuditLogDirUser1);

        List<PersistableBundle> data = new ArrayList<>(1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        data.add(bundle);
        mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);
        mService.stopAudit();

        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);

        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> result = captor.getValue().getList();
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(TEST_PACKAGE_NAME, result.get(0).getAuditedPackageName());
        assertEquals(AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION, result.get(0).getEntryType());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testEgressValidationHelperIntegrationWithAuditLog() throws Exception {
        int userId = 10;
        int callingUidUser10 = UserHandle.PER_USER_RANGE * userId + 123;
        int targetUidForUser10 = UserHandle.PER_USER_RANGE * userId + 1234;

        when(mInternal.writeToAuditLog(any(), anyString(), anyInt()))
                .thenAnswer(
                        invocation -> {
                            PersistableBundle bundle = invocation.getArgument(0);
                            String packageName = invocation.getArgument(1);
                            int uId = invocation.getArgument(2);
                            return mService.writeToAuditLogInternal(
                                    bundle, packageName, uId, Process.SYSTEM_UID);
                        });
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, userId))
                .thenReturn(targetUidForUser10);
        when(mInternal.isPccTrustedSystemComponent(targetUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(true);
        injectSyncAuditModeContextForUser(userId, mAuditLogDirUser2);

        Executor directExecutor = Runnable::run;
        EgressValidationHelper.Injector egressInjector =
                new EgressValidationHelper.Injector() {
                    @Override
                    PccSandboxManagerInternal getPccSandboxManagerInternal() {
                        return mInternal;
                    }

                    @Override
                    int getAuditModeStatus() {
                        return PccSandboxManager.STATUS_LIMITED;
                    }
                };
        EgressValidationDatabase mockValidationDb = mock(EgressValidationDatabase.class);
        EgressValidationHelper egressHelper =
                new EgressValidationHelper(
                        mContext, mockValidationDb, egressInjector, directExecutor);
        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
        egressHelper.start();
        EgressValidationHelperInternal egressHelperInternal =
                LocalServices.getService(EgressValidationHelperInternal.class);

        String sessionId = egressHelperInternal.startSession();
        AssistantQueryRequest mockRequest = mock(AssistantQueryRequest.class);
        AssistantQueryRequest.Query mockQuery = mock(AssistantQueryRequest.Query.class);
        when(mockQuery.getSessionId()).thenReturn(sessionId);
        when(mockQuery.getQueryString()).thenReturn(TEST_QUERY_REQUEST);
        when(mockRequest.getQuery()).thenReturn(mockQuery);
        when(mockRequest.toString()).thenReturn(TEST_QUERY_REQUEST);
        AssistantQueryResponse mockResponse = mock(AssistantQueryResponse.class);
        when(mockResponse.getQueryResponse()).thenReturn(TEST_QUERY_RESPONSE);
        when(mockResponse.toString()).thenReturn(TEST_QUERY_RESPONSE);

        when(mPackageManager.getPackagesForUid(callingUidUser10))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);

        // onQueryResponseReceived calls writeToAuditLog internally for User 10
        egressHelperInternal.onQueryResponseReceived(
                userId,
                callingUidUser10,
                callingUidUser10,
                TEST_PACKAGE_NAME,
                mockRequest,
                mockResponse);

        mService.stopAudit(); // Flushes data
        when(mInjector.getCallingUid()).thenReturn(callingUidUser10);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);

        ArgumentCaptor<ParceledListSlice> captor =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> result = captor.getValue().getList();
        assertNotNull(result);
        assertEquals(1, result.size());
        AuditLogDataEntry entry = result.get(0);
        assertEquals(TEST_PACKAGE_NAME, entry.getAuditedPackageName());
        assertEquals(AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE, entry.getEntryType());
        assertEquals(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE, entry.getFeature());
        assertNull(entry.getEgressedQuery());
        assertEquals(TEST_QUERY_RESPONSE, entry.getResponse());

        LocalServices.removeServiceForTest(EgressValidationHelperInternal.class);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_flagDisabled_callsOnFailure() throws Exception {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);

        ArgumentCaptor<ParcelableException> captor =
                ArgumentCaptor.forClass(ParcelableException.class);
        verify(callback).onFailure(captor.capture());
        assertTrue(captor.getValue().getCause() instanceof UnsupportedOperationException);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_nullQuery_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        assertThrows(
                NullPointerException.class,
                () -> mService.getAuditLogData(null, mock(IAuditLogDataCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_nullCallback_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        assertThrows(
                NullPointerException.class,
                () -> mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), null));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_paginationAndFiltering() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        injectSyncAuditModeContextForUser(UserHandle.getUserId(TEST_UID), mAuditLogDirUser1);

        List<PersistableBundle> data = new ArrayList<>(3);
        PersistableBundle bundle1 = new PersistableBundle();
        bundle1.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        data.add(bundle1);
        PersistableBundle bundle2 = new PersistableBundle();
        bundle2.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        data.add(bundle2);
        PersistableBundle bundle3 = new PersistableBundle();
        bundle3.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        data.add(bundle3);

        mService.writeToAuditLogInternal(data, "com.pkg.one");
        mService.writeToAuditLogInternal(List.of(bundle1), "com.pkg.two");
        mService.stopAudit();

        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IAuditLogDataCallback callbackPkg = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(
                new AuditLogDataQuery.Builder().setAuditedPackageName("com.pkg.two").build(),
                callbackPkg);

        ArgumentCaptor<ParceledListSlice> captorPkg =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callbackPkg).onResult(captorPkg.capture());
        List<AuditLogDataEntry> resultPkg = captorPkg.getValue().getList();
        assertNotNull(resultPkg);
        assertEquals(1, resultPkg.size());
        assertEquals("com.pkg.two", resultPkg.get(0).getAuditedPackageName());
        assertEquals(
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION, resultPkg.get(0).getEntryType());

        IAuditLogDataCallback callbackMax = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.pkg.one")
                        .setMaxNumberOfEntries(2)
                        .build(),
                callbackMax);

        ArgumentCaptor<ParceledListSlice> captorMax =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callbackMax).onResult(captorMax.capture());
        List<AuditLogDataEntry> resultMax = captorMax.getValue().getList();
        assertNotNull(resultMax);
        assertEquals(2, resultMax.size());

        IAuditLogDataCallback callbackNextPage = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.pkg.one")
                        .setPaginationToken("1")
                        .build(),
                callbackNextPage);

        ArgumentCaptor<ParceledListSlice> captorNextPage =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callbackNextPage).onResult(captorNextPage.capture());
        List<AuditLogDataEntry> resultNextPage = captorNextPage.getValue().getList();
        assertNotNull(resultNextPage);
        assertEquals(2, resultNextPage.size());

        IAuditLogDataCallback callbackEmpty = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(
                new AuditLogDataQuery.Builder().setPaginationToken("10").build(), callbackEmpty);

        ArgumentCaptor<ParceledListSlice> captorEmpty =
                ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callbackEmpty).onResult(captorEmpty.capture());
        List<AuditLogDataEntry> resultEmpty = captorEmpty.getValue().getList();
        assertNotNull(resultEmpty);
        assertEquals(0, resultEmpty.size());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogData_deviceLocked_throwsSecurityException() {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);

        assertThrows(
                SecurityException.class,
                () ->
                        mService.getAuditLogData(
                                new AuditLogDataQuery.Builder().build(),
                                mock(IAuditLogDataCallback.class)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditModeStatus_flagDisabled_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        assertThrows(UnsupportedOperationException.class, () -> mService.getAuditModeStatus());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testSetAuditModeStatus_flagDisabled_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE);
        assertThrows(
                UnsupportedOperationException.class,
                () ->
                        mService.setAuditModeStatus(
                                PccSandboxManager.STATUS_ALL, mock(IResultCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testExportAuditLogData_success() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mAuditLogDirUser1.mkdirs();
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("key", "val");
        mService.writeToAuditLogInternal(bundle, "com.android.settings", 0, TEST_UID);

        File exportFile = new File(mAuditLogDirUser1, "export_test.bin");
        ParcelFileDescriptor pfd =
                ParcelFileDescriptor.open(
                        exportFile,
                        ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE);

        IResultCallback callback = mock(IResultCallback.class);
        mService.exportAuditLogData(pfd, callback);

        verify(callback).onSuccess();

        String jsonStr = Files.readString(exportFile.toPath());
        JSONObject jsonObject = new JSONObject(jsonStr);
        JSONArray jsonArray = jsonObject.getJSONArray("entries");
        assertTrue(jsonArray.length() > 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testExportAuditLogData_deviceLocked_throwsSecurityException() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);

        File exportFile = new File(mAuditLogDirUser1, "export_locked_test.bin");
        ParcelFileDescriptor pfd =
                ParcelFileDescriptor.open(
                        exportFile,
                        ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE);

        assertThrows(
                SecurityException.class,
                () -> mService.exportAuditLogData(pfd, mock(IResultCallback.class)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testExportAuditLogData_flagDisabled_callsOnFailure() throws Exception {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        File exportFile = new File(mAuditLogDirUser1, "export_disabled_test.bin");
        ParcelFileDescriptor pfd =
                ParcelFileDescriptor.open(
                        exportFile,
                        ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE);

        IResultCallback callback = mock(IResultCallback.class);
        mService.exportAuditLogData(pfd, callback);

        ArgumentCaptor<ParcelableException> captor =
                ArgumentCaptor.forClass(ParcelableException.class);
        verify(callback).onFailure(captor.capture());
        assertTrue(captor.getValue().getCause() instanceof UnsupportedOperationException);
    }

    private void injectSyncAuditModeContextForUser(int userId, File dir) {
        synchronized (mService.mAuditModeLock) {
            mService.mAuditModeContexts.put(
                    userId,
                    AuditModeContext.create(
                            mContext,
                            userId,
                            dir,
                            newDirectExecutorService(),
                            newDirectExecutorService(),
                            mService.getDatabaseManager()));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testRegisterAuditModeStatusListener_notSettings_throwsException() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.example.other"});
        assertThrows(
                SecurityException.class,
                () ->
                        mService.registerAuditModeStatusListener(
                                mock(IAuditModeStatusListener.class)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testRegisterAuditModeStatusListener_flagDisabled_throwsException() {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        assertThrows(
                UnsupportedOperationException.class,
                () ->
                        mService.registerAuditModeStatusListener(
                                mock(IAuditModeStatusListener.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testAuditModeStatusListener_receivesUpdates() throws Exception {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        int[] receivedStatus = new int[] {-1};
        IAuditModeStatusListener.Stub listener =
                new IAuditModeStatusListener.Stub() {
                    @Override
                    public void onAuditModeStatusChanged(int status) {
                        receivedStatus[0] = status;
                    }
                };
        mService.registerAuditModeStatusListener(listener);

        mService.setAuditModeStatus(PccSandboxManager.STATUS_LIMITED, null);
        assertEquals(PccSandboxManager.STATUS_LIMITED, receivedStatus[0]);

        receivedStatus[0] = -1;
        mService.unregisterAuditModeStatusListener(listener);
        mService.setAuditModeStatus(PccSandboxManager.STATUS_ALL, null);
        assertEquals(-1, receivedStatus[0]);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogMetadata_success() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        PersistableBundle bundle = new PersistableBundle();
        mService.getDatabaseManager().writeAsync(
                UserHandle.getUserId(TEST_UID), 1000L, 2000L, 123, "com.test.pkg", bundle,
                null);

        IAuditLogMetadataCallback callback = mock(IAuditLogMetadataCallback.class);
        mService.getAuditLogMetadata(callback);

        ArgumentCaptor<AuditLogMetadata> captor = ArgumentCaptor.forClass(AuditLogMetadata.class);
        verify(callback).onResult(captor.capture());

        AuditLogMetadata metadata = captor.getValue();
        assertEquals(2000L, metadata.getLastAuditTimestampMillis());
        assertTrue(metadata.getDatabaseSizeBytes() > 0);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogMetadata_deviceLocked_throwsSecurityException() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mKeyguardManager.isDeviceLocked(anyInt())).thenReturn(true);

        assertThrows(
                SecurityException.class,
                () -> mService.getAuditLogMetadata(mock(IAuditLogMetadataCallback.class)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogMetadata_flagDisabled_throwsException() throws Exception {
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        assertThrows(
                UnsupportedOperationException.class,
                () -> mService.getAuditLogMetadata(mock(IAuditLogMetadataCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testGetAuditLogMetadata_untrustedApp_throwsSecurityException() {
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.example.other"});
        assertThrows(
                SecurityException.class,
                () -> mService.getAuditLogMetadata(mock(IAuditLogMetadataCallback.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteFromSystemServer_readBackByUser0_returnsData() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 0)).thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME)).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString(AuditLogBundleKeys.QUERY, "query_user_0");
        mService.writeToAuditLogInternal(
                List.of(bundle), TEST_PACKAGE_NAME, 0, Process.SYSTEM_UID);
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setAuditedPackageName(TEST_PACKAGE_NAME).build();

        mService.getAuditLogData(query, callback);

        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> results = captor.getValue().getList();
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals(TEST_PACKAGE_NAME, results.get(0).getAuditedPackageName());
        assertEquals("query_user_0", results.get(0).getEgressedQuery());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteFromSystemServer_readBackByUser10_returnsData() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        int user10Uid = UserHandle.getUid(10, 1234);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(user10Uid);
        when(mInternal.isPccTrustedSystemComponent(user10Uid, TEST_PACKAGE_NAME)).thenReturn(true);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString(AuditLogBundleKeys.QUERY, "query_user_10");
        mService.writeToAuditLogInternal(
                List.of(bundle), TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID);
        when(mInjector.getCallingUid()).thenReturn(user10Uid);
        when(mPackageManager.getPackagesForUid(user10Uid))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setAuditedPackageName(TEST_PACKAGE_NAME).build();

        mService.getAuditLogData(query, callback);

        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> results = captor.getValue().getList();
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals(TEST_PACKAGE_NAME, results.get(0).getAuditedPackageName());
        assertEquals("query_user_10", results.get(0).getEgressedQuery());
    }

    @Test
    public void testWriteToAuditLogInternal_nullBundleInList_skipsNullElement() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, TEST_UID, UserHandle.getUserId(TEST_UID)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME)).thenReturn(true);
        List<PersistableBundle> data = new ArrayList<>();
        data.add(null);
        data.add(new PersistableBundle());

        boolean result =
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, UserHandle.getUserId(TEST_UID), TEST_UID);

        assertTrue(result);
    }

    @Test
    public void testWriteToAuditLogInternal_doesNotMutateCallerInputBundle() {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 0))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(TEST_UID, TEST_PACKAGE_NAME))
                .thenReturn(true);
        PersistableBundle bundle = new PersistableBundle();

        mService.writeToAuditLogInternal(
                List.of(bundle), TEST_PACKAGE_NAME, 0, Process.SYSTEM_UID);

        assertFalse(bundle.containsKey(AuditLogBundleKeys.ENTRY_TYPE));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_systemUid_setsGatewayEgress() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        int targetUidForUser10 = UserHandle.PER_USER_RANGE * 10 + 1234;
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE_NAME, 0, 10))
                .thenReturn(targetUidForUser10);
        when(mInternal.isPccTrustedSystemComponent(targetUidForUser10, TEST_PACKAGE_NAME))
                .thenReturn(true);
        injectSyncAuditModeContextForUser(10, mAuditLogDirUser2);
        List<PersistableBundle> data = List.of(new PersistableBundle());

        boolean result =
                mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME, 10, Process.SYSTEM_UID);

        assertTrue(result);
        mService.stopAudit();
        when(mInjector.getCallingUid()).thenReturn(targetUidForUser10);
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManager.getPackagesForUid(targetUidForUser10))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                PccSandboxManagerServiceImpl.GATEWAY_EGRESS,
                entries.get(0).getGatewayPackageName());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_pccUid_setsGatewayNone() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        int pccUid = Process.FIRST_PCC_UID;
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, pccUid, UserHandle.getUserId(pccUid)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(pccUid, TEST_PACKAGE_NAME)).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        List<PersistableBundle> data = List.of(bundle);

        boolean result =
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, UserHandle.getUserId(pccUid), pccUid);

        assertTrue(result);
        mService.stopAudit();
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                PccSandboxManagerServiceImpl.GATEWAY_NONE,
                entries.get(0).getGatewayPackageName());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_pcsUid_resolvesGatewayPackageName() throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        int pcsUid = Process.FIRST_APPLICATION_UID + 100;
        when(mPackageManagerInternal.isSameApp(
                        TEST_PACKAGE_NAME, pcsUid, UserHandle.getUserId(pcsUid)))
                .thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(pcsUid, TEST_PACKAGE_NAME)).thenReturn(true);
        when(mPackageManager.getPackagesForUid(pcsUid))
                .thenReturn(new String[] {TEST_PACKAGE_NAME});
        when(mPackageManager.checkPermission(
                        android.Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES,
                        TEST_PACKAGE_NAME))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mInjector.getNameForUid(mContext, pcsUid)).thenReturn(TEST_PACKAGE_NAME);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        List<PersistableBundle> data = List.of(bundle);

        boolean result =
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, UserHandle.getUserId(pcsUid), pcsUid);

        assertTrue(result);
        mService.stopAudit();
        mPermissionEnforcer.grant(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.ACCESS_PRIVATE_COMPUTE_AUDIT_DATA),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        IAuditLogDataCallback callback = mock(IAuditLogDataCallback.class);
        mService.getAuditLogData(new AuditLogDataQuery.Builder().build(), callback);
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(callback).onResult(captor.capture());
        List<AuditLogDataEntry> entries = captor.getValue().getList();
        assertEquals(1, entries.size());
        assertEquals(
                TEST_PACKAGE_NAME,
                entries.get(0).getGatewayPackageName());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testInjector_getAndSetAuditModeStatus_flagEnabled() {
        PccSandboxManagerServiceImpl.Injector injector =
                new PccSandboxManagerServiceImpl.Injector();

        try {
            injector.setAuditModeStatus(PccSandboxManager.STATUS_OFF);
            if (injector.getAuditModeStatus() == PccSandboxManager.STATUS_OFF) {
                injector.setAuditModeStatus(PccSandboxManager.STATUS_LIMITED);
                assertEquals(PccSandboxManager.STATUS_LIMITED, injector.getAuditModeStatus());

                injector.setAuditModeStatus(PccSandboxManager.STATUS_ALL);
                assertEquals(PccSandboxManager.STATUS_ALL, injector.getAuditModeStatus());
            }
        } catch (AssertionError e) {
            throw e;
        } catch (Throwable e) {
            // Sysprop set non-permitted in non-root test environment
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusOff_returnsFalse() {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_OFF);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        List<PersistableBundle> data = List.of(new PersistableBundle());

        assertFalse(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testInjector_setAuditModeStatus_invalidValue_defaultsToLimited() {
        PccSandboxManagerServiceImpl.Injector injector =
                new PccSandboxManagerServiceImpl.Injector();

        try {
            injector.setAuditModeStatus(-1);
            assertEquals(PccSandboxManager.STATUS_LIMITED, injector.getAuditModeStatus());
        } catch (AssertionError e) {
            throw e;
        } catch (RuntimeException e) {
            // Sysprop set non-permitted in non-root test environment
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testShellCmd_auditModeStatusCommands() {
        when(mInjector.getCallingUid()).thenReturn(Process.SHELL_UID);

        mService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-all"}, null, null);
        verify(mInjector).setAuditModeStatus(PccSandboxManager.STATUS_ALL);

        mService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-start"}, null, null);
        verify(mInjector, times(2)).setAuditModeStatus(PccSandboxManager.STATUS_ALL);

        mService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-limited"}, null, null);
        verify(mInjector).setAuditModeStatus(PccSandboxManager.STATUS_LIMITED);

        mService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-stop"}, null, null);
        verify(mInjector, times(2)).setAuditModeStatus(PccSandboxManager.STATUS_LIMITED);

        mService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"audit-off"}, null, null);
        verify(mInjector).setAuditModeStatus(PccSandboxManager.STATUS_OFF);
    }

    @Test
    public void testSetAuditModeStatus_toOff_clearsDatabaseAndVacuum() throws Exception {
        when(mInjector.getCallingUid()).thenReturn(TEST_UID);
        when(mPackageManager.getPackagesForUid(TEST_UID))
                .thenReturn(new String[] {"com.android.settings"});
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PRIVATE_COMPUTE_AUDIT_STATE),
                        anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mAuditLogDirUser1.mkdirs();
        File dbFile = new File(mAuditLogDirUser1, SqliteAuditLogSchema.DATABASE_NAME);
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            PersistableBundle bundle = new PersistableBundle();
            bundle.putBoolean("is_limited_data", false);
            db.write(1000L, System.currentTimeMillis(), 123, "com.test", bundle);
        }
        assertTrue(dbFile.exists());

        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        IResultCallback callback = mock(IResultCallback.class);
        mService.setAuditModeStatus(PccSandboxManager.STATUS_OFF, callback);

        verify(callback).onSuccess();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            assertTrue(db.read().isEmpty());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusLimited_filtersOtherLogs() throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);

        PersistableBundle binderBundle = new PersistableBundle();
        binderBundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);

        List<PersistableBundle> data = List.of(binderBundle);
        assertTrue(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));

        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertTrue(entries.isEmpty());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusLimited_allowsProactiveAssistance()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);

        PersistableBundle proactiveBundle = new PersistableBundle();
        List<PersistableBundle> data = List.of(proactiveBundle);

        assertTrue(
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 0, Process.SYSTEM_UID));

        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertEquals(1, entries.size());
            assertEquals(
                    AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE,
                    entries.get(0).getEntryType());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusAll_allowsAllLogs() throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);

        PersistableBundle binderBundle = new PersistableBundle();
        binderBundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);

        List<PersistableBundle> data = List.of(binderBundle);
        assertTrue(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));

        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertEquals(1, entries.size());
            assertEquals(
                    AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION,
                    entries.get(0).getEntryType());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusLimited_allowsCronetEgressFromPcs()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        when(mInjector.isPrivateComputeServicesUid(eq(TEST_UID))).thenReturn(true);
        when(mInjector.getNameForUid(mContext, TEST_UID)).thenReturn(TEST_PACKAGE_NAME);
        PersistableBundle cronetBundle = new PersistableBundle();
        cronetBundle.putLong("timestamp", System.currentTimeMillis());
        cronetBundle.putString(AuditLogBundleKeys.URL, "https://example.com");
        List<PersistableBundle> data = List.of(cronetBundle);

        boolean result =
                mService.writeToAuditLogInternal(
                        data, TEST_PACKAGE_NAME, 0, TEST_UID);

        assertTrue(result);
        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertEquals(1, entries.size());
            assertEquals(
                    AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK,
                    entries.get(0).getEntryType());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_proactiveAssistance_setsIsLimitedDataTrue()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE);
        List<PersistableBundle> data = List.of(bundle);

        boolean result = mService.writeToAuditLogInternal(
                data, TEST_PACKAGE_NAME, 0, Process.SYSTEM_UID);

        assertTrue(result);
        mService.stopAudit();

        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogEntry> entries = db.read();
            assertEquals(1, entries.size());
            assertTrue(entries.get(0).getBundle().getBoolean(
                    SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_unknownType_setsIsLimitedDataFalse()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(AuditLogBundleKeys.ENTRY_TYPE, AuditLogDataEntry.ENTRY_TYPE_UNKNOWN);
        List<PersistableBundle> data = List.of(bundle);

        boolean result = mService.writeToAuditLogInternal(
                data, TEST_PACKAGE_NAME, 0, TEST_UID);

        assertTrue(result);
        mService.stopAudit();

        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogEntry> entries = db.read();
            assertEquals(1, entries.size());
            assertFalse(entries.get(0).getBundle().getBoolean(
                    SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA));
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_updatesDisabled_setsIsLimitedDataFalse()
            throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putString(AuditLogBundleKeys.QUERY, "query_disabled");
        List<PersistableBundle> data = List.of(bundle);

        boolean result = mService.writeToAuditLogInternal(
                data, TEST_PACKAGE_NAME, 0, TEST_UID);

        assertTrue(result);
        mService.stopAudit();

        List<AuditLogEntry> entries = AuditModeContext.readAuditLogs(mContext, mAuditLogDirUser1);
        assertEquals(1, entries.size());
        assertFalse(entries.get(0).getBundle().getBoolean(
                SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusLimited_allowsPccGatewayNetworkDirectly()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK);
        List<PersistableBundle> data = List.of(bundle);

        boolean result = mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME);

        assertTrue(result);
        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertEquals(1, entries.size());
            assertEquals(
                    AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK,
                    entries.get(0).getEntryType());
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_statusLimited_filtersExplicitUnknownType()
            throws Exception {
        when(mInjector.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_LIMITED);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);

        PersistableBundle unknownBundle = new PersistableBundle();
        unknownBundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_UNKNOWN);
        List<PersistableBundle> data = List.of(unknownBundle);

        assertTrue(mService.writeToAuditLogInternal(data, TEST_PACKAGE_NAME));

        mService.stopAudit();
        try (SqliteAuditLogDatabase db =
                new SqliteAuditLogDatabase(mContext, mAuditLogDirUser1, 0)) {
            List<AuditLogDataEntry> entries =
                    db.readDataEntries(new AuditLogDataQuery.Builder().build());
            assertTrue(entries.isEmpty());
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
    public void testWriteToAuditLogInternal_updatesDisabled_proactive_setsIsLimitedDataTrue()
            throws Exception {
        when(mInjector.auditModeEnabled()).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        when(mPackageManagerInternal.getPackageUid(eq(TEST_PACKAGE_NAME), anyInt(), eq(0)))
                .thenReturn(TEST_UID);
        when(mInternal.isPccTrustedSystemComponent(anyInt(), anyString())).thenReturn(true);
        injectSyncAuditModeContextForUser(0, mAuditLogDirUser1);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(
                AuditLogBundleKeys.ENTRY_TYPE,
                AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE);
        List<PersistableBundle> data = List.of(bundle);

        boolean result = mService.writeToAuditLogInternal(
                data, TEST_PACKAGE_NAME, 0, Process.SYSTEM_UID);

        assertTrue(result);
        mService.stopAudit();

        List<AuditLogEntry> entries = AuditModeContext.readAuditLogs(mContext, mAuditLogDirUser1);
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).getBundle().getBoolean(
                SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA));
    }
}
