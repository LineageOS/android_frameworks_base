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

package com.android.server.security.advancedprotection;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.UserInfo;
import android.os.test.FakePermissionEnforcer;
import android.os.test.TestLooper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.security.advancedprotection.AdvancedProtectionFeature;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.security.advancedprotection.AdvancedProtectionManager.FeatureId;

import com.android.server.pm.UserManagerInternal;
import com.android.server.security.advancedprotection.features.AdvancedProtectionHook;
import com.android.server.security.advancedprotection.features.AdvancedProtectionProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.util.HashMap;
import java.util.Map;

@RunWith(JUnit4.class)
public class AdvancedProtectionShellCommandTest {

    private static final String[] STATE_CHANGING_COMMANDS =
            new String[] {
                "set-protection-enabled",
                "set-usb-data-protection-enabled",
                "set-feature-provisioned",
                "set-feature-deprovisioned",
                "remove-feature-provisioning"
            };

    private FakePermissionEnforcer mPermissionEnforcer;
    private UserManagerInternal mUserManager;
    private Context mContext;
    private TestLooper mLooper;
    private AdvancedProtectionConfigLoader.Injector mInjector;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mUserManager = mock(UserManagerInternal.class);
        mInjector = new AdvancedProtectionConfigLoader.Injector();
        mLooper = new TestLooper();
        mPermissionEnforcer = new FakePermissionEnforcer();
        mPermissionEnforcer.grant(android.Manifest.permission.MANAGE_ADVANCED_PROTECTION_MODE);
        mPermissionEnforcer.grant(android.Manifest.permission.QUERY_ADVANCED_PROTECTION_MODE);
        when(mUserManager.getUserInfo(anyInt()))
                .thenReturn(new UserInfo(0, "user", UserInfo.FLAG_ADMIN));
    }

    @Test
    @EnableFlags(Flags.FLAG_AAPM_ENTERPRISE_INTEGRATION)
    public void testStateChangingCommands_blockedWhenFeatureFlagActiveAndFeatureProvisioned()
            throws Exception {
        AdvancedProtectionStore store = createAdvancedProtectionStore();
        AdvancedProtectionService service = createService(null, null, store);

        service.updateAdvancedProtectionFeaturesProvisioning(
                new int[] {AdvancedProtectionManager.FEATURE_ID_DISALLOW_STATE_CHANGE_VIA_ADB},
                null);

        for (String command : STATE_CHANGING_COMMANDS) {
            CommandResult result = runShellCommand(service, command, "1");
            assertWithMessage("Command status mismatch for command: " + command)
                    .that(result.status)
                    .isEqualTo(-1);
            assertWithMessage(
                            "Output did not contain expected enforcement message for command: "
                                    + command)
                    .that(result.output)
                    .contains("Advanced Protection is enforced and cannot be modified via ADB.");
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_AAPM_ENTERPRISE_INTEGRATION)
    public void testStateChangingCommands_allowedWhenFeatureFlagActiveAndFeatureNotProvisioned()
            throws Exception {
        AdvancedProtectionStore store = createAdvancedProtectionStore();
        AdvancedProtectionService service = createService(null, null, store);

        for (String command : STATE_CHANGING_COMMANDS) {
            CommandResult result = runShellCommand(service, command, "1");
            assertWithMessage("Command status mismatch for command: " + command)
                    .that(result.status)
                    .isEqualTo(0);
            assertWithMessage(
                            "Output contained unexpected enforcement message for command: "
                                    + command)
                    .that(result.output)
                    .doesNotContain(
                            "Advanced Protection is enforced and cannot be modified via ADB.");
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_AAPM_ENTERPRISE_INTEGRATION)
    public void testStateChangingCommands_allowedWhenFeatureFlagDisabled() throws Exception {
        AdvancedProtectionStore store = createAdvancedProtectionStore();
        AdvancedProtectionService service = createService(null, null, store);

        service.updateAdvancedProtectionFeaturesProvisioning(
                new int[] {AdvancedProtectionManager.FEATURE_ID_DISALLOW_STATE_CHANGE_VIA_ADB},
                null);

        for (String command : STATE_CHANGING_COMMANDS) {
            CommandResult result = runShellCommand(service, command, "1");
            assertWithMessage("Command status mismatch for command: " + command)
                    .that(result.status)
                    .isEqualTo(0);
            assertWithMessage(
                            "Output contained unexpected enforcement message for command: "
                                    + command)
                    .that(result.output)
                    .doesNotContain(
                            "Advanced Protection is enforced and cannot be modified via ADB.");
        }
    }

    private static class CommandResult {
        final int status;
        final String output;

        CommandResult(int status, String output) {
            this.status = status;
            this.output = output;
        }
    }

    private CommandResult runShellCommand(
            AdvancedProtectionService service, String command, String argument) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        PrintWriter pw = new PrintWriter(baos);
        AdvancedProtectionShellCommand cmd =
                new AdvancedProtectionShellCommand(service) {
                    @Override
                    public PrintWriter getOutPrintWriter() {
                        return pw;
                    }

                    @Override
                    public PrintWriter getErrPrintWriter() {
                        return pw;
                    }

                    @Override
                    public String getNextArgRequired() {
                        return argument;
                    }
                };

        int status = cmd.onCommand(command);
        pw.flush();
        return new CommandResult(status, baos.toString());
    }

    private AdvancedProtectionService createService(
            AdvancedProtectionHook hook,
            AdvancedProtectionProvider provider,
            AdvancedProtectionStore store) {
        return new AdvancedProtectionService(
                mContext,
                store,
                mUserManager,
                mLooper.getLooper(),
                mPermissionEnforcer,
                hook,
                provider,
                mInjector) {
            @Override
            int getBinderCallingUid() {
                return android.os.Process.SHELL_UID;
            }
        };
    }

    private AdvancedProtectionStore createAdvancedProtectionStore() {
        return new FakeAdvancedProtectionStore(mContext);
    }
}
