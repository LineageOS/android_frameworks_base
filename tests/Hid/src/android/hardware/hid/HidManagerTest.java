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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.content.AttributionSource;
import android.content.AttributionSourceState;
import android.content.Context;
import android.content.PermissionChecker;
import android.os.RemoteException;
import android.permission.PermissionCheckerManager;

import androidx.test.annotation.UiThreadTest;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class HidManagerTest {
    private Context mContext;
    private IHidManager mService;
    private HidManager mHidManager;
    private PermissionCheckerManager mPermissionCheckerManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mService = mock(IHidManager.class);
        mPermissionCheckerManager = mock(PermissionCheckerManager.class);

        when(mContext.getSystemService(PermissionCheckerManager.class))
                .thenReturn(mPermissionCheckerManager);
        when(mContext.getSystemService(eq(Context.PERMISSION_CHECKER_SERVICE)))
                .thenReturn(mPermissionCheckerManager);

        mHidManager = new HidManager(mContext, mService);
    }

    @Test
    public void testGetDevices() throws RemoteException {
        List<HidDeviceInfo> infos = new ArrayList<>();
        HidDeviceInfo info = new HidDeviceInfo();
        info.name = "hidraw0";
        info.vendorId = 0x1234;
        info.productId = 0x5678;
        info.physicalAddress = "1-1.2";
        info.uniqueId = "serial123";
        info.reportDescriptor = new byte[]{0x05, 0x01}; // Dummy descriptor
        info.hidrawPath = "/dev/hidraw0";
        infos.add(info);

        when(mService.getDevices()).thenReturn(infos);

        List<HidDevice> devices = mHidManager.getDevices();

        assertNotNull(devices);
        assertEquals(1, devices.size());
        assertEquals(0x1234, devices.get(0).getVendorId());
        assertEquals(0x5678, devices.get(0).getProductId());
        assertEquals("1-1.2", devices.get(0).getPhysicalAddress());
        assertEquals("serial123", devices.get(0).getUniqueId());
    }

    @Test
    public void testGetDevices_NoPermission() throws RemoteException {
        // Mock the service to throw SecurityException when permission is missing.
        when(mService.getDevices()).thenThrow(new SecurityException("Permission denied"));

        assertThrows(SecurityException.class, () -> mHidManager.getDevices());
    }

    @Test
    @UiThreadTest
    public void testGetDevices_MainThread_ThrowsException() {
        assertThrows(IllegalStateException.class, () -> mHidManager.getDevices());
    }

    @Test
    public void testCanEnumerateDevices_Granted() {
        AttributionSource attributionSource = mock(AttributionSource.class);
        AttributionSourceState state = new AttributionSourceState();
        when(attributionSource.asState()).thenReturn(state);
        when(mContext.getAttributionSource()).thenReturn(attributionSource);
        when(mPermissionCheckerManager.checkPermission(eq(Manifest.permission.ACCESS_HID),
                eq(state),
                any(), anyBoolean(), anyBoolean(), anyBoolean(), anyInt()))
                .thenReturn(PermissionChecker.PERMISSION_GRANTED);

        assertTrue(mHidManager.canEnumerateDevices());
    }

    @Test
    public void testCanEnumerateDevices_Denied() {
        AttributionSource attributionSource = mock(AttributionSource.class);
        AttributionSourceState state = new AttributionSourceState();
        when(attributionSource.asState()).thenReturn(state);
        when(mContext.getAttributionSource()).thenReturn(attributionSource);
        when(mPermissionCheckerManager.checkPermission(eq(Manifest.permission.ACCESS_HID),
                eq(state),
                any(), anyBoolean(), anyBoolean(), anyBoolean(), anyInt()))
                .thenReturn(PermissionChecker.PERMISSION_HARD_DENIED);

        assertFalse(mHidManager.canEnumerateDevices());
    }
}
