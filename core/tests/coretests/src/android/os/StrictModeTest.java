/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

@RunWith(AndroidJUnit4.class)
@android.platform.test.annotations.DisabledOnRavenwood(blockedBy = StrictMode.class,
        reason = "Strict mode is not yet cleanly supported")
public class StrictModeTest {
    private File mFile;

    @Before
    public void setUp() throws Exception {
        mFile = File.createTempFile("StrictModeTest", "tmp");
    }

    @Test
    public void testAllowThreadDiskReadsMask() throws Exception {
        final int mask = StrictMode.allowThreadDiskReadsMask();
        try {
            mFile.exists();
        } finally {
            StrictMode.setThreadPolicyMask(mask);
        }
    }

    @Test
    public void testAllowThreadDiskWritesMask() throws Exception {
        final int mask = StrictMode.allowThreadDiskReadsMask();
        try {
            mFile.delete();
        } finally {
            StrictMode.setThreadPolicyMask(mask);
        }
    }

    @Test
    public void testThreadMask() throws Exception {
        StrictMode.setThreadPolicyMask(0);
        assertEquals(0, StrictMode.getThreadPolicyMask());
    }

    @Test
    public void testBinderHints() {
        assertEquals(0x00780000, StrictMode.BINDER_HINT_ALL_MASK);
        assertEquals(0x00380000, StrictMode.BINDER_HINT_PROC_STATE_MASK);
        assertEquals(0x00080000, StrictMode.BINDER_HINT_PROC_STATE_CACHED);
        assertEquals(0x00100000, StrictMode.BINDER_HINT_PROC_STATE_BACKGROUND);
        assertEquals(0x00180000, StrictMode.BINDER_HINT_PROC_STATE_FOREGROUND);
        assertEquals(0x00200000, StrictMode.BINDER_HINT_PROC_STATE_PERSISTENT);
    }

    @Test
    public void testCredentialProtectedWhileLockedMask() {
        // First set it disabled
        assertFalse(StrictMode.getAndDisableCredentialProtectedWhileLocked());
        // Then set it enabled
        StrictMode.enableCredentialProtectedWhileLocked();
        // Then disable it and expect it to be disabled
        assertTrue(StrictMode.getAndDisableCredentialProtectedWhileLocked());
        assertFalse(StrictMode.getAndDisableCredentialProtectedWhileLocked());
    }
}
