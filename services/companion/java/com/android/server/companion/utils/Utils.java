/*
 * Copyright (C) 2022 The Android Open Source Project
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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.bluetooth.BluetoothDevice;
import android.os.Parcel;
import android.os.ResultReceiver;

import java.security.SecureRandom;

/**
 * A miscellaneous util class for CDM
 */
@Hide
public final class Utils {

    /**
     * Convert an instance of a "locally-defined" ResultReceiver to an instance of
     * {@link android.os.ResultReceiver} itself, which the receiving process will be able to
     * unmarshall.
     */
    @Hide
    public static <T extends ResultReceiver> ResultReceiver prepareForIpc(T resultReceiver) {
        final Parcel parcel = Parcel.obtain();
        resultReceiver.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final ResultReceiver ipcFriendly = ResultReceiver.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        return ipcFriendly;
    }

    /**
     * Return a human-readable string for the BluetoothDevice.
     */
    public static String btDeviceToString(@NonNull BluetoothDevice btDevice) {
        final StringBuilder sb = new StringBuilder(btDevice.getAddress());

        sb.append(" [name=");
        final String name = btDevice.getName();
        if (name != null) {
            sb.append('\'').append(name).append('\'');
        } else {
            sb.append("null");
        }

        final String alias = btDevice.getAlias();
        if (alias != null) {
            sb.append(", alias='").append(alias).append("'");
        }

        return sb.append(']').toString();
    }

    /**
     * @return a random 128 bit key.
     */
    public static byte[] generateRandom128BitKey() {
        SecureRandom secureRandom = new SecureRandom();
        byte[] id = new byte[16];
        secureRandom.nextBytes(id);
        return id;
    }

    /**
     * @return concatenation of two byte arrays.
     */
    public static byte[] concatByteArrays(byte[] a, byte[] b) {
        byte[] result = new byte[a.length + b.length];
        System.arraycopy(a, 0, result, 0, a.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    /**
     * @return bitwise OR of two byte arrays.
     */
    public static byte[] bitwiseOr(byte[] a, byte[] b) {
        int maxLength = Math.max(a.length, b.length);
        byte[] result = new byte[maxLength];

        // Iterate up to the length of the shorter array, performing the OR operation.
        int minLength = Math.min(a.length, b.length);
        for (int i = 0; i < minLength; i++) {
            result[i] = (byte) (a[i] | b[i]);
        }

        // Copy any remaining bytes from the longer array to the result.
        if (a.length > b.length) {
            System.arraycopy(a, minLength, result, minLength, a.length - minLength);
        } else if (b.length > a.length) {
            System.arraycopy(b, minLength, result, minLength, b.length - minLength);
        }

        return result;
    }

    private Utils() {}
}
