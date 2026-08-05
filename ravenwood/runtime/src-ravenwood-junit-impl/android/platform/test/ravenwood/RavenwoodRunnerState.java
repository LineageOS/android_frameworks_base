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
package android.platform.test.ravenwood;

import static android.platform.test.ravenwood.RavenwoodAwareTestRunner.getCurrentRunnerNoCheck;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.RavenwoodAppDriver;
import android.util.Log;
import android.util.Pair;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import org.junit.AssumptionViolatedException;
import org.junit.runner.Description;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Used to store various states associated with the current test runner that's only needed
 * in junit-impl.
 *
 * We don't want to put it in junit-src to avoid having to recompile all the downstream
 * dependencies after changing this class.
 *
 * All members must be called from the runner's main thread.
 */
public final class RavenwoodRunnerState {
    private static final String TAG = RavenwoodInternalUtils.TAG;
    private static final String RAVENWOOD_RULE_ERROR =
            "RavenwoodRule(s) are not executed in the correct order";

    private static final String ALLOW_ALL_SYSPROP_READ_ENV = "RAVENWOOD_ALLOW_ANY_SYSPROP_READ";

    private final List<Pair<RavenwoodRule, RavenwoodPropertyState>> mActiveProperties =
            new ArrayList<>();

    public void enterTestRunner() {
        RavenwoodDriver.initForRunner();
        RavenwoodAppDriver.getInstance().reset();
        RavenwoodErrorHandler.enterTestRunner();
    }

    public void enterTestClass() {
    }

    public void exitTestClass() {
        RavenwoodDriver.dumpNonDaemonThreads();
        // If we detected warnings in the current class, take a bugreport, dump them,
        // and clear them. We k
        if (RavenwoodErrorHandler.hasWarnings()) {
            var desc = RavenwoodErrorHandler.getCurrentDescription();
            var msg = "Warnings detected" + (desc != null ? " in " + desc.getClassName() : "");
            RavenwoodBugreportManager.doBugreport(msg, /* exceptionThread= */ null,
                    /* throwable= */ null, /* killSelf= */ false);
        }
        // The bugreport captures the warnings, so we clear it.
        RavenwoodErrorHandler.clearWarnings();
        RavenwoodBugreportManager.dumpBugreportFiles();
        Log.i(TAG, "# Total warnings detected in the whole run: "
                + RavenwoodErrorHandler.getTotalWarningCount());
        assertTrue(RAVENWOOD_RULE_ERROR, mActiveProperties.isEmpty());
    }

    /** Called when a test method is about to start */
    public void enterTestMethod(Description description) {
        // If the method has @DisabledOnRavenwood, this will skip the execution.
        RavenwoodEnablementChecker.getInstance().assumeShouldRunTestMethod(description);
        RavenwoodDriver.enterTestMethod(description);
        RavenwoodErrorHandler.enterTestMethod(description);
        RavenwoodBugreportManager.enterTestMethod(description);
    }

    /** Called when a test method finishes */
    public void exitTestMethod(Description description) {
        exitTestMethod(description, 0, null);
    }

    /** Called when a test method finishes with timing and error context */
    public void exitTestMethod(
            Description description, long startTimeNanos, Throwable testThrowable) {
        RavenwoodBugreportManager.exitTestMethod(description);
        RavenwoodErrorHandler.exitTestMethod(description);

        if (startTimeNanos > 0 && !(testThrowable instanceof AssumptionViolatedException)) {
            long durationMillis = (System.nanoTime() - startTimeNanos) / 1_000_000;
            int thresholdMillis = RavenwoodEnvironment.getInstance()
                    .getSlowTestFailureTimeoutSeconds() * 1000;
            if (durationMillis > thresholdMillis) {
                double durationSec = durationMillis / 1000.0;
                double thresholdSec = thresholdMillis / 1000.0;
                String msg = String.format(Locale.US,
                        "Test too slow! Test took %.1f seconds, "
                                + "which is longer than the threshold %.1f seconds.",
                        durationSec, thresholdSec);
                if (testThrowable != null) {
                    msg += " (FYI: The test failed with " + testThrowable + ")";
                }
                AssertionError slowError = new AssertionError(msg);
                if (testThrowable != null) {
                    slowError.addSuppressed(testThrowable);
                }
                throw slowError;
            }
        }
    }

    public void enterRavenwoodRule(RavenwoodRule rule) {
        pushTestProperties(rule);
    }

    public void exitRavenwoodRule(RavenwoodRule rule) {
        popTestProperties(rule);
    }

    static class RavenwoodPropertyState {

        final List<Pair<String, String>> mBackup;
        final Set<String> mKeyReadable;
        final Set<String> mKeyWritable;

        RavenwoodPropertyState(RavenwoodTestProperties props) {
            mBackup = props.mValues.keySet().stream()
                    .map(key -> Pair.create(key, RavenwoodRuntimeNative.getSystemProperty(key)))
                    .toList();
            mKeyReadable = Set.copyOf(props.mKeyReadable);
            mKeyWritable = Set.copyOf(props.mKeyWritable);
        }

        boolean isKeyAccessible(String key, boolean write) {
            return write ? mKeyWritable.contains(key) : mKeyReadable.contains(key);
        }

        void restore() {
            mBackup.forEach(pair -> {
                if (pair.second == null) {
                    RavenwoodRuntimeNative.removeSystemProperty(pair.first);
                } else {
                    RavenwoodRuntimeNative.setSystemProperty(pair.first, pair.second);
                }
            });
        }
    }

    private void pushTestProperties(RavenwoodRule rule) {
        mActiveProperties.add(Pair.create(rule, new RavenwoodPropertyState(rule.mProperties)));
        rule.mProperties.mValues.forEach(RavenwoodRuntimeNative::setSystemProperty);
    }

    private void popTestProperties(RavenwoodRule rule) {
        var pair = mActiveProperties.removeLast();
        assertNotNull(RAVENWOOD_RULE_ERROR, pair);
        assertEquals(RAVENWOOD_RULE_ERROR, rule, pair.first);
        pair.second.restore();
    }

    private void checkSystemPropertyAccessInner(String key, boolean write) {
        final boolean result = RavenwoodSystemProperties.isKeyAccessible(key, write)
                || mActiveProperties.stream().anyMatch(p -> p.second.isKeyAccessible(key, write));

        if (!result) {
            if ((RavenwoodExperimentalApiChecker.isExperimentalApiEnabled()
                    || RavenwoodEnvironment.getInstance().getBoolEnvVar(ALLOW_ALL_SYSPROP_READ_ENV))
                    && !write) {
                Log.w(TAG, "Unallow-listed property read detected: key=" + key);
                return;
            }

            throw new IllegalArgumentException((write ? "Write" : "Read")
                    + " access to system property '" + key + "' denied via RavenwoodRule");
        }
    }

    @SuppressWarnings("unused")  // Called from native code (ravenwood_sysprop.cpp)
    private static void checkSystemPropertyAccess(String key, boolean write) {
        if (write && RavenwoodSystemProperties.sDefaultValues.containsKey(key)) {
            // The default core values should never be modified
            throw new IllegalArgumentException(
                    "Setting core system property '" + key + "' is not allowed");
        }

        var runner = getCurrentRunnerNoCheck();
        if (runner != null) {
            runner.mState.checkSystemPropertyAccessInner(key, write);
        }
    }
}
