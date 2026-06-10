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
    private static final boolean USE_PHENOTYPE = false;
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
        if (USE_PHENOTYPE) {
            return mTestDevice.getProperty("persist.device_config.runtime_native_boot." + property);
        } else {
            return mTestDevice.executeShellCommand("getprop dalvik.vm." + property).trim();
        }
    }

    private String setProperty(String property, String value) throws Exception {
        if (USE_PHENOTYPE) {
            return mTestDevice.executeShellCommand(
                    String.format(
                            "device_config put runtime_native_boot %s '%s'", property, value));
        } else {
            return mTestDevice.executeShellCommand(
                    String.format("setprop dalvik.vm.%s '%s'", property, value));
        }
    }

    /** Validates that the boot image profile properties are set. */
    public void validateProperties() throws Exception {
        String res = getProperty("profilebootclasspath");
        assertTrue("profile boot class path not enabled: " + res, "true".equals(res));
        res = getProperty("profilesystemserver");
        assertTrue("profile system server not enabled: " + res, "true".equals(res));
        res = getProperty("extra-opts");
        assertTrue("extra options not set: " + res, DALVIK_VM_EXTRA_OPTS.equals(res));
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
        final int numIterations = 30;
        String res;
        // Set properties and wait for them to be readable.
        for (int i = 1; i <= numIterations; ++i) {
            String pbcp = getProperty("profilebootclasspath");
            boolean profileBootClassPath = "true".equals(pbcp);
            String pss = getProperty("profilesystemserver");
            boolean profileSystemServer = "true".equals(pss);
            String extraOpts = getProperty("extra-opts");
            boolean extraOptsOk = DALVIK_VM_EXTRA_OPTS.equals(extraOpts);
            if (profileBootClassPath && profileSystemServer && extraOptsOk) {
                break;
            }
            if (i == numIterations) {
                assertTrue("profile system server not enabled: " + pss, profileSystemServer);
                assertTrue("profile boot class path not enabled: " + pbcp, profileBootClassPath);
                assertTrue("extra options not set: " + extraOpts, extraOptsOk);
            }

            setProperty("profilebootclasspath", "true");
            setProperty("profilesystemserver", "true");
            setProperty("extra-opts", DALVIK_VM_EXTRA_OPTS);
            RunUtil.getDefault().sleep(1000);
        }

        // Restart shell and wait for system boot.
        res = mTestDevice.executeShellCommand("stop");
        assertTrue("stop shell: " + res, res.length() == 0);
        res = mTestDevice.executeShellCommand("start");
        assertTrue("start shell: " + res, res.length() == 0);
        for (int i = 1; i <= numIterations; ++i) {
            String pbcp = getProperty("profilebootclasspath");
            boolean profileBootClassPath = "true".equals(pbcp);
            String pss = getProperty("profilesystemserver");
            boolean profileSystemServer = "true".equals(pss);
            String extraOpts = getProperty("extra-opts");
            boolean extraOptsOk = DALVIK_VM_EXTRA_OPTS.equals(extraOpts);
            if (profileBootClassPath && profileSystemServer) {
                break;
            }
            if (i == numIterations) {
                assertTrue("profile system server not enabled: " + pss, profileSystemServer);
                assertTrue("profile boot class path not enabled: " + pbcp, profileBootClassPath);
                assertTrue("extra options not set: " + extraOpts, extraOptsOk);
            }
            RunUtil.getDefault().sleep(1000);
        }

        // Truncate the profile before forcing it to be saved to prevent previous profiles
        // from causing the test to pass.
        res = mTestDevice.executeShellCommand("truncate -s 0 " + SYSTEM_SERVER_PROFILE).trim();
        assertTrue(res, res.length() == 0);

        // Phase 1: Wait for system_server to start running.
        boolean systemServerReady = false;
        for (int i = 0; i < numIterations; i++) {
            if (isSystemServerRunning()) {
                systemServerReady = true;
                break;
            }
            RunUtil.getDefault().sleep(1000);
        }
        assertTrue("Timed out waiting for system_server to launch", systemServerReady);

        // Phase 2: Allow system_server initialization routines to fully complete.
        RunUtil.getDefault().sleep(5000);

        // Phase 3: Issue exactly one signal to capture the profile safely.
        assertTrue(
                "Failed to signal system_server to save profile",
                forceSaveProfile("system_server"));

        // Phase 4: Poll up to the timeout threshold for the file to populate on disk.
        boolean profileSaveCompleted = false;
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

        // Validate that properties are still set.
        validateProperties();

        // Validate that the profile contains the framework and services classpath jars.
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
        // Assert that the boot image profile contains both framework and services.
        assertTrue("Did not see framework.jar in " + res, sawFramework);
        assertTrue("Did not see services.jar in " + res, sawServices);

        // Validate that the profile contents contain common methods for core-oj that would
        // normally be AOT compiled. Also validate that services.jar contains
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
