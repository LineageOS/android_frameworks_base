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
import android.os.UserHandle;
import android.security.KeyChainManager;

import java.util.Objects;

/**
 * Encapsulates the identity and scope of a key pair in the KeyChain.
 */
@Hide
public final class KeyPairAlias {
    @NonNull public final String alias;
    public final int userId;
    public final @KeyChainManager.KeyPairScope int scope;

    public KeyPairAlias(
            @NonNull String alias, int userId, @KeyChainManager.KeyPairScope int scope) {
        this.alias = Objects.requireNonNull(alias);
        this.userId = scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE ? UserHandle.USER_ALL : userId;
        this.scope = scope;
    }

    /**
     * Creates a KeyPairAlias for a device-scoped key.
     */
    @NonNull
    public static KeyPairAlias device(@NonNull String alias) {
        return new KeyPairAlias(
                alias, UserHandle.USER_ALL, KeyChainManager.KEYPAIR_SCOPE_DEVICE);
    }

    /**
     * Creates a KeyPairAlias for a user-scoped key.
     */
    @NonNull
    public static KeyPairAlias user(@NonNull String alias, int userId) {
        return new KeyPairAlias(alias, userId, KeyChainManager.KEYPAIR_SCOPE_USER);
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
