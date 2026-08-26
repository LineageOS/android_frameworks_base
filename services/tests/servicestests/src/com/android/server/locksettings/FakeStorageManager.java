/*
 * Copyright (C) 2017 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.locksettings;

import static com.google.common.truth.Truth.assertThat;

import android.util.ArrayMap;
import android.util.ArraySet;

import java.util.Arrays;

public class FakeStorageManager {

    private final ArrayMap<Integer, byte[]> mUserSecrets = new ArrayMap<>();
    private final ArraySet<Integer> mUnlockedCeStorageUsers = new ArraySet<>();

    public void setCeStorageProtection(int userId, byte[] secret) {
        assertThat(mUserSecrets).doesNotContainKey(userId);
        mUserSecrets.put(userId, Arrays.copyOf(secret, secret.length));
    }

    public byte[] getUserUnlockToken(int userId) {
        byte[] secret = mUserSecrets.get(userId);
        assertThat(secret).isNotNull();
        return secret;
    }

    /**
     * Asserts that the given secret matches that passed in by {@link #setCeStorageProtection(int,
     * byte[])} for the given user. If successful, {@link #isCeStorageUnlocked(int)} will be true
     * for the user.
     */
    public void unlockCeStorage(int userId, byte[] secret) {
        assertThat(mUserSecrets.get(userId)).isEqualTo(secret);
        mUnlockedCeStorageUsers.add(userId);
    }

    /** Treats CE storage for all users as locked until they are unlocked again. */
    public void resetCeStorageUnlocked() {
        mUnlockedCeStorageUsers.clear();
    }

    /** Returns true if {@link #unlockCeStorage(int, byte[])} has been called for the given user. */
    public boolean isCeStorageUnlocked(int userId) {
        return mUnlockedCeStorageUsers.contains(userId);
    }
}
