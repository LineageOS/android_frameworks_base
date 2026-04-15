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

package com.android.server.security;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.ServiceSpecificException;
import android.security.KeyChainManager;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;

import java.util.Objects;

/**
 * @hide Provides APIs for the DevicePolicyManagerService. Only for use within the system server.
 */
public abstract class KeyChainManagerInternal {

    /**
     * Encapsulates the identity and scope of a key pair in the KeyChain.
     *
     * @hide
     */
    public static final class KeyPairAlias {
        @NonNull public final String alias;
        public final int userId;
        public final @KeyChainManager.KeyPairScope int scope;

        public KeyPairAlias(
                @NonNull String alias, int userId, @KeyChainManager.KeyPairScope int scope) {
            this.alias = Objects.requireNonNull(alias);
            this.userId = userId;
            this.scope = scope;
        }

        @Override
        public String toString() {
            return "KeyPairAlias{ alias='"
                    + alias
                    + "', userId="
                    + userId
                    + ", scope="
                    + scope
                    + '}';
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            KeyPairAlias that = (KeyPairAlias) o;
            return userId == that.userId && scope == that.scope && alias.equals(that.alias);
        }

        @Override
        public int hashCode() {
            return Objects.hash(alias, userId, scope);
        }
    }

    /**
     * Installs a key pair and certificate chain into KeyChain for the specified scope.
     *
     * @param pkcs8PrivateKey PKCS#8 encoded private key bytes.
     * @param certificate DER-encoded user/leaf certificate bytes.
     * @param certificateChain Array of DER-encoded intermediate/CA certificates bytes, if any.
     * @param keyPairAlias The identity and scope for the new entry.
     * @return true on success, false otherwise.
     */
    public abstract boolean installKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull KeyPairAlias keyPairAlias);

    /**
     * Generates a key pair within KeyChain for the specified scope.
     *
     * @param algorithm The key algorithm (e.g., "RSA", "EC").
     * @param keySpec Parameters for key generation.
     * @param keyPairAlias The identity and scope for the key pair.
     * @return The {@link KeymasterCertificateChain} for the generated key pair, or {@code null}
     *         if generation failed.
     */
    public abstract KeymasterCertificateChain generateKeyPair(
            @NonNull String algorithm,
            @NonNull KeyGenParameterSpec keySpec,
            @NonNull KeyPairAlias keyPairAlias)
            throws ServiceSpecificException;

    /**
     * Sets the certificate chain for an existing key pair for the specified scope.
     *
     * @param clientCertificate DER-encoded user/leaf certificate bytes.
     * @param clientCertificateChain Array of DER-encoded intermediate/CA certificates bytes.
     * @param keyPairAlias The identity and scope of the key pair to update.
     * @return true on success, false otherwise.
     */
    public abstract boolean setKeyPairCertificate(
            @NonNull byte[] clientCertificate,
            @NonNull byte[] clientCertificateChain,
            @NonNull KeyPairAlias keyPairAlias);

    /**
     * Set a grant for the specified UID for an existing key pair for the specified scope.
     *
     * @param uid The UID of the grantee.
     * @param keyPairAlias The identity and scope of the key pair.
     * @param granted {@code true} to grant access, {@code false} to revoke.
     * @return {@code true} on success, {@code false} otherwise.
     */
    public abstract boolean setGrant(
            int uid,
            @NonNull KeyPairAlias keyPairAlias,
            boolean granted);
}
