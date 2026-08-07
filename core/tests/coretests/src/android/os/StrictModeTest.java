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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.strictmode.TaskTrampolineViolation;
import android.os.strictmode.Violation;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

@RunWith(AndroidJUnit4.class)
@android.platform.test.annotations.DisabledOnRavenwood(blockedBy = StrictMode.class,
        reason = "Strict mode is not yet cleanly supported")
public class StrictModeTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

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
        assertEquals(0x00080000, StrictMode.BINDER_HINT_PROC_STATE_PERSISTENT);
        assertEquals(0x00100000, StrictMode.BINDER_HINT_PROC_STATE_FOREGROUND);
        assertEquals(0x00180000, StrictMode.BINDER_HINT_PROC_STATE_BACKGROUND);
        assertEquals(0x00200000, StrictMode.BINDER_HINT_PROC_STATE_CACHED);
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

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testTaskTrampolinePolicy_detectAndPermit() {
        StrictMode.VmPolicy detectPolicy = new StrictMode.VmPolicy.Builder()
                .detectTaskTrampoline()
                .build();
        StrictMode.setVmPolicy(detectPolicy);
        assertTrue(StrictMode.vmTaskTrampolineEnabled());

        StrictMode.VmPolicy permitPolicy = new StrictMode.VmPolicy.Builder()
                .permitTaskTrampoline()
                .build();
        StrictMode.setVmPolicy(permitPolicy);
        assertFalse(StrictMode.vmTaskTrampolineEnabled());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testDetectAll_enablesTaskTrampoline() {
        StrictMode.VmPolicy policy = new StrictMode.VmPolicy.Builder()
                .detectAll()
                .build();
        StrictMode.setVmPolicy(policy);
        assertTrue(StrictMode.vmTaskTrampolineEnabled());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testOnTaskTrampolineDetected_notifiesListener() {
        final Violation[] receivedViolation = new Violation[1];
        StrictMode.VmPolicy policy = new StrictMode.VmPolicy.Builder()
                .detectTaskTrampoline()
                .penaltyListener(Runnable::run, violation -> receivedViolation[0] = violation)
                .build();
        StrictMode.setVmPolicy(policy);

        final String errorMessage = "Test task trampoline violation";
        StrictMode.onTaskTrampolineDetected(errorMessage);

        assertTrue(receivedViolation[0] instanceof TaskTrampolineViolation);
        assertEquals(errorMessage, receivedViolation[0].getMessage());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testActivityLaunchCallback_onTaskTrampolineViolation_enabled() {
        final Violation[] receivedViolation = new Violation[1];
        StrictMode.VmPolicy policy = new StrictMode.VmPolicy.Builder()
                .detectTaskTrampoline()
                .penaltyListener(Runnable::run, violation -> receivedViolation[0] = violation)
                .build();
        StrictMode.setVmPolicy(policy);

        final String errorMessage = "Test callback trampoline violation";
        new StrictMode.ActivityLaunchStrictModeCallback()
                .onTaskTrampolineViolation(errorMessage);

        assertTrue(receivedViolation[0] instanceof TaskTrampolineViolation);
        assertEquals(errorMessage, receivedViolation[0].getMessage());
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_STRICT_MODE_TASK_TRAMPOLINE)
    public void testActivityLaunchCallback_onTaskTrampolineViolation_disabled() {
        final Violation[] receivedViolation = new Violation[1];
        StrictMode.VmPolicy policy = new StrictMode.VmPolicy.Builder()
                .penaltyListener(Runnable::run, violation -> receivedViolation[0] = violation)
                .build();
        StrictMode.setVmPolicy(policy);

        new StrictMode.ActivityLaunchStrictModeCallback()
                .onTaskTrampolineViolation("Test disabled callback violation");

        assertNull(receivedViolation[0]);
    }
}
