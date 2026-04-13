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

package com.android.server.pm;

import static com.android.server.utils.ShellCommandInvocation.call;

import static org.mockito.Mockito.verify;

import com.android.server.pm.MultiuserComplianceLogger.MultiuserComplianceLoggerShellCommand;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

public final class MultiuserComplianceLoggerShellCommandTest {
    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final MockitoRule mocks = MockitoJUnit.rule();

    @Mock
    private MultiuserComplianceLogger mMockLogger;

    private MultiuserComplianceLoggerShellCommand mShellCmd;

    @Before
    public void setFixtures() {
        mShellCmd = new MultiuserComplianceLoggerShellCommand(mMockLogger);
    }

    @Test
    public void testNoArgs() throws Exception {
        var result = call(mShellCmd);

        expect.withMessage("result").that(result.getResult()).isEqualTo(-1);
        expect.withMessage("output").that(result.getOut()).contains("help");
        expect.withMessage("err").that(result.getErr()).isEmpty();
    }

    @Test
    public void testHelp() throws Exception {
        testHelp("help");
    }

    @Test
    public void testHelp_short() throws Exception {
        testHelp("-h");
    }

    private void testHelp(String helpCmd) throws Exception {
        var result = call(mShellCmd, helpCmd);

        // NOTE: ideally help should return 0, but BasicShellCommandHandler returns -1 so change it
        // on MultiuserComplianceLoggerShellCommand would make it inconsistent with others
        expect.withMessage("result of help").that(result.getResult()).isEqualTo(-1);
        expect.withMessage("output of help").that(result.getOut()).contains("reset");
        expect.withMessage("err of help").that(result.getErr()).isEmpty();
    }

    @Test
    public void testReset() throws Exception {
        var result = call(mShellCmd, "reset");

        expect.withMessage("result of help").that(result.getResult()).isEqualTo(0);
        expect.withMessage("output of help").that(result.getOut()).isEqualTo("Reset");
        expect.withMessage("err of help").that(result.getErr()).isEmpty();
        verify(mMockLogger).reset();
    }
}
