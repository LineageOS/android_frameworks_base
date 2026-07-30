/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.bootimageprofile;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertTrue;

import com.android.tradefed.device.ITestDevice;
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner;
import com.android.tradefed.testtype.IDeviceTest;
import com.android.tradefed.util.CommandResult;
import com.android.tradefed.util.RunUtil;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(DeviceJUnit4ClassRunner.class)
public class BootImageProfileTest implements IDeviceTest {
    private ITestDevice mTestDevice;
    private static final String SYSTEM_SERVER_PROFILE =
            "/data/misc/profiles/cur/0/android/primary.prof";
    private static final String DALVIK_VM_EXTRA_OPTS =
            "-Xusejit:false -Xint -Xjitsaveprofilinginfo";

    @Override
    public void setDevice(ITestDevice testDevice) {
        mTestDevice = testDevice;
    }

    @Override
    public ITestDevice getDevice() {
        return mTestDevice;
    }

    private void assertSetPropertySucceeds(String property, String value) throws Exception {
        assertWithMessage("Failed to set property '%s' to '%s'".format(property, value))
                .that(mTestDevice.setProperty(property, value))
                .isTrue();
    }

    public String assertCommandSucceeds(String command) throws Exception {
        CommandResult result = mTestDevice.executeShellV2Command(command);
        assertWithMessage(result.toString()).that(result.getExitCode()).isEqualTo(0);
        // Remove trailing \n's.
        return result.getStdout().trim();
    }


    private void forceSaveProfile(String pkg) throws Exception {
        String pid = assertCommandSucceeds("pidof " + pkg);
        assertCommandSucceeds("kill -s SIGUSR1 " + pid);
    }

    @Test
    public void testSystemServerProfile() throws Exception {
        // Phase 1: Set boot image profiling properties.
        assertSetPropertySucceeds("dalvik.vm.profilebootclasspath", "true");
        assertSetPropertySucceeds("dalvik.vm.profilesystemserver", "true");
        assertSetPropertySucceeds("dalvik.vm.extra-opts", DALVIK_VM_EXTRA_OPTS);
        assertSetPropertySucceeds("dev.bootcomplete", "0");

        // Phase 2: Delete the profile before starting to prevent previous profiles from causing the
        // test to pass.
        mTestDevice.executeShellCommand("rm " + SYSTEM_SERVER_PROFILE);

        // Phase 3: Restart shell and wait for system boot.
        assertCommandSucceeds("stop && start");
        mTestDevice.waitForDeviceAvailable();

        // Phase 4: Issue exactly one signal to capture the profile safely.
        forceSaveProfile("system_server");

        // Phase 5: Poll up to the timeout threshold for the file to populate on disk.
        boolean profileSaveCompleted = false;
        int numIterations = 90;
        for (int i = 0; i < numIterations; i++) {
            RunUtil.getDefault().sleep(1000);
            CommandResult result =
                    mTestDevice.executeShellV2Command("wc -c <" + SYSTEM_SERVER_PROFILE);
            if (result.getExitCode() == 0 && !result.getStdout().trim().equals("0")) {
                profileSaveCompleted = true;
                break;
            }
        }
        assertTrue(
                "Timed out waiting for system_server profile save to complete",
                profileSaveCompleted);

        // Phase 6: Validate that the profile contains the framework and services classpath jars.
        String res = assertCommandSucceeds(
                "profman --dump-only --profile-file=" + SYSTEM_SERVER_PROFILE);
        boolean sawFramework = false;
        boolean sawServices = false;
        for (String line : res.split("\n")) {
            if (line.contains("framework.jar") || line.contains("framework-minus-apex.jar")) {
                sawFramework = true;
            } else if (line.contains("services.jar")) {
                sawServices = true;
            }
        }

        // Phase 7: Assert that the boot image profile contains both framework and services.
        assertTrue("Did not see framework.jar in " + res, sawFramework);
        assertTrue("Did not see services.jar in " + res, sawServices);

        // Phase 8: Validate that the profile contents contain common methods for core-oj
        // that would normally be AOT compiled. Also validate that services.jar contains
        // PackageManagerService.<init>, since the package manager service should always
        // be created during boot.
        res = assertCommandSucceeds(
                "profman --dump-classes-and-methods --profile-file="
                        + SYSTEM_SERVER_PROFILE
                        + " --apk=/apex/com.android.art/javalib/core-oj.jar"
                        + " --apk=/system/framework/services.jar");
        boolean sawObjectInit = false;
        boolean sawPmInit = false;
        for (String line : res.split("\n")) {
            if (line.contains("Ljava/lang/Object;-><init>()V")) {
                sawObjectInit = true;
            } else if (line.contains("Lcom/android/server/pm/PackageManagerService;-><init>")) {
                sawPmInit = true;
            }
        }
        assertTrue("Did not see Object.<init> in " + res, sawObjectInit);
        assertTrue("Did not see PackageManagerService.<init> in " + res, sawPmInit);
    }
}
