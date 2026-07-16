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

import static android.companion.CompanionDeviceManager.ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED;
import static android.companion.CompanionDeviceManager.MESSAGE_REQUEST_TRUST_PAIRING;
import static com.android.server.companion.devicetrust.BluetoothOobPairingResponderProcessor.OOB_RSP_STATUS_FAILURE;
import static com.android.server.companion.devicetrust.BluetoothOobPairingResponderProcessor.OOB_RSP_STATUS_SUCCESS;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_OOB_REQ;
import static com.android.server.companion.utils.AssociationUtils.getMacAddress;
import static com.android.server.companion.utils.AssociationUtils.getOobMacAddress;
import static com.android.server.companion.utils.TrustUtils.fromBytes;
import static com.android.server.companion.utils.TrustUtils.toBytes;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.OobData;
import android.companion.AssociationInfo;
import android.companion.ITrustPairingCallback;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.MacAddress;
import android.os.RemoteException;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.transport.Transport;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Processor for handling Bluetooth Out-Of-Band (OOB) pairing on the initiator device.
 */
public class BluetoothOobPairingInitiatorProcessor {
    private static final String TAG = "CDM_BluetoothOobPairingInitiatorProcessor";

    private final Context mContext;
    private final AssociationStore mAssociationStore;
    private final CompanionTransportManager mTransportManager;

    @GuardedBy("mLock")
    private final SparseArray<OobPairingState> mOobPairingStates = new SparseArray<>();
    private final Object mLock = new Object();

    private static final class OobPairingState {
        ITrustPairingCallback mCallback;

        OobPairingState(ITrustPairingCallback callback) {
            mCallback = callback;
        }
    }

    public BluetoothOobPairingInitiatorProcessor(@NonNull Context context,
            @NonNull AssociationStore associationStore,
            @NonNull CompanionTransportManager transportManager) {
        mContext = context;
        mAssociationStore = associationStore;
        mTransportManager = transportManager;

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                    int bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                    if (bondState == BluetoothDevice.BOND_BONDED
                            || bondState == BluetoothDevice.BOND_NONE) {
                        BluetoothDevice device = intent.getParcelableExtra(
                                BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                        if (device != null) {
                            synchronized (mLock) {
                                for (int i = mOobPairingStates.size() - 1; i >= 0; i--) {
                                    int associationId = mOobPairingStates.keyAt(i);
                                    AssociationInfo association = mAssociationStore
                                            .getAssociationById(associationId);
                                    if (association != null) {
                                        MacAddress macAddress = getOobMacAddress(association);
                                        if (macAddress != null && device.getAddress()
                                                .equalsIgnoreCase(macAddress.toString())) {
                                            Slog.i(TAG, "Bond state changed to " + bondState
                                                    + " for associationId=" + associationId
                                                    + ", cleaning up OOB pairing state on initiator.");
                                            mOobPairingStates.removeAt(i);
                                            if (bondState == BluetoothDevice.BOND_BONDED
                                                    && !association.isSelfManaged()
                                                    && device.getAddress() != null) {
                                                try {
                                                    MacAddress bondedMac = MacAddress.fromString(
                                                            device.getAddress());
                                                    if (!bondedMac.equals(
                                                            association.getDeviceMacAddress())) {
                                                        Slog.i(TAG, "Updating associationId="
                                                                + associationId
                                                                + " with newly bonded MAC address="
                                                                + bondedMac);
                                                        mAssociationStore.updateAssociation(
                                                                associationId,
                                                                current -> new AssociationInfo.Builder(
                                                                        current)
                                                                        .setDeviceMacAddress(bondedMac)
                                                                        .build());
                                                    }
                                                } catch (Exception e) {
                                                    Slog.w(TAG, "Failed updating association with "
                                                            + "bonded MAC address on initiator", e);
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return;
                }
                if (!BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action)) {
                    return;
                }
                BluetoothDevice device = intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                int pairingVariant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1);
                int activeOobStatesSize;
                synchronized (mLock) {
                    activeOobStatesSize = mOobPairingStates.size();
                }
                Slog.i(TAG, "onReceive ACTION_PAIRING_REQUEST on initiator: device=" + device
                        + ", pairingVariant=" + pairingVariant
                        + " (OOB_CONSENT=" + BluetoothDevice.PAIRING_VARIANT_OOB_CONSENT + ")"
                        + " (CONSENT=" + BluetoothDevice.PAIRING_VARIANT_CONSENT + ")"
                        + ", activeOobStatesSize=" + activeOobStatesSize);
                if (device == null || (pairingVariant != BluetoothDevice.PAIRING_VARIANT_OOB_CONSENT
                        && pairingVariant != BluetoothDevice.PAIRING_VARIANT_CONSENT)) {
                    return;
                }
                int matchedAssociationId = -1;
                synchronized (mLock) {
                    for (int i = 0; i < mOobPairingStates.size(); i++) {
                        int associationId = mOobPairingStates.keyAt(i);
                        AssociationInfo association = mAssociationStore
                                .getAssociationById(associationId);
                        if (association != null) {
                            MacAddress macAddress = getOobMacAddress(association);
                            if (macAddress != null && (device.getAddress().equalsIgnoreCase(
                                    macAddress.toString()))) {
                                matchedAssociationId = associationId;
                                break;
                            }
                        }
                    }
                }
                if (matchedAssociationId != -1) {
                    Slog.i(TAG, "Confirming OOB consent pairing for device on initiator: "
                            + device.getAnonymizedAddress() + " (associationId=" + matchedAssociationId + ")");
                    device.setPairingConfirmation(true);
                    if (isOrderedBroadcast()) {
                        abortBroadcast();
                    }
                } else {
                    Slog.w(TAG, "No matching association found in mOobPairingStates for device="
                            + device.getAddress());
                }
            }
        }, filter);
    }

    public void onOobPairingRequested(int associationId, @Nullable ITrustPairingCallback callback) {
        synchronized (mLock) {
            mOobPairingStates.put(associationId, new OobPairingState(callback));
        }
    }

    public void removeOobPairingState(int associationId) {
        synchronized (mLock) {
            mOobPairingStates.remove(associationId);
        }
    }

    public void onTransportsChanged(@NonNull Set<Integer> attachedIds) {
        synchronized (mLock) {
            for (int i = mOobPairingStates.size() - 1; i >= 0; i--) {
                int associationId = mOobPairingStates.keyAt(i);
                if (!attachedIds.contains(associationId)) {
                    Slog.w(TAG, "Transport detached for association id=["
                            + associationId + "] during OOB pairing on initiator, "
                            + "cancelling OOB pairing.");
                    OobPairingState oobState = mOobPairingStates.valueAt(i);
                    mOobPairingStates.removeAt(i);

                    if (oobState != null && oobState.mCallback != null) {
                        try {
                            oobState.mCallback.onFailure(ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
                        } catch (RemoteException ignored) {
                        }
                    }
                }
            }
        }
    }

    public void startOobPairingIfNeeded(int associationId, @NonNull AssociationInfo association) {
        boolean shouldStartOob = false;
        synchronized (mLock) {
            if (mOobPairingStates.get(associationId) != null) {
                shouldStartOob = true;
            }
        }
        if (shouldStartOob) {
            Slog.i(TAG, "Starting BT OOB pairing after sending device trusted callback for id=["
                    + associationId + "]");
            initiateBluetoothOobPairing(associationId, association);
        }
    }

    private void initiateBluetoothOobPairing(int associationId,
            @NonNull AssociationInfo association) {
        Slog.i(TAG, "initiateBluetoothOobPairing id=[" + associationId + "]");
        if (getOobMacAddress(association) == null) {
            Slog.w(TAG, "Association MAC address is null on initiator, failing BT OOB pairing.");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }
        BluetoothAdapter btAdapter = BluetoothAdapter.getDefaultAdapter();
        if (btAdapter == null || !btAdapter.isEnabled()) {
            Slog.w(TAG, "BluetoothAdapter is null or disabled when initiating BT OOB pairing.");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }
        int transport = BluetoothDevice.TRANSPORT_LE;
        try {
            btAdapter.generateLocalOobData(transport, mContext.getMainExecutor(),
                    new BluetoothAdapter.OobDataCallback() {
                        @Override
                        public void onOobData(int transport, @NonNull OobData oobData) {
                            sendOobReq(associationId, oobData);
                        }

                        @Override
                        public void onError(int error) {
                            Slog.e(TAG, "Failed to generate local OOB data on initiator, error="
                                    + error);
                            sendOobReq(associationId, null);
                        }
                    });
        } catch (Exception e) {
            Slog.e(TAG, "Exception calling generateLocalOobData on initiator", e);
            sendOobReq(associationId, null);
        }
    }

    public void onTrustPairingOobRspMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingOobRspMsgReceived id=[" + associationId + "]");
        if (data.length < 2 || data[1] != OOB_RSP_STATUS_SUCCESS) {
            Slog.w(TAG, "Received OOB pairing failure response from remote responder");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }

        OobData remoteOobData;
        try {
            byte[] oobBytes = new byte[data.length - 2];
            System.arraycopy(data, 2, oobBytes, 0, oobBytes.length);
            remoteOobData = fromBytes(oobBytes);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to deserialize remote OOB data on initiator", e);
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }

        performBluetoothOobPairing(associationId, remoteOobData);
    }

    private void performBluetoothOobPairing(int associationId, @NonNull OobData remoteOobData) {
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        MacAddress macAddress = getOobMacAddress(association);
        if (association == null || macAddress == null) {
            Slog.w(TAG, "Association or MAC address is null on initiator during performBluetoothOobPairing");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }
        BluetoothAdapter btAdapter = BluetoothAdapter.getDefaultAdapter();
        if (btAdapter == null || !btAdapter.isEnabled()) {
            Slog.w(TAG, "BluetoothAdapter is null or disabled on initiator during performBluetoothOobPairing");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }
        BluetoothDevice device = btAdapter.getRemoteDevice(
                macAddress.toString().toUpperCase(Locale.ROOT));
        Slog.i(TAG, "Using association/DeviceId macAddress device: " + device);
        if (device.getBondState() == BluetoothDevice.BOND_BONDED) {
            Slog.i(TAG, "Device is already BOND_BONDED on initiator for association id=["
                    + associationId + "], skipping createBondOutOfBand.");
            synchronized (mLock) {
                mOobPairingStates.remove(associationId);
            }
            return;
        }

        int transport = BluetoothDevice.TRANSPORT_LE;

        Slog.i(TAG, "performBluetoothOobPairing: calling createBondOutOfBand for associationId="
                + associationId + ", device=" + device + ", transport=" + transport
                + ", bondState=" + device.getBondState());
        boolean success = false;
        try {
            success = device.createBondOutOfBand(transport, null, remoteOobData);
        } catch (Exception e) {
            Slog.e(TAG, "Exception calling createBondOutOfBand on initiator", e);
        }
        int activeOobStatesSize;
        synchronized (mLock) {
            activeOobStatesSize = mOobPairingStates.size();
        }
        Slog.i(TAG, "performBluetoothOobPairing: createBondOutOfBand returned " + success
                + " on initiator for associationId=" + associationId + ", activeOobStatesSize="
                + activeOobStatesSize);
        if (!success) {
            Slog.w(TAG, "createBondOutOfBand returned false on initiator for association id=["
                    + associationId + "]");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
        }
    }

    private void sendOobReq(int associationId, @Nullable OobData oobData) {
        Transport transport = mTransportManager.getTransport(associationId);
        if (transport == null) {
            Slog.w(TAG, "Transport is null when sending OOB request");
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
            return;
        }
        byte[] payload;
        if (oobData != null) {
            try {
                byte[] oobBytes = toBytes(oobData);
                payload = new byte[2 + oobBytes.length];
                payload[0] = TRUST_PAIRING_MSG_OOB_REQ;
                payload[1] = OOB_RSP_STATUS_SUCCESS;
                System.arraycopy(oobBytes, 0, payload, 2, oobBytes.length);
            } catch (Exception e) {
                Slog.e(TAG, "Failed to serialize OobData for OOB request", e);
                payload = new byte[] { TRUST_PAIRING_MSG_OOB_REQ, OOB_RSP_STATUS_FAILURE };
            }
        } else {
            payload = new byte[] { TRUST_PAIRING_MSG_OOB_REQ, OOB_RSP_STATUS_FAILURE };
        }
        try {
            transport.sendMessage(MESSAGE_REQUEST_TRUST_PAIRING, payload);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to send OOB request", e);
            onOobFailure(associationId, ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
        }
    }

    private void onOobFailure(int associationId, int errorCode) {
        ITrustPairingCallback callback = null;
        synchronized (mLock) {
            OobPairingState oobState = mOobPairingStates.get(associationId);
            if (oobState != null) {
                callback = oobState.mCallback;
                mOobPairingStates.remove(associationId);
            }
        }
        if (callback != null) {
            try {
                callback.onFailure(errorCode);
            } catch (RemoteException ignored) {
            }
        }
    }
}
