/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.ravenwoodtest.runtimetest;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.util.Log;

import com.android.hoststubgen.hosthelper.HostStubGenProcessedAsRedirect;

import com.google.common.reflect.ClassPath;
import com.google.common.reflect.ClassPath.ClassInfo;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Make sure all `@RavenwoodRedirect`s has valid target methods.
 */
public class RavenwoodRuntimeRedirectionTargetTest {
    private static final String TAG = "RavenwoodRuntimeRedirectionTargetTest";

    private static boolean shouldCheckClass(ClassInfo cinfo) {
        var packageName = cinfo.getPackageName();
        return !packageName.startsWith("java.")
                && !packageName.startsWith("javax.")
                && !packageName.startsWith("org.junit.")
                && !packageName.startsWith("org.mockito.")
                && !packageName.startsWith("kotlin.")
                && !packageName.startsWith("kotlinx.")
                && !packageName.startsWith("androidx.")
                && !packageName.startsWith("org.objectweb.")
                && !packageName.startsWith("net.bytebuddy.");
    }

    /**
     * Look for all loadable classes in the classpath, find methods with `@RavenwoodRedirect`s,
     * and make sure their target methods exist.
     */
    @Test
    public void testRedirectionTargetsExist() throws Exception {
        Log.w(TAG, "Check start");
        var totalClasses = new AtomicInteger(0);
        var loadableClasses = new AtomicInteger(0);

        var errorQueue = new ConcurrentLinkedQueue<String>();

        // Filter classes first to know what to process
        var classesToCheck = ClassPath.from(ClassLoader.getSystemClassLoader())
                .getAllClasses()
                .stream()
                .filter(RavenwoodRuntimeRedirectionTargetTest::shouldCheckClass)
                .toList();

        totalClasses.set(classesToCheck.size());

        int numThreads = Math.min(6, Runtime.getRuntime().availableProcessors());
        Log.i(TAG, "Using " + numThreads + " threads");
        var threadId = new AtomicInteger(0);
        ExecutorService executor = Executors.newFixedThreadPool(numThreads, r -> {
            Thread t = new Thread(r, "RavenwoodRedirectionTest-" + threadId.getAndIncrement());
            t.setDaemon(true);
            return t;
        });

        for (var cinfo : classesToCheck) {
            executor.submit(() -> {
                try {
                    Class<?> clazz = cinfo.load();
                    loadableClasses.incrementAndGet();

                    StringBuilder localErrors = new StringBuilder();
                    checkClass(clazz, localErrors);
                    if (!localErrors.isEmpty()) {
                        errorQueue.add(localErrors.toString());
                    }
                } catch (Throwable e) {
                    Log.e(TAG, "Class not loadable: " + cinfo.getName());
                }
            });
        }

        executor.shutdown();
        if (!executor.awaitTermination(60, TimeUnit.SECONDS)) {
            Log.e(TAG, "Executor did not terminate in time");
            errorQueue.add("Executor did not terminate in time\n");
        }

        Log.i(TAG, String.format(
                "Check finish: totalClasses=%d, loadableClasses=%d",
                totalClasses.get(), loadableClasses.get()));

        StringBuilder errors = new StringBuilder();
        for (String error : errorQueue) {
            errors.append(error);
        }
        assertThat(errors.toString()).isEmpty();
    }

    private void checkClass(Class<?> clazz, StringBuilder errors) {
        // Skip if the class doesn't have this annotation.
        if (!clazz.isAnnotationPresent(HostStubGenProcessedAsRedirect.class)) {
            return;
        }

        for (Method m : clazz.getDeclaredMethods()) {
            var an = m.getAnnotation(HostStubGenProcessedAsRedirect.class);
            if (an != null) {
                checkAnnotatedMethod(m, an, errors);
            }
        }
    }

    private void checkAnnotatedMethod(Method m, HostStubGenProcessedAsRedirect an,
            StringBuilder errors) {
        var description = String.format("%s#%s -> %s#%s",
                m.getDeclaringClass().getName(), m.getName(),
                an.targetClass(), an.targetMethod());
        Log.i(TAG, "Found redirecting method: " + description);

        // Make sure the target method exists.
        try {
            var target =
                    an.targetClass().getDeclaredMethod(an.targetMethod(), an.targetArguments());
            assertWithMessage("Wrong method return type")
                    .that(target.getReturnType())
                    .isEqualTo(an.targetReturnType());
            assertWithMessage("Wrong method return type")
                    .that(target.getReturnType())
                    .isEqualTo(m.getReturnType());
        } catch (Throwable e) {
            var msg = "Unable to find target method for {" + description + "}";
            errors.append(msg + ": " + e + "\n");
            Log.e(TAG, msg, e);
        }
    }
}
