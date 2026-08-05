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

package com.android.server.print;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.print.IPrintDocumentAdapter;
import android.print.IPrintSpooler;
import android.print.IPrintSpoolerCallbacks;
import android.print.PrintJobId;
import android.print.PrintJobInfo;
import android.print.PrintManager;
import android.print.flags.Flags;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.BackgroundThread;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.util.Collections;
import java.util.List;

/** Tests for {@link UserState} boot deferral and startup behavior. */
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class UserStateTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.NULL_DEFAULT);

    @Rule public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    private Context mContext;

    @Mock private ContentResolver mMockContentResolver;

    @Mock private PackageManager mMockPackageManager;

    @Mock private RemotePrintSpooler mMockSpooler;

    @Mock private IPrintSpooler mMockIPrintSpooler;

    @Mock private IBinder mMockBinder;

    private final Object mLock = new Object();
    private File mTestStateFile;
    private PrintUserStateStore mStateStore;
    private UserState mUserState;
    private ComponentName mTestServiceName;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mContext = spy(ApplicationProvider.getApplicationContext());
        doReturn(mMockContentResolver).when(mContext).getContentResolver();
        doReturn(mMockPackageManager).when(mContext).getPackageManager();

        mTestServiceName = new ComponentName("com.example.print", "TestPrintService");
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = mTestServiceName.getPackageName();
        resolveInfo.serviceInfo.name = mTestServiceName.getClassName();
        resolveInfo.serviceInfo.permission = android.Manifest.permission.BIND_PRINT_SERVICE;

        doReturn(List.of(resolveInfo))
                .when(mMockPackageManager)
                .queryIntentServicesAsUser(any(Intent.class), anyInt(), anyInt());

        doReturn(mMockBinder).when(mMockIPrintSpooler).asBinder();
        doReturn(mMockIPrintSpooler).when(mMockBinder).queryLocalInterface(any());

        doAnswer(
                        invocation -> {
                            IPrintSpoolerCallbacks callback = invocation.getArgument(0);
                            int sequence = invocation.getArgument(4);
                            callback.onGetPrintJobInfosResult(null, sequence);
                            return null;
                        })
                .when(mMockIPrintSpooler)
                .getPrintJobInfos(
                        any(), nullable(ComponentName.class), anyInt(), anyInt(), anyInt());

        mTestStateFile = new File(mTemporaryFolder.newFolder("print"), "print_user_state.xml");
        mStateStore = new PrintUserStateStore(mTestStateFile);
        mUserState =
                new UserState(
                        mContext, UserHandle.myUserId(), mLock, false, mMockSpooler, mStateStore);
    }

    @After
    public void tearDown() throws Exception {
        if (mMockitoSession != null) {
            mMockitoSession.close();
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenFlagDisabledAndNoJobs_stillCallsSpooler() {
        mUserState.removeObsoletePrintJobs();

        verify(mMockSpooler).removeObsoletePrintJobs();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenNoJobsToPrune_skipsSpoolerCall() {
        mUserState.removeObsoletePrintJobs();

        verify(mMockSpooler, never()).removeObsoletePrintJobs();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenJobsExist_callsSpooler() {
        mStateStore.writeHasPrintJobs(true);

        mUserState.removeObsoletePrintJobs();

        verify(mMockSpooler).removeObsoletePrintJobs();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenCreatedJobInAppCache_preservesHasPrintJobsState() {
        IPrintDocumentAdapter mockAdapter = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter).asBinder();

        var bundle = mUserState.print("TestJob", mockAdapter, null, "com.example.app", 1000);
        PrintJobInfo printJob = (PrintJobInfo) bundle.getParcelable(PrintManager.EXTRA_PRINT_JOB);
        doReturn(List.of(printJob))
                .when(mMockSpooler)
                .getPrintJobInfos(any(), anyInt(), anyInt());

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        mUserState.removeObsoletePrintJobs();

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testUpdateIfNeeded_whenServiceRemovedAndNoJobsToPrune_skipsSpoolerQuery() {
        // Verify that TestPrintService is installed before package removal
        assertThat(
                        mUserState.getPrintServices(
                                PrintManager.ENABLED_SERVICES | PrintManager.DISABLED_SERVICES))
                .hasSize(1);

        // Simulate package uninstallation by returning an empty list of print services
        doReturn(Collections.emptyList())
                .when(mMockPackageManager)
                .queryIntentServicesAsUser(any(Intent.class), anyInt(), anyInt());

        // Invoke public function updateIfNeededLocked() triggered by package changes
        mUserState.updateIfNeededLocked();

        // Drain background thread handler where active print job cleanup is dispatched
        BackgroundThread.getHandler().runWithScissors(() -> {}, 5000);

        // Verify that PrintSpooler query is NOT invoked when no jobs exist
        verify(mMockSpooler, never()).getPrintJobInfos(any(), anyInt(), anyInt());
    }

    @Test
    @DisableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testUpdateIfNeeded_whenFlagDisabledAndServiceRemoved_queriesSpooler() {
        // Verify that TestPrintService is installed before package removal
        assertThat(
                        mUserState.getPrintServices(
                                PrintManager.ENABLED_SERVICES | PrintManager.DISABLED_SERVICES))
                .hasSize(1);

        // Simulate package uninstallation by returning an empty list of print services
        doReturn(Collections.emptyList())
                .when(mMockPackageManager)
                .queryIntentServicesAsUser(any(Intent.class), anyInt(), anyInt());

        // Invoke public function updateIfNeededLocked() triggered by package changes
        mUserState.updateIfNeededLocked();

        // Drain background thread handler where active print job cleanup is dispatched
        BackgroundThread.getHandler().runWithScissors(() -> {}, 5000);

        // Verify that PrintSpooler query IS invoked when flag is disabled
        verify(mMockSpooler).getPrintJobInfos(any(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testOnPrintJobStateChanged_whenTerminalStateCompleted_clearsHasPrintJobsState() {
        IPrintDocumentAdapter mockAdapter = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter).asBinder();

        var bundle = mUserState.print("TestJob", mockAdapter, null, "com.example.app", 1000);
        PrintJobInfo printJob = (PrintJobInfo) bundle.getParcelable(PrintManager.EXTRA_PRINT_JOB);
        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        printJob.setState(PrintJobInfo.STATE_COMPLETED);
        mUserState.onPrintJobStateChanged(printJob);

        assertThat(mStateStore.hasPrintJobsToPrune()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testOnPrintJobStateChanged_whenTerminalStateCanceled_clearsHasPrintJobsState() {
        IPrintDocumentAdapter mockAdapter = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter).asBinder();

        var bundle = mUserState.print("TestJob", mockAdapter, null, "com.example.app", 1000);
        PrintJobInfo printJob = (PrintJobInfo) bundle.getParcelable(PrintManager.EXTRA_PRINT_JOB);
        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        printJob.setState(PrintJobInfo.STATE_CANCELED);
        mUserState.onPrintJobStateChanged(printJob);

        assertThat(mStateStore.hasPrintJobsToPrune()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testOnPrintJobStateChanged_whenFailedState_preservesHasPrintJobsState() {
        IPrintDocumentAdapter mockAdapter = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter).asBinder();

        var bundle = mUserState.print("TestJob", mockAdapter, null, "com.example.app", 1000);
        PrintJobInfo printJob = (PrintJobInfo) bundle.getParcelable(PrintManager.EXTRA_PRINT_JOB);
        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        printJob.setState(PrintJobInfo.STATE_FAILED);
        mUserState.onPrintJobStateChanged(printJob);

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testOnPrintJobStateChanged_whenMultipleJobs_onlyClearsWhenAllJobsTerminal() {
        IPrintDocumentAdapter mockAdapter1 = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter1).asBinder();
        IPrintDocumentAdapter mockAdapter2 = mock(IPrintDocumentAdapter.class);
        doReturn(mMockBinder).when(mockAdapter2).asBinder();

        var bundle1 = mUserState.print("Job1", mockAdapter1, null, "com.example.app", 1000);
        var bundle2 = mUserState.print("Job2", mockAdapter2, null, "com.example.app", 1000);
        PrintJobInfo job1 = (PrintJobInfo) bundle1.getParcelable(PrintManager.EXTRA_PRINT_JOB);
        PrintJobInfo job2 = (PrintJobInfo) bundle2.getParcelable(PrintManager.EXTRA_PRINT_JOB);

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        job1.setState(PrintJobInfo.STATE_COMPLETED);
        mUserState.onPrintJobStateChanged(job1);

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        job2.setState(PrintJobInfo.STATE_CANCELED);
        mUserState.onPrintJobStateChanged(job2);

        assertThat(mStateStore.hasPrintJobsToPrune()).isFalse();
        verify(mMockSpooler).setHasActivePrintJobs(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenJobsSurvive_preservesState() {
        mStateStore.writeHasPrintJobs(true);

        PrintJobInfo survivingJob = new PrintJobInfo();
        survivingJob.setId(new PrintJobId());
        survivingJob.setState(PrintJobInfo.STATE_FAILED);
        doReturn(List.of(survivingJob))
                .when(mMockSpooler)
                .getPrintJobInfos(any(), anyInt(), anyInt());

        mUserState.removeObsoletePrintJobs();

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();
        verify(mMockSpooler).setHasActivePrintJobs(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_SKIP_UNNEEDED_PRINT_CLEANUP)
    public void testRemoveObsoletePrintJobs_whenNoJobsSurvive_clearsState() {
        mStateStore.writeHasPrintJobs(true);

        doReturn(null)
                .when(mMockSpooler)
                .getPrintJobInfos(any(), anyInt(), anyInt());

        mUserState.removeObsoletePrintJobs();

        assertThat(mStateStore.hasPrintJobsToPrune()).isFalse();
        verify(mMockSpooler).setHasActivePrintJobs(false);
    }
}
