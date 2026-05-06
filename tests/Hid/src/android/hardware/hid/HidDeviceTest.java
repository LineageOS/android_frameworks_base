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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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

import java.io.IOException;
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
    public void testClose_NoPermission_StaysOpen() throws InterruptedException, RemoteException {
        Exception error = performOpen();
        assertNull("Open should not have returned an error", error);
        assertTrue("Device state should be OPENED", mDevice.isOpen());

        // Mock service to throw SecurityException (permission denied to close).
        doThrow(new SecurityException("Permission denied"))
                .when(mService).close(any(HidDeviceInfo.class));

        // SecurityException should propagate to the caller.
        assertThrows(SecurityException.class, () -> mDevice.close());

        // Verify state remains OPENED because the server-side resource was not released.
        assertTrue("Device must stay OPEN if close was unauthorized", mDevice.isOpen());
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
}
