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
package com.android.ravenwoodtest.unittests;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import android.platform.test.ravenwood.RavenwoodEnvironment;
import android.platform.test.ravenwood.RavenwoodRunnerState;

import org.junit.Test;
import org.junit.runner.Description;

public class RavenwoodSlowTestTest {

    @Test
    public void testSlowTestDetectionPass() {
        RavenwoodRunnerState state = new RavenwoodRunnerState();
        Description desc = Description.createTestDescription(
                RavenwoodSlowTestTest.class, "testSlowMethod");

        int thresholdMillis = RavenwoodEnvironment.getInstance()
                .getSlowTestFailureTimeoutSeconds() * 1000;
        long startTimeNanos = System.nanoTime() - (long) ((thresholdMillis + 10000L) * 1e6);

        try {
            state.exitTestMethod(desc, startTimeNanos, null);
            fail("Expected AssertionError for slow test");
        } catch (AssertionError e) {
            assertThat(e.getMessage()).contains("Test too slow! Test took ");
            assertThat(e.getMessage()).contains("which is longer than the threshold");
        }
    }

    @Test
    public void testSlowTestDetectionWithOriginalFailure() {
        RavenwoodRunnerState state = new RavenwoodRunnerState();
        Description desc = Description.createTestDescription(
                RavenwoodSlowTestTest.class, "testFailingSlowMethod");

        int thresholdMillis = RavenwoodEnvironment.getInstance()
                .getSlowTestFailureTimeoutSeconds() * 1000;
        long startTimeNanos = System.nanoTime() - (long) ((thresholdMillis + 10000L) * 1e6);
        RuntimeException origError = new RuntimeException("Original failure");

        try {
            state.exitTestMethod(desc, startTimeNanos, origError);
            fail("Expected AssertionError for slow test");
        } catch (AssertionError e) {
            assertThat(e.getMessage()).contains("Test too slow! Test took ");
            assertThat(e.getMessage()).contains(
                    "FYI: The test failed with java.lang.RuntimeException: Original failure");
            assertThat(e.getSuppressed()).asList().contains(origError);
        }
    }
}
