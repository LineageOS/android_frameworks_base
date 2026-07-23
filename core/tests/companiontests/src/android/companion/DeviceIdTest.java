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

package android.companion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.net.MacAddress;
import android.os.Parcel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class DeviceIdTest {

    private static final String TEST_CUSTOM_ID = "custom_id_123";
    private static final MacAddress TEST_MAC_ADDRESS = MacAddress.fromString("00:11:22:33:44:55");
    private static final byte[] TEST_KEY = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};

    @Test
    public void testDeviceId_builderAndGetters() {
        DeviceId deviceId = new DeviceId.Builder()
                .setCustomId(TEST_CUSTOM_ID)
                .setMacAddress(TEST_MAC_ADDRESS)
                .setKey(TEST_KEY)
                .build();

        assertEquals(TEST_CUSTOM_ID, deviceId.getCustomId());
        assertEquals(TEST_MAC_ADDRESS, deviceId.getMacAddress());
        assertArrayEquals(TEST_KEY, deviceId.getKey());
    }

    @Test
    public void testDeviceId_customIdOnly() {
        DeviceId deviceId = new DeviceId.Builder()
                .setCustomId(TEST_CUSTOM_ID)
                .build();

        assertEquals(TEST_CUSTOM_ID, deviceId.getCustomId());
        assertNull(deviceId.getMacAddress());
        assertNull(deviceId.getKey());
    }

    @Test
    public void testDeviceId_customIdLengthLimitExceeded() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1025; i++) {
            sb.append("a");
        }
        assertThrows(IllegalArgumentException.class, () ->
                new DeviceId.Builder().setCustomId(sb.toString())
        );
    }

    @Test
    public void testDeviceId_emptyBuilderThrows() {
        assertThrows(IllegalArgumentException.class, () ->
                new DeviceId.Builder().build()
        );
    }

    @Test
    public void testDeviceId_parcelable() {
        DeviceId original = new DeviceId.Builder()
                .setCustomId(TEST_CUSTOM_ID)
                .setMacAddress(TEST_MAC_ADDRESS)
                .setKey(TEST_KEY)
                .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        DeviceId restored = DeviceId.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(original, restored);
    }

    @Test
    public void testDeviceId_equalsAndHashCode() {
        DeviceId id1 = new DeviceId.Builder()
                .setCustomId(TEST_CUSTOM_ID)
                .setMacAddress(TEST_MAC_ADDRESS)
                .build();

        DeviceId id2 = new DeviceId.Builder()
                .setCustomId(TEST_CUSTOM_ID)
                .setMacAddress(TEST_MAC_ADDRESS)
                .build();

        DeviceId id3 = new DeviceId.Builder()
                .setCustomId("different_custom_id")
                .setMacAddress(TEST_MAC_ADDRESS)
                .build();

        assertEquals(id1, id2);
        assertEquals(id1.hashCode(), id2.hashCode());
        assertNotEquals(id1, id3);
    }
}
