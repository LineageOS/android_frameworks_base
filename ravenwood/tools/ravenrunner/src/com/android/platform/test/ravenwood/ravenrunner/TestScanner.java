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

import com.android.tradefed.lite.HostUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Scanner to discover and load test tasks concurrently from JARs.
 */
public class TestScanner {
    private final File mHostOutTestcases;
    private final File mLogDir;
    private final File mRuntimeDir;
    private final int mSharding;
    private final boolean mIsTesting;
    private final boolean mIsSummaryOnly;
    private final ClassLoader mRuntimeClassLoader;

    /**
     * Constructs a new TestScanner.
     *
     * @param hostOutTestcases The testcases directory containing the target JARs.
     * @param logDir The run log directory.
     * @param runtimeDir The ravenwood runtime directory.
     * @param sharding The number of scan worker threads.
     * @param isTesting True if running under integration tests.
     * @param isSummaryOnly True if running under summary only mode.
     */
    public TestScanner(File hostOutTestcases, File logDir, File runtimeDir,
            int sharding, boolean isTesting, boolean isSummaryOnly) throws IOException {
        mHostOutTestcases = hostOutTestcases;
        mLogDir = logDir;
        mRuntimeDir = runtimeDir;
        mSharding = sharding;
        mIsTesting = isTesting;
        mIsSummaryOnly = isSummaryOnly;
        mRuntimeClassLoader = Ravenrunner.createRuntimeClassLoader(runtimeDir);
    }

    /**
     * Scans the target modules and returns the list of executable test tasks.
     *
     * @param targets The list of parsed test targets.
     * @param allPassed A reference to set to false if any scan worker encounters an error.
     * @return The list of discovered test tasks.
     */
    public List<Ravenrunner.TestTask> scan(List<TestTarget> targets, AtomicBoolean allPassed) {
        List<Ravenrunner.TestTask> tasks = new ArrayList<>();
        int scanThreads = Math.min(mSharding, targets.size());
        ExecutorService scanExecutor = Executors.newFixedThreadPool(scanThreads);
        List<Future<List<Ravenrunner.TestTask>>> scanFutures = new ArrayList<>();

        if (mIsTesting) {
            System.out.println("#RAVENRUNNER-UNSTABLE-START");
        }
        try {
            for (TestTarget target : targets) {
                scanFutures.add(scanExecutor.submit(() -> {
                    List<Ravenrunner.TestTask> localTasks = new ArrayList<>();
                    File jarFile = new File(mHostOutTestcases,
                            target.mModuleName + "/" + target.mModuleName + ".jar");

                    if (!mIsSummaryOnly) {
                        System.out.println("Finding tests in " + target.mModuleName + "...");
                    }

                    try {
                        List<String> testClasses =
                                findTestClasses(jarFile, mRuntimeClassLoader);
                        int matchCount = 0;
                        for (String testClass : testClasses) {
                            if (!matchesClassOrPackage(testClass, target.mClassName)) {
                                continue;
                            }
                            localTasks.add(new Ravenrunner.TestTask(
                                    target.mModuleName, jarFile, testClass,
                                     mLogDir, mRuntimeDir, target.mMethodName));
                            matchCount++;
                        }
                        if (!mIsSummaryOnly) {
                            System.out.println(matchCount + " tests found in "
                                    + target.mModuleName);
                        }
                    } catch (Exception e) {
                        System.err.println("Error scanning module " + target.mModuleName
                                + ": " + e.getMessage());
                        e.printStackTrace();
                        allPassed.set(false);
                    }
                    return localTasks;
                }));
            }

            for (Future<List<Ravenrunner.TestTask>> future : scanFutures) {
                try {
                    tasks.addAll(future.get());
                } catch (Exception e) {
                    allPassed.set(false);
                    System.err.println("Unexpected error during scanning: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        } finally {
            scanExecutor.shutdown();
        }
        if (mIsTesting) {
            System.out.println("#RAVENRUNNER-UNSTABLE-END");
        }
        return tasks;
    }

    /**
     * Finds all test classes in the given JAR file using Tradefed's HostUtils,
     * configured with the provided runtime classloader.
     */
    static List<String> findTestClasses(File jarFile, ClassLoader classLoader) {
        List<Class<?>> testClasses = HostUtils.getJUnitClasses(
                Collections.emptySet(),
                Collections.singleton(jarFile.getAbsolutePath()),
                Collections.emptyList(),
                classLoader);

        return testClasses.stream()
                .map(Class::getName)
                .collect(Collectors.toList());
    }

    /**
     * Checks whether a test class matches the given target class or package filter.
     *
     * @param testClass Fully-qualified name of the test class.
     * @param targetClass The filter specified by the user (nullable).
     * @return True if targetClass is null or if testClass matches targetClass as an exact class,
     *         class suffix, or package/subpackage prefix.
     */
    static boolean matchesClassOrPackage(String testClass, String targetClass) {
        if (targetClass == null) {
            return true;
        }
        if (testClass.equals(targetClass) || testClass.endsWith("." + targetClass)) {
            return true;
        }
        String packagePrefix = targetClass.endsWith(".") ? targetClass : targetClass + ".";
        return testClass.startsWith(packagePrefix) || testClass.contains("." + packagePrefix);
    }
}
