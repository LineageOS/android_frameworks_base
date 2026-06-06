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

package com.android.server.display;

import static com.android.server.display.persistence.PersistentDataStoreTestUtilsKt.createInMemoryPersistentDataStore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.view.Display;
import android.view.DisplayAddress;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;

@SmallTest
public class DisplayDeviceRepositoryTest {
    private DisplayDeviceRepository mRepository;
    private final DisplayManagerService.SyncRoot mSyncRoot = new DisplayManagerService.SyncRoot();

    @Before
    public void setUp() {
        mRepository = new DisplayDeviceRepository(mSyncRoot, createInMemoryPersistentDataStore());
    }

    @Test
    public void testGetByAddressLocked_PortOnlyMatches() {
        // GIVEN a display with a specific address.
        DisplayAddress internalAddress = DisplayAddress.fromPhysicalDisplayId(12345L, 1);
        DisplayDevice internalDevice =
                createMockDisplayDevice(internalAddress, Display.TYPE_INTERNAL);
        mRepository.onDisplayDeviceEvent(internalDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);

        // WHEN searching by a port-only address that matches the port.
        DisplayAddress portOnlyAddress = DisplayAddress.fromPhysicalDisplayId(1L, 1);
        DisplayDevice result = mRepository.getByAddressLocked(portOnlyAddress);

        // THEN it should match because the search address is port-only.
        assertEquals(internalDevice, result);
    }

    @Test
    public void testGetByAddressLocked_FullAddressDoesNotMatchFullAddress() {
        // GIVEN a display with a specific full address.
        DisplayAddress externalAddress = DisplayAddress.fromPhysicalDisplayId(12345L, 1);
        DisplayDevice externalDevice =
                createMockDisplayDevice(externalAddress, Display.TYPE_EXTERNAL);
        mRepository.onDisplayDeviceEvent(externalDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);

        // WHEN searching by a different full address that matches the port.
        DisplayAddress differentFullAddress = DisplayAddress.fromPhysicalDisplayId(98765L, 1);
        DisplayDevice result = mRepository.getByAddressLocked(differentFullAddress);

        // THEN it should not match because neither is port-only.
        assertNull(result);
    }

    @Test
    public void testGetByAddressLocked_ExternalMatchesExact() {
        // GIVEN an external display with a specific address.
        DisplayAddress externalAddress = DisplayAddress.fromPhysicalDisplayId(12345L, 1);
        DisplayDevice externalDevice =
                createMockDisplayDevice(externalAddress, Display.TYPE_EXTERNAL);
        mRepository.onDisplayDeviceEvent(externalDevice, DisplayAdapter.DISPLAY_DEVICE_EVENT_ADDED);

        // WHEN searching by the exact address.
        DisplayDevice result = mRepository.getByAddressLocked(externalAddress);

        // THEN it should match.
        assertEquals(externalDevice, result);
    }

    private DisplayDevice createMockDisplayDevice(DisplayAddress address, int type) {
        DisplayDevice device = mock(DisplayDevice.class);
        DisplayDeviceInfo info = new DisplayDeviceInfo();
        info.address = address;
        info.type = type;
        when(device.getDisplayDeviceInfoLocked()).thenReturn(info);
        return device;
    }
}
