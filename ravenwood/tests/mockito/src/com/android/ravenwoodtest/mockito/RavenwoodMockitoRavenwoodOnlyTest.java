/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.ravenwoodtest.mockito;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.times;

import android.app.ActivityManager;
import android.platform.test.ravenwood.RavenwoodUtils;

import androidx.test.filters.LargeTest;

import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

public class RavenwoodMockitoRavenwoodOnlyTest {

    public static final class ToMock {
        int foo() {
            return 1;
        }
    }

    @Test
    public void testStaticMockOnRavenwood() {
        try (MockedStatic<ActivityManager> am = Mockito.mockStatic(ActivityManager.class)) {
            am.when(ActivityManager::isUserAMonkey).thenReturn(true);
            assertThat(ActivityManager.isUserAMonkey()).isEqualTo(true);

            // Mockito's static mocking only works on the current thread.
            // (unlike ExtendedMockito's)
            RavenwoodUtils.runOnMainThreadAsAsyncAndWait(() -> {
                assertThat(ActivityManager.isUserAMonkey()).isEqualTo(false);
            });
        }
    }

    @Test
    public void testClearInlineMocksIgnored() {
        var m = Mockito.mock(ToMock.class);
        Mockito.when(m.foo()).thenReturn(2);
        assertThat(m.foo()).isEqualTo(2);

        // This call should be stripped out by Ravenizer
        Mockito.framework().clearInlineMocks();

        assertThat(m.foo()).isEqualTo(2);
    }

    /**
     * A simple target class used to verify ExtendedMockito spying and stubbing
     * behavior in stress tests.
     */
    public static class SpyTarget {
        private int mCounter = 0;

        /**
         * Returns a greeting and increments the invocation counter.
         */
        public String greet(String name) {
            mCounter++;
            return "Hello, " + name;
        }

        /**
         * Returns the current number of times greet has been invoked.
         */
        public int getCounter() {
            return mCounter;
        }
    }

    /**
     * Executes the provided test body under the specified ExtendedMockito spyOn mode.
     * We dynamically toggle the system property to verify Mode 1 and Mode 3 in a single test run.
     */
    private void runWithSpyOnMode(String mode, Runnable testBody) {
        String propName = "android.ravenwood.prop.ravenwood.enable_extended_mockito_spyon";
        String oldMode = System.getProperty(propName);
        try {
            System.setProperty(propName, mode);
            testBody.run();
        } finally {
            if (oldMode != null) {
                System.setProperty(propName, oldMode);
            } else {
                System.clearProperty(propName);
            }
        }
    }

    /**
     * Executes the provided test body sequentially under both ExtendedMockito spyOn Mode 1 and
     * Mode 3.
     * We dynamically toggle the system property to ensure both reflection-based Mockito internal
     * injection (Mode 1) and custom MockMaker plugin interception (Mode 3) are thoroughly tested
     * within a single test run.
     *
     * @param testBody The test execution logic to run under each spyOn mode.
     */
    private void runWithBothSpyOnModes(Runnable testBody) {
        for (String mode : new String[]{"1", "3"}) {
            runWithSpyOnMode(mode, testBody);
        }
    }

    @Test
    public void testSpyOn_bothModes() {
        runWithBothSpyOnModes(() -> {
            var session = mockitoSession()
                    .strictness(Strictness.LENIENT)
                    .startMocking();
            try {
                SpyTarget target = new SpyTarget();
                assertThat(target.greet("World")).isEqualTo("Hello, World");
                assertThat(target.getCounter()).isEqualTo(1);

                spyOn(target);

                // Real method called by default
                assertThat(target.greet("Ravenwood")).isEqualTo("Hello, Ravenwood");
                assertThat(target.getCounter()).isEqualTo(2);
                verify(target).greet("Ravenwood");

                // Stubbing
                doReturn("Mocked").when(target).greet("Mock");
                assertThat(target.greet("Mock")).isEqualTo("Mocked");
                // Counter should not increase when stubbed
                assertThat(target.getCounter()).isEqualTo(2);
                verify(target).greet("Mock");
            } finally {
                session.finishMocking();
            }
        });
    }

    @Test
    @LargeTest
    public void testSpyOn_stressTest_bothModes() {
        runWithBothSpyOnModes(() -> {
            var session = mockitoSession()
                    .strictness(Strictness.LENIENT)
                    .startMocking();
            try {
                final int iterations = 30000;
                for (int i = 0; i < iterations; i++) {
                    SpyTarget target = new SpyTarget();
                    spyOn(target);
                    doReturn("Stubbed-" + i).when(target).greet("test");
                    assertThat(target.greet("test")).isEqualTo("Stubbed-" + i);
                    verify(target, times(1)).greet("test");
                }
            } finally {
                // Releases all 30,000 spied instances upon finishing the session.
                session.finishMocking();
            }
        });
    }

    @Test
    @LargeTest
    public void testSpyOn_repeatedSpyingStress_bothModes() {
        runWithBothSpyOnModes(() -> {
            var session = mockitoSession()
                    .strictness(Strictness.LENIENT)
                    .startMocking();
            try {
                SpyTarget target = new SpyTarget();
                final int repetitions = 4000;
                for (int i = 0; i < repetitions; i++) {
                    spyOn(target);
                    // Calling spyOn again resets previous stubs on the instance.
                    assertThat(target.greet("real")).isEqualTo("Hello, real");
                    doReturn("stubbed").when(target).greet("mock");
                    assertThat(target.greet("mock")).isEqualTo("stubbed");
                }
            } finally {
                session.finishMocking();
            }
        });
    }
}
