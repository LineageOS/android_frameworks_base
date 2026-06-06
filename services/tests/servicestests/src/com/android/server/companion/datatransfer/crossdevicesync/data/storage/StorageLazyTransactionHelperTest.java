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
package com.android.server.companion.datatransfer.crossdevicesync.data.storage;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.companion.datatransfer.crossdevicesync.TestBase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class StorageLazyTransactionHelperTest extends TestBase {
    private static final long DATASTORE_KEEP_OPEN_MS = 5000;
    private StorageLazyTransactionHelper mHelper;

    @Before
    public void setUp() throws Exception {
        mHelper = new StorageLazyTransactionHelper(mFakeStorage, mDelayedExecutor, mFakeClock);
    }

    @Test
    public void testLazyOpen() throws Exception {
        assertThat(mFakeStorage.isOpen()).isFalse();

        mHelper.transact(
                storage -> {
                    assertThat(storage).isEqualTo(mFakeStorage);
                    assertThat(storage.isOpen()).isTrue();
                });

        assertThat(mFakeStorage.isOpen()).isTrue();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(1);
    }

    @Test
    public void testAutoCloseAfterTimeout() throws Exception {
        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();

        mFakeClock.advanceTime(DATASTORE_KEEP_OPEN_MS + 1);

        assertThat(mFakeStorage.isOpen()).isFalse();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(0);
    }

    @Test
    public void testImmediateCloseBeforeTimeout() throws Exception {
        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();

        mHelper.close();

        assertThat(mFakeStorage.isOpen()).isFalse();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(0);
    }

    @Test
    public void testOpenCloseCycles() throws Exception {
        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();

        mFakeClock.advanceTime(DATASTORE_KEEP_OPEN_MS + 1);
        assertThat(mFakeStorage.isOpen()).isFalse();

        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(1);

        mFakeClock.advanceTime(DATASTORE_KEEP_OPEN_MS + 1);
        assertThat(mFakeStorage.isOpen()).isFalse();
    }

    @Test
    public void testDuplicateOpen_timeoutRefreshed() throws Exception {
        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();

        mFakeClock.advanceTime(3000);
        assertThat(mFakeStorage.isOpen()).isTrue();

        mHelper.transact(storage -> {});
        assertThat(mFakeStorage.isOpen()).isTrue();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(1);

        mFakeClock.advanceTime(3000);
        assertThat(mFakeStorage.isOpen()).isTrue();

        mFakeClock.advanceTime(2001);
        assertThat(mFakeStorage.isOpen()).isFalse();
        assertThat(mFakeStorage.getOpenCount()).isEqualTo(0);
    }

    @Test
    public void testDuplicateClose_doNothing() throws Exception {
        mHelper.transact(storage -> {});
        mHelper.close();
        assertThat(mFakeStorage.isOpen()).isFalse();

        mHelper.close();
        assertThat(mFakeStorage.isOpen()).isFalse();
    }
}
