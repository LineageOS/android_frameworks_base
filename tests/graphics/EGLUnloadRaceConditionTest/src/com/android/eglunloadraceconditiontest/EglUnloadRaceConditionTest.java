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
package com.android.eglunloadraceconditiontest;

import android.opengl.EGL14;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.Log;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.concurrent.CountDownLatch;

@RunWith(JUnit4.class)
public class EglUnloadRaceConditionTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final String TAG = EglUnloadRaceConditionTest.class.getSimpleName();

    @Test
    @RequiresFlagsEnabled(android.os.Flags.FLAG_EARLY_INIT_EGL_DRIVER)
    public void raceConditionTest() {
        final CountDownLatch threadStartedLatch = new CountDownLatch(1);
        // Thread 1: Looping eglGetCurrentDisplay
        Thread thread1 =
                new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                Log.d(TAG, "Thread 1 started");

                                // Initial call to set up driver access on this thread
                                EGL14.eglGetCurrentDisplay();

                                // Signal Thread 2 to begin driver initialization/unloading
                                threadStartedLatch.countDown();
                                // Tight loop to hit the race window while Thread 2 unloads drivers
                                for (int i = 0; i < 100000; i++) {
                                    EGL14.eglGetCurrentDisplay();
                                }
                                Log.d(TAG, "Thread 1 finished");
                            }
                        });
        // Thread 2: Trigger driver loading/unloading
        Thread thread2 =
                new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                Log.d(TAG, "Thread 2 started, waiting for Thread 1");
                                try {
                                    threadStartedLatch.await();
                                } catch (InterruptedException e) {
                                    Log.e(TAG, "Thread 2 interrupted", e);
                                    return;
                                }
                                Log.d(TAG, "Thread 2 calling eglGetDisplay to trigger init/unload");
                                EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                            }
                        });
        thread1.start();
        thread2.start();

        // Wait for both threads to finish execution
        try {
            thread1.join();
            thread2.join();
        } catch (InterruptedException e) {
            throw new RuntimeException("Test threads were interrupted", e);
        }
    }
}
