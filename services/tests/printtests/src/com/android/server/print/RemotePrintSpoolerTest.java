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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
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

import com.android.compatibility.common.util.PollingCheck;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.CountDownLatch;

/** Tests for RemotePrintSpooler. */
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class RemotePrintSpoolerTest {

    @Mock private Context mContext;

    @Mock private RemotePrintSpooler.PrintSpoolerCallbacks mMockCallbacks;

    @Mock private IPrintSpooler mMockSpooler;

    @Mock private IBinder mMockBinder;

    private ServiceConnection mCapturedConnection;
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
                            mCapturedConnection = invocation.getArgument(1);
                            mCapturedConnection.onServiceConnected(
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

    @Test
    public void testBindServiceAsUserReturnsFalse_unbindsConnectionAndResetsNeedsUnbind() {
        doReturn(false).when(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        mSpooler.getPrintJobInfos(null, 0, 0);

        verify(mContext).unbindService(any());

        mSpooler.destroy();
        verify(mContext).unbindService(any());
    }

    @Test
    public void testOnBindingDied_unbindsDeadConnectionBeforeRebinding() {
        InOrder inOrder = inOrder(mContext);

        // Initial operation triggers first bindServiceAsUser call
        mSpooler.getPrintJobInfos(null, 0, 0);
        inOrder.verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        // Simulate binding death
        mCapturedConnection.onBindingDied(
                new ComponentName("com.android.printspooler", "PrintSpoolerService"));

        // Subsequent operation MUST unbind dead connection FIRST, then trigger second
        // bindServiceAsUser call
        mSpooler.getPrintJobInfos(null, 0, 0);
        inOrder.verify(mContext).unbindService(any());
        inOrder.verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        // Destroy unbinds the second connection
        mSpooler.destroy();
        inOrder.verify(mContext).unbindService(any());
    }

    @Test
    public void testOnNullBinding_unbindsDeadConnectionBeforeRebinding() {
        InOrder inOrder = inOrder(mContext);

        // Initial operation triggers first bindServiceAsUser call
        mSpooler.getPrintJobInfos(null, 0, 0);
        inOrder.verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        // Simulate null binding
        mCapturedConnection.onNullBinding(
                new ComponentName("com.android.printspooler", "PrintSpoolerService"));

        // Subsequent operation MUST unbind dead connection FIRST, then trigger second
        // bindServiceAsUser call
        mSpooler.getPrintJobInfos(null, 0, 0);
        inOrder.verify(mContext).unbindService(any());
        inOrder.verify(mContext).bindServiceAsUser(any(), any(), anyInt(), any());

        // Destroy unbinds the second connection
        mSpooler.destroy();
        inOrder.verify(mContext).unbindService(any());
    }

    @Test
    public void testDestroy_waitsForInFlightOperationToCompleteBeforeUnbinding() throws Exception {
        CountDownLatch inOperation = new CountDownLatch(1);
        CountDownLatch finishOperation = new CountDownLatch(1);

        // Stub getPrintJobInfos to hold operation in-flight
        doAnswer(
                        invocation -> {
                            inOperation.countDown();
                            finishOperation.await();
                            IPrintSpoolerCallbacks callback = invocation.getArgument(0);
                            int sequence = invocation.getArgument(4);
                            callback.onGetPrintJobInfosResult(null, sequence);
                            return null;
                        })
                .when(mMockSpooler)
                .getPrintJobInfos(
                        any(), nullable(ComponentName.class), anyInt(), anyInt(), anyInt());

        // Thread 1: Start IPC operation.
        Thread t1 = new Thread(() -> mSpooler.getPrintJobInfos(null, 0, 0));
        t1.start();
        inOperation.await();

        // Thread 2: Call destroy() while T1 is mid-operation.
        Thread t2 = new Thread(() -> mSpooler.destroy());
        t2.start();

        // Wait until T2 is confirmed sitting at mLock.wait() inside unbindLocked()
        PollingCheck.waitFor(5000, () -> t2.getState() == Thread.State.WAITING);
        assertThat(t2.getState()).isEqualTo(Thread.State.WAITING);

        // Invariant 1: unbindService MUST NOT be called while T1 is in flight!
        verify(mContext, never()).unbindService(any());

        // Unblock T1 (operation finishes and calls mLock.notifyAll()).
        finishOperation.countDown();

        t1.join(5000);
        t2.join(5000);

        // Invariant 2: unbindService MUST be called now that T1 has completed!
        verify(mContext).unbindService(any());
    }
}
