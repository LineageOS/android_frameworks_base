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

package com.android.server.recoverysystem;

import static android.os.RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_NONE;
import static android.os.RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED;
import static android.security.Flags.FLAG_IMPROVE_ROR_DEBUGABILITY;

import static org.mockito.Mockito.when;

import static java.io.FileDescriptor.err;
import static java.io.FileDescriptor.in;
import static java.io.FileDescriptor.out;

import android.annotation.Nullable;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.RecoverySystem.ResumeOnRebootRebootErrorCode;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import com.google.common.collect.ImmutableList;
import com.google.common.truth.Expect;
import com.google.errorprone.annotations.FormatMethod;
import com.google.errorprone.annotations.FormatString;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.FileInputStream;

/**
 * Test class for {@link RecoverySystemShellCommand}.
 *
 * atest FrameworksServicesTests:com.android.server.recoverysystem.RecoverySystemShellCommandTest
 */
public final class RecoverySystemShellCommandTest {

    private static final boolean DEFAULT_SLOT_SWITCH = false;
    private static final int SHELL_SUCCESS = 0;

    private static final @ResumeOnRebootRebootErrorCode int ROR_ERROR_CODE =
            RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED;
    private static final String PKG = "road.crosser.chicken";
    private static final String REASON = "To get to the other side.";

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final SetFlagsRule setFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    private RecoverySystemShellCommand mCommand;

    private @Mock RecoverySystemService mMockService;

    private final Binder mBinder = new Binder();
    private final ShellCallback mShellCallback = new ShellCallback();
    private final ResultReceiver mResultReceiver = new ResultReceiver(
            new Handler(Looper.getMainLooper()));

    @Before
    public void setFixtures() throws Exception {
        mCommand = new RecoverySystemShellCommand(mMockService);
    }

    @Test
    @DisableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testClearLskf_failure_flagDisabled() throws Exception {
        mockClearLsk(PKG, false);

        ShellCommand cmd = runShellCommand("clear-lskf", PKG);

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "Clear LSKF for packageName: %s, status: failure", PKG);
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testClearLskf_failure_flagEnabled() throws Exception {
        mockClearLsk(PKG, false);

        ShellCommand cmd = runShellCommand("clear-lskf", PKG);

        expectStatus(cmd, 1);
        expectOut(cmd, "Clear LSKF for packageName: %s, status: failure", PKG);

    }

    @Test
    @DisableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testIsLskfCaptured_flagDisabled() throws Exception {
        mockIsLskCaptured(PKG, false);

        ShellCommand cmd = runShellCommand("is-lskf-captured", PKG);

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "%s LSKF capture status: false", PKG);
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testIsLskfCaptured_flagEnabled() throws Exception {
        mockIsLskCaptured(PKG, false);

        ShellCommand cmd = runShellCommand("is-lskf-captured", PKG);

        expectStatus(cmd, 1);
        expectOut(cmd, "%s LSKF capture status: false", PKG);
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_withSlotSwitch_true() throws Exception {
        mockRebootWithLskf(PKG, REASON, true, RESUME_ON_REBOOT_REBOOT_ERROR_NONE);

        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON, "true");

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "road.crosser.chicken Reboot and apply status: success");
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_withSlotSwitch_false() throws Exception {
        mockRebootWithLskf(PKG, REASON, false, RESUME_ON_REBOOT_REBOOT_ERROR_NONE);

        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON, "false");

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "road.crosser.chicken Reboot and apply status: success");
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_withSlotSwitch_invalid() throws Exception {
        mockRebootWithLskf(PKG, REASON, true, RESUME_ON_REBOOT_REBOOT_ERROR_NONE);

        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON, "absolutely!");

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "road.crosser.chicken Reboot and apply status: success");
    }

    @Test
    @DisableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_withSlotSwitch_flag_disabled() throws Exception {
        mockRebootWithLskf(PKG, REASON, DEFAULT_SLOT_SWITCH, RESUME_ON_REBOOT_REBOOT_ERROR_NONE);

        // NOTE: last argument is ignored as slot-switch is always false without the flag
        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON, "Or not");

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "%s Reboot and apply status: success", PKG);
    }

    @Test
    @EnableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_failure() throws Exception {
        mockRebootWithLskf(PKG, REASON, DEFAULT_SLOT_SWITCH, ROR_ERROR_CODE);

        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON);

        expectStatus(cmd, ROR_ERROR_CODE);
        expectOut(cmd, "%s Reboot and apply status: failure\nError code: %d", PKG, ROR_ERROR_CODE);
    }

    @Test
    @DisableFlags(FLAG_IMPROVE_ROR_DEBUGABILITY)
    public void testRebootAndApply_failure_flagDisabled() throws Exception {
        mockRebootWithLskf(PKG, REASON, DEFAULT_SLOT_SWITCH, ROR_ERROR_CODE);

        ShellCommand cmd = runShellCommand("reboot-and-apply", PKG, REASON);

        expectStatus(cmd, SHELL_SUCCESS);
        expectOut(cmd, "%s Reboot and apply status: failure", PKG);
    }

    private void mockClearLsk(String pkg, boolean value) {
        when(mMockService.clearLskf(pkg)).thenReturn(value);
    }

    private void mockIsLskCaptured(String pkg, boolean value) {
        when(mMockService.isLskfCaptured(pkg)).thenReturn(value);
    }

    private void mockRebootWithLskf(String pkg, String reason, boolean slotSwitch,
            @ResumeOnRebootRebootErrorCode int result) {
        when(mMockService.rebootWithLskf(pkg, reason, slotSwitch)).thenReturn(result);
    }

    private ShellCommand runShellCommand(String... cmd) throws Exception {
        ParcelFileDescriptor[] outPipe = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor[] errPipe = ParcelFileDescriptor.createPipe();
        try {
            int result = mCommand.exec(mBinder, in, outPipe[1].getFileDescriptor(),
                    errPipe[1].getFileDescriptor(),
                    cmd, mShellCallback, mResultReceiver);

            outPipe[1].close();
            outPipe[1] = null;
            errPipe[1].close();
            errPipe[1] = null;

            String outString;
            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(outPipe[0])) {
                outPipe[0] = null;
                byte[] bytes = new byte[1024];
                int len = is.read(bytes);
                outString = new String(bytes, 0, Math.max(0, len)).trim();
            }

            String errString;
            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(errPipe[0])) {
                errPipe[0] = null;
                byte[] bytes = new byte[1024];
                int len = is.read(bytes);
                errString = new String(bytes, 0, Math.max(0, len)).trim();
            }

            return new ShellCommand(ImmutableList.copyOf(cmd), result, outString, errString);
        } finally {
            if (outPipe[0] != null) outPipe[0].close();
            if (outPipe[1] != null) outPipe[1].close();
            if (errPipe[0] != null) errPipe[0].close();
            if (errPipe[1] != null) errPipe[1].close();
        }
    }

    private void expectStatus(ShellCommand command, int expected) {
        expect.withMessage("status of %s", command).that(command.status()).isEqualTo(expected);
    }

    @FormatMethod
    private void expectOut(ShellCommand command, @FormatString String expectedFmt,
            @Nullable Object... expectedArgs) {
        String expected = String.format(expectedFmt, expectedArgs);
        expect.withMessage("out of %s", command).that(command.out()).isEqualTo(expected);
    }

    private record ShellCommand(ImmutableList<String> cmd, int status, String out, String err) {
        @Override
        public String toString() {
            return "ShellCommand[cmd=" + cmd + ", status=" + status + ", out='" + out + "', err='"
                    + err + "']";
        }
    }
}
