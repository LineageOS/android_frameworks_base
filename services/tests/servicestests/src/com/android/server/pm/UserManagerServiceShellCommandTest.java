/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.pm;

import static com.android.server.pm.UserManagerServiceShellCommand.RESULT_GENERIC_ERROR;
import static com.android.server.pm.UserManagerServiceShellCommand.RESULT_SUCCESS;

import static junit.framework.Assert.assertEquals;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import static java.io.FileDescriptor.err;
import static java.io.FileDescriptor.in;
import static java.io.FileDescriptor.out;

import android.app.PropertyInvalidatedCache;
import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.widget.LockPatternUtils;
import com.android.server.LocalServices;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;

/**
 * Test class for {@link UserManagerServiceShellCommand}.
 *
 * runtest atest UserManagerServiceShellCommandTest
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class UserManagerServiceShellCommandTest {

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Rule
    public final Expect expect = Expect.create();

    private UserManagerServiceShellCommand mCommand;
    private UserManagerService mUserManagerService;
    private @Mock LockPatternUtils mLockPatternUtils;
    private @Mock Context mMockContext;
    private @Mock UserManager mMockUserManager;
    private final Binder mBinder = new Binder();
    private final ShellCallback mShellCallback = new ShellCallback();
    private final ResultReceiver mResultReceiver = new ResultReceiver(
            new Handler(Looper.getMainLooper()));
    private ByteArrayOutputStream mOutStream;
    private PrintWriter mWriter;
    private UserSystemPackageInstaller mUserSystemPackageInstaller;
    private final Context mContext = InstrumentationRegistry.getTargetContext();

    @Before
    public void setUp() throws Exception {
        mOutStream = new ByteArrayOutputStream();
        mWriter = new PrintWriter(new PrintStream(mOutStream));
        MockitoAnnotations.initMocks(this);

        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        // Disable binder caches in this process.
        PropertyInvalidatedCache.disableForTestMode();

        LocalServices.removeServiceForTest(UserManagerInternal.class);

        UserManagerService serviceInstance = new UserManagerService(mContext);
        mUserManagerService = spy(serviceInstance);

        ArrayMap<String, UserTypeDetails> userTypes = UserTypeFactory.getUserTypes();
        mUserSystemPackageInstaller =
                new UserSystemPackageInstaller(mUserManagerService, userTypes);
        UserManagerServiceShellCommand cmd = new UserManagerServiceShellCommand(mUserManagerService,
                mUserSystemPackageInstaller, mLockPatternUtils, mContext);
        mCommand = spy(cmd);
    }

    @Test
    public void testMainUser() {
        when(mUserManagerService.getMainUserId()).thenReturn(12);
        doReturn(mWriter).when(mCommand).getOutPrintWriter();

        assertEquals(RESULT_SUCCESS, mCommand.exec(mBinder, in, out, err,
                new String[]{"get-main-user"}, mShellCallback, mResultReceiver));

        mWriter.flush();
        assertEquals("12", mOutStream.toString().trim());
    }

    @Test
    public void testMainUserNull() {
        when(mUserManagerService.getMainUserId()).thenReturn(UserHandle.USER_NULL);
        doReturn(mWriter).when(mCommand).getOutPrintWriter();

        assertEquals(1, mCommand.exec(mBinder, in, out, err,
                new String[]{"get-main-user"}, mShellCallback, mResultReceiver));
        mWriter.flush();
        assertEquals("None", mOutStream.toString().trim());
    }

    @Test
    public void testCanSwitchToHeadlessSystemUser() {
        doReturn(true).when(mUserManagerService).canSwitchToHeadlessSystemUser();
        doReturn(mWriter).when(mCommand).getOutPrintWriter();

        assertEquals(RESULT_SUCCESS, mCommand.exec(mBinder, in, out, err,
                new String[]{"can-switch-to-headless-system-user"},
                mShellCallback, mResultReceiver));

        mWriter.flush();
        assertEquals("true", mOutStream.toString().trim());
    }


    @Test
    public void testIsMainUserPermanentAdmin() {
        doReturn(false).when(mUserManagerService).isMainUserPermanentAdmin();
        doReturn(mWriter).when(mCommand).getOutPrintWriter();

        assertEquals(RESULT_SUCCESS, mCommand.exec(mBinder, in, out, err,
                new String[]{"is-main-user-permanent-admin"}, mShellCallback, mResultReceiver));

        mWriter.flush();
        assertEquals("false", mOutStream.toString().trim());
    }

    @Test
    public void testSetQuietMode() {
        doReturn(mWriter).when(mCommand).getOutPrintWriter();
        doReturn(true).when(mUserManagerService).requestQuietModeEnabled(anyString(), anyBoolean(),
                anyInt(), any(), anyInt());

        assertEquals(RESULT_SUCCESS, mCommand.exec(mBinder, in, out, err,
                new String[]{"set-quiet-mode", "10", "true"}, mShellCallback, mResultReceiver));

        verify(mUserManagerService).requestQuietModeEnabled(eq("android"), eq(true), eq(10),
                eq(null), eq(0));
        mWriter.flush();
        assertEquals("Success", mOutStream.toString().trim());
    }

    @Test
    public void testSetQuietModeFailed() {
        doReturn(mWriter).when(mCommand).getOutPrintWriter();
        doReturn(false).when(mUserManagerService).requestQuietModeEnabled(anyString(), anyBoolean(),
                anyInt(), any(), anyInt());

        assertEquals(RESULT_GENERIC_ERROR, mCommand.exec(mBinder, in, out, err,
                new String[]{"set-quiet-mode", "11", "false"}, mShellCallback, mResultReceiver));

        verify(mUserManagerService).requestQuietModeEnabled(eq("android"), eq(false), eq(11),
                eq(null), eq(0));
        mWriter.flush();
        assertEquals("Failed", mOutStream.toString().trim());
    }

    @Test
    public void testIsHeadlessSystemUserMode_true() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        ShellCommandResult result = runShellCommand("is-headless-system-user-mode");

        expect.that(result.result).isEqualTo(RESULT_SUCCESS);
        expect.that(result.out).isEqualTo("true");
        expect.that(result.err).isEmpty();
    }

    @Test
    public void testIsHeadlessSystemUserMode_false() throws Exception {
        mockIsHeadlessSystemUserMode(false);

        ShellCommandResult result = runShellCommand("is-headless-system-user-mode");

        expect.that(result.result).isEqualTo(RESULT_SUCCESS);
        expect.that(result.out).isEqualTo("false");
        expect.that(result.err).isEmpty();
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_flagDisabled() throws Exception {
        ShellCommandResult result = runShellCommand("is-headless-system-user-login-screen");

        expect.that(result.result).isEqualTo(RESULT_GENERIC_ERROR);
        expect.that(result.out).isEqualTo(
                "Unknown command: is-headless-system-user-login-screen");
        expect.that(result.err).isEmpty();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_true() throws Exception {
        when(mMockUserManager.isHeadlessSystemUserLoginScreen()).thenReturn(true);

        ShellCommandResult result = runShellCommand("is-headless-system-user-login-screen");

        expect.that(result.result).isEqualTo(RESULT_SUCCESS);
        expect.that(result.out).isEqualTo("true");
        expect.that(result.err).isEmpty();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_false() throws Exception {
        when(mMockUserManager.isHeadlessSystemUserLoginScreen()).thenReturn(false);

        ShellCommandResult result = runShellCommand("is-headless-system-user-login-screen");

        expect.that(result.result).isEqualTo(RESULT_SUCCESS);
        expect.that(result.out).isEqualTo("false");
        expect.that(result.err).isEmpty();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testIsHeadlessSystemUserLoginScreen_exception() throws Exception {
        when(mMockUserManager.isHeadlessSystemUserLoginScreen())
                .thenThrow(new IllegalStateException("exception_message"));

        ShellCommandResult result = runShellCommand("is-headless-system-user-login-screen");

        expect.that(result.result).isEqualTo(RESULT_GENERIC_ERROR);
        expect.that(result.out).isEqualTo("Failed (reason: exception_message)");
        expect.that(result.err).isEmpty();
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testHelp_flagEnabled() throws Exception {
        ShellCommandResult result = runShellCommand("help");

        expect.that(result.result).isEqualTo(RESULT_GENERIC_ERROR);
        expect.that(result.out).contains("is-headless-system-user-login-screen");
        expect.that(result.err).isEmpty();
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_IS_HSU_LOGIN_TEST_API)
    public void testHelp_flagDisabled() throws Exception {
        ShellCommandResult result = runShellCommand("help");

        expect.that(result.result).isEqualTo(RESULT_GENERIC_ERROR);
        expect.that(result.out).doesNotContain("is-headless-system-user-login-screen");
        expect.that(result.err).isEmpty();
    }

    private void mockIsHeadlessSystemUserMode(boolean enabled) {
        doReturn(enabled).when(mUserManagerService).isHeadlessSystemUserMode();
    }

    private ShellCommandResult runShellCommand(String... args) throws IOException {
        try (
                ByteArrayOutputStream outStream = new ByteArrayOutputStream();
                ByteArrayOutputStream errStream = new ByteArrayOutputStream();
                PrintWriter outWriter = new PrintWriter(outStream);
                PrintWriter errWriter = new PrintWriter(errStream)
        ) {
            when(mMockContext.getSystemServiceName(UserManager.class))
                    .thenReturn(Context.USER_SERVICE);
            when(mMockContext.getSystemService(Context.USER_SERVICE)).thenReturn(mMockUserManager);

            UserManagerServiceShellCommand command = spy(new UserManagerServiceShellCommand(
                    mUserManagerService, mUserSystemPackageInstaller,
                    mLockPatternUtils, mMockContext));
            doReturn(outWriter).when(command).getOutPrintWriter();
            doReturn(errWriter).when(command).getErrPrintWriter();

            int result = command.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);

            outWriter.flush();
            errWriter.flush();

            return new ShellCommandResult(
                    result, outStream.toString().trim(), errStream.toString().trim());
        }
    }

    @SuppressWarnings("EffectivelyPrivate") // fields are public so they don't have the m prefix
    private static final class ShellCommandResult {
        public final int result;
        public final String out;
        public final String err;

        ShellCommandResult(int result, String out, String err) {
            this.result = result;
            this.out = out;
            this.err = err;
        }
    }
}
