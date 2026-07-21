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
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_CANCELED;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED;
import static android.companion.CompanionDeviceManager.ERROR_TRUST_UNKNOWN;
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
import android.companion.CompanionDeviceManager;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportsChangedListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.util.IntArray;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.devicepresence.CompanionAppBinder;
import com.android.server.companion.devicepresence.CompanionServiceConnector;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.transport.TestTransport;
import com.android.server.companion.transport.Transport;
import com.android.server.companion.utils.CryptoUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TrustPairingResponderProcessor {
    private static final String TAG = "CDM_TrustPairingResponderProcessor";

    private final Context mContext;
    private final AssociationStore mAssociationStore;
    private final CompanionTransportManager mTransportManager;
    private final CompanionAppBinder mCompanionAppBinder;
    private final PackageManagerInternal mPackageManagerInternal;
    private final ComponentName mTrustPairingResponderActivity;
    @NonNull
    private final TrustKeyStore mTrustKeyStore;
    private final BluetoothOobPairingResponderProcessor mBluetoothOobPairingResponderProcessor;

    @GuardedBy("mLock")
    private final SparseArray<PairingState> mPairingStates = new SparseArray<>();
    private final Object mLock = new Object();

    private static final class PairingState {
        boolean mLocalConsented;
        boolean mRemoteAckReceived;
        int[] mTrustTypes;

        PairingState(int[] trustTypes) {
            mTrustTypes = trustTypes;
        }
    }

    public TrustPairingResponderProcessor(@NonNull Context context,
            @NonNull AssociationStore associationStore,
            @NonNull CompanionTransportManager transportManager,
            @NonNull CompanionAppBinder companionAppBinder,
            @NonNull PackageManagerInternal packageManagerInternal,
            @NonNull TrustKeyStore trustKeyStore) {
        mContext = context;
        mAssociationStore = associationStore;
        mTransportManager = transportManager;
        mCompanionAppBinder = companionAppBinder;
        mPackageManagerInternal = packageManagerInternal;
        mTrustKeyStore = trustKeyStore;
        mBluetoothOobPairingResponderProcessor = new BluetoothOobPairingResponderProcessor(
                mContext, mAssociationStore, mTransportManager);
        mTrustPairingResponderActivity = createRelative(
                mContext.getString(R.string.config_companionDeviceManagerPackage),
                ".TrustPairingResponderActivity");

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
                    if (data[0] == TRUST_PAIRING_MSG_INIT) {
                        onTrustPairingInitMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_ACK) {
                        onTrustPairingAckMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_CANCEL) {
                        onTrustPairingCancelMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_OOB_REQ) {
                        mBluetoothOobPairingResponderProcessor
                                .onTrustPairingOobReqMsgReceived(associationId, data);
                    } else if (data[0] == TRUST_PAIRING_MSG_OOB_RSP) {
                        // Silently ignore OOB_RSP message on responder processor, as it is intended
                        // for initiator processor.
                        Slog.d(TAG, "Ignoring trust pairing OOB_RSP message on responder processor "
                                + "(intended for initiator).");
                    } else {
                        Slog.w(TAG, "Received unknown trust pairing message flag on responder: "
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

                    IntArray detachedIds = null;
                    synchronized (mLock) {
                        for (int i = mPairingStates.size() - 1; i >= 0; i--) {
                            int associationId = mPairingStates.keyAt(i);
                            if (!attachedIds.contains(associationId)) {
                                Slog.w(TAG, "Transport detached for association id=["
                                        + associationId + "] during trust pairing on responder, "
                                        + "cancelling pairing.");
                                mPairingStates.removeAt(i);
                                if (detachedIds == null) {
                                    detachedIds = new IntArray();
                                }
                                detachedIds.add(associationId);
                            }
                        }
                    }

                    if (detachedIds != null) {
                        for (int i = 0; i < detachedIds.size(); i++) {
                            int associationId = detachedIds.get(i);
                            AssociationInfo association = mAssociationStore
                                    .getAssociationById(associationId);
                            if (association != null) {
                                postOnDeviceTrustFailure(association,
                                        ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);

                                cancelTrustPairingActivity(association);
                            }
                        }
                    }
                }
            };

    private void onTrustPairingAckMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingAckMsgReceived id=[" + associationId + "] on responder");
        boolean readyToComplete = false;
        synchronized (mLock) {
            PairingState state = mPairingStates.get(associationId);
            if (state != null) {
                state.mRemoteAckReceived = true;
                readyToComplete = state.mLocalConsented;
            } else {
                Slog.w(TAG, "Pairing state is null when receiving remote ACK on responder for id=["
                        + associationId + "]");
            }
        }
        if (readyToComplete) {
            checkAndCompleteTrustPairing(associationId);
        }
    }

    private void onTrustPairingCancelMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingCancelMsgReceived id=[" + associationId + "] on responder");

        synchronized (mLock) {
            mPairingStates.remove(associationId);
        }

        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association != null) {
            cancelTrustPairingActivity(association);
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

        Slog.i(TAG, "Both local consent and remote ACK received on responder. "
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
                if (updatedAssociation != null) {
                    mCompanionAppBinder.bindCompanionAppIfNeeded(updatedAssociation.getUserId(),
                            updatedAssociation.getPackageName(), updatedAssociation.isSelfManaged(),
                            null);
                    CompanionServiceConnector connector = mCompanionAppBinder
                            .getPrimaryServiceConnector(updatedAssociation.getUserId(),
                                    updatedAssociation.getPackageName());
                    if (connector != null) {
                        connector.postOnDeviceTrusted(updatedAssociation);
                    } else {
                        Slog.e(TAG, "Could not get primary service connector to post "
                                + "onDeviceTrusted on responder");
                    }
                }
            }
        }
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

    private void onTrustPairingInitMsgReceived(int associationId, byte[] data) {
        Slog.i(TAG, "onTrustPairingInitMsgReceived id=[" + associationId + "]");

        try {
            AssociationInfo association = mAssociationStore.getAssociationById(associationId);
            if (association == null) {
                Slog.w(TAG, "Association id=[" + associationId + "] does not exist.");
                return;
            }

            synchronized (mLock) {
                if (isTrustPairingInProgressForAppLocked(association.getUserId(),
                        association.getPackageName())) {
                    Slog.w(TAG, "Trust pairing is already in progress for app "
                            + association.getPackageName() + " (userId=" + association.getUserId()
                            + ") on responder, ignoring INIT message for association id=["
                            + associationId + "].");
                    return;
                }
            }

            Transport transport = mTransportManager.getTransport(associationId);
            if (transport == null) {
                Slog.w(TAG, "Transport is null for association id=[" + associationId + "]");
                postOnDeviceTrustFailure(association,
                        ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
                return;
            }

            byte[] sessionUnique = transport.getSessionKey();
            if (sessionUnique == null && transport instanceof TestTransport) {
                Slog.i(TAG, "Session unique key is null in TestTransport; "
                        + "using mock session key for CTS/TestApp.");
                sessionUnique = "CTS_TEST_KEY".getBytes();
            }

            if (sessionUnique == null) {
                Slog.e(TAG, "Session unique key is null for association id=["
                        + associationId + "]");
                postOnDeviceTrustFailure(association,
                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                return;
            }

            if (data.length < 18) {
                Slog.e(TAG, "Received INIT message too short for association id=["
                        + associationId + "]");
                postOnDeviceTrustFailure(association,
                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                return;
            }
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(data);
            buffer.get();
            byte[] nonce = new byte[16];
            buffer.get(nonce);
            int numTrustTypes = buffer.get() & 0xFF;
            if (buffer.remaining() < numTrustTypes * 4) {
                Slog.e(TAG, "Received INIT message with incomplete trust types for association id=["
                        + associationId + "]");
                postOnDeviceTrustFailure(association,
                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
                return;
            }
            int[] trustTypes = new int[numTrustTypes];
            for (int i = 0; i < numTrustTypes; i++) {
                trustTypes[i] = buffer.getInt();
            }

            String pinCode = CryptoUtils.generatePinCode(sessionUnique, nonce);
            Slog.i(TAG, "Generated Trust Pairing PIN=[" + pinCode
                    + "] on responder for association id=[" + associationId + "]");

            int packageUid = mPackageManagerInternal.getPackageUid(association.getPackageName(),
                    0, association.getUserId());

            Bundle extras = new Bundle();
            extras.putInt(EXTRA_ASSOCIATION_ID, associationId);
            extras.putString(EXTRA_PIN_CODE, pinCode);
            extras.putCharSequence(EXTRA_REMOTE_DEVICE_NAME, association.getDisplayName());
            extras.putIntArray(android.companion.CompanionResources.EXTRA_TRUST_TYPES, trustTypes);
            extras.putString(android.companion.CompanionResources.EXTRA_DEVICE_PROFILE,
                    association.getDeviceProfile());
            extras.putParcelable(EXTRA_RESULT_RECEIVER,
                    prepareForIpc(mOnTrustPairingConfirmationReceiver));

            Intent intent = new Intent();
            intent.setComponent(mTrustPairingResponderActivity);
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

            mCompanionAppBinder.bindCompanionAppIfNeeded(association.getUserId(),
                    association.getPackageName(), association.isSelfManaged(), null);

            CompanionServiceConnector connector = mCompanionAppBinder
                    .getPrimaryServiceConnector(association.getUserId(),
                            association.getPackageName());

            if (connector != null) {
                synchronized (mLock) {
                    mPairingStates.put(associationId, new PairingState(trustTypes));
                }
                connector.postOnTrustPairingResponsePending(association,
                        pendingIntent.getIntentSender());
            } else {
                Slog.e(TAG, "Could not get primary service connector to post "
                        + "onTrustPairingResponsePending");
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to process onTrustPairingInitMsgReceived for association id=["
                    + associationId + "]", e);
            try {
                AssociationInfo association = mAssociationStore.getAssociationById(associationId);
                postOnDeviceTrustFailure(association,
                        ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
            } catch (Exception ignored) {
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

                    if (resultCode == RESULT_CODE_TRUST_PAIRING_APPROVED) {
                        Slog.i(TAG, "Trust pairing approved on responder for association id=["
                                + associationId + "]");

                        Transport transport = mTransportManager.getTransport(associationId);
                        if (transport != null) {
                            transport.sendMessage(
                                    MESSAGE_REQUEST_TRUST_PAIRING,
                                    new byte[] { TRUST_PAIRING_MSG_ACK })
                                    .whenComplete((res, err) -> {
                                        if (err != null) {
                                            Slog.e(TAG, "Remote device failed to respond to trust "
                                                    + "pairing ACK from responder", err);
                                            postOnDeviceTrustFailure(association,
                                                    ERROR_TRUST_PAIRING_FAILED_TO_CREATE_PAIRING_DIALOG);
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
                                                            + "local consent on responder for id=["
                                                            + associationId + "]");
                                                    postOnDeviceTrustFailure(association,
                                                            ERROR_TRUST_UNKNOWN);
                                                }
                                            }
                                            if (readyToComplete) {
                                                checkAndCompleteTrustPairing(associationId);
                                            }
                                        }
                                    });
                        } else {
                            Slog.w(TAG, "Transport is null when sending trust pairing ACK "
                                    + "from responder");
                            postOnDeviceTrustFailure(association,
                                    ERROR_TRUST_PAIRING_TRANSPORT_NOT_ATTACHED);
                            synchronized (mLock) {
                                mPairingStates.remove(associationId);
                            }
                        }
                    } else {
                        Slog.i(TAG, "Trust pairing cancelled on responder for association id=["
                                + associationId + "]");
                        cancelTrustPairing(associationId);
                    }
                }
            };

    private void postOnDeviceTrustFailure(AssociationInfo association, int errorCode) {
        if (association != null) {
            mCompanionAppBinder.bindCompanionAppIfNeeded(association.getUserId(),
                    association.getPackageName(), association.isSelfManaged(), null);
            CompanionServiceConnector connector = mCompanionAppBinder
                    .getPrimaryServiceConnector(association.getUserId(),
                            association.getPackageName());
            if (connector != null) {
                connector.postOnDeviceTrustFailure(association, errorCode);
            } else {
                Slog.e(TAG, "Could not get primary service connector to post onDeviceTrustFailure");
            }
        }
    }

    /**
     * Cancels the local trust pairing activity if
     * 1. The transport is detached.
     * 2. The trust pairing is canceled from the remote device.
     */
    private void cancelTrustPairingActivity(AssociationInfo association) {
        int associationId = association.getId();
        Slog.i(TAG, "cancelTrustPairingActivity() for association id=[" + associationId + "]");
        Intent cancelIntent = new Intent();
        cancelIntent.setComponent(mTrustPairingResponderActivity);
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

        mCompanionAppBinder.bindCompanionAppIfNeeded(association.getUserId(),
                association.getPackageName(), association.isSelfManaged(), null);
        CompanionServiceConnector connector = mCompanionAppBinder
                .getPrimaryServiceConnector(association.getUserId(),
                        association.getPackageName());
        if (connector != null) {
            connector.postOnTrustPairingCanceledFromRemote(association,
                    pendingCancelIntent.getIntentSender());
        } else {
            Slog.e(TAG, "Could not get primary service connector to post "
                    + "onTrustPairingCanceledFromRemote");
        }
    }

    /**
     * Cancels the trust pairing and removes the pairing state for the given association if
     * the local trust pairing activity is canceled.
     */
    private void cancelTrustPairing(int associationId) {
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

        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        postOnDeviceTrustFailure(association, ERROR_TRUST_PAIRING_CANCELED);
        synchronized (mLock) {
            mPairingStates.remove(associationId);
        }
    }
}
