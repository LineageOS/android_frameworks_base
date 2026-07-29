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

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Represents a request for out-of-band pairing. Out-of-band pairing refers to using an alternative
 * channel or method to exchange pairing information or facilitate the secure establishment of a
 * connection, rather than relying solely on the primary communication channel. This class currently
 * supports requesting out-of-band pairing via Bluetooth.
 */
@FlaggedApi(Flags.FLAG_TRUST_PAIRING)
public final class OutOfBandPairingRequest implements Parcelable {

    private final boolean mBluetoothLe;

    private OutOfBandPairingRequest(Builder builder) {
        mBluetoothLe = builder.mBluetoothLe;
    }

    private OutOfBandPairingRequest(Parcel in) {
        mBluetoothLe = in.readBoolean();
    }

    /**
     * @return true if Bluetooth LE out-of-band pairing is requested.
     */
    public boolean isBluetoothLe() {
        return mBluetoothLe;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mBluetoothLe);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        OutOfBandPairingRequest that = (OutOfBandPairingRequest) o;
        return mBluetoothLe == that.mBluetoothLe;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mBluetoothLe);
    }

    @Override
    public String toString() {
        return "OutOfBandPairingRequest{"
                + "mBluetoothLe=" + mBluetoothLe
                + '}';
    }

    public static final @NonNull Creator<OutOfBandPairingRequest> CREATOR = new Creator<>() {
        @Override
        public OutOfBandPairingRequest createFromParcel(Parcel in) {
            return new OutOfBandPairingRequest(in);
        }

        @Override
        public OutOfBandPairingRequest[] newArray(int size) {
            return new OutOfBandPairingRequest[size];
        }
    };

    /**
     * A builder for creating {@link OutOfBandPairingRequest}.
     */
    public static final class Builder {
        private boolean mBluetoothLe = false;

        public Builder() {}

        /**
         * Sets whether Bluetooth Low Energy (LE) out-of-band (OOB) pairing is requested.
         *
         * <p><b>Important requirements for Bluetooth LE OOB pairing:</b>
         * <ul>
         *   <li><b>Transport & Connection:</b> Bluetooth OOB pairing via {@link CompanionDeviceManager}
         *       operates exclusively over Bluetooth Low Energy (LE). The remote device must be an LE
         *       device, and an active LE connection (e.g., an L2CAP LE data channel) must already be
         *       established between the two devices prior to requesting OOB pairing.</li>
         *   <li><b>Device Address Registration:</b> Because LE devices frequently rotate their air
         *       addresses (Resolvable Private Addresses), you must explicitly register the remote
         *       device's active LE MAC address using {@link CompanionDeviceManager#createAndSetDeviceId}
         *       before starting Bluetooth OOB pairing. {@link CompanionDeviceManager} relies on the
         *       registered {@link DeviceId} MAC address to target the correct underlying radio link
         *       during the cryptographic OOB pairing handshake.</li>
         *   </ul>
         *
         * @param bluetoothLe {@code true} to request Bluetooth LE out-of-band pairing,
         *                    {@code false} otherwise.
         * @return this builder instance.
         */
        @NonNull
        public Builder setBluetoothLe(boolean bluetoothLe) {
            mBluetoothLe = bluetoothLe;
            return this;
        }

        /**
         * Builds the {@link OutOfBandPairingRequest} object.
         */
        @NonNull
        public OutOfBandPairingRequest build() {
            return new OutOfBandPairingRequest(this);
        }
    }
}
