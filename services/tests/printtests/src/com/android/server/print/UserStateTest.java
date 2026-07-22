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
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.print.IPrintDocumentAdapter;
import android.print.IPrintSpooler;
import android.print.IPrintSpoolerCallbacks;
import android.print.flags.Flags;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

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
        doReturn(Collections.emptyList())
                .when(mMockPackageManager)
                .queryIntentServicesAsUser(any(), anyInt(), anyInt());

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

        mUserState.print("TestJob", mockAdapter, null, "com.example.app", 1000);
        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();

        mUserState.removeObsoletePrintJobs();

        assertThat(mStateStore.hasPrintJobsToPrune()).isTrue();
    }
}
