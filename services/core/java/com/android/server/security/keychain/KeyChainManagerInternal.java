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

package com.android.server.security.keychain;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.ServiceSpecificException;
import android.security.GrantedKeyInfo;
import android.security.KeyChainManager;
import android.security.keymaster.KeymasterCertificateChain;
import android.security.keystore.KeyGenParameterSpec;

import java.util.List;

/**
 * Provides APIs for the DevicePolicyManagerService. Only for use within the system server.
 */
@Hide
public abstract class KeyChainManagerInternal {

    /**
     * Installs a key pair and certificate chain into KeyChain for the specified scope.
     *
     * @param pkcs8PrivateKey PKCS#8 encoded private key bytes.
     * @param certificate DER-encoded user/leaf certificate bytes.
     * @param certificateChain Array of DER-encoded intermediate/CA certificates bytes, if any.
     * @param keyPairAlias The identity and scope for the new entry.
     * @param installerPackage The package name of the installer.
     * @param installerUserId The user ID of the installer.
     * @return true on success, false otherwise.
     */
    public abstract boolean installKeyPair(
            @NonNull byte[] pkcs8PrivateKey,
            @NonNull byte[] certificate,
            @Nullable byte[][] certificateChain,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId);

    /**
     * Generates a key pair within KeyChain for the specified scope.
     *
     * @param algorithm The key algorithm (e.g., "RSA", "EC").
     * @param keySpec Parameters for key generation.
     * @param keyPairAlias The identity and scope for the key pair.
     * @param installerPackage The package name of the installer.
     * @param installerUserId The user ID of the installer.
     * @return The {@link KeymasterCertificateChain} for the generated key pair, or {@code null}
     *         if generation failed.
     */
    public abstract KeymasterCertificateChain generateKeyPair(
            @NonNull String algorithm,
            @NonNull KeyGenParameterSpec keySpec,
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            int installerUserId)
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
            @Nullable byte[] clientCertificateChain,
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

    /**
     * Returns the UIDs that have been granted access to the key pair for the specified scope.
     *
     * @param keyPairAlias The identity and scope of the key pair.
     * @return An array of UIDs that have access to the key pair.
     */
    public abstract int[] getGranteeUids(@NonNull KeyPairAlias keyPairAlias);

    /**
     * Removes a key pair and certificate chain from KeyChain for the specified scope.
     *
     * @param keyPairAlias The identity and scope of the key pair to remove.
     * @return true on success, false otherwise.
     */
    public abstract boolean removeKeyPair(@NonNull KeyPairAlias keyPairAlias);

    /**
     * Checks if a key pair exists for the specified scope.
     *
     * @param keyPairAlias The identity and scope of the key pair.
     * @return true if the key pair exists, false otherwise.
     */
    public abstract boolean hasKeyPair(@NonNull KeyPairAlias keyPairAlias);

    /**
     * Sets whether a key pair is user-selectable for the specified scope.
     *
     * @param keyPairAlias The identity and scope of the key pair.
     * @param isUserSelectable {@code true} to make selectable, {@code false} otherwise.
     * @return {@code true} on success, {@code false} otherwise.
     */
    public abstract boolean setKeyPairUserSelectable(
            @NonNull KeyPairAlias keyPairAlias,
            boolean isUserSelectable);

    /**
     * Returns the WiFi key grant string for the specified key alias and scope.
     * Only for use within the system server.
     */
    public abstract String getWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias);

    /**
     * Returns whether the WiFi key grant exists for the specified key alias and scope.
     * Only for use within the system server.
     */
    public abstract boolean hasWifiKeyGrant(@NonNull KeyPairAlias keyPairAlias);

    /**
     * Retrieves the list of key pairs (alias and leaf certificate) granted to the specified UID
     * within the given scope.
     *
     * @param uid The UID of the grantee.
     * @param scope The scope of the key pair: {@link KeyChainManager#KEYPAIR_SCOPE_USER} or
     *              {@link KeyChainManager#KEYPAIR_SCOPE_DEVICE}.
     * @return A list of granted key pair entries.
     */
    public abstract List<GrantedKeyInfo> getGrantedKeyPairs(
            int uid, @KeyChainManager.KeyPairScope int scope);
}
