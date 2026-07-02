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

import android.annotation.NonNull;
import android.bluetooth.OobData;

import java.nio.ByteBuffer;

/**
 * Utility methods for trust and out-of-band pairing in Companion Device Manager.
 */
public final class TrustUtils {

    /**
     * Serializes an OobData instance to a byte array using explicit field-by-field serialization.
     */
    public static @NonNull byte[] toBytes(@NonNull OobData oobData) {
        byte[] deviceAddressWithType = oobData.getDeviceAddressWithType();
        byte[] confirmationHash = oobData.getConfirmationHash();
        byte[] randomizerHash = oobData.getRandomizerHash();
        byte[] deviceName = oobData.getDeviceName();
        byte[] classicLength = oobData.getClassicLength();
        byte[] classOfDevice = oobData.getClassOfDevice();
        int leDeviceRole = oobData.getLeDeviceRole();
        byte[] leTemporaryKey = oobData.getLeTemporaryKey();
        byte[] leAppearance = oobData.getLeAppearance();
        int leFlags = oobData.getLeFlags();

        int size = 0;
        size += 4 + (deviceAddressWithType != null ? deviceAddressWithType.length : 0);
        size += 4 + (confirmationHash != null ? confirmationHash.length : 0);
        size += 4 + (randomizerHash != null ? randomizerHash.length : 0);
        size += 4 + (deviceName != null ? deviceName.length : 0);
        size += 4 + (classicLength != null ? classicLength.length : 0);
        size += 4 + (classOfDevice != null ? classOfDevice.length : 0);
        size += 4; // leDeviceRole
        size += 4 + (leTemporaryKey != null ? leTemporaryKey.length : 0);
        size += 4 + (leAppearance != null ? leAppearance.length : 0);
        size += 4; // leFlags

        ByteBuffer buffer = ByteBuffer.allocate(size);
        writeByteArray(buffer, deviceAddressWithType);
        writeByteArray(buffer, confirmationHash);
        writeByteArray(buffer, randomizerHash);
        writeByteArray(buffer, deviceName);
        writeByteArray(buffer, classicLength);
        writeByteArray(buffer, classOfDevice);
        buffer.putInt(leDeviceRole);
        writeByteArray(buffer, leTemporaryKey);
        writeByteArray(buffer, leAppearance);
        buffer.putInt(leFlags);
        return buffer.array();
    }

    private static void writeByteArray(ByteBuffer buffer, byte[] array) {
        if (array == null) {
            buffer.putInt(-1);
        } else {
            buffer.putInt(array.length);
            buffer.put(array);
        }
    }

    /**
     * Deserializes a byte array into an OobData instance using explicit field-by-field validation.
     */
    public static @NonNull OobData fromBytes(@NonNull byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        byte[] deviceAddressWithType = readByteArray(buffer);
        byte[] confirmationHash = readByteArray(buffer);
        byte[] randomizerHash = readByteArray(buffer);
        byte[] deviceName = readByteArray(buffer);
        byte[] classicLength = readByteArray(buffer);
        byte[] classOfDevice = readByteArray(buffer);
        int leDeviceRole = buffer.remaining() >= 4 ? buffer.getInt() : -1;
        byte[] leTemporaryKey = readByteArray(buffer);
        byte[] leAppearance = readByteArray(buffer);
        int leFlags = buffer.remaining() >= 4 ? buffer.getInt() : -1;

        if (deviceAddressWithType == null || confirmationHash == null) {
            throw new IllegalArgumentException("Required fields missing in OobData");
        }

        if (leDeviceRole != -1) {
            OobData.LeBuilder builder = new OobData.LeBuilder(
                    confirmationHash, deviceAddressWithType, leDeviceRole);
            if (randomizerHash != null) builder.setRandomizerHash(randomizerHash);
            if (deviceName != null) builder.setDeviceName(deviceName);
            if (leTemporaryKey != null) builder.setLeTemporaryKey(leTemporaryKey);
            if (leFlags != -1) builder.setLeFlags(leFlags);
            return builder.build();
        } else if (classicLength != null) {
            OobData.ClassicBuilder builder = new OobData.ClassicBuilder(
                    confirmationHash, classicLength, deviceAddressWithType);
            if (randomizerHash != null) builder.setRandomizerHash(randomizerHash);
            if (deviceName != null) builder.setDeviceName(deviceName);
            if (classOfDevice != null) builder.setClassOfDevice(classOfDevice);
            return builder.build();
        } else {
            throw new IllegalArgumentException("Invalid OobData format");
        }
    }

    private static byte[] readByteArray(ByteBuffer buffer) {
        if (buffer.remaining() < 4) return null;
        int length = buffer.getInt();
        if (length < 0 || buffer.remaining() < length) return null;
        byte[] array = new byte[length];
        buffer.get(array);
        return array;
    }

    private TrustUtils() {}
}
