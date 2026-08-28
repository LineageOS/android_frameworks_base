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

import static android.companion.CompanionDeviceManager.ERROR_TRUST_RESUMPTION_FAILED;
import static android.companion.CompanionDeviceManager.MESSAGE_REQUEST_TRUST_RESUMPTION;

import static com.android.server.companion.utils.CryptoUtils.hkdfExpand;
import static com.android.server.companion.utils.CryptoUtils.hkdfExtract;
import static com.android.server.companion.utils.Utils.concatByteArrays;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.companion.ActionRequest;
import android.companion.AssociationInfo;
import android.companion.IOnMessageReceivedListener;
import android.content.Context;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.util.CollectionUtils;
import com.android.server.companion.actionrequest.ActionRequestProcessor;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.devicepresence.CompanionAppBinder;
import com.android.server.companion.devicepresence.CompanionServiceConnector;
import com.android.server.companion.transport.CompanionTransportManager;
import com.android.server.companion.transport.Transport;
import com.google.security.cryptauth.lib.securegcm.ukey2.D2DHandshakeContext.Role;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Processor dedicated to handling forward-secure trust session resumption.
 * Listens to secure channel establishment and triggers resumption only on trusted associations.
 */
public class TrustResumptionProcessor {
    private static final String TAG = "CDM_TrustResumptionProcessor";
    public static final String SERVICE_NAME = "CDMTrustResumption";

    private final Context mContext;
    private final AssociationStore mAssociationStore;
    private final CompanionTransportManager mTransportManager;
    private final TrustKeyStore mTrustKeyStore;
    private final CompanionAppBinder mCompanionAppBinder;
    private final ActionRequestProcessor mActionRequestProcessor;
    private final Object mLock = new Object();

    private static final class ResumptionState {
        boolean mRemoteSuccess;
        byte[] mNewSessionUnique;
    }

    @GuardedBy("mLock")
    private final SparseArray<ResumptionState> mResumptionStates = new SparseArray<>();

    public TrustResumptionProcessor(@NonNull Context context,
            @NonNull AssociationStore associationStore,
            @NonNull CompanionTransportManager transportManager,
            @NonNull TrustKeyStore trustKeyStore,
            @NonNull CompanionAppBinder companionAppBinder,
            @NonNull ActionRequestProcessor actionRequestProcessor) {
        mContext = context;
        mAssociationStore = associationStore;
        mTransportManager = transportManager;
        mTrustKeyStore = trustKeyStore;
        mCompanionAppBinder = companionAppBinder;
        mActionRequestProcessor = actionRequestProcessor;

        mTransportManager.addListener(MESSAGE_REQUEST_TRUST_RESUMPTION,
                mOnMessageReceivedListener);
        mTransportManager.addOnTransportConnectedListener(this::handleTransportConnected);
    }

    private void handleTransportConnected(int associationId) {
        synchronized (mLock) {
            AssociationInfo association = mAssociationStore.getAssociationById(associationId);
            if (association == null) {
                return;
            }
            byte[] oldSessionUnique = mTrustKeyStore.getSessionUnique(
                    association.getUserId(), associationId);
            if (!association.isTrusted() && oldSessionUnique == null) {
                return;
            }

            requestTransportActivation(associationId);
            initiateResumption(associationId);
        }
    }

    private void initiateResumption(int associationId) {
        Transport transport = mTransportManager.getTransport(associationId);
        if (transport == null) {
            return;
        }

        String role = transport.getSessionRole();
        if (role == null) {
            return;
        }

        boolean isClient = Role.INITIATOR.name().equalsIgnoreCase(role);
        byte[] token = isClient
                ? constructClientMessage(associationId)
                : constructServerMessage(associationId);
        if (token == null) {
            return;
        }

        transport.sendMessage(MESSAGE_REQUEST_TRUST_RESUMPTION, token)
                .whenComplete((res, err) -> {
                    if (err != null) {
                        Slog.e(TAG, "Failed sending trust resumption message for association id=["
                                + associationId + "]", err);
                        handleResumptionFailure(associationId);
                    } else {
                        Slog.d(TAG, "Trust resumption message sent successfully and received ACK on"
                                + " role=[" + role + "], associationId=[" + associationId + "]");
                        boolean resumptionCompleted;
                        synchronized (mLock) {
                            ResumptionState state = mResumptionStates.get(associationId);
                            if (state == null) {
                                state = new ResumptionState();
                                mResumptionStates.put(associationId, state);
                            }
                            state.mRemoteSuccess = true;
                            resumptionCompleted = checkAndCompleteTrustResumptionLocked(
                                    associationId);
                        }
                        if (resumptionCompleted) {
                            handleResumptionSuccess(associationId);
                        }
                    }
                });
    }

    private final IOnMessageReceivedListener mOnMessageReceivedListener =
            new IOnMessageReceivedListener.Stub() {
                @Override
                public void onMessageReceived(int associationId, byte[] data) {
                    handleResumptionMessage(associationId, data);
                }
            };

    private void handleResumptionMessage(int associationId, byte[] data) {
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        Transport transport = mTransportManager.getTransport(associationId);
        byte[] oldSessionUnique = association == null ? null
                : mTrustKeyStore.getSessionUnique(association.getUserId(), associationId);
        if (association == null || transport == null
                || (!association.isTrusted() && oldSessionUnique == null)) {
            Slog.e(TAG, "Cannot resume trust on associationId=[" + associationId
                    + "]: association=" + association.getId() + ", isTrusted="
                    + (association != null && association.isTrusted())
                    + ", transport=" + transport
                    + ", hasOldSessionUnique=" + (oldSessionUnique != null));
            handleResumptionFailure(associationId);
            return;
        }

        String role = transport.getSessionRole();
        if (role == null || data == null) {
            Slog.e(TAG, "Cannot resume trust on associationId=[" + associationId
                    + "]: role=" + role + ", hasData=" + (data != null));
            handleResumptionFailure(associationId);
            return;
        }

        boolean isClient = Role.INITIATOR.name().equalsIgnoreCase(role);
        byte[] expectedToken = isClient
                ? constructServerMessage(associationId)
                : constructClientMessage(associationId);
        if (expectedToken == null || !MessageDigest.isEqual(data, expectedToken)) {
            Slog.e(TAG, "Resumption MAC mismatch for association id=[" + associationId + "]");
            handleResumptionFailure(associationId);
            throw new SecurityException("Resumption MAC mismatch.");
        }

        Slog.d(TAG, "Trust resumption message received and verified successfully on role=["
                + role + "], associationId=[" + associationId + "]");
        byte[] newSessionUnique = transport.getSessionKey();
        boolean resumptionCompleted = false;
        if (newSessionUnique != null) {
            synchronized (mLock) {
                ResumptionState state = mResumptionStates.get(associationId);
                if (state == null) {
                    state = new ResumptionState();
                    mResumptionStates.put(associationId, state);
                }
                state.mNewSessionUnique = newSessionUnique;
                resumptionCompleted = checkAndCompleteTrustResumptionLocked(associationId);
            }
        }
        if (resumptionCompleted) {
            handleResumptionSuccess(associationId);
        }
    }

    private void requestTransportActivation(int associationId) {
        Slog.i(TAG, "Requesting transport activation for trust resumption on association id=["
                + associationId + "]");
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_ACTIVATE).build();
        mActionRequestProcessor.requestAction(
                request, SERVICE_NAME, new int[] { associationId });
    }

    private void requestTransportDeactivation(int associationId) {
        Slog.i(TAG, "Requesting transport deactivation after trust resumption on association id=["
                + associationId + "]");
        final ActionRequest request = new ActionRequest.Builder(
                ActionRequest.REQUEST_TRANSPORT, ActionRequest.OP_DEACTIVATE).build();
        mActionRequestProcessor.requestAction(
                request, SERVICE_NAME, new int[] { associationId });
    }

    private void handleResumptionSuccess(int associationId) {
        Slog.i(TAG, "Trust resumption succeeded on association id=[" + associationId + "]");
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association != null) {
            AssociationInfo updatedAssociation = mAssociationStore.updateAssociation(associationId,
                    a -> new AssociationInfo.Builder(a).setTrusted(true).build());
            mCompanionAppBinder.bindCompanionAppIfNeeded(updatedAssociation.getUserId(),
                    updatedAssociation.getPackageName(), updatedAssociation.isSelfManaged(), null);
            CompanionServiceConnector connector =
                    mCompanionAppBinder.getPrimaryServiceConnector(updatedAssociation.getUserId(),
                            updatedAssociation.getPackageName());
            if (connector != null) {
                connector.postOnDeviceTrusted(updatedAssociation);
            }
        }
        requestTransportDeactivation(associationId);
    }

    private void handleResumptionFailure(int associationId) {
        Slog.w(TAG, "Trust resumption failed on association id=[" + associationId + "]");
        synchronized (mLock) {
            mResumptionStates.remove(associationId);
        }
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        if (association != null) {
            AssociationInfo updatedAssociation = mAssociationStore.updateAssociation(associationId,
                    a -> new AssociationInfo.Builder(a).setTrusted(false).build());
            mCompanionAppBinder.bindCompanionAppIfNeeded(updatedAssociation.getUserId(),
                    updatedAssociation.getPackageName(), updatedAssociation.isSelfManaged(), null);
            CompanionServiceConnector connector =
                    mCompanionAppBinder.getPrimaryServiceConnector(updatedAssociation.getUserId(),
                            updatedAssociation.getPackageName());
            if (connector != null) {
                connector.postOnDeviceTrustFailure(updatedAssociation, ERROR_TRUST_RESUMPTION_FAILED);
            }
        }
        requestTransportDeactivation(associationId);
    }

    /**
     * Checks if both required verification steps for forward-secure session resumption are met:
     * 1. A SUCCESS acknowledgement response is received from the remote device.
     * 2. The incoming resumption MAC token matches the locally computed expectation.
     *
     * <p>When both conditions are satisfied, stores the verified session unique key into
     * {@link TrustKeyStore} and cleans up temporary resumption state.
     */
    @GuardedBy("mLock")
    private boolean checkAndCompleteTrustResumptionLocked(int associationId) {
        ResumptionState state = mResumptionStates.get(associationId);
        if (state == null) {
            Slog.d(TAG, "checkAndCompleteTrustResumptionLocked: no state for id=["
                    + associationId + "]");
            return false;
        }

        Slog.d(TAG, "checkAndCompleteTrustResumptionLocked: id=[" + associationId
                + "], remoteSuccess=" + state.mRemoteSuccess
                + ", hasSessionKey=" + (state.mNewSessionUnique != null));

        if (state.mRemoteSuccess && state.mNewSessionUnique != null) {
            AssociationInfo association = mAssociationStore.getAssociationById(associationId);
            if (association != null) {
                Slog.i(TAG, "Both remote SUCCESS and local MAC verification met for association"
                        + " id=[" + associationId + "]. Completing trust resumption.");
                // Store the new session unique key for future forward-secure resumptions
                mTrustKeyStore.storeSessionUnique(association.getUserId(),
                        associationId, state.mNewSessionUnique);
            } else {
                Slog.e(TAG, "Association id=[" + associationId
                        + "] missing during trust resumption completion.");
            }
            mResumptionStates.remove(associationId);
            return association != null;
        }
        return false;
    }

    @Nullable
    private byte[] constructServerMessage(int associationId) {
        return constructResumptionToken(associationId, Role.RESPONDER.name());
    }

    @Nullable
    private byte[] constructClientMessage(int associationId) {
        return constructResumptionToken(associationId, Role.INITIATOR.name());
    }

    @Nullable
    private byte[] constructResumptionToken(int associationId, @NonNull String defaultRole) {
        AssociationInfo association = mAssociationStore.getAssociationById(associationId);
        Transport transport = mTransportManager.getTransport(associationId);
        if (association == null || transport == null) {
            return null;
        }

        String role = transport.getSessionRole();
        byte[] oldSessionUnique = mTrustKeyStore.getSessionUnique(
                association.getUserId(), associationId);
        byte[] newSessionUnique = transport.getSessionKey();
        if (role == null || oldSessionUnique == null || newSessionUnique == null) {
            return null;
        }

        String info = "PARTICIPANT".equals(role) ? "PARTICIPANT" : defaultRole;

        try {
            byte[] prk = hkdfExtract("resume".getBytes(StandardCharsets.UTF_8),
                    concatByteArrays(oldSessionUnique, newSessionUnique));
            return hkdfExpand(prk, info.getBytes(StandardCharsets.US_ASCII), 32);
        } catch (Exception e) {
            Slog.e(TAG, "Failed computing resumption token.", e);
            return null;
        }
    }
}
