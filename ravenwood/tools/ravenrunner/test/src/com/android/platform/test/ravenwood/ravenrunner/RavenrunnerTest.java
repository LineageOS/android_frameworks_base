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

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

import java.io.File;
import java.net.URL;
import java.util.List;

public class RavenrunnerTest {

    public static boolean sIsStaticInitializerCalled = false;

    @Test
    public void testFindTestClasses() throws Exception {
        URL url = RavenrunnerTest.class.getProtectionDomain().getCodeSource().getLocation();
        File jarFile = new File(url.toURI());

        if (jarFile.isFile() && jarFile.getName().endsWith(".jar")) {
            List<String> testClasses = TestScanner.findTestClasses(
                    jarFile, RavenrunnerTest.class.getClassLoader());
            assertThat(testClasses).contains(RavenrunnerTest.class.getName());
            assertThat(testClasses).doesNotContain(TestScanner.class.getName());
            assertThat(testClasses).doesNotContain(Ravenrunner.class.getName());
            assertThat(sIsStaticInitializerCalled).isFalse();
        } else {
            System.out.println("Test is not running from a JAR file: " + jarFile);
        }
    }

    @Test
    public void testFormatStatusLine() {
        assertThat(Ravenrunner.formatStatusLine(111, 112, 1, 321, 32))
                .isEqualTo("Completed 111/112 classes, 1 running  (321 tests passed, 32 failed)");
        assertThat(Ravenrunner.formatStatusLine(0, 0, 0, 0, 0))
                .isEqualTo("Preparing...");
    }

    @Test
    public void testProcessTestEvent_testStartAndFinishPass() {
        RavenrunnerState state = new RavenrunnerState();
        Ravenrunner.ClassResultCounts counts = new Ravenrunner.ClassResultCounts();
        Ravenrunner.ActiveClassStatus status =
                new Ravenrunner.ActiveClassStatus("TestModule", "com.example.MyTestClass");

        String startJson = "{\"event\":\"test-start\", \"method\":\"testPass\"}";
        Ravenrunner.EventResult resStart = Ravenrunner.processTestEvent(
                startJson, "TestModule", "com.example.MyTestClass", status, counts, state);
        assertThat(resStart).isEqualTo(Ravenrunner.EventResult.CONTINUE);
        assertThat(status.mCurrentMethod).isEqualTo("testPass");

        String finishJson =
                "{\"event\":\"test-finish\", \"method\":\"testPass\", \"result\":\"pass\"}";
        Ravenrunner.EventResult resFinish = Ravenrunner.processTestEvent(
                finishJson, "TestModule", "com.example.MyTestClass", status, counts, state);
        assertThat(resFinish).isEqualTo(Ravenrunner.EventResult.CONTINUE);
        assertThat(counts.mPassed).isEqualTo(1);
        assertThat(status.mPassed).isEqualTo(1);
        assertThat(status.mCurrentMethod).isNull();
        assertThat(state.mPassedTestsCount.get()).isEqualTo(1);
    }

    @Test
    public void testProcessTestEvent_testFinishFailure() {
        RavenrunnerState state = new RavenrunnerState();
        Ravenrunner.ClassResultCounts counts = new Ravenrunner.ClassResultCounts();
        Ravenrunner.ActiveClassStatus status =
                new Ravenrunner.ActiveClassStatus("TestModule", "com.example.MyTestClass");

        String finishJson = "{\"event\":\"test-finish\", \"method\":\"testFail\", "
                + "\"result\":\"failure\", \"stack\":\"AssertionError: expected true\"}";
        Ravenrunner.EventResult resFinish = Ravenrunner.processTestEvent(
                finishJson, "TestModule", "com.example.MyTestClass", status, counts, state);
        assertThat(resFinish).isEqualTo(Ravenrunner.EventResult.CONTINUE);
        assertThat(counts.mFailed).isEqualTo(1);
        assertThat(status.mFailed).isEqualTo(1);
        assertThat(state.mFailedTestsCount.get()).isEqualTo(1);
        assertThat(state.mFailedTests).contains(
                "TestModule:com.example.MyTestClass#testFail");
    }

    @Test
    public void testProcessTestEvent_classAndProcessFinish() {
        RavenrunnerState state = new RavenrunnerState();
        Ravenrunner.ClassResultCounts counts = new Ravenrunner.ClassResultCounts();

        String classFinish = "{\"event\":\"class-finish\"}";
        assertThat(Ravenrunner.processTestEvent(
                classFinish, "TestModule", "com.example.MyTestClass", null, counts, state))
                .isEqualTo(Ravenrunner.EventResult.CLASS_FINISH);

        String processFinish = "{\"event\":\"process-finish\"}";
        assertThat(Ravenrunner.processTestEvent(
                processFinish, "TestModule", "com.example.MyTestClass", null, counts, state))
                .isEqualTo(Ravenrunner.EventResult.PROCESS_FINISH);
    }

    @Test
    public void testHandleAbnormalTermination_timeoutAndCrash() {
        RavenrunnerState state = new RavenrunnerState();
        File fakeLog = new File("/tmp/fake.log");

        Ravenrunner.handleAbnormalTermination(
                "TestModule", "com.example.MyTestClass", fakeLog, true, state);
        assertThat(state.mTimedOutClasses).contains("TestModule:com.example.MyTestClass");
        assertThat(state.mSummaryLines).hasSize(1);
        assertThat(state.mSummaryLines.get(0)).contains("TIMEOUT!!");

        Ravenrunner.handleAbnormalTermination(
                "TestModule", "com.example.CrashedClass", fakeLog, false, state);
        assertThat(state.mCrashedClasses).contains("TestModule:com.example.CrashedClass");
        assertThat(state.mSummaryLines).hasSize(2);
        assertThat(state.mSummaryLines.get(1)).contains("CRASH!!");
    }

    @Test
    public void testPrintClassSummary() {
        RavenrunnerState state = new RavenrunnerState();
        Ravenrunner.ClassResultCounts counts = new Ravenrunner.ClassResultCounts();
        counts.mPassed = 5;
        counts.mFailed = 1;
        counts.mSkipped = 2;
        File fakeLog = new File("/tmp/summary.log");

        state.mShowLogPath = true;
        Ravenrunner.printClassSummary(
                "TestModule", "com.example.MyTestClass", counts, fakeLog, state);

        assertThat(state.mSummaryLines).hasSize(1);
        String line = state.mSummaryLines.get(0);
        assertThat(line).contains("TestModule:com.example.MyTestClass");
        assertThat(line).contains("PASSED: 5");
        assertThat(line).contains("FAILED: 1");
        assertThat(line).contains("SKIPPED: 2");
        assertThat(line).contains("file:///tmp/summary.log");
    }

    @Test
    public void testFinishClassProgress() {
        RavenrunnerState state = new RavenrunnerState();
        state.mProgressOpsEnabled = true;
        state.mActiveClasses.put("com.example.MyTestClass",
                new Ravenrunner.ActiveClassStatus("TestModule", "com.example.MyTestClass"));

        Ravenrunner.finishClassProgress("com.example.MyTestClass", state);

        assertThat(state.mActiveClasses).doesNotContainKey("com.example.MyTestClass");
        assertThat(state.mCompletedClasses).isEqualTo(1);
    }

    @Test
    public void testGetDefaultLogBaseDir() {
        assertThat(Ravenrunner.getDefaultLogBaseDir("/out/host").getAbsolutePath())
                .isEqualTo("/out/host/ravenwood-temp/ravenrunner/logs");
        assertThat(Ravenrunner.getDefaultLogBaseDir(null).getAbsolutePath())
                .isEqualTo("/tmp/ravenrunner/logs");
        assertThat(Ravenrunner.getDefaultLogBaseDir("").getAbsolutePath())
                .isEqualTo("/tmp/ravenrunner/logs");
    }
}
