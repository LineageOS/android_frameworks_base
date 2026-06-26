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

package com.android.platform.test.ravenwood.ravenrunner;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Executor to build Android targets using the Soong build system.
 */
public class SoongBuilder {
    private final String mAndroidBuildTop;
    private final File mLogDir;
    private final boolean mIsTesting;

    /**
     * Constructs a new SoongBuilder.
     *
     * @param androidBuildTop The absolute path to the Android checkout root.
     * @param logDir The directory where build logs should be written.
     * @param isTesting True if running under integration tests (suppresses console noise).
     */
    public SoongBuilder(String androidBuildTop, File logDir, boolean isTesting) {
        mAndroidBuildTop = androidBuildTop;
        mLogDir = logDir;
        mIsTesting = isTesting;
    }

    /**
     * Invokes Soong (m) to build the specified test targets and optionally the runtime.
     *
     * @param targets The test targets to compile.
     * @param buildRavenwoodRuntime True if 'ravenwood-runtime' should be compiled.
     * @return True if the build completed successfully, false otherwise.
     */
    public boolean build(List<TestTarget> targets, boolean buildRavenwoodRuntime) {
        Set<String> buildTargets = new LinkedHashSet<>();
        if (buildRavenwoodRuntime) {
            buildTargets.add("ravenwood-runtime");
        }
        for (TestTarget target : targets) {
            buildTargets.add(target.mModuleName);
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(mAndroidBuildTop + "/build/soong/bin/m");
        cmd.addAll(buildTargets);

        System.out.println("Running build command: m " + String.join(" ", buildTargets));

        File buildLogFile = new File(mLogDir, "ravenrunner-build.log");
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        try (FileOutputStream fos = new FileOutputStream(buildLogFile)) {
            Process process = pb.start();
            InputStream is = process.getInputStream();
            byte[] buffer = new byte[4096];
            int bytesRead;
            while ((bytesRead = is.read(buffer)) != -1) {
                if (!mIsTesting) {
                    System.out.write(buffer, 0, bytesRead);
                    System.out.flush();
                }
                fos.write(buffer, 0, bytesRead);
                fos.flush();
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                System.err.println("Error: Build failed with exit code " + exitCode);
                System.err.println("See build log: file://" + buildLogFile.getAbsolutePath());
                return false;
            }
            return true;
        } catch (Exception e) {
            System.err.println("Error executing build: " + e.getMessage());
            return false;
        }
    }
}
