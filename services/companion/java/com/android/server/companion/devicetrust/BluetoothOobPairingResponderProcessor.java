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

package com.android.server.companion.devicetrust;

import static android.companion.CompanionDeviceManager.MESSAGE_REQUEST_TRUST_PAIRING;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_OOB_RSP;
import static com.android.server.companion.utils.AssociationUtils.getMacAddress;
import static com.android.server.companion.utils.TrustUtils.toBytes;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.OobData;
import android.companion.AssociationInfo;
import android.content.Context;
import android.net.MacAddress;
import android.util.Slog;

import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.transport.Transport;

import java.util.Locale;

/**
 * Processor for handling Bluetooth Out-Of-Band (OOB) pairing on the responder device.
 */
public class BluetoothOobPairingResponderProcessor {
    private static final String TAG = "CDM_BluetoothOobPairingResponderProcessor";

    public static final byte OOB_RSP_STATUS_SUCCESS = 0x01;
    public static final byte OOB_RSP_STATUS_FAILURE = 0x00;

    private final Context mContext;
    private final AssociationStore mAssociationStore;
    private final CompanionTransportManager mTransportManager;

    public BluetoothOobPairingResponderProcessor(@NonNull Context context,
            @NonNull AssociationStore associationStore,
            @NonNull CompanionTransportManager transportManager) {
        mContext = context;
        mAssociationStore = associationStore;
        mTransportManager = transportManager;
    }

    public void onTrustPairingOobReqMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingOobReqMsgReceived id=[" + associationId + "]");
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association == null || !association.isTrusted()) {
            Slog.w(TAG, "Association is null or not trusted on responder, rejecting OOB request.");
            sendOobRsp(associationId, null);
            return;
        }
        MacAddress macAddress = getMacAddress(association);
        if (macAddress == null) {
            Slog.w(TAG, "Association MAC address is null on responder, rejecting OOB request.");
            sendOobRsp(associationId, null);
            return;
        }
        BluetoothAdapter btAdapter = BluetoothAdapter.getDefaultAdapter();
        if (btAdapter == null || !btAdapter.isEnabled()) {
            Slog.w(TAG, "BluetoothAdapter is null or disabled on responder.");
            sendOobRsp(associationId, null);
            return;
        }
        BluetoothDevice device = btAdapter.getRemoteDevice(
                macAddress.toString().toUpperCase(Locale.ROOT));
        int transport = device.isConnected(BluetoothDevice.TRANSPORT_BREDR)
                ? BluetoothDevice.TRANSPORT_BREDR : BluetoothDevice.TRANSPORT_LE;

        try {
            btAdapter.generateLocalOobData(transport, mContext.getMainExecutor(),
                    new BluetoothAdapter.OobDataCallback() {
                        @Override
                        public void onOobData(int transport, @NonNull OobData oobData) {
                            sendOobRsp(associationId, oobData);
                        }

                        @Override
                        public void onError(int error) {
                            Slog.e(TAG, "Failed to generate local OOB data on responder, error="
                                    + error);
                            sendOobRsp(associationId, null);
                        }
                    });
        } catch (Exception e) {
            Slog.e(TAG, "Exception calling generateLocalOobData on responder", e);
            sendOobRsp(associationId, null);
        }
    }

    private void sendOobRsp(int associationId, @Nullable OobData oobData) {
        Transport transport = mTransportManager.getTransport(associationId);
        if (transport == null) {
            Slog.w(TAG, "Transport is null when sending OOB response");
            return;
        }
        byte[] payload;
        if (oobData != null) {
            try {
                byte[] oobBytes = toBytes(oobData);
                payload = new byte[2 + oobBytes.length];
                payload[0] = TRUST_PAIRING_MSG_OOB_RSP;
                payload[1] = OOB_RSP_STATUS_SUCCESS;
                System.arraycopy(oobBytes, 0, payload, 2, oobBytes.length);
            } catch (Exception e) {
                Slog.e(TAG, "Failed to serialize OobData on responder", e);
                payload = new byte[] { TRUST_PAIRING_MSG_OOB_RSP, OOB_RSP_STATUS_FAILURE };
            }
        } else {
            payload = new byte[] { TRUST_PAIRING_MSG_OOB_RSP, OOB_RSP_STATUS_FAILURE };
        }
        try {
            transport.sendMessage(MESSAGE_REQUEST_TRUST_PAIRING, payload);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to send OOB response message on responder", e);
        }
    }
}
