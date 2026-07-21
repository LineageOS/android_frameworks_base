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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Looper;
import android.platform.test.annotations.Presubmit;
import android.print.IPrintSpooler;
import android.print.IPrintSpoolerCallbacks;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/** Tests for RemotePrintSpooler. */
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class RemotePrintSpoolerTest {

    @Mock private Context mContext;

    @Mock private RemotePrintSpooler.PrintSpoolerCallbacks mMockCallbacks;

    @Mock private IPrintSpooler mMockSpooler;

    @Mock private IBinder mMockBinder;

    private RemotePrintSpooler mSpooler;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        doReturn(Looper.getMainLooper()).when(mContext).getMainLooper();

        doReturn(mMockBinder).when(mMockSpooler).asBinder();
        doReturn(mMockSpooler).when(mMockBinder).queryLocalInterface(any());

        doAnswer(
                        invocation -> {
                            IPrintSpoolerCallbacks callback = invocation.getArgument(0);
                            int sequence = invocation.getArgument(4);
                            callback.onGetPrintJobInfosResult(null, sequence);
                            return null;
                        })
                .when(mMockSpooler)
                .getPrintJobInfos(
                        any(), nullable(ComponentName.class), anyInt(), anyInt(), anyInt());

        doAnswer(
                        invocation -> {
                            ServiceConnection conn = invocation.getArgument(1);
                            conn.onServiceConnected(
                                    new ComponentName(
                                            "com.android.printspooler", "PrintSpoolerService"),
                                    mMockBinder);
                            return true;
                        })
                .when(mContext)
                .bindServiceAsUser(any(), any(), anyInt(), any());

        doNothing().when(mContext).unbindService(any());
        doReturn(mContext).when(mContext).createPackageContextAsUser(any(), anyInt(), any());

        mSpooler = new RemotePrintSpooler(mContext, 0, false, mMockCallbacks);
    }

    @After
    public void tearDown() throws Exception {
        if (mMockitoSession != null) {
            mMockitoSession.close();
        }
    }

    @Test
    public void testDestroy_whenUnbound_doesNotCallUnbindService() {
        mSpooler.destroy();
        verify(mContext, never()).unbindService(any());
    }

    @Test
    public void testDestroy_whenBound_executesUnbindService() {
        // Trigger an operation to make mSpooler bind its service.
        mSpooler.getPrintJobInfos(null, 0, 0);

        mSpooler.destroy();
        verify(mContext).unbindService(any());
    }

    @Test
    public void testOperationAfterDestroy_throwsIllegalStateException() {
        mSpooler.destroy();

        assertThrows(IllegalStateException.class, () -> mSpooler.getPrintJobInfos(null, 0, 0));
    }
}
