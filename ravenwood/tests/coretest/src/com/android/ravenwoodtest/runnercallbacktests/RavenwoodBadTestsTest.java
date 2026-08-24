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
package com.android.ravenwoodtest.runnercallbacktests;

import static org.junit.Assert.fail;

import android.platform.test.ravenwood.RavenwoodEnablementChecker.RunMode;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.BlockJUnit4ClassRunner;

/**
 * Tests for Ravenwood known bad tests file handling via runner callbacks.
 */
public class RavenwoodBadTestsTest extends RavenwoodRunnerTestBase {

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: <init>(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired)
    testIgnored: <init>(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired)
    testSuiteFinished: <init>(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired)
    testSuiteFinished: classes
    testRunFinished: 0,0,0,1
    """, knownBadTests = """
    2100-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired
    """)
    // CHECKSTYLE:ON
    public static class TestClassDisabled_NotExpired {
        public TestClassDisabled_NotExpired() {
        }

        @Test
        public void test1() {
            fail("This shouldn't be executed");
        }

        @Test
        public void test2() {
            fail("This shouldn't be executed");
        }
    }

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT
    testStarted: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT)
    testFinished: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT)
    testStarted: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT)
    testFinished: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT)
    testSuiteFinished: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT
    testSuiteFinished: classes
    testRunFinished: 2,0,0,0
    """, runMode = RunMode.AlsoDisabledTests, knownBadTests = """
    2100-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_NotExpired_RDT
    """)
    // CHECKSTYLE:ON
    public static class TestClassDisabled_NotExpired_RDT {
        public TestClassDisabled_NotExpired_RDT() {
        }

        @Test
        public void test1() {
        }

        @Test
        public void test2() {
        }
    }

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired
    testStarted: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired)
    testFinished: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired)
    testStarted: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired)
    testFinished: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired)
    testSuiteFinished: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired
    testSuiteFinished: classes
    testRunFinished: 2,0,0,0
    """, knownBadTests = """
    2000-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestClassDisabled_Expired
    """)
    // CHECKSTYLE:ON
    public static class TestClassDisabled_Expired {
        public TestClassDisabled_Expired() {
        }

        @Test
        public void test1() {
        }

        @Test
        public void test2() {
        }
    }

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired
    testStarted: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired)
    testFinished: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired)
    testStarted: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired)
    testAssumptionFailure: This test is disabled on Ravenwood: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired)
    testFinished: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired)
    testSuiteFinished: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired
    testSuiteFinished: classes
    testRunFinished: 2,0,1,0
    """, knownBadTests = """
    2100-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired#test2
    """)
    // CHECKSTYLE:ON
    public static class TestMethodDisabled_NotExpired {
        public TestMethodDisabled_NotExpired() {
        }

        @Test
        public void test1() {
        }

        @Test
        public void test2() {
            fail("This shouldn't be executed");
        }
    }

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT
    testStarted: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT)
    testFinished: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT)
    testStarted: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT)
    testFinished: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT)
    testSuiteFinished: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT
    testSuiteFinished: classes
    testRunFinished: 2,0,0,0
    """, runMode = RunMode.AlsoDisabledTests, knownBadTests = """
    2100-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_NotExpired_RDT#test2
    """)
    // CHECKSTYLE:ON
    public static class TestMethodDisabled_NotExpired_RDT {
        public TestMethodDisabled_NotExpired_RDT() {
        }

        @Test
        public void test1() {
        }

        @Test
        public void test2() {
        }
    }

    @RunWith(BlockJUnit4ClassRunner.class)
    // CHECKSTYLE:OFF Generated code
    @Expected(value = """
    testRunStarted: classes
    testSuiteStarted: classes
    testSuiteStarted: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired
    testStarted: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired)
    testFinished: test1(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired)
    testStarted: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired)
    testFinished: test2(com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired)
    testSuiteFinished: com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired
    testSuiteFinished: classes
    testRunFinished: 2,0,0,0
    """, knownBadTests = """
    2000-01-01 RavenwoodCoreTest:com.android.ravenwoodtest.runnercallbacktests.RavenwoodBadTestsTest$TestMethodDisabled_Expired#test2
    """)
    // CHECKSTYLE:ON
    public static class TestMethodDisabled_Expired {
        public TestMethodDisabled_Expired() {
        }

        @Test
        public void test1() {
        }

        @Test
        public void test2() {
        }
    }
}
