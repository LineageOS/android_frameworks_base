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
package com.android.ravenwoodtest.runnercallbacktests;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertTrue;

import android.os.Looper;
import android.platform.test.ravenwood.RavenwoodAwareTestRunner;
import android.platform.test.ravenwood.RavenwoodConfigPrivate;
import android.platform.test.ravenwood.RavenwoodEnablementChecker;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.PolicyChecker;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.RunMode;
import android.platform.test.ravenwood.RavenwoodEnvironment;
import android.util.Log;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;

import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.Description;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.RunWith;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

import java.io.IOException;
import java.io.StringReader;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;


/**
 * Base class for tests to make sure {@link RavenwoodAwareTestRunner} produces expected callbacks
 * in various situations. (most of them are error situations.)
 *
 * Subclasses must contain test classes as static inner classes with an {@link Expected} annotation.
 * This class finds them using reflections and run them one by one directly using {@link JUnitCore},
 * and check the callbacks.
 *
 * Subclasses do no need to have any test methods.
 *
 * The {@link Expected} annotation must contain the expected result as a string.
 *
 * This test abuses the fact that atest + tradefed + junit won't run nested classes automatically.
 * (So atest won't show any results directly from the nested classes.)
 *
 * The actual test method is {@link #doTest}, which is executed for each target test class, using
 * junit-params.
 */
@RunWith(JUnitParamsRunner.class)
public abstract class RavenwoodRunnerTestBase {
    private static final String TAG = "RavenwoodRunnerTestBase";

    /**
     * Annotation to specify the expected result for a class.
     */
    @Target({ElementType.TYPE})
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Expected {
        String value();
        RunMode runMode() default RunMode.Normal;
        String enablementPolicy() default "";
        String overridingRegex() default "";
        String knownBadTests() default "";

        boolean dumpTestsOnly() default false;
        boolean excludeFlakyTests() default false;
        boolean excludeLargeTests() default false;
    }

    private static final AtomicReference<Throwable> sError = new AtomicReference<>();

    /**
     * Subclass will call it when it detected a problem. {@link #doTest} will check it
     * and make the test fail if it's set.
     */
    public static void setError(Throwable error) {
        sError.compareAndSet(null, error);
    }

    /**
     * Take a multiline string, strip all of them, remove empty lines, and return it.
     */
    public static String stripMultiLines(String resultString) {
        var list = new ArrayList<String>();
        for (var line : resultString.split("\n")) {
            var s = line.strip();
            if (s.length() > 0) {
                list.add(s);
            }
        }
        return String.join("\n", list);
    }

    /**
     * Extract the expected result from @Expected.
     */
    private String getExpectedResult(Class<?> testClazz) {
        var expect = testClazz.getAnnotation(Expected.class);
        return stripMultiLines(expect.value());
    }

    /**
     * List all the nested classrs with an {@link Expected} annotation in a given class.
     */
    public Class<?>[] getTestClasses() {
        var thisClass = this.getClass();
        var ret = Arrays.stream(thisClass.getNestMembers())
                .filter((c) -> c.getAnnotation(Expected.class) != null)
                .filter((c) -> c.getAnnotation(Ignore.class) == null)
                .toArray(Class[]::new);

        assertThat(ret.length).isGreaterThan(0);

        return ret;
    }

    /**
     * This is the actual test method. We use junit-params to run this method for each target
     * test class, which are returned by {@link #getTestClasses}.
     *
     * It runs each test class, and compare the result collected with
     * {@link ResultCollectingListener} to expected results (as strings).
     */
    @Test
    @Parameters(method = "getTestClasses")
    public void doTest(Class<?> testClazz) {
        doTest(testClazz, testClazz.getAnnotation(Expected.class));
    }

    private static PolicyChecker parseKnownBadTests(String knownBadTests) {
        if (knownBadTests == null || knownBadTests.isEmpty()) {
            return null;
        }
        try {
            return RavenwoodEnablementChecker.parseKnownBadTests(
                    "[in-memory]",
                    new StringReader(knownBadTests),
                    RavenwoodEnvironment.getInstance().getTestModuleName(),
                    LocalDate.now());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Run a given test class, and compare the result collected with
     * {@link ResultCollectingListener} to expected results (as a string).
     */
    private void doTest(Class<?> testClazz, Expected expected) {
        Log.i(TAG, "Running test for " + testClazz);
        var junitCore = new JUnitCore();

        // Oevrride enablement policy
        RavenwoodEnablementChecker.overrideInstance(
                expected.runMode(),
                expected.enablementPolicy(),
                expected.overridingRegex(),
                expected.dumpTestsOnly(),
                expected.excludeFlakyTests(),
                expected.excludeLargeTests(),
                parseKnownBadTests(expected.knownBadTests()));

        sError.set(null);

        // Create a listener.
        var listener = new ResultCollectingListener();
        junitCore.addListener(listener);

        // Set a listener to critical errors. This will also prevent
        // {@link RavenwoodAwareTestRunner} from calling System.exit() when there's
        // a critical error.
        RavenwoodConfigPrivate.setCriticalErrorHandler(listener.sCriticalErrorListener);

        try {
            // Run the test class.
            junitCore.run(testClazz);
        } finally {
            RavenwoodEnablementChecker.setDefaultInstance();

            // Clear the critical error listener.
            RavenwoodConfigPrivate.setCriticalErrorHandler(null);
        }

        // Check the result.
        assertWithMessage("Failure in test class [" + testClazz.getCanonicalName() + "]")
                .that(listener.getResult())
                .isEqualTo(stripMultiLines(expected.value()));

        var error = sError.get();
        if (error != null) {
            throw new RuntimeException("Failure detected in test [" + testClazz.getSimpleName()
                    + "], see the inner exception for details.",
                    error);
        }

        // After each test, make sure the main thread is alive.
        // (RavenwoodRunnerExecutionTest throws exceptions on the main thread, so we make sure
        // it's not killed.)
        assertTrue(Looper.getMainLooper().getThread().isAlive());
    }

    /**
     * A JUnit RunListener that collects all the callbacks as a single string.
     */
    private static class ResultCollectingListener extends RunListener {
        private final ArrayList<String> mResult = new ArrayList<>();

        public final BiConsumer<String, Throwable> sCriticalErrorListener = (message, th) -> {
            mResult.add("criticalError: " + message + ": " + th.getMessage());
        };

        @Override
        public void testRunStarted(Description description) throws Exception {
            mResult.add("testRunStarted: " + description);
        }

        @Override
        public void testRunFinished(Result result) throws Exception {
            mResult.add("testRunFinished: "
                    + result.getRunCount() + ","
                    + result.getFailureCount() + ","
                    + result.getAssumptionFailureCount() + ","
                    + result.getIgnoreCount());
        }

        @Override
        public void testSuiteStarted(Description description) throws Exception {
            mResult.add("testSuiteStarted: " + description);
        }

        @Override
        public void testSuiteFinished(Description description) throws Exception {
            mResult.add("testSuiteFinished: " + description);
        }

        @Override
        public void testStarted(Description description) throws Exception {
            mResult.add("testStarted: " + description);
        }

        @Override
        public void testFinished(Description description) throws Exception {
            mResult.add("testFinished: " + description);
        }

        @Override
        public void testFailure(Failure failure) throws Exception {
            mResult.add("testFailure: " + failure.getException().getMessage());
        }

        @Override
        public void testAssumptionFailure(Failure failure) {
            mResult.add("testAssumptionFailure: " + failure.getException().getMessage());
        }

        @Override
        public void testIgnored(Description description) throws Exception {
            mResult.add("testIgnored: " + description);
        }

        public String getResult() {
            return String.join("\n", mResult);
        }
    }
}
