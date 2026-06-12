/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.security.trusttoken;

import java.util.Arrays;

/**
 * Represents a key pair used for TrustToken operations.
 *
 * <p>The private key is wrapped. Do not use it directly. Use {@link TrustTokenMasterKey} to
 * interact with it instead.
 */
class TrustTokenKey {
    private final byte[] mPublicKey;
    private final byte[] mWrappingKey;
    private final byte[] mPrivateKey;

    TrustTokenKey(byte[] publicKey, byte[] wrappingKey, byte[] privateKey) {
        mPublicKey = publicKey;
        mWrappingKey = wrappingKey;
        mPrivateKey = privateKey;
    }

    byte[] getPublicKey() {
        return mPublicKey;
    }

    byte[] getWrappingKey() {
        return mWrappingKey;
    }

    byte[] getPrivateKey() {
        return mPrivateKey;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TrustTokenKey)) return false;
        TrustTokenKey that = (TrustTokenKey) o;
        return Arrays.equals(mPublicKey, that.mPublicKey)
                && Arrays.equals(mWrappingKey, that.mWrappingKey)
                && Arrays.equals(mPrivateKey, that.mPrivateKey);
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(mPublicKey);
        result = 31 * result + Arrays.hashCode(mWrappingKey);
        result = 31 * result + Arrays.hashCode(mPrivateKey);
        return result;
    }

    @Override
    public String toString() {
        return "TrustTokenKey[" + "publicKey=" + Arrays.toString(mPublicKey) + "]";
    }
}
