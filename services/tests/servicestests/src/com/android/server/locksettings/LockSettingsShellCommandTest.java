/*
 * Copyright (C) 2016 The Android Open Source Project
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

import static android.app.admin.DevicePolicyManager.PASSWORD_COMPLEXITY_HIGH;
import static android.app.admin.DevicePolicyManager.PASSWORD_COMPLEXITY_LOW;
import static android.app.admin.DevicePolicyManager.PASSWORD_COMPLEXITY_MEDIUM;
import static android.app.admin.DevicePolicyManager.PASSWORD_QUALITY_ALPHABETIC;
import static android.app.admin.DevicePolicyManager.PASSWORD_QUALITY_COMPLEX;
import static android.app.admin.DevicePolicyManager.PASSWORD_QUALITY_NUMERIC;
import static android.app.admin.DevicePolicyManager.PASSWORD_QUALITY_SOMETHING;
import static android.app.admin.DevicePolicyManager.PASSWORD_QUALITY_UNSPECIFIED;
import static android.security.Flags.FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING;

import static com.android.internal.widget.LockPatternUtils.StrongAuthTracker.STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN;
import static com.android.internal.widget.VerifyCredentialResponse.OK;
import static com.android.internal.widget.VerifyCredentialResponse.credIncorrect;

import static junit.framework.Assert.assertEquals;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import static java.io.FileDescriptor.err;
import static java.io.FileDescriptor.in;
import static java.io.FileDescriptor.out;

import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.admin.PasswordMetrics;
import android.app.admin.PasswordPolicy;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.widget.LockPatternUtils;
import com.android.internal.widget.LockPatternView;
import com.android.internal.widget.LockscreenCredential;

import com.google.common.collect.ImmutableList;
import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileInputStream;
import java.util.List;

/**
 * Test class for {@link LockSettingsShellCommand}.
 *
 * runtest frameworks-services -c com.android.server.locksettings.LockSettingsShellCommandTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public final class LockSettingsShellCommandTest {

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final SetFlagsRule setFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    private LockSettingsShellCommand mCommand;

    private @Mock LockPatternUtils mLockPatternUtils;
    private int mUserId;
    private final Binder mBinder = new Binder();
    private final ShellCallback mShellCallback = new ShellCallback();
    private final ResultReceiver mResultReceiver = new ResultReceiver(
            new Handler(Looper.getMainLooper()));

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        final Context context = InstrumentationRegistry.getTargetContext();
        mUserId = ActivityManager.getCurrentUser();
        mCommand = new LockSettingsShellCommand(mLockPatternUtils, context, 0,
                Process.SHELL_UID);
        when(mLockPatternUtils.hasSecureLockScreen()).thenReturn(true);
    }

    @Test
    public void testWrongPassword() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPassword("1234"), mUserId, null)).thenReturn(
                credIncorrect());
        assertEquals(-1, mCommand.exec(mBinder, in, out, err,
                new String[] { "set-pin", "--old", "1234" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testChangePin() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_NUMERIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPin("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_NUMERIC));
        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pin", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createPin("4321"),
                LockscreenCredential.createPin("1234"),
                mUserId);
    }

    @Test
    public void testChangePin_nonCompliant() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_NUMERIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPin("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_ALPHABETIC));
        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pin", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testChangePin_noLockScreen() throws Exception {
        when(mLockPatternUtils.hasSecureLockScreen()).thenReturn(false);
        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pin", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).hasSecureLockScreen();
        verifyNoMoreInteractions(mLockPatternUtils);
    }

    @Test
    public void testChangePassword() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_ALPHABETIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPassword("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_ALPHABETIC));
        assertEquals(0,  mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-password", "--old", "1234", "abcd" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createPassword("abcd"),
                LockscreenCredential.createPassword("1234"),
                mUserId);
    }

    @Test
    public void testChangePassword_nonCompliant() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_ALPHABETIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPassword("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_COMPLEX));
        assertEquals(-1,  mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-password", "--old", "1234", "weakpassword" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testChangePassword_noLockScreen() throws Exception {
        when(mLockPatternUtils.hasSecureLockScreen()).thenReturn(false);
        assertEquals(-1,  mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-password", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).hasSecureLockScreen();
        verifyNoMoreInteractions(mLockPatternUtils);
    }

    @Test
    public void testChangePattern() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_SOMETHING));
        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pattern", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createPattern(stringToPattern("4321"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId);
    }

    @Test
    public void testChangePattern_nonCompliant() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_NUMERIC));
        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pattern", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testChangePattern_noLockScreen() throws Exception {
        when(mLockPatternUtils.hasSecureLockScreen()).thenReturn(false);
        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pattern", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).hasSecureLockScreen();
        verifyNoMoreInteractions(mLockPatternUtils);
    }

    @Test
    public void testClear() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_UNSPECIFIED));
        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "clear", "--old", "1234" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createNone(),
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId);
    }

    @Test
    public void testClear_nonCompliant() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_SOMETHING));
        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "clear", "--old", "1234" },
                mShellCallback, mResultReceiver));
        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testSetPin_nonCompliantWithComplexity() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_NUMERIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPin("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_UNSPECIFIED));
        when(mLockPatternUtils.getRequestedPasswordComplexity(mUserId))
                .thenReturn(PASSWORD_COMPLEXITY_MEDIUM);

        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pin", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));

        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testSetPin_compliantWithComplexity() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.getKeyguardStoredPasswordQuality(mUserId)).thenReturn(
                PASSWORD_QUALITY_NUMERIC);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPin("1234"), mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_UNSPECIFIED));
        when(mLockPatternUtils.getRequestedPasswordComplexity(mUserId))
                .thenReturn(PASSWORD_COMPLEXITY_MEDIUM);

        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pin", "--old", "1234", "4231" },
                mShellCallback, mResultReceiver));

        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createPin("4231"),
                LockscreenCredential.createPin("1234"),
                mUserId);
    }

    @Test
    public void testSetPattern_nonCompliantWithComplexity() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_UNSPECIFIED));
        when(mLockPatternUtils.getRequestedPasswordComplexity(mUserId))
                .thenReturn(PASSWORD_COMPLEXITY_HIGH);

        assertEquals(-1, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pattern", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));

        verify(mLockPatternUtils, never()).setLockCredential(any(), any(), anyInt());
    }

    @Test
    public void testSetPattern_compliantWithComplexity() throws Exception {
        mockIsSecure(mUserId, true);
        when(mLockPatternUtils.isLockPatternEnabled(mUserId)).thenReturn(true);
        when(mLockPatternUtils.isLockPasswordEnabled(mUserId)).thenReturn(false);
        when(mLockPatternUtils.checkCredential(
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId, null)).thenReturn(OK);
        when(mLockPatternUtils.getRequestedPasswordMetrics(mUserId))
                .thenReturn(metricsForAdminQuality(PASSWORD_QUALITY_UNSPECIFIED));
        when(mLockPatternUtils.getRequestedPasswordComplexity(mUserId))
                .thenReturn(PASSWORD_COMPLEXITY_LOW);

        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "set-pattern", "--old", "1234", "4321" },
                mShellCallback, mResultReceiver));

        verify(mLockPatternUtils).setLockCredential(
                LockscreenCredential.createPattern(stringToPattern("4321"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                LockscreenCredential.createPattern(stringToPattern("1234"),
                        LockPatternUtils.PATTERN_SIZE_DEFAULT),
                mUserId);
    }

    @Test
    public void testRequireStrongAuth_STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN() throws Exception {
        mockIsSecure(mUserId, true);

        assertEquals(0, mCommand.exec(new Binder(), in, out, err,
                new String[] { "require-strong-auth", "STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN"},
                mShellCallback, mResultReceiver));

        verify(mLockPatternUtils).requireStrongAuth(
                STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN,
                UserHandle.USER_ALL);
    }

    @Test
    @EnableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testIsUserSecure_defaultUser_() throws Exception {
        mockIsSecure(mUserId, true);

        ShellCommand cmd = runShellCommand("is-user-secure");

        expectStatus(cmd, 0);
        expectOut(cmd, "true");
        expectNoErr(cmd);
    }

    @Test
    @EnableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testIsUserSecure_defaultUser_notSecure() throws Exception {
        mockIsSecure(mUserId, false);

        ShellCommand cmd = runShellCommand("is-user-secure");

        expectStatus(cmd, 0);
        expectOut(cmd,  "false");
        expectNoErr(cmd);
    }

    @Test
    @EnableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testIsUserSecure_specificUser_secure() throws Exception {
        mockIsSecure(42, true);

        ShellCommand cmd = runShellCommand("is-user-secure", "--user", "42");

        expectStatus(cmd, 0);
        expectOut(cmd, "true");
        expectNoErr(cmd);
    }

    @Test
    @EnableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testIsUserSecure_specificUser_notSecure() throws Exception {
        mockIsSecure(42, false);

        ShellCommand cmd = runShellCommand("is-user-secure", "--user", "42");

        expectStatus(cmd, 0);
        expectOut(cmd, "false");
        expectNoErr(cmd);
    }

    @Test
    @DisableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testIsUserSecure_isUserSecureFlagDisabled() throws Exception {
        ShellCommand cmd = runShellCommand("is-user-secure", "whatever");

        expectStatus(cmd, -1);
        expectNoOut(cmd);
        expectErr(cmd, "Unknown command: is-user-secure");
    }

    @Test
    @DisableFlags(FLAG_LOCK_CE_STORAGE_WHEN_USER_NOT_RUNNING)
    public void testHelp_isUserSecureFlagDisabled() throws Exception {
        ShellCommand cmd = runShellCommand("help");

        expectStatus(cmd, 0);
        expect.withMessage("out of %s", cmd).that(cmd.out()).doesNotContain("is-user-secure");
        expectNoErr(cmd);
    }

    private List<LockPatternView.Cell> stringToPattern(String str) {
        return LockPatternUtils.byteArrayToPattern(str.getBytes(),
                LockPatternUtils.PATTERN_SIZE_DEFAULT);
    }

    private PasswordMetrics metricsForAdminQuality(int quality) {
        PasswordPolicy policy = new PasswordPolicy();
        policy.quality = quality;
        return policy.getMinMetrics();
    }

    private void mockIsSecure(@UserIdInt int userId, boolean secure) {
        when(mLockPatternUtils.isSecure(userId)).thenReturn(secure);
    }

    private ShellCommand runShellCommand(String... cmd) throws Exception {
        ParcelFileDescriptor[] outPipe = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor[] errPipe = ParcelFileDescriptor.createPipe();
        try {
            // NOTE: If the output is too large for the pipe buffer, this will hang. This is fine
            // for now, but if the output grows larger (especially on help), we'll need to refactor
            // this logic.
            int result = mCommand.exec(new Binder(), in, outPipe[1].getFileDescriptor(),
                    errPipe[1].getFileDescriptor(),
                    cmd, mShellCallback, mResultReceiver);

            outPipe[1].close();
            outPipe[1] = null;
            errPipe[1].close();
            errPipe[1] = null;

            String outString;
            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(outPipe[0])) {
                outPipe[0] = null; // Successfully handed off to AutoCloseInputStream
                byte[] bytes = new byte[1024];
                int len = is.read(bytes);
                outString = new String(bytes, 0, Math.max(0, len)).trim();
            }

            String errString;
            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(errPipe[0])) {
                errPipe[0] = null; // Successfully handed off to AutoCloseInputStream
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

    private void expectNoOut(ShellCommand command) {
        expect.withMessage("out of %s", command).that(command.out()).isEmpty();
    }

    private void expectOut(ShellCommand command, String expected) {
        expect.withMessage("out of %s", command).that(command.out()).isEqualTo(expected);
    }

    private void expectErr(ShellCommand command, String expected) {
        expect.withMessage("err of %s", command).that(command.err()).isEqualTo(expected);
    }

    private void expectNoErr(ShellCommand command) {
        expect.withMessage("err of %s", command).that(command.err()).isEmpty();
    }

    private record ShellCommand(ImmutableList<String> cmd, int status, String out, String err) {
        @Override
        public String toString() {
            return "ShellCommand[cmd=" + cmd + ", status=" + status + ", out='" + out + "', err='"
                    + err + "']";
        }
    }
}
