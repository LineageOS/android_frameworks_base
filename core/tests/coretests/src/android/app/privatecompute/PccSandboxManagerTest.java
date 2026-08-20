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
package android.app.privatecompute;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.privatecompute.PccSandboxManager.Injector;
import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.os.OutcomeReceiver;
import android.os.ParcelFileDescriptor;
import android.os.ParcelableException;
import android.os.PersistableBundle;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PccSandboxManagerTest {

    private static final long SECOND_TO_NS = TimeUnit.SECONDS.toNanos(1);

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    private PccSandboxManager mPccSandboxManager;
    @Mock private Context mContext;
    @Mock private IPccSandboxManager mService;
    @Mock private Injector mInjector;

    @Before
    public void setUp() {
        mPccSandboxManager = new PccSandboxManager(mService, mContext, mInjector);
    }

    @Test
    public void testWriteToAuditLog_withoutBatching_callsCorrectMethod() throws RemoteException {
        when(mInjector.auditModeBatchingEnabled()).thenReturn(false);
        when(mInjector.auditModeMaxBatchSize()).thenReturn(1);
        when(mInjector.auditModeFlushAgeNanos()).thenReturn(1L * SECOND_TO_NS);
        when(mInjector.clientTimestampNanos()).thenReturn(0L); // 0 ns

        mPccSandboxManager.writeToAuditLog(new PersistableBundle());

        verify(mService).writeToAuditLog(any(), any());
        verify(mService, never()).batchWriteToAuditLog(any(), any());
    }

    @Test
    public void testWriteToAuditLog_withBatching_callsCorrectMethod() throws RemoteException {
        when(mInjector.auditModeBatchingEnabled()).thenReturn(true);
        when(mInjector.auditModeMaxBatchSize()).thenReturn(1);
        when(mInjector.auditModeFlushAgeNanos()).thenReturn(1L * SECOND_TO_NS);
        when(mInjector.clientTimestampNanos()).thenReturn(0L).thenReturn(1L); // 0 and 1 ns

        mPccSandboxManager.writeToAuditLog(new PersistableBundle());

        verify(mService, never()).writeToAuditLog(any(), any());
        verify(mService).batchWriteToAuditLog(any(), any());
    }

    @Test
    public void testWriteToAuditLog_withBatching_batchesCorrectly() throws RemoteException {
        int maxBatchSize = 3;
        when(mInjector.auditModeBatchingEnabled()).thenReturn(true);
        when(mInjector.auditModeMaxBatchSize()).thenReturn(maxBatchSize);
        when(mInjector.auditModeFlushAgeNanos()).thenReturn(1L * SECOND_TO_NS);
        // Times are 0, 1, 2, 3, 4, 5 ns. No items are flushed due to being old.
        when(mInjector.clientTimestampNanos())
                .thenReturn(0L)
                .thenReturn(1L)
                .thenReturn(2L)
                .thenReturn(3L)
                .thenReturn(4L)
                .thenReturn(5L);

        // add 2 items, none are flushed.
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());

        verify(mService, never()).batchWriteToAuditLog(any(), any());

        // add 3rd item, batch is full, so we flush.
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());
        verify(mService, times(1)).batchWriteToAuditLog(any(), any());

        // add items 4-5, no flush.
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());
        verify(mService, times(1)).batchWriteToAuditLog(any(), any());

        // add 6th item, batch is full, so we flush.
        mPccSandboxManager.writeToAuditLog(new PersistableBundle());
        verify(mService, times(2)).batchWriteToAuditLog(any(), any());
    }

    @Test
    public void testWriteToAuditLog_withBatching_flushesWhenOldItemIsPresent()
            throws RemoteException {
        when(mInjector.auditModeBatchingEnabled()).thenReturn(true);
        when(mInjector.auditModeMaxBatchSize()).thenReturn(3);
        when(mInjector.auditModeFlushAgeNanos()).thenReturn(1L * SECOND_TO_NS);
        when(mInjector.clientTimestampNanos()).thenReturn(0L).thenReturn(2L * SECOND_TO_NS);

        mPccSandboxManager.writeToAuditLog(new PersistableBundle()); // add item at 0 sec
        verify(mService, never()).batchWriteToAuditLog(any(), any());

        mPccSandboxManager.writeToAuditLog(new PersistableBundle()); // add item at 2 sec, flush
        verify(mService).batchWriteToAuditLog(any(), any());
    }

    @Test
    public void testWriteToAuditLog_withBatching_isThreadSafe() throws Exception {
        int maxBatchSize = 10;
        int numThreads = 5;
        int logsPerThread = 20;
        int totalLogs = numThreads * logsPerThread;
        int expectedFlushes = totalLogs / maxBatchSize;
        final AtomicLong fakeClock = new AtomicLong(0);
        when(mInjector.auditModeBatchingEnabled()).thenReturn(true);
        when(mInjector.auditModeMaxBatchSize()).thenReturn(maxBatchSize);
        // Set a long flush time so only batch size triggers flushes.
        when(mInjector.auditModeFlushAgeNanos()).thenReturn(Long.MAX_VALUE);
        when(mInjector.clientTimestampNanos()).thenAnswer(inv -> fakeClock.getAndIncrement());
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);

        for (int i = 0; i < totalLogs; i++) {
            var unused = executor.submit(() -> {
                mPccSandboxManager.writeToAuditLog(new PersistableBundle());
            });
        }
        executor.shutdown();

        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        verify(mService, times(expectedFlushes)).batchWriteToAuditLog(any(), any());
    }

    @Test
    public void testClearLogStorage_successCallback() throws Exception {
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(0);
                            cb.onSuccess();
                            return null;
                        })
                .when(mService)
                .clearAuditLogs(any());

        mPccSandboxManager.clearAuditLogs(Runnable::run, callback);
        verify(mService).clearAuditLogs(any());
        verify(callback).onResult(null);
    }

    @Test
    public void testClearAuditLogs_failureCallback() throws Exception {
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(0);
                            cb.onFailure(new ParcelableException(new Exception("test")));
                            return null;
                        })
                .when(mService)
                .clearAuditLogs(any());

        mPccSandboxManager.clearAuditLogs(Runnable::run, callback);
        verify(callback).onError(any());
    }

    @Test(expected = RuntimeException.class)
    public void testClearAuditLogs_remoteExceptionThrown() throws Exception {
        doThrow(new RemoteException()).when(mService).clearAuditLogs(any());
        mPccSandboxManager.clearAuditLogs(Runnable::run, Mockito.mock(OutcomeReceiver.class));
    }

    @Test
    public void testGetAuditModeStatus_delegatesToService() throws Exception {
        when(mService.getAuditModeStatus()).thenReturn(PccSandboxManager.STATUS_ALL);
        assertEquals(PccSandboxManager.STATUS_ALL, mPccSandboxManager.getAuditModeStatus());
        verify(mService).getAuditModeStatus();
    }

    @Test(expected = RuntimeException.class)
    public void testGetAuditModeStatus_remoteExceptionThrown() throws Exception {
        when(mService.getAuditModeStatus()).thenThrow(new RemoteException());
        mPccSandboxManager.getAuditModeStatus();
    }

    @Test
    public void testSetAuditModeStatus_successCallback() throws Exception {
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(1);
                            cb.onSuccess();
                            return null;
                        })
                .when(mService)
                .setAuditModeStatus(eq(PccSandboxManager.STATUS_ALL), any());

        mPccSandboxManager.setAuditModeStatus(
                PccSandboxManager.STATUS_ALL, Runnable::run, callback);
        verify(mService).setAuditModeStatus(eq(PccSandboxManager.STATUS_ALL), any());
        verify(callback).onResult(null);
    }

    @Test
    public void testSetAuditModeStatus_failureCallback() throws Exception {
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(1);
                            cb.onFailure(new ParcelableException(new Exception("test")));
                            return null;
                        })
                .when(mService)
                .setAuditModeStatus(eq(PccSandboxManager.STATUS_ALL), any());

        mPccSandboxManager.setAuditModeStatus(
                PccSandboxManager.STATUS_ALL, Runnable::run, callback);
        verify(callback).onError(any());
    }

    @Test(expected = RuntimeException.class)
    public void testSetAuditModeStatus_remoteExceptionThrown() throws Exception {
        doThrow(new RemoteException()).when(mService).setAuditModeStatus(anyInt(), any());
        mPccSandboxManager.setAuditModeStatus(
                PccSandboxManager.STATUS_ALL, Runnable::run, Mockito.mock(OutcomeReceiver.class));
    }

    @Test
    public void testGetAuditLogData_successCallback() throws Exception {
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();
        OutcomeReceiver<List<AuditLogDataEntry>, PccAuditException> callback =
                Mockito.mock(OutcomeReceiver.class);
        List<AuditLogDataEntry> entries = new ArrayList<>();
        doAnswer(
                        inv -> {
                            IAuditLogDataCallback cb = inv.getArgument(1);
                            cb.onResult(new ParceledListSlice<>(entries));
                            return null;
                        })
                .when(mService)
                .getAuditLogData(eq(query), any());

        mPccSandboxManager.getAuditLogData(query, Runnable::run, callback);
        verify(mService).getAuditLogData(eq(query), any());
        verify(callback).onResult(entries);
    }

    @Test
    public void testGetAuditLogData_failureCallback() throws Exception {
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();
        OutcomeReceiver<List<AuditLogDataEntry>, PccAuditException> callback =
                Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IAuditLogDataCallback cb = inv.getArgument(1);
                            cb.onFailure(new ParcelableException(new Exception("test")));
                            return null;
                        })
                .when(mService)
                .getAuditLogData(eq(query), any());

        mPccSandboxManager.getAuditLogData(query, Runnable::run, callback);
        verify(callback).onError(any());
    }

    @Test(expected = RuntimeException.class)
    public void testGetAuditLogData_remoteExceptionThrown() throws Exception {
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();
        doThrow(new RemoteException()).when(mService).getAuditLogData(any(), any());
        mPccSandboxManager.getAuditLogData(
                query, Runnable::run, Mockito.mock(OutcomeReceiver.class));
    }

    @Test
    public void testExportAuditLogData_successCallback() throws Exception {
        ParcelFileDescriptor pfd = Mockito.mock(ParcelFileDescriptor.class);
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(1);
                            cb.onSuccess();
                            return null;
                        })
                .when(mService)
                .exportAuditLogData(eq(pfd), any());

        mPccSandboxManager.exportAuditLogData(pfd, Runnable::run, callback);
        verify(mService).exportAuditLogData(eq(pfd), any());
        verify(callback).onResult(null);
        verify(pfd).close();
    }

    @Test
    public void testExportAuditLogData_failureCallback() throws Exception {
        ParcelFileDescriptor pfd = Mockito.mock(ParcelFileDescriptor.class);
        OutcomeReceiver<Void, PccAuditException> callback = Mockito.mock(OutcomeReceiver.class);
        doAnswer(
                        inv -> {
                            IResultCallback cb = inv.getArgument(1);
                            cb.onFailure(new ParcelableException(new Exception("test")));
                            return null;
                        })
                .when(mService)
                .exportAuditLogData(eq(pfd), any());

        mPccSandboxManager.exportAuditLogData(pfd, Runnable::run, callback);
        verify(callback).onError(any());
        verify(pfd).close();
    }

    @Test(expected = RuntimeException.class)
    public void testExportAuditLogData_remoteExceptionThrown() throws Exception {
        ParcelFileDescriptor pfd = Mockito.mock(ParcelFileDescriptor.class);
        doThrow(new RemoteException()).when(mService).exportAuditLogData(any(), any());
        mPccSandboxManager.exportAuditLogData(
                pfd, Runnable::run, Mockito.mock(OutcomeReceiver.class));
    }

    @Test
    public void testRegisterAuditModeStatusListener_delegatesAndReceivesUpdates() throws Exception {
        Consumer<Integer> listener = Mockito.mock(Consumer.class);
        ArgumentCaptor<IAuditModeStatusListener> captor =
                ArgumentCaptor.forClass(IAuditModeStatusListener.class);

        mPccSandboxManager.registerAuditModeStatusListener(Runnable::run, listener);
        verify(mService).registerAuditModeStatusListener(captor.capture());

        captor.getValue().onAuditModeStatusChanged(PccSandboxManager.STATUS_ALL);
        verify(listener).accept(PccSandboxManager.STATUS_ALL);
    }

    @Test
    public void testRegisterAuditModeStatusListener_alreadyRegistered_doesNotRegisterAgain()
            throws Exception {
        Consumer<Integer> listener = Mockito.mock(Consumer.class);
        mPccSandboxManager.registerAuditModeStatusListener(Runnable::run, listener);
        mPccSandboxManager.registerAuditModeStatusListener(Runnable::run, listener);

        verify(mService, times(1)).registerAuditModeStatusListener(any());
    }

    @Test(expected = RuntimeException.class)
    public void testRegisterAuditModeStatusListener_remoteExceptionThrown() throws Exception {
        doThrow(new RemoteException()).when(mService).registerAuditModeStatusListener(any());
        mPccSandboxManager.registerAuditModeStatusListener(
                Runnable::run, Mockito.mock(Consumer.class));
    }

    @Test
    public void testUnregisterAuditModeStatusListener_delegatesToService() throws Exception {
        Consumer<Integer> listener = Mockito.mock(Consumer.class);
        ArgumentCaptor<IAuditModeStatusListener> captor =
                ArgumentCaptor.forClass(IAuditModeStatusListener.class);

        mPccSandboxManager.registerAuditModeStatusListener(Runnable::run, listener);
        verify(mService).registerAuditModeStatusListener(captor.capture());

        mPccSandboxManager.unregisterAuditModeStatusListener(listener);
        verify(mService).unregisterAuditModeStatusListener(captor.getValue());
    }

    @Test
    public void testUnregisterAuditModeStatusListener_notRegistered_doesNothing() throws Exception {
        Consumer<Integer> listener = Mockito.mock(Consumer.class);
        mPccSandboxManager.unregisterAuditModeStatusListener(listener);
        verify(mService, never()).unregisterAuditModeStatusListener(any());
    }

    @Test(expected = RuntimeException.class)
    public void testUnregisterAuditModeStatusListener_remoteExceptionThrown() throws Exception {
        Consumer<Integer> listener = Mockito.mock(Consumer.class);
        mPccSandboxManager.registerAuditModeStatusListener(Runnable::run, listener);
        doThrow(new RemoteException()).when(mService).unregisterAuditModeStatusListener(any());
        mPccSandboxManager.unregisterAuditModeStatusListener(listener);
    }
}
