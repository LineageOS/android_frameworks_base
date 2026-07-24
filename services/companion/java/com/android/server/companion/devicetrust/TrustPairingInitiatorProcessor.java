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

import static android.app.PendingIntent.FLAG_CANCEL_CURRENT;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_ONE_SHOT;
import static android.companion.CompanionDeviceManager.MESSAGE_REQUEST_TRUST_PAIRING;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_ASSOCIATION_DOES_NOT_EXIST;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_CANCELED;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION_ID;
import static android.companion.CompanionResources.EXTRA_PIN_CODE;
import static android.companion.CompanionResources.EXTRA_REMOTE_DEVICE_NAME;
import static android.companion.CompanionResources.EXTRA_RESULT_RECEIVER;
import static android.companion.CompanionResources.RESULT_CODE_TRUST_PAIRING_APPROVED;
import static android.content.ComponentName.createRelative;

import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_ACK;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_CANCEL;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_INIT;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_OOB_REQ;
import static com.android.server.companion.devicetrust.TrustPairingConstants.TRUST_PAIRING_MSG_OOB_RSP;
import static com.android.server.companion.utils.Utils.combineIntArrays;
import static com.android.server.companion.utils.Utils.prepareForIpc;

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.companion.AssociationInfo;
import android.companion.OutOfBandPairingRequest;
import android.companion.CompanionDeviceManager;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportEventListener;
import android.companion.IOnTransportsChangedListener;
import android.companion.ITrustPairingCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.Trace;
import android.os.UserHandle;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.transport.SecureTransport;
import com.android.server.companion.transport.TestTransport;
import com.android.server.companion.transport.Transport;
import com.android.server.companion.utils.CryptoUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TrustPairingInitiatorProcessor {
    private static final String TAG = "CDM_TrustPairingInitiatorProcessor";

    private final Context mContext;
    private final AssociationStore mAssociationStore;
    private final CompanionTransportManager mTransportManager;
    private final PackageManagerInternal mPackageManagerInternal;
    private final ComponentName mTrustPairingInitiatorActivity;
    @NonNull
    private final TrustKeyStore mTrustKeyStore;
    private final BluetoothOobPairingInitiatorProcessor mBluetoothOobPairingInitiatorProcessor;

    @GuardedBy("mLock")
    private final SparseArray<PairingState> mPairingStates = new SparseArray<>();
    private final Object mLock = new Object();

    private static final class PairingState {
        boolean mLocalConsented;
        boolean mRemoteAckReceived;
        ITrustPairingCallback mCallback;
        int[] mTrustTypes;

        PairingState(ITrustPairingCallback callback, int[] trustTypes) {
            mCallback = callback;
            mTrustTypes = trustTypes;
        }
    }

    public TrustPairingInitiatorProcessor(@NonNull Context context,
            @NonNull AssociationStore associationStore,
            @NonNull CompanionTransportManager transportManager,
            @NonNull PackageManagerInternal packageManagerInternal,
            @NonNull TrustKeyStore trustKeyStore) {
        mContext = context;
        mAssociationStore = associationStore;
        mTransportManager = transportManager;
        mPackageManagerInternal = packageManagerInternal;
        mTrustKeyStore = trustKeyStore;
        mBluetoothOobPairingInitiatorProcessor = new BluetoothOobPairingInitiatorProcessor(
                mContext, associationStore, transportManager);
        mTrustPairingInitiatorActivity = createRelative(
                mContext.getString(R.string.config_companionDeviceManagerPackage),
                ".TrustPairingInitiatorActivity");

        mTransportManager.addListener(MESSAGE_REQUEST_TRUST_PAIRING,
                mOnMessageReceivedListener);
        mTransportManager.addListener(mOnTransportsChangedListener);
    }

    private final IOnMessageReceivedListener mOnMessageReceivedListener =
            new IOnMessageReceivedListener.Stub() {
                @Override
                public void onMessageReceived(int associationId, byte[] data) {
                    if (data == null || data.length == 0) {
                        Slog.w(TAG, "Received empty trust pairing message");
                        return;
                    }
                    if (data[0] == TRUST_PAIRING_MSG_ACK) {
                        onTrustPairingAckMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_INIT) {
                        // Silently ignore INIT message on initiator processor, as it is intended
                        // for responder processor.
                        Slog.d(TAG, "Ignoring trust pairing INIT message on initiator processor "
                                + "(intended for responder).");
                    } else if (data[0] == TRUST_PAIRING_MSG_OOB_REQ) {
                        // Silently ignore OOB_REQ message on initiator processor, as it is intended
                        // for responder processor.
                        Slog.d(TAG, "Ignoring trust pairing OOB_REQ message on initiator processor "
                                + "(intended for responder).");
                    } else if (data[0] == TRUST_PAIRING_MSG_CANCEL) {
                        onTrustPairingCancelMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_OOB_RSP) {
                        mBluetoothOobPairingInitiatorProcessor
                                .onTrustPairingOobRspMsgReceived(associationId, data);
                    } else {
                        Slog.w(TAG, "Received unexpected trust pairing message flag on initiator: "
                                + data[0]);
                    }
                }
            };

    private final IOnTransportsChangedListener mOnTransportsChangedListener =
            new IOnTransportsChangedListener.Stub() {
                @Override
                @RequiresNoPermission
                public void onTransportsChanged(List<AssociationInfo> associations) {
                    Set<Integer> attachedIds = new HashSet<>();
                    if (associations != null) {
                        for (AssociationInfo association : associations) {
                            attachedIds.add(association.getId());
                        }
                    }

                    List<Pair<Integer, PairingState>> pairingsToCancel = null;
                    synchronized (mLock) {
                        for (int i = mPairingStates.size() - 1; i >= 0; i--) {
                            int associationId = mPairingStates.keyAt(i);
                            if (!attachedIds.contains(associationId)) {
                                Slog.w(TAG, "Transport detached for association id=["
                                        + associationId + "] during trust pairing on initiator, "
                                        + "cancelling pairing.");
                                PairingState state = mPairingStates.valueAt(i);
                                mPairingStates.removeAt(i);

                                if (state != null) {
                                    if (pairingsToCancel == null) {
                                        pairingsToCancel = new ArrayList<>();
                                    }
                                    pairingsToCancel.add(Pair.create(associationId, state));
                                }
                            }
                        }
                    }

                    if (pairingsToCancel != null) {
                        for (Pair<Integer, PairingState> pair : pairingsToCancel) {
                            int associationId = pair.first;
                            PairingState state = pair.second;
                            mBluetoothOobPairingInitiatorProcessor.removeOobPairingState(
                                    associationId);

                            if (state.mCallback != null) {
                                try {
                                    state.mCallback.onFailure(
                                            ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
                                } catch (RemoteException ignored) {
                                }

                                AssociationInfo association = mAssociationStore
                                        .getAssociationById(associationId);
                                if (association != null) {
                                    cancelTrustPairingActivity(association, state.mCallback);
                                }
                            }
                        }
                    }

                    mBluetoothOobPairingInitiatorProcessor.onTransportsChanged(attachedIds);
                }
            };

    private void onTrustPairingAckMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingAckMsgReceived id=[" + associationId + "] on initiator");
        boolean readyToComplete = false;
        synchronized (mLock) {
            PairingState state = mPairingStates.get(associationId);
            if (state != null) {
                state.mRemoteAckReceived = true;
                readyToComplete = state.mLocalConsented;
            } else {
                Slog.w(TAG, "Pairing state is null when receiving remote ACK on initiator for id=["
                        + associationId + "]");
            }
        }
        if (readyToComplete) {
            checkAndCompleteTrustPairing(associationId);
        }
    }

    private void onTrustPairingCancelMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingCancelMsgReceived id=[" + associationId + "] on initiator");

        PairingState state;
        synchronized (mLock) {
            state = mPairingStates.get(associationId);
            mPairingStates.remove(associationId);
        }
        mBluetoothOobPairingInitiatorProcessor.removeOobPairingState(associationId);

        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association != null && state != null) {
            cancelTrustPairingActivity(association, state.mCallback);
        }
    }

    private void checkAndCompleteTrustPairing(int associationId) {
        PairingState state;
        synchronized (mLock) {
            state = mPairingStates.get(associationId);
            if (state == null || !state.mLocalConsented || !state.mRemoteAckReceived) {
                return;
            }
            mPairingStates.remove(associationId);
        }

        Slog.i(TAG, "Both local consent and remote ACK received on initiator. "
                + "Updating association id=[" + associationId + "] to trusted.");
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (mTrustKeyStore != null && association != null) {
            Transport transport = mTransportManager.getTransport(associationId);
            if (transport != null && transport.getSessionKey() != null) {
                mTrustKeyStore.storeSessionUnique(association.getUserId(),
                        associationId, transport.getSessionKey());
                AssociationInfo updatedAssociation = mAssociationStore.updateAssociation(
                        associationId, a -> new AssociationInfo.Builder(a).setTrusted(true)
                                .setTrustTypes(combineIntArrays(a.getTrustTypes(),
                                        state.mTrustTypes))
                                .setRequestedTrustTypes(combineIntArrays(
                                        a.getRequestedTrustTypes(), state.mTrustTypes))
                                .build());
                if (state.mCallback != null && updatedAssociation != null) {
                    try {
                        state.mCallback.onDeviceTrusted(updatedAssociation);
                    } catch (RemoteException ignored) {
                    }
                }
                if (updatedAssociation != null) {
                    mBluetoothOobPairingInitiatorProcessor
                            .startOobPairingIfNeeded(associationId, updatedAssociation);
                }
            }
        }
        Trace.asyncTraceForTrackEnd(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "CompanionDeviceManager",
                associationId
        );
    }

    @GuardedBy("mLock")
    private boolean isTrustPairingInProgressForAppLocked(int userId, @NonNull String packageName) {
        for (int i = 0; i < mPairingStates.size(); i++) {
            int id = mPairingStates.keyAt(i);
            AssociationInfo info = mAssociationStore.getAssociationById(id);
            if (info != null && info.getUserId() == userId
                    && packageName.equals(info.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    public void requestDeviceTrustPairing(int associationId,
            OutOfBandPairingRequest requestOobPairing,
            @NonNull int[] trustTypes,
            @NonNull ITrustPairingCallback callback) {
        Slog.i(TAG, "requestDeviceTrustPairing id=[" + associationId
                + "], oob=[" + requestOobPairing + "]");
        AssociationInfo association = mAssociationStore
                .getAssociationWithCallerChecks(associationId);

        // Do not check if the association is already trusted here, because we need to recover the
        // case where the association is trusted on one device but not the other, although this is
        // highly unlikely.

        if (requestOobPairing != null) {
            if (!requestOobPairing.isBluetoothPairingRequested()) {
                Slog.w(TAG, "Unsupported out of band pairing type for association id=["
                        + associationId + "]");
                if (callback != null) {
                    try {
                        callback.onFailure(ERROR_TRUST_OUT_OF_BAND_PAIRING_FAILED);
                    } catch (RemoteException ignored) {
                    }
                }
                return;
            }
            mBluetoothOobPairingInitiatorProcessor.onOobPairingRequested(associationId, callback);
        }

        boolean alreadyInProgress = false;
        synchronized (mLock) {
            if (isTrustPairingInProgressForAppLocked(association.getUserId(),
                    association.getPackageName())) {
                alreadyInProgress = true;
            } else {
                mPairingStates.put(associationId, new PairingState(callback, trustTypes));
            }
        }

        if (alreadyInProgress) {
            Slog.w(TAG, "Trust pairing is already in progress for app "
                    + association.getPackageName() + " (userId=" + association.getUserId()
                    + "), ignoring request for association id=[" + associationId + "].");
            mBluetoothOobPairingInitiatorProcessor.removeOobPairingState(associationId);
            if (callback != null) {
                try {
                    callback.onFailure(
                            ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                } catch (RemoteException ignored) {
                }
            }
            return;
        }

        Transport transport = mTransportManager.getTransport(associationId);
        if (transport == null) {
            Slog.w(TAG, "Transport is not attached for association id=[" + associationId + "]");
            try {
                callback.onFailure(ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
            } catch (RemoteException ignored) {
            }
            synchronized (mLock) {
                mPairingStates.remove(associationId);
            }
            mBluetoothOobPairingInitiatorProcessor.removeOobPairingState(associationId);
            return;
        }

        if (transport instanceof TestTransport || transport instanceof SecureTransport) {
            if (transport instanceof TestTransport || transport.isSecure()) {
                Slog.i(TAG, "Transport is already secure (or TestTransport for CTS), "
                        + "directly triggering trust pairing.");
                onSecureChannelEstablished(associationId, callback, transport, trustTypes);
                return;
            }

            IOnTransportEventListener listener = new IOnTransportEventListener.Stub() {
                @Override
                @RequiresNoPermission
                public void onTransportEvent(int event) {
                    mTransportManager.removeListener(associationId, this);
                    if (event != Transport.SUCCESSFUL_CONNECTION) {
                        Slog.w(TAG, "Failed to establish secure connection for association id=["
                                + associationId + "]");
                        try {
                            callback.onFailure(
                                    ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                        } catch (RemoteException ignored) {
                        }
                        synchronized (mLock) {
                            mPairingStates.remove(associationId);
                        }
                        return;
                    }
                    onSecureChannelEstablished(associationId, callback, transport, trustTypes);
                }
            };
            mTransportManager.addListener(associationId, listener);

            Slog.i(TAG, "Transport is not secure, triggering secure channel establishment.");
            ((SecureTransport) transport).establishSecureConnection();
            return;
        } else {
            Slog.e(TAG, "Transport is not a SecureTransport; "
                    + "cannot establish secure connection.");
            synchronized (mLock) {
                mPairingStates.remove(associationId);
            }
            return;
        }
    }

    private void onSecureChannelEstablished(int associationId,
            @NonNull ITrustPairingCallback callback, @NonNull Transport transport,
            @NonNull int[] trustTypes) {
        Slog.i(TAG, "onSecureChannelEstablished id=[" + associationId + "]");
        try {
            byte[] sessionUnique = transport.getSessionKey();
            if (sessionUnique == null && transport instanceof TestTransport) {
                Slog.i(TAG, "Session unique key is null in TestTransport; "
                        + "using mock session key for CTS/TestApp.");
                sessionUnique = "CTS_TEST_KEY".getBytes();
            }

            if (sessionUnique == null) {
                Slog.e(TAG, "Session unique key is null for association id=["
                        + associationId + "]");
                callback.onFailure(
                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                synchronized (mLock) {
                    mPairingStates.remove(associationId);
                }
                return;
            }

            byte[] nonce = new byte[16];
            new java.security.SecureRandom().nextBytes(nonce);

            String pinCode = CryptoUtils.generatePinCode(sessionUnique, nonce);
            Slog.i(TAG, "Generated Trust Pairing PIN=[" + pinCode
                    + "] for association id=[" + associationId + "]");

            java.nio.ByteBuffer buffer = java.nio.ByteBuffer
                    .allocate(1 + nonce.length + 1 + 4 * trustTypes.length);
            buffer.put(TRUST_PAIRING_MSG_INIT);
            buffer.put(nonce);
            buffer.put((byte) trustTypes.length);
            for (int trustType : trustTypes) {
                buffer.putInt(trustType);
            }
            byte[] initMsg = buffer.array();

            transport.sendMessage(MESSAGE_REQUEST_TRUST_PAIRING, initMsg)
                    .whenComplete((res, err) -> {
                        if (err != null) {
                            Slog.w(TAG, "Remote device failed to respond to trust pairing INIT "
                                    + "message", err);
                            try {
                                callback.onFailure(
                                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                            } catch (RemoteException ignored) {
                            }
                            synchronized (mLock) {
                                mPairingStates.remove(associationId);
                            }
                        } else {
                            buildTrustPairingIntent(associationId, callback, pinCode, trustTypes);
                        }
                    });
        } catch (Exception e) {
            Slog.e(TAG, "Failed to generate Trust Pairing PIN for association id=["
                    + associationId + "]", e);
            try {
                callback.onFailure(ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
            } catch (RemoteException ignored) {
            }
            synchronized (mLock) {
                mPairingStates.remove(associationId);
            }
        }
    }

    private void buildTrustPairingIntent(int associationId,
            @NonNull ITrustPairingCallback callback, @NonNull String pinCode,
            @NonNull int[] trustTypes) {
        Slog.i(TAG, "buildTrustPairingIntent id=[" + associationId + "]");
        try {
            AssociationInfo association = mAssociationStore.getAssociationById(associationId);
            if (association == null) {
                Slog.w(TAG, "Association id=[" + associationId + "] does not exist.");
                callback.onFailure(ERROR_TRUST_PAIRING_ASSOCIATION_DOES_NOT_EXIST);
                synchronized (mLock) {
                    mPairingStates.remove(associationId);
                }
                return;
            }

            int packageUid = mPackageManagerInternal.getPackageUid(association.getPackageName(),
                    0, association.getUserId());

            Bundle extras = new Bundle();
            extras.putInt(EXTRA_ASSOCIATION_ID, associationId);
            extras.putString(EXTRA_PIN_CODE, pinCode);
            extras.putCharSequence(EXTRA_REMOTE_DEVICE_NAME, association.getDisplayName());
            extras.putIntArray(android.companion.CompanionResources.EXTRA_TRUST_TYPES, trustTypes);
            extras.putString(android.companion.CompanionResources.EXTRA_PACKAGE_NAME,
                    association.getPackageName());
            extras.putInt(android.companion.CompanionResources.EXTRA_USER_ID,
                    association.getUserId());
            extras.putString(android.companion.CompanionResources.EXTRA_DEVICE_PROFILE,
                    association.getDeviceProfile());
            extras.putParcelable(EXTRA_RESULT_RECEIVER,
                    prepareForIpc(mOnTrustPairingConfirmationReceiver));

            Intent intent = new Intent();
            intent.setComponent(mTrustPairingInitiatorActivity);
            intent.putExtras(extras);

            PendingIntent pendingIntent = Binder.withCleanCallingIdentity(() ->
                    PendingIntent.getActivityAsUser(
                            mContext, /*requestCode */ packageUid, intent,
                            FLAG_ONE_SHOT | FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE,
                            ActivityOptions.makeBasic()
                                    .setPendingIntentCreatorBackgroundActivityStartMode(
                                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                                    .toBundle(),
                            UserHandle.CURRENT)
            );

            callback.onTrustPairingPending(pendingIntent.getIntentSender());
        } catch (Exception e) {
            Slog.e(TAG, "Failed to send trust pairing pending intent for association id=["
                    + associationId + "]", e);
            try {
                callback.onFailure(ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
            } catch (RemoteException ignored) {
            }
            synchronized (mLock) {
                mPairingStates.remove(associationId);
            }
        }
    }

    private final ResultReceiver mOnTrustPairingConfirmationReceiver =
            new ResultReceiver(Handler.getMain()) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle data) {
                    int associationId = data != null ? data.getInt(EXTRA_ASSOCIATION_ID, -1) : -1;
                    if (associationId == -1) {
                        Slog.w(TAG, "Association ID is missing from trust pairing confirmation.");
                        return;
                    }

                    AssociationInfo association = mAssociationStore
                            .getAssociationById(associationId);
                    if (association == null) {
                        Slog.w(TAG, "Association id=[" + associationId + "] does not exist.");
                        synchronized (mLock) {
                            mPairingStates.remove(associationId);
                        }
                        return;
                    }

                    PairingState state;
                    synchronized (mLock) {
                        state = mPairingStates.get(associationId);
                    }
                    if (state == null || state.mCallback == null) {
                        Slog.w(TAG, "Pairing state or callback missing for confirmation id=["
                                + associationId + "]");
                        synchronized (mLock) {
                            mPairingStates.remove(associationId);
                        }
                        return;
                    }
                    ITrustPairingCallback callback = state.mCallback;

                    if (resultCode == RESULT_CODE_TRUST_PAIRING_APPROVED) {
                        Slog.i(TAG, "Trust pairing approved for association id=["
                                + associationId + "]");

                        Transport transport = mTransportManager.getTransport(associationId);
                        if (transport != null) {
                            transport.sendMessage(
                                    MESSAGE_REQUEST_TRUST_PAIRING,
                                    new byte[] { TRUST_PAIRING_MSG_ACK })
                                    .whenComplete((res, err) -> {
                                        if (err != null) {
                                            Slog.e(TAG, "Remote device failed to respond to trust "
                                                    + "pairing ACK from initiator", err);
                                            try {
                                                callback.onFailure(
                                                        ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
                                            } catch (RemoteException ignored) {
                                            }
                                            synchronized (mLock) {
                                                mPairingStates.remove(associationId);
                                            }
                                        } else {
                                            boolean readyToComplete = false;
                                            synchronized (mLock) {
                                                PairingState current = mPairingStates.get(associationId);
                                                if (current != null) {
                                                    current.mLocalConsented = true;
                                                    readyToComplete = current.mRemoteAckReceived;
                                                } else {
                                                    Slog.w(TAG, "Pairing state is null when receiving "
                                                            + "local consent on initiator for id=["
                                                            + associationId + "]");
                                                }
                                            }
                                            if (readyToComplete) {
                                                checkAndCompleteTrustPairing(associationId);
                                            }
                                        }
                                    });
                        } else {
                            Slog.w(TAG, "Transport is null when sending trust pairing ACK "
                                    + "from initiator");
                            try {
                                callback.onFailure(ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
                            } catch (RemoteException ignored) {
                            }
                            synchronized (mLock) {
                                mPairingStates.remove(associationId);
                            }
                        }
                    } else {
                        Slog.i(TAG, "Trust pairing cancelled for association id=["
                                + associationId + "]");
                        cancelTrustPairing(associationId, callback);
                    }
                }
            };

    /**
     * Cancels the local trust pairing activity if
     * 1. The transport is detached.
     * 2. The trust pairing is canceled from the remote device.
     */
    private void cancelTrustPairingActivity(AssociationInfo association,
            ITrustPairingCallback callback) {
        if (callback == null) {
            return;
        }

        int associationId = association.getId();
        Slog.i(TAG, "cancelTrustPairingActivity() for association id=[" + associationId + "]");
        Intent cancelIntent = new Intent();
        cancelIntent.setComponent(mTrustPairingInitiatorActivity);
        cancelIntent.putExtra(EXTRA_ASSOCIATION_ID, associationId);
        cancelIntent.putExtra("cancel", true);
        cancelIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        PendingIntent pendingCancelIntent = Binder.withCleanCallingIdentity(() ->
                PendingIntent.getActivityAsUser(
                        mContext, /*requestCode */ -associationId, cancelIntent,
                        FLAG_ONE_SHOT | FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE,
                        ActivityOptions.makeBasic()
                                .setPendingIntentCreatorBackgroundActivityStartMode(
                                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                                .toBundle(),
                        UserHandle.CURRENT)
        );

        try {
            callback.onTrustPairingCanceledFromRemote(association,
                    pendingCancelIntent.getIntentSender());
        } catch (RemoteException ignored) {
        }
        Trace.asyncTraceForTrackEnd(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "CompanionDeviceManager",
                associationId
        );
    }

    /**
     * Cancels the trust pairing and removes the pairing state for the given association if
     * the local trust pairing activity is canceled.
     */
    private void cancelTrustPairing(int associationId, ITrustPairingCallback callback) {
        Slog.i(TAG, "cancelTrustPairing() for association id=[" + associationId + "]");
        Transport transport = mTransportManager.getTransport(associationId);
        if (transport != null) {
            try {
                transport.sendMessage(MESSAGE_REQUEST_TRUST_PAIRING,
                        new byte[] { TRUST_PAIRING_MSG_CANCEL });
            } catch (Exception e) {
                Slog.e(TAG, "Failed to send trust pairing CANCEL message", e);
            }
        }

        if (callback != null) {
            try {
                callback.onFailure(ERROR_TRUST_PAIRING_CANCELED);
            } catch (RemoteException ignored) {
            }
        }
        synchronized (mLock) {
            mPairingStates.remove(associationId);
        }
        mBluetoothOobPairingInitiatorProcessor.removeOobPairingState(associationId);
        Trace.asyncTraceForTrackEnd(
                Trace.TRACE_TAG_SYSTEM_SERVER,
                "CompanionDeviceManager",
                associationId
        );
    }
}
