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

package com.android.server.security.authenticationpolicy;

import static com.google.common.truth.Truth.assertThat;

import android.os.PersistableBundle;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;

/**
 * Tests for {@link AuthenticationPolicySettingsStore}.
 */
@RunWith(AndroidJUnit4.class)
public class AuthenticationPolicySettingsStoreTest {
    private static final int USER_ID = 10;

    @Rule
    public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    private AuthenticationPolicySettingsStore mStore;
    private File mTestDir;

    @Before
    public void setUp() throws Exception {
        mTestDir = mTemporaryFolder.newFolder();
        // Use direct executor (Runnable::run) for synchronous execution in tests
        mStore = new AuthenticationPolicySettingsStore(mTestDir, Runnable::run);
    }

    @Test
    public void testReadData_defaultEmpty() {
        PersistableBundle bundle = mStore.readData(USER_ID);
        assertThat(bundle.isEmpty()).isTrue();
    }

    @Test
    public void testWriteAndReadData() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt("test_key", 42);
        mStore.writeData(USER_ID, bundle);

        // Read from cache
        PersistableBundle readBundle = mStore.readData(USER_ID);
        assertThat(readBundle.getInt("test_key")).isEqualTo(42);

        // Verify it was written to disk by creating a new store instance pointing to same dir
        // Since we used direct executor, it should be written already.
        AuthenticationPolicySettingsStore newStore =
                new AuthenticationPolicySettingsStore(mTestDir, Runnable::run);
        PersistableBundle readBundleFromDisk = newStore.readData(USER_ID);
        assertThat(readBundleFromDisk.getInt("test_key")).isEqualTo(42);
    }

    @Test
    public void testBackupAndRestore() {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt("test_key", 100);
        mStore.writeData(USER_ID, bundle);

        byte[] payload = mStore.getBackupPayload(USER_ID);
        assertThat(payload).isNotEmpty();

        // Restore to a different user
        int newUser = 11;
        mStore.restoreFromPayload(newUser, payload);

        PersistableBundle restoredBundle = mStore.readData(newUser);
        assertThat(restoredBundle.getInt("test_key")).isEqualTo(100);
    }
}
