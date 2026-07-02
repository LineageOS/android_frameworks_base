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

package com.android.server.companion.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import android.bluetooth.OobData;
import android.platform.test.annotations.Presubmit;
import android.testing.AndroidTestingRunner;

import org.junit.Test;
import org.junit.runner.RunWith;

@Presubmit
@RunWith(AndroidTestingRunner.class)
public class TrustUtilsTest {

    @Test
    public void testLeOobDataSerialization() {
        byte[] confirmationHash = new byte[16];
        for (int i = 0; i < 16; i++) confirmationHash[i] = (byte) i;
        byte[] deviceAddress = new byte[7];
        for (int i = 0; i < 7; i++) deviceAddress[i] = (byte) (i + 10);
        byte[] randomizerHash = new byte[16];
        for (int i = 0; i < 16; i++) randomizerHash[i] = (byte) (i + 100);
        byte[] deviceName = "Test LE Device".getBytes();
        byte[] tk = new byte[16];

        OobData original = new OobData.LeBuilder(confirmationHash, deviceAddress,
                OobData.LE_DEVICE_ROLE_PERIPHERAL_ONLY)
                .setRandomizerHash(randomizerHash)
                .setDeviceName(deviceName)
                .setLeTemporaryKey(tk)
                .setLeFlags(1)
                .build();

        byte[] bytes = TrustUtils.toBytes(original);
        assertNotNull(bytes);

        OobData restored = TrustUtils.fromBytes(bytes);
        assertNotNull(restored);
        assertArrayEquals(original.getConfirmationHash(), restored.getConfirmationHash());
        assertArrayEquals(original.getDeviceAddressWithType(), restored.getDeviceAddressWithType());
        assertEquals(original.getLeDeviceRole(), restored.getLeDeviceRole());
        assertArrayEquals(original.getRandomizerHash(), restored.getRandomizerHash());
        assertArrayEquals(original.getDeviceName(), restored.getDeviceName());
        assertArrayEquals(original.getLeTemporaryKey(), restored.getLeTemporaryKey());
        assertEquals(original.getLeFlags(), restored.getLeFlags());
    }

    @Test
    public void testClassicOobDataSerialization() {
        byte[] confirmationHash = new byte[16];
        for (int i = 0; i < 16; i++) confirmationHash[i] = (byte) i;
        byte[] deviceAddress = new byte[7];
        for (int i = 0; i < 7; i++) deviceAddress[i] = (byte) (i + 20);
        byte[] classicLength = new byte[2];
        classicLength[0] = 0x12;
        byte[] randomizerHash = new byte[16];
        for (int i = 0; i < 16; i++) randomizerHash[i] = (byte) (i + 50);
        byte[] classOfDevice = new byte[3];
        classOfDevice[0] = 0x01;

        OobData original = new OobData.ClassicBuilder(confirmationHash, classicLength,
                        deviceAddress)
                .setRandomizerHash(randomizerHash)
                .setDeviceName("Classic Device".getBytes())
                .setClassOfDevice(classOfDevice)
                .build();

        byte[] bytes = TrustUtils.toBytes(original);
        assertNotNull(bytes);

        OobData restored = TrustUtils.fromBytes(bytes);
        assertNotNull(restored);
        assertArrayEquals(original.getConfirmationHash(), restored.getConfirmationHash());
        assertArrayEquals(original.getDeviceAddressWithType(), restored.getDeviceAddressWithType());
        assertArrayEquals(original.getClassicLength(), restored.getClassicLength());
        assertArrayEquals(original.getRandomizerHash(), restored.getRandomizerHash());
        assertArrayEquals(original.getDeviceName(), restored.getDeviceName());
        assertArrayEquals(original.getClassOfDevice(), restored.getClassOfDevice());
    }

    @Test
    public void testInvalidBytesThrows() {
        assertThrows(IllegalArgumentException.class, () ->
                TrustUtils.fromBytes(new byte[] { 0x01, 0x02, 0x03 }));
    }
}
