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

package android.hardware.hid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.DeadObjectException;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.ServiceSpecificException;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class HidDeviceTest {
    private IHidManager mService;
    private HidDevice mDevice;
    private HidDeviceInfo mInfo;
    private static final long TIMEOUT_MS = 2000;
    private final Executor mImmediateExecutor = Runnable::run;

    @Before
    public void setUp() {
        mService = mock(IHidManager.class);
        mInfo = createSampleInfo();
        Context context = mock(Context.class);
        when(context.getOpPackageName()).thenReturn("com.example.app");
        mDevice = new HidDevice(context, mInfo, mService);
    }

    @Test
    public void testOpen_Success() throws InterruptedException, RemoteException {
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        verify(mService).open(any(HidDeviceInfo.class), anyString(), any());
        assertTrue(mDevice.isOpen());
    }

    @Test
    public void testOpen_NoPermission() throws InterruptedException, RemoteException {
        doThrow(new SecurityException("Permission denied"))
                .when(mService).open(any(HidDeviceInfo.class), anyString(), any());
        Exception error = performOpen();
        // Verify the error is propagated and state remains CLOSED.
        assertTrue("Expected SecurityException", error instanceof SecurityException);
        assertFalse("Device state should remain CLOSED", mDevice.isOpen());
    }

    @Test
    public void testOpen_Failure_ThrowsException() throws InterruptedException, RemoteException {
        doThrow(new ServiceSpecificException(-1, "Hardware error"))
                .when(mService).open(any(HidDeviceInfo.class), anyString(), any());

        Exception error = performOpen();

        assertNotNull("Callback should have received an error", error);
        assertTrue("Error should be wrapped in IOException", error instanceof IOException);
        assertFalse("Device should remain CLOSED", mDevice.isOpen());
    }

    @Test
    public void testClose_Success() throws InterruptedException, RemoteException {
        // Transition to OPENED state first.
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);

        mDevice.close();

        verify(mService).close(any(HidDeviceInfo.class));
        assertFalse("Device state should be CLOSED", mDevice.isOpen());
    }

    @Test
    public void testClose_WhenAlreadyClosed_ReturnsEarly() throws RemoteException {
        assertFalse("Device state should be CLOSED", mDevice.isOpen());

        mDevice.close();

        // Verify the service was never called because the device was already closed.
        verify(mService, never()).close(any(HidDeviceInfo.class));
    }

    @Test
    public void testClose_DeadObjectException_TransitionsToClosed()
            throws InterruptedException, RemoteException {
        // Successfully open the device first.
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        assertTrue("Device state should be OPENED", mDevice.isOpen());

        // Mock service to throw DeadObjectException.
        doThrow(new DeadObjectException("Binder failure"))
                .when(mService).close(any(HidDeviceInfo.class));

        // DeadObjectException should be rethrown as a RuntimeException.
        assertThrows(RuntimeException.class, () -> mDevice.close());

        // Verify that even on crash, the local state is updated to CLOSED for consistency.
        assertFalse("Device state should be CLOSED even on DeadObjectException", mDevice.isOpen());
    }

    @Test
    public void testClose_SecurityException_TransitionsToClosed()
            throws InterruptedException, RemoteException {
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        assertTrue("Device state should be OPENED", mDevice.isOpen());

        // Mock service to throw SecurityException (permission denied to close or revoked).
        doThrow(new SecurityException("Permission denied"))
                .when(mService).close(any(HidDeviceInfo.class));

        // SecurityException should propagate to the caller.
        assertThrows(SecurityException.class, () -> mDevice.close());

        // Verify local state correctly updates to CLOSED upon dynamic revocation.
        assertFalse("Device state should be CLOSED on SecurityException", mDevice.isOpen());
    }

    @Test
    public void testGetFeatureReport_Success() throws InterruptedException, RemoteException {
        // 1. Open the device first.
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        int reportId = 0x03;
        AidlReport mockAidlReport = new AidlReport();
        mockAidlReport.reportId = reportId;
        mockAidlReport.data = new byte[]{0x0F};

        // Mock the Hidservice returning data.
        when(mService.getFeatureReport(any(HidDeviceInfo.class), eq(reportId)))
                .thenReturn(mockAidlReport);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Report> receivedReportRef = new AtomicReference<>();
        AtomicReference<Exception> unexpectedErrorRef = new AtomicReference<>();

        mDevice.getFeatureReport(
                reportId, mImmediateExecutor, new OutcomeReceiver<Report, Exception>() {
                    @Override
                    public void onResult(Report result) {
                        receivedReportRef.set(result);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception error) {
                        unexpectedErrorRef.set(error);
                        latch.countDown();
                    }
                });

        assertTrue(
                "Timeout waiting for getFeatureReport",
                latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        Exception unexpectedError = unexpectedErrorRef.get();
        assertNull(
                "getFeatureReport failed unexpectedly with exception: " + unexpectedError,
                unexpectedError);
        Report receivedReport = receivedReportRef.get();
        assertNotNull("Received report should not be null", receivedReport);
        assertEquals(reportId, receivedReport.getReportId());

        ByteBuffer buffer = receivedReport.getData();
        assertEquals(0x0F, buffer.get(0));
    }

    @Test
    public void testGetFeatureReport_ServiceSpecificException()
            throws InterruptedException, RemoteException {
        // 1. Open the device first.
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        int reportId = 0x03;
        // Mock the service throwing a ServiceSpecificException
        when(mService.getFeatureReport(any(HidDeviceInfo.class), eq(reportId)))
                .thenThrow(new ServiceSpecificException(-1, "Hardware error"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        AtomicReference<Boolean> unexpectedSuccessRef = new AtomicReference<>(false);

        mDevice.getFeatureReport(
                reportId, mImmediateExecutor, new OutcomeReceiver<Report, Exception>() {
                    @Override
                    public void onResult(Report result) {
                        unexpectedSuccessRef.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception error) {
                        errorRef.set(error);
                        latch.countDown();
                    }
                });

        assertTrue("Timeout waiting for callback", latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertFalse(
                "getFeatureReport should have failed with ServiceSpecificException, "
                        + "but it succeeded unexpectedly",
                unexpectedSuccessRef.get());
        Exception error = errorRef.get();
        assertNotNull("Error should not be null", error);
        assertTrue("Error should be wrapped in IOException", error instanceof IOException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    @Test
    public void testGetFeatureReport_FailsWhenClosed() {
        int reportId = 0x03;
        assertFalse("Device should be CLOSED", mDevice.isOpen());

        assertThrows(IllegalStateException.class,
                () -> mDevice.getFeatureReport(reportId, mImmediateExecutor,
                        new OutcomeReceiver<Report, Exception>() {
                            @Override
                            public void onResult(Report result) {}
                            @Override
                            public void onError(Exception e) {}
                        }));
    }

    @Test
    public void testGetFeatureReport_SecurityException()
            throws InterruptedException, RemoteException {
        // 1. Open the device first.
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        int reportId = 0x03;
        // Mock the service throwing a SecurityException (e.g., permission denied or revoked)
        when(mService.getFeatureReport(any(HidDeviceInfo.class), eq(reportId)))
                .thenThrow(new SecurityException("Permission denied"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        AtomicReference<Boolean> unexpectedSuccessRef = new AtomicReference<>(false);

        mDevice.getFeatureReport(
                reportId, mImmediateExecutor, new OutcomeReceiver<Report, Exception>() {
                    @Override
                    public void onResult(Report result) {
                        unexpectedSuccessRef.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception error) {
                        errorRef.set(error);
                        latch.countDown();
                    }
                });

        assertTrue("Timeout waiting for callback", latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertFalse(
                "getFeatureReport should have failed with SecurityException, "
                        + "but it succeeded unexpectedly",
                unexpectedSuccessRef.get());
        Exception error = errorRef.get();
        assertNotNull("Error should not be null", error);
        // Verify the SecurityException is propagated as-is via the callback
        assertTrue("Error should be SecurityException", error instanceof SecurityException);
        assertFalse("Device state should be CLOSED on SecurityException", mDevice.isOpen());
    }

    @Test
    public void testSendFeatureReport_Success() throws InterruptedException, RemoteException {
        // Open the device first
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        int reportId = 0x01;
        byte[] payload = new byte[]{0x0A, 0x0B};
        Report report = new Report(reportId, ByteBuffer.wrap(payload));
        ArgumentCaptor<AidlReport> reportCaptor = ArgumentCaptor.forClass(AidlReport.class);

        AtomicReference<Exception> unexpectedErrorRef = new AtomicReference<>();

        mDevice.sendFeatureReport(report, mImmediateExecutor,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        unexpectedErrorRef.set(e);
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(1, TimeUnit.SECONDS));

        Exception unexpectedError = unexpectedErrorRef.get();
        assertNull(
                "sendFeatureReport failed unexpectedly with exception: " + unexpectedError,
                unexpectedError);

        // Verify the service received the correct AIDL AidlReport
        verify(mService).sendFeatureReport(eq(mInfo), reportCaptor.capture());
        assertEquals(reportId, reportCaptor.getValue().reportId);
        org.junit.Assert.assertArrayEquals(payload, reportCaptor.getValue().data);
    }

    @Test
    public void testSendFeatureReport_ServiceSpecificException()
            throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        Report report = new Report(0x01, ByteBuffer.wrap(new byte[]{0x00}));

        doThrow(new ServiceSpecificException(-1, "Hardware error"))
                .when(mService).sendFeatureReport(any(), any());

        AtomicReference<Exception> capturedError = new AtomicReference<>();
        AtomicReference<Boolean> unexpectedSuccessRef = new AtomicReference<>(false);
        mDevice.sendFeatureReport(report, mImmediateExecutor,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        unexpectedSuccessRef.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        capturedError.set(e);
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(1, TimeUnit.SECONDS));
        assertFalse(
                "sendFeatureReport should have failed with ServiceSpecificException, "
                        + "but it succeeded unexpectedly",
                unexpectedSuccessRef.get());
        Exception error = capturedError.get();
        assertNotNull("Error should not be null", error);
        assertTrue("Error should be wrapped in IOException", error instanceof IOException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    @Test
    public void testSendFeatureReport_FailsWhenClosed() {
        assertFalse("Device should be CLOSED", mDevice.isOpen());
        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        assertThrows(IllegalStateException.class,
                () -> mDevice.sendFeatureReport(report, mImmediateExecutor,
                        new OutcomeReceiver<Void, Exception>() {
                            @Override
                            public void onResult(Void result) {}
                            @Override
                            public void onError(Exception e) {}
                        }));
    }

    @Test
    public void testSendFeatureReport_SecurityException()
            throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));
        AtomicReference<Exception> errorRef = new AtomicReference<>();

        // Mock service throwing a SecurityException
        doThrow(new SecurityException("Permission denied"))
                .when(mService).sendFeatureReport(any(), any());

        AtomicReference<Boolean> unexpectedSuccessRef = new AtomicReference<>(false);

        mDevice.sendFeatureReport(report, mImmediateExecutor,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        unexpectedSuccessRef.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception error) {
                        errorRef.set(error);
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(1, TimeUnit.SECONDS));
        assertFalse(
                "sendFeatureReport should have failed with SecurityException, "
                        + "but it succeeded unexpectedly",
                unexpectedSuccessRef.get());
        Exception error = errorRef.get();
        assertNotNull("Error should not be null", error);
        assertTrue("Error should be SecurityException", error instanceof SecurityException);
        assertFalse("Device state should be CLOSED on SecurityException", mDevice.isOpen());
    }

    @Test
    public void testSendFeatureReport_NullCallback() throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        try {
            // Call sendFeatureReport with null callback
            mDevice.sendFeatureReport(report, mImmediateExecutor, null);
            fail("Should have thrown NullPointerException");
        } catch (NullPointerException expected) {
            // Success
        }
    }

    @Test
    public void testSendOutputReport_Success() throws InterruptedException, RemoteException {
        // Open the device first
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        int reportId = 0x02;
        byte[] payload = new byte[]{(byte) 0xDE, (byte) 0xAD, (byte) 0xBE, (byte) 0xEF};
        Report report = new Report(reportId, ByteBuffer.wrap(payload));
        ArgumentCaptor<AidlReport> reportCaptor = ArgumentCaptor.forClass(AidlReport.class);

        Exception unexpectedError = performSendOutputReport(report, true);
        assertNull(
                "sendOutputReport failed unexpectedly with exception: " + unexpectedError,
                unexpectedError);

        // Verify the Framework-to-AIDL conversion and service call
        verify(mService).sendOutputReport(eq(mInfo), reportCaptor.capture());
        assertEquals("Report ID mismatch", reportId, reportCaptor.getValue().reportId);
        org.junit.Assert.assertArrayEquals("Payload data mismatch",
                payload, reportCaptor.getValue().data);
    }

    @Test
    public void testSendOutputReport_ServiceSpecificException()
            throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        // Mock a Binder ServiceSpecificException failure
        doThrow(new ServiceSpecificException(-1, "Hardware error"))
                .when(mService).sendOutputReport(any(), any());

        Exception error = performSendOutputReport(report, false);
        assertNotNull("Error should not be null", error);
        assertTrue("Error should be wrapped in IOException", error instanceof IOException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    @Test
    public void testSendOutputReport_FailsWhenClosed() {
        assertFalse("Device should be CLOSED", mDevice.isOpen());
        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        assertThrows(IllegalStateException.class,
                () -> mDevice.sendOutputReport(report, mImmediateExecutor,
                        new OutcomeReceiver<Void, Exception>() {
                            @Override
                            public void onResult(Void result) {}
                            @Override
                            public void onError(Exception e) {}
                        }));
    }

    @Test
    public void testSendOutputReport_SecurityException()
            throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        CountDownLatch latch = new CountDownLatch(1);
        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));
        AtomicReference<Exception> errorRef = new AtomicReference<>();

        // Mock service throwing a SecurityException
        doThrow(new SecurityException("Permission denied"))
                .when(mService).sendOutputReport(any(), any());

        Exception error = performSendOutputReport(report, false);
        assertNotNull("Error should not be null", error);
        assertTrue("Error should be SecurityException", error instanceof SecurityException);
        assertFalse("Device state should be CLOSED on SecurityException", mDevice.isOpen());
    }

    @Test
    public void testSendOutputReport_NullCallback() throws InterruptedException, RemoteException {
        // Open the device first
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        try {
            // Call sendOutputReport with null callback
            mDevice.sendOutputReport(report, mImmediateExecutor, null);
            fail("Should have thrown NullPointerException");
        } catch (NullPointerException expected) {
            // Success
        }
    }

    @Test
    public void testSendOutputReport_DeviceMismatch_ThrowsIllegalArgumentException()
            throws InterruptedException, RemoteException {
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        // Mock a Binder ServiceSpecificException failure with ERROR_DEVICE_MISMATCH.
        doThrow(new ServiceSpecificException(IHidManager.ERROR_DEVICE_MISMATCH, "Device mismatch"))
                .when(mService).sendOutputReport(any(), any());

        Exception error = performSendOutputReport(report, false);

        assertNotNull("Error should not be null", error);
        assertTrue("Error should be mapped to IllegalArgumentException",
                error instanceof IllegalArgumentException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    @Test
    public void testSendOutputReport_InvalidArgument_ThrowsIllegalArgumentException()
            throws InterruptedException, RemoteException {
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        // Mock a Binder ServiceSpecificException failure with ERROR_INVALID_ARGUMENT.
        doThrow(new ServiceSpecificException(
                IHidManager.ERROR_INVALID_ARGUMENT,
                "Invalid argument"))
                        .when(mService).sendOutputReport(any(), any());

        Exception error = performSendOutputReport(report, false);

        assertNotNull("Error should not be null", error);
        assertTrue("Error should be mapped to IllegalArgumentException",
                error instanceof IllegalArgumentException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    @Test
    public void testSendOutputReport_InvalidState_ThrowsIllegalStateException()
            throws InterruptedException, RemoteException {
        Exception openError = performOpen();
        assertNull("Open should not have returned an error", openError);
        assertTrue(mDevice.isOpen());

        Report report = new Report(1, ByteBuffer.wrap(new byte[]{0x00}));

        // Mock a Binder ServiceSpecificException failure with ERROR_INVALID_STATE.
        doThrow(new ServiceSpecificException(IHidManager.ERROR_INVALID_STATE, "Invalid state"))
                .when(mService).sendOutputReport(any(), any());

        Exception error = performSendOutputReport(report, false);

        assertNotNull("Error should not be null", error);
        assertTrue("Error should be mapped to IllegalStateException",
                error instanceof IllegalStateException);
        assertTrue("Cause should be ServiceSpecificException",
                error.getCause() instanceof ServiceSpecificException);
    }

    private HidDeviceInfo createSampleInfo() {
        HidDeviceInfo info = new HidDeviceInfo();
        info.name = "hidraw0";
        info.vendorId = 0x1234;
        info.productId = 0x5678;
        info.physicalAddress = "1-1.2";
        info.uniqueId = "serial123";
        info.reportDescriptor = new byte[]{0x05, 0x01};
        info.hidrawPath = "/dev/hidraw0";
        return info;
    }

    private Exception performOpen() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();

        mDevice.open(mImmediateExecutor, new OutcomeReceiver<HidDevice, Exception>() {
            @Override
            public void onResult(HidDevice result) {
                latch.countDown();
            }

            @Override
            public void onError(Exception error) {
                errorRef.set(error);
                latch.countDown();
            }
        });
        boolean completed = latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertTrue("Timeout waiting for background open", completed);
        return errorRef.get();
    }

    /**
     * Helper method to perform a sendOutputReport operation and wait for the result.
     *
     * @param report The HID report to be sent to the device.
     * @param expectSuccess If true, expects the operation to succeed; if false, asserts that
     *                      the success callback was not triggered.
     * @return The Exception received via the onError callback, or null if the operation succeeded.
     * @throws InterruptedException If the thread is interrupted while waiting for the callback.
     */
    private Exception performSendOutputReport(Report report, boolean expectSuccess)
            throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        AtomicReference<Boolean> successRef = new AtomicReference<>(false);
        mDevice.sendOutputReport(
                report,
                mImmediateExecutor,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        successRef.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception error) {
                        errorRef.set(error);
                        latch.countDown();
                    }
                }
        );
        boolean completed = latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        assertTrue("Timeout waiting for sendOutputReport", completed);
        if (!expectSuccess) {
            assertFalse(
                    "sendOutputReport should have failed with ServiceSpecificException, "
                            + "but it succeeded unexpectedly",
                    successRef.get());
        }
        return errorRef.get();
    }
}
