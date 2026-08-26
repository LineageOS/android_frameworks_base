/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.companion.transport;

import static android.security.attestationverification.AttestationVerificationManager.FLAG_FAILURE_PATCH_LEVEL_DIFF;

import android.annotation.NonNull;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.security.trusttoken.TrustTokenManager;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.securechannel.AttestationVerificationException;
import com.android.server.companion.securechannel.AttestationVerifier;
import com.android.server.companion.securechannel.SecureChannel;

import java.io.IOException;
import java.nio.ByteBuffer;

public class SecureTransport extends Transport implements SecureChannel.Callback {
    private final SecureChannel mSecureChannel;
    private final AssociationStore mAssociationStore;

    private volatile boolean mIsSecureChannelEstablished = false;

    private static @SecureChannel.ProtocolVersion int secureChannelVersion(Context context) {
        if (!android.companion.Flags.forwardCompatibleSecureChannel()) {
            return SecureChannel.V1;
        }
        if (!android.companion.Flags.useTalismanAttestation()) {
            return SecureChannel.V2;
        }
        TrustTokenManager trustTokenManager = context.getSystemService(TrustTokenManager.class);
        if (trustTokenManager != null && trustTokenManager.canVerifyTokens()) {
            return SecureChannel.V3;
        } else {

            return SecureChannel.V2;
        }
    }

    SecureTransport(int associationId, ParcelFileDescriptor fd, Context context, int flags) {
        this(associationId, fd, context, flags, null);
    }

    SecureTransport(int associationId, ParcelFileDescriptor fd, Context context, int flags,
            AssociationStore associationStore) {
        super(associationId, fd, context);
        mAssociationStore = associationStore;
        mSecureChannel =
                new SecureChannel(
                        secureChannelVersion(context), mRemoteIn, mRemoteOut, this, context, flags);
    }

    SecureTransport(int associationId, ParcelFileDescriptor fd, Context context,
            byte[] preSharedKey, AttestationVerifier verifier, int flags) {
        this(associationId, fd, context, preSharedKey, verifier, flags, null);
    }

    SecureTransport(int associationId, ParcelFileDescriptor fd, Context context,
            byte[] preSharedKey, AttestationVerifier verifier, int flags,
            AssociationStore associationStore) {
        super(associationId, fd, context);
        mAssociationStore = associationStore;
        mSecureChannel =
                new SecureChannel(
                        secureChannelVersion(context),
                        mRemoteIn,
                        mRemoteOut,
                        this,
                        preSharedKey,
                        verifier,
                        flags);
    }

    @VisibleForTesting
    SecureTransport(int associationId, ParcelFileDescriptor fd, Context context,
            SecureChannel secureChannel, AssociationStore associationStore) {
        super(associationId, fd, context);
        mAssociationStore = associationStore;
        mSecureChannel = secureChannel;
    }

    @Override
    void start() {
        mSecureChannel.start();
    }

    @Override
    void stop() {
        mSecureChannel.stop();
        mIsSecureChannelEstablished = false;
    }

    @Override
    void close() {
        mSecureChannel.close();
        mIsSecureChannelEstablished = false;

        super.close();
    }

    @Override
    @TransportEvent
    protected int translateError(Throwable error) {
        // IMPORTANT: Be careful with oversharing error to prevent malicious apps from
        // determining the state of the device.
        if (error instanceof AttestationVerificationException) {
            int flags = ((AttestationVerificationException) error).getFlags();
            if ((flags & FLAG_FAILURE_PATCH_LEVEL_DIFF) > 0) {
                return ERROR_UPDATE_REQUIRED;
            }
        }
        return super.translateError(error);
    }

    @Override
    protected void enqueueMessage(int message, int sequence, @NonNull byte[] data)
            throws IOException {
        super.enqueueMessage(message, sequence, data);

        // Check if channel is secured; otherwise start securing
        if (!mIsSecureChannelEstablished) {
            establishSecureConnection();
        }
    }

    @Override
    public boolean isSecure() {
        return mIsSecureChannelEstablished;
    }

    public void establishSecureConnection() {
        if (!mIsSecureChannelEstablished) {
            Slog.d(TAG, "Establishing secure connection.");
            try {
                mSecureChannel.establishSecureConnection();
            } catch (Exception e) {
                Slog.e(TAG, "Failed to initiate secure channel handshake.", e);
                eventCallback(translateError(e));
                close();
            }
        }
    }

    @Override
    public byte[] getSessionKey() {
        return mSecureChannel.getSessionUnique();
    }

    @Override
    public String getSessionRole() {
        return mSecureChannel.getRole();
    }

    /**
     * Return the attestation level of the remote device.
     *
     * @return the attestation level.
     */
    public int getAttestationLevel() {
        return mSecureChannel.getAttestationLevel();
    }

    @Override
    public void onSecureConnection() {
        mIsSecureChannelEstablished = true;
        int attestationLevel = mSecureChannel.getAttestationLevel();
        Slog.d(TAG, "Secure connection established. Attestation level: " + attestationLevel);

        if (mAssociationStore != null
                && attestationLevel != CompanionDeviceManager.ATTESTATION_LEVEL_NOT_SET) {
            mAssociationStore.updateAssociation(mAssociationId,
                    a -> new AssociationInfo.Builder(a)
                            .setAttestationLevel(attestationLevel)
                            .build(),
                    /* writeToDisk= */ false);
        }

        new Thread(() -> {
            while (mIsSecureChannelEstablished) {
                try {
                    byte[] request = mMessageQueue.take();
                    final int message = ByteBuffer.wrap(request).getInt();
                    if (!mSecureChannel.isPskVerified()) {
                        final int minAttestationLevel =
                                CompanionDeviceManager.getMinAttestationLevel(message);
                        if (attestationLevel < minAttestationLevel) {
                            Slog.e(TAG, "Attestation level " + attestationLevel
                                    + " is insufficient for message 0x"
                                    + Integer.toHexString(message)
                                    + ", required " + minAttestationLevel);
                            continue;
                        }
                    }
                    mSecureChannel.sendSecureMessage(request);
                } catch (Exception e) {
                    Slog.e(TAG, "Failed to send secure message.", e);
                    eventCallback(translateError(e));
                    close();
                }
            }
        }).start();
        eventCallback(SUCCESSFUL_CONNECTION);
    }

    @Override
    public void onSecureMessageReceived(byte[] data) {
        final ByteBuffer payload = ByteBuffer.wrap(data);
        final int message = payload.getInt();
        final int sequence = payload.getInt();
        final int length = payload.getInt();
        final byte[] content = new byte[length];
        payload.get(content);

        final int minAttestationLevel = CompanionDeviceManager.getMinAttestationLevel(message);
        if (!mSecureChannel.isPskVerified() && getAttestationLevel() < minAttestationLevel) {
            Slog.e(TAG, "Attestation level " + getAttestationLevel()
                    + " is insufficient for message 0x" + Integer.toHexString(message)
                    + ", required " + minAttestationLevel);
            return;
        }

        try {
            handleMessage(message, sequence, content);
        } catch (IOException error) {
            // IOException won't be thrown here because a separate thread is handling
            // the write operations inside onSecureConnection().
            eventCallback(translateError(error));
        }
    }

    @Override
    public void onError(Throwable error) {
        Slog.e(TAG, "Secure transport encountered an error.", error);
        eventCallback(translateError(error));

        // If the channel was stopped as a result of the error, then detach itself.
        if (mSecureChannel.isStopped()) {
            close();
        }
    }

    @Override
    public String toString() {
        return "SecureTransport{"
                + "mAssociationId=" + mAssociationId
                + ", mSecureChannel=" + mSecureChannel
                + '}';
    }
}
