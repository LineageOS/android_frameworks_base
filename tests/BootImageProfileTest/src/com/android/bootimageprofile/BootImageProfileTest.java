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

import static org.junit.Assert.assertTrue;

import com.android.tradefed.device.ITestDevice;
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner;
import com.android.tradefed.testtype.IDeviceTest;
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

    private String getProperty(String property) throws Exception {
        return getShellProperty("dalvik.vm." + property);
    }

    private String getShellProperty(String property) throws Exception {
        return mTestDevice.executeShellCommand("getprop " + property).trim();
    }

    private String setProperty(String property, String value) throws Exception {
        return setAndVerifyProperty("dalvik.vm." + property, value);
    }

    private String setAndVerifyProperty(String property, String value) throws Exception {
        String res =
                mTestDevice.executeShellCommand(String.format("setprop %s '%s'", property, value));
        int numIterations = 60;
        for (int i = 0; i < numIterations; i++) {
            if (value.equals(getShellProperty(property))) {
                return res;
            }
            RunUtil.getDefault().sleep(200);
        }
        assertTrue(
                "Timed out waiting for property " + property + " to be " + value,
                value.equals(getShellProperty(property)));
        return res;
    }

    /** Validates that the boot image profile properties are set. */
    public void validateProperties() throws Exception {
        String res = getProperty("profilebootclasspath");
        assertTrue("Profile boot class path not enabled: " + res, "true".equals(res));
        res = getProperty("profilesystemserver");
        assertTrue("Profile system server not enabled: " + res, "true".equals(res));
        res = getProperty("extra-opts");
        assertTrue("Extra options not set: " + res, DALVIK_VM_EXTRA_OPTS.equals(res));
    }

    private boolean isSystemServerRunning() throws Exception {
        String pid = mTestDevice.executeShellCommand("pidof system_server").trim();
        return pid.length() > 0;
    }

    private boolean forceSaveProfile(String pkg) throws Exception {
        String pid = mTestDevice.executeShellCommand("pidof " + pkg).trim();
        if (pid.length() == 0) {
            // Not yet running.
            return false;
        }
        String res = mTestDevice.executeShellCommand("kill -s SIGUSR1 " + pid).trim();
        return res.length() == 0;
    }

    @Test
    public void testSystemServerProfile() throws Exception {
        // Phase 1: Set boot image profiling properties.
        setProperty("profilebootclasspath", "true");
        setProperty("profilesystemserver", "true");
        setProperty("extra-opts", DALVIK_VM_EXTRA_OPTS);
        setAndVerifyProperty("dev.bootcomplete", "0");

        // Phase 2: Truncate the profile before starting to prevent previous
        // profiles from causing the test to pass.
        String res =
                mTestDevice.executeShellCommand("truncate -s 0 " + SYSTEM_SERVER_PROFILE).trim();
        assertTrue(res, res.length() == 0);

        // Phase 3: Restart shell and wait for system boot.
        mTestDevice.executeShellCommand("stop && start");
        mTestDevice.waitForDeviceAvailable();
        validateProperties();

        // Phase 4: Issue exactly one signal to capture the profile safely.
        assertTrue(
                "Failed to signal system_server to save profile",
                forceSaveProfile("system_server"));

        // Phase 5: Poll up to the timeout threshold for the file to populate on disk.
        boolean profileSaveCompleted = false;
        int numIterations = 60;
        for (int i = 0; i < numIterations; i++) {
            RunUtil.getDefault().sleep(1000);
            String s = mTestDevice.executeShellCommand("wc -c <" + SYSTEM_SERVER_PROFILE).trim();
            if (!"0".equals(s)) {
                profileSaveCompleted = true;
                break;
            }
        }
        assertTrue(
                "Timed out waiting for system_server profile save to complete",
                profileSaveCompleted);

        // Phase 6: Validate that the profile contains the framework and services classpath jars.
        res =
                mTestDevice.executeShellCommand(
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
        res =
                mTestDevice.executeShellCommand(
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
