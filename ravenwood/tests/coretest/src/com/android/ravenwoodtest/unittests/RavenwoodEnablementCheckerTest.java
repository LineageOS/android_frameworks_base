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
package com.android.ravenwoodtest.unittests;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import android.platform.test.ravenwood.RavenwoodEnablementChecker;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.PolicyChecker;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.RunMode;

import com.android.ravenwoodtest.coretest.RavenwoodCoreExceptionClassTest;
import com.android.ravenwoodtest.coretest.RavenwoodCoreExceptionTest;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.Description;

import java.time.LocalDate;
import java.util.concurrent.Callable;

public class RavenwoodEnablementCheckerTest {
    /**
     * Resets the singleton instance to its default state after each test.
     * This is important because some tests modify the singleton via `overrideInstance`.
     */
    @After
    public void tearDown() {
        RavenwoodEnablementChecker.setDefaultInstance();
    }

    private static PolicyChecker parse(String text) throws Exception {
        return parse(text, /* excludeLargeTests= */ false);
    }

    private static PolicyChecker parse(String text, boolean excludeLargeTests) throws Exception {
        return RavenwoodEnablementChecker.getTextPolicyCheckerForTest(
                "[filename]", text, excludeLargeTests);
    }

    private static <T> T expectException(String message, Callable<T> c) throws Exception {
        T ret = null;
        try {
            ret = c.call();
            fail("Didn't throw exception");
        } catch (Exception e) {
            assertThat(e.getMessage()).contains(message);
        }
        return ret;
    }

    @Test
    public void testNoHeader() throws Exception {
        expectException("File is empty", () -> parse(""));
    }

    @Test
    public void testBadHeader() throws Exception {
        expectException("File must start with", () -> parse("x"));
        expectException("File must start with", () -> parse("!module"));
        expectException("File must start with", () -> parse("!module x y"));
    }

    @Test
    public void testBadOption1() throws Exception {
        expectException("Unknown option", () -> parse("""
!module RavenwoodCoreTest
f1 enable axy
"""));
    }

    @Test
    public void testBadOption2() throws Exception {
        expectException("Unknown option", () -> parse("""
!module RavenwoodCoreTest
f1 enable :LAR
"""));
    }

    @Test
    public void testBadOption3() throws Exception {
        expectException("Unknown option", () -> parse("""
!module RavenwoodCoreTest
f1 enable :large :badoption
"""));
    }

    @Test
    public void testBadButNotTarget() throws Exception {
        // The file contains a bad lne, but the module name is different, so it won't be parsed.
        parse("""
!module RandomAnotherTestModule
f1 enable :xx # bad option
""");
    }

    @Test
    public void testInvalidWildcard() throws Exception {
        parse("""
!module RandomAnotherTestModule
x@ # Invalid char, but this file should be ignored.
""");
    }

    /**
     * Verifies that wouldRunDisabledTests() returns false when the checker is in Normal run mode.
     */
    @Test
    public void testWouldRunDisabledTests_normalMode() {
        // In normal mode, disabled tests should not run.
        RavenwoodEnablementChecker.overrideInstance(
                RavenwoodEnablementChecker.RunMode.Normal, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false
        );
        assertThat(RavenwoodEnablementChecker.getInstance().wouldRunDisabledTests()).isFalse();
    }

    /**
     * Verifies that wouldRunDisabledTests() returns true when the checker is in
     * AlsoDisabledTests run mode.
     */
    @Test
    public void testWouldRunDisabledTests_alsoDisabledMode() {
        // In "also disabled" mode, disabled tests should run.
        RavenwoodEnablementChecker.overrideInstance(
                RavenwoodEnablementChecker.RunMode.AlsoDisabledTests, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false
        );
        assertThat(RavenwoodEnablementChecker.getInstance().wouldRunDisabledTests()).isTrue();
    }

    /**
     * Verifies that wouldRunDisabledTests() returns true when the checker is in
     * AlsoDisabledTests run mode.
     */
    @Test
    public void testWouldRunDisabledTests_DisabledOnly() {
        // In "also disabled" mode, disabled tests should run.
        RavenwoodEnablementChecker.overrideInstance(
                RunMode.DisabledOnly, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false
            );
        assertThat(RavenwoodEnablementChecker.getInstance().wouldRunDisabledTests()).isTrue();
    }

    /**
     * Make sure the raw checkr isn't overridden.
     */
    @Test
    public void testRawCheckerNotOverridden() {
        var rawChecker = RavenwoodEnablementChecker.getStandardChecker();
        // In "also disabled" mode, disabled tests should run.
        RavenwoodEnablementChecker.overrideInstance(
                RunMode.DisabledOnly, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false
        );
        // Raw checker shouldn't be overridden.
        assertSame(rawChecker, RavenwoodEnablementChecker.getStandardChecker());

        assertThat(RavenwoodEnablementChecker.getInstance().wouldRunDisabledTests()).isTrue();
        assertThat(RavenwoodEnablementChecker.getStandardChecker().wouldRunDisabledTests())
                .isFalse();
    }

    @Test
    public void testCoreExceptionPolicy() throws Exception {
        // We need to set the property and re-initialize
        System.setProperty("android.ravenwood.prop.ravenwood.core_exception",
                "/test_expectations.json");
        try {
            RavenwoodEnablementChecker.setDefaultInstance();
            var checker = RavenwoodEnablementChecker.getInstance();

            // Create a description for the expected failure test (disabled)
            var descDisabled = Description.createTestDescription(
                    RavenwoodCoreExceptionTest.class, "testExpectedFailure");

            // Create a description for another test in the same class (should be enabled)
            var descEnabled = Description.createTestDescription(
                    RavenwoodCoreExceptionTest.class, "testExpectedSuccess");

            // The disabled method should be disabled
            assertThat(checker.shouldRunMethodOnRavenwood(descDisabled)).isFalse();

            // The enclosing class should still be enabled
            assertThat(checker.shouldRunClassOnRavenwood(
                    RavenwoodCoreExceptionTest.class)).isTrue();

            // Other methods in the class should still be enabled
            assertThat(checker.shouldRunMethodOnRavenwood(descEnabled)).isTrue();
        } finally {
            System.clearProperty("android.ravenwood.prop.ravenwood.core_exception");
            RavenwoodEnablementChecker.setDefaultInstance();
        }
    }

    @Test
    public void testCoreExceptionClassPolicy() throws Exception {
        // We need to set the property and re-initialize
        System.setProperty("android.ravenwood.prop.ravenwood.core_exception",
                "/test_expectations.json");
        try {
            RavenwoodEnablementChecker.setDefaultInstance();
            var checker = RavenwoodEnablementChecker.getInstance();

            // The class itself should be disabled
            assertThat(checker.shouldRunClassOnRavenwood(
                    RavenwoodCoreExceptionClassTest.class)).isFalse();

            // All methods in the class should be disabled
            var desc1 = Description.createTestDescription(
                    RavenwoodCoreExceptionClassTest.class, "testMethod1");
            var desc2 = Description.createTestDescription(
                    RavenwoodCoreExceptionClassTest.class, "testMethod2");

            assertThat(checker.shouldRunMethodOnRavenwood(desc1)).isFalse();
            assertThat(checker.shouldRunMethodOnRavenwood(desc2)).isFalse();
        } finally {
            System.clearProperty("android.ravenwood.prop.ravenwood.core_exception");
            RavenwoodEnablementChecker.setDefaultInstance();
        }
    }

    @androidx.test.filters.Suppress
    public static class AndroidxSuppressedClassTest {
        @Test
        public void testMethod() {}
    }

    public static class AndroidxSuppressedMethodTest {
        @androidx.test.filters.Suppress
        @Test
        public void testSuppressedMethod() {}

        @Test
        public void testNormalMethod() {}
    }

    @android.test.suitebuilder.annotation.Suppress
    public static class LegacySuppressedClassTest {
        @Test
        public void testMethod() {}
    }

    public static class LegacySuppressedMethodTest {
        @android.test.suitebuilder.annotation.Suppress
        @Test
        public void testSuppressedMethod() {}

        @Test
        public void testNormalMethod() {}
    }

    private static Description createMethodDescription(Class<?> testClass, String methodName) {
        try {
            var method = testClass.getMethod(methodName);
            return Description.createTestDescription(
                    testClass, methodName, method.getAnnotations());
        } catch (NoSuchMethodException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testSuppressAnnotation_androidxClass() {
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(AndroidxSuppressedClassTest.class)).isFalse();
        var desc = createMethodDescription(
                AndroidxSuppressedClassTest.class, "testMethod");
        assertThat(checker.shouldRunMethodOnRavenwood(desc)).isFalse();
    }

    @Test
    public void testSuppressAnnotation_androidxMethod() {
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(AndroidxSuppressedMethodTest.class)).isTrue();

        var descSuppressed = createMethodDescription(
                AndroidxSuppressedMethodTest.class, "testSuppressedMethod");
        var descNormal = createMethodDescription(
                AndroidxSuppressedMethodTest.class, "testNormalMethod");

        assertThat(checker.shouldRunMethodOnRavenwood(descSuppressed)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descNormal)).isTrue();
    }

    @Test
    public void testSuppressAnnotation_legacyClass() {
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(LegacySuppressedClassTest.class)).isFalse();
        var desc = createMethodDescription(
                LegacySuppressedClassTest.class, "testMethod");
        assertThat(checker.shouldRunMethodOnRavenwood(desc)).isFalse();
    }

    @Test
    public void testSuppressAnnotation_legacyMethod() {
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(LegacySuppressedMethodTest.class)).isTrue();

        var descSuppressed = createMethodDescription(
                LegacySuppressedMethodTest.class, "testSuppressedMethod");
        var descNormal = createMethodDescription(
                LegacySuppressedMethodTest.class, "testNormalMethod");

        assertThat(checker.shouldRunMethodOnRavenwood(descSuppressed)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descNormal)).isTrue();
    }

    @Test
    public void testSuppressAnnotation_forceOverrideIgnored() {
        // Even when overridingPattern starts with "=", suppressed tests must still be skipped.
        RavenwoodEnablementChecker.overrideInstance(
                RunMode.Normal, /* policyText= */ null,
                /* overridingPattern= */ "=.+", // force override matching all tests
                /* dumpTestsOnly= */ false
        );
        var checker = RavenwoodEnablementChecker.getInstance();

        var descSuppressed = createMethodDescription(
                AndroidxSuppressedMethodTest.class, "testSuppressedMethod");
        var descNormal = createMethodDescription(
                AndroidxSuppressedMethodTest.class, "testNormalMethod");

        assertThat(checker.shouldRunMethodOnRavenwood(descSuppressed)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descNormal)).isTrue();
    }

    public static class DummyBadTestClass {
        @Test
        public void testBadMethod() {}

        @Test
        public void testGoodMethod() {}
    }

    public static class DummyGoodTestClass {
        @Test
        public void testMethod() {}
    }

    @Test
    public void testKnownBadTests_emptyAndComments() throws Exception {
        var checker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                """
                # Header comment
                   # Indented comment

                # Another comment
                """,
                "TestModule",
                LocalDate.of(2026, 8, 24)
        );
        assertThat(checker.getClassPolicy(DummyBadTestClass.class))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);
    }

    @Test
    public void testKnownBadTests_badDateFormat() throws Exception {
        LocalDate today = LocalDate.of(2026, 8, 24);
        expectException("Invalid date format", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026/09/24 TestModule:Class#method", "TestModule", today));
        expectException("Invalid date", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-13-01 TestModule:Class#method", "TestModule", today));
        expectException("Invalid date format", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "26-09-24 TestModule:Class#method", "TestModule", today));
        expectException("Invalid date format", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "invalid-date TestModule:Class#method", "TestModule", today));
    }

    @Test
    public void testKnownBadTests_badColumnCount() throws Exception {
        LocalDate today = LocalDate.of(2026, 8, 24);
        expectException("Invalid line in known bad tests", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24", "TestModule", today));
        expectException("Invalid line in known bad tests", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule:Class#method extra",
                        "TestModule", today));
    }

    @Test
    public void testKnownBadTests_badTargetFormat() throws Exception {
        LocalDate today = LocalDate.of(2026, 8, 24);
        expectException("Invalid target specifier without class", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule#method", "TestModule", today));
        expectException("Invalid target specifier with multiple colons", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule:Class:Extra", "TestModule", today));
        expectException("Invalid target specifier with multiple hashes", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule:Class#method#extra",
                        "TestModule", today));
        expectException("Invalid target specifier", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 :Class#method", "TestModule", today));
        expectException("Invalid target specifier", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule:#method", "TestModule", today));
        expectException("Invalid target specifier", () ->
                RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                        "[filename]", "2026-09-24 TestModule:Class#", "TestModule", today));
    }

    @Test
    public void testKnownBadTests_differentModuleIgnored() throws Exception {
        var checker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                "2026-12-31 OtherModule:" + DummyBadTestClass.class.getName() + "#testBadMethod",
                "MyModule",
                LocalDate.of(2026, 8, 24)
        );
        var descBad = createMethodDescription(DummyBadTestClass.class, "testBadMethod");
        assertThat(checker.getClassPolicy(DummyBadTestClass.class))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);
        assertThat(checker.getMethodPolicy(descBad))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);
    }

    @Test
    public void testKnownBadTests_expiredDateNotSkipped() throws Exception {
        var checker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                "2026-01-01 TestModule:" + DummyBadTestClass.class.getName() + "#testBadMethod",
                "TestModule",
                LocalDate.of(2026, 8, 24) // Today is after 2026-01-01
        );
        var descBad = createMethodDescription(DummyBadTestClass.class, "testBadMethod");
        assertThat(checker.getMethodPolicy(descBad))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);
    }

    @Test
    public void testKnownBadTests_unexpiredMethodDisabled() throws Exception {
        var badChecker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                "2026-12-31 TestModule:" + DummyBadTestClass.class.getName()
                        + "#testBadMethod # inline comment",
                "TestModule",
                LocalDate.of(2026, 8, 24)
        );
        var descBad = createMethodDescription(DummyBadTestClass.class, "testBadMethod");
        var descGood = createMethodDescription(DummyBadTestClass.class, "testGoodMethod");

        assertThat(badChecker.getClassPolicy(DummyBadTestClass.class))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);
        assertThat(badChecker.getMethodPolicy(descBad))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Disabled);
        assertThat(badChecker.getMethodPolicy(descGood))
                .isEqualTo(RavenwoodEnablementChecker.RunPolicy.Unspecified);

        // Integration with RavenwoodEnablementCheckerImpl in Normal mode
        RavenwoodEnablementChecker.overrideInstance(
                RunMode.Normal, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false,
                /* excludeFlakyTests= */ false,
                /* excludeLargeTests= */ false,
                badChecker
        );
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(DummyBadTestClass.class)).isTrue();
        assertThat(checker.shouldRunMethodOnRavenwood(descBad)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descGood)).isTrue();

        // In AlsoDisabledTests mode (-R), the bad test should run
        RavenwoodEnablementChecker.overrideInstance(
                RunMode.AlsoDisabledTests, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false,
                /* excludeFlakyTests= */ false,
                /* excludeLargeTests= */ false,
                badChecker
        );
        var checkerRunDisabled = RavenwoodEnablementChecker.getInstance();
        assertThat(checkerRunDisabled.shouldRunMethodOnRavenwood(descBad)).isTrue();
    }

    @Test
    public void testKnownBadTests_unexpiredClassDisabled() throws Exception {
        var badChecker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                "2026-12-31 TestModule:" + DummyBadTestClass.class.getName(),
                "TestModule",
                LocalDate.of(2026, 8, 24)
        );
        var descBad = createMethodDescription(DummyBadTestClass.class, "testBadMethod");
        var descGood = createMethodDescription(DummyBadTestClass.class, "testGoodMethod");
        var descOther = createMethodDescription(DummyGoodTestClass.class, "testMethod");

        RavenwoodEnablementChecker.overrideInstance(
                RunMode.Normal, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false,
                /* excludeFlakyTests= */ false,
                /* excludeLargeTests= */ false,
                badChecker
        );
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(DummyBadTestClass.class)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descBad)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(descGood)).isFalse();
        assertThat(checker.shouldRunClassOnRavenwood(DummyGoodTestClass.class)).isTrue();
        assertThat(checker.shouldRunMethodOnRavenwood(descOther)).isTrue();
    }

    @Test
    public void testKnownBadTests_unexpiredModuleDisabled() throws Exception {
        var badChecker = RavenwoodEnablementChecker.getKnownBadTestsCheckerForTest(
                "[filename]",
                "2026-12-31 TestModule",
                "TestModule",
                LocalDate.of(2026, 8, 24)
        );
        var desc1 = createMethodDescription(DummyBadTestClass.class, "testBadMethod");
        var desc2 = createMethodDescription(DummyGoodTestClass.class, "testMethod");

        RavenwoodEnablementChecker.overrideInstance(
                RunMode.Normal, /* policyText= */ null,
                /* overridingPattern= */ null,
                /* dumpTestsOnly= */ false,
                /* excludeFlakyTests= */ false,
                /* excludeLargeTests= */ false,
                badChecker
        );
        var checker = RavenwoodEnablementChecker.getInstance();
        assertThat(checker.shouldRunClassOnRavenwood(DummyBadTestClass.class)).isFalse();
        assertThat(checker.shouldRunClassOnRavenwood(DummyGoodTestClass.class)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(desc1)).isFalse();
        assertThat(checker.shouldRunMethodOnRavenwood(desc2)).isFalse();
    }
}

