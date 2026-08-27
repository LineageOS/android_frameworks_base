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
package android.platform.test.ravenwood;

import android.annotation.NonNull;
import android.util.Log;
import android.util.Singleton;

import com.android.internal.annotations.GuardedBy;

import org.junit.runner.Description;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RavenwoodExperimentalApiChecker {
    private static final String TAG = RavenwoodDriver.TAG;
    private RavenwoodExperimentalApiChecker() {
    }

    private static final String TAG_EXP_CALL = "RavenwoodExpCall";

    @SuppressWarnings("UNUSED")
    private static final String HEADER = "Method CallCount ClassCount TestCount";

    private static final String STATS_FILENAME_TEMPLATE =
            "/ravenwood-experimental-api-%s-stats.txt";

    private static final Singleton<RavenwoodStatsFileOpener> sOpener = new Singleton() {
        @Override
        protected Object create() {
            // For compatibility with existing scripts, etc, don't print the header line
            // for now.
            // TODO: Add header back
            var fileTemplate = RavenwoodEnvironment.getInstance().getTempDir().getAbsolutePath()
                    + STATS_FILENAME_TEMPLATE;
            return new RavenwoodStatsFileOpener(fileTemplate, null);
        }
    };


    private static final Object sLock = new Object();

    /**
     * Value from $RAVENWOOD_ENABLE_EXP_API
     *
     * -1: uninitialized, 0: disabled, 1: enabled.
     */
    private static volatile int sExperimentalApiEnabled = -1;

    /**
     * $RAVENWOOD_LOG_EXP_API
     *
     * -1: uninitialized, 0: disabled, 1: enabled, 2: with stack trace
     */
    private static volatile int sLogExperimentalApiCall = -1;

    /**
     * $RAVENWOOD_LOG_EXP_API_CUTOFF
     *
     * -1: uninitialized, 0 >= Only log the first N times. (default, Integer.MAX_VALUE)
     *
     * Use it to avoid logging the same method too many times.
     */
    private static volatile int sLogExperimentalApiCallCutoff = -1;

    /**
     * A map with key = "method info", value = "stats about the method call".
     */
    @GuardedBy("sLock")
    private static final Map<MethodInfo, ApiUsageStats> sStats = new HashMap<>();

    @GuardedBy("sLock")
    private static Description sLastTestDescription = null;
    @GuardedBy("sLock")
    private static String sLastNormalizedTestMethodName = null;

    /**
     * These tests modules get experimental APIs enabled by default.
     *
     * Only tests owned by the ravenwood team should be listed here.
     */
    private static final List<String> EXP_API_ENABLED_MODULE = Arrays.asList(
            "CtsViewTestCasesRavenwood_exp",
            "RavenwoodUiTest_exp"
    );

    private record MethodInfo(Class<?> clazz, String name, String desc) {
        MethodInfo(StackWalker.StackFrame frame) {
            this(frame.getDeclaringClass(), frame.getMethodName(), frame.getDescriptor());
        }

        MethodInfo(Method method) {
            this(method.getDeclaringClass(), method.getName(), Type.getMethodDescriptor(method));
        }

        public String toShortString() {
            return clazz.getName() + "#" + name;
        }

        @Override
        public String toString() {
            return clazz.getName() + "#" + name + desc;
        }
    }

    private static class ApiUsageStats {
        int mCallCount = 0;
        final Set<String> mTestClasses = new HashSet<>();
        final Set<String> mTestMethods = new HashSet<>();
    }

    public static boolean isExperimentalApiEnabled() {
        var enable = sExperimentalApiEnabled;
        if (enable < 0) {
            var def = EXP_API_ENABLED_MODULE.contains(
                    RavenwoodEnvironment.getInstance().getTestModuleName()) ? 1 : 0;
            enable = RavenwoodEnvironment.getInstance().getIntEnvVar(
                    "RAVENWOOD_ENABLE_EXP_API", def);
            sExperimentalApiEnabled = enable;
        }
        return enable == 1;
    }

    /**
     * Normalize the test method name to get the # of unique test methods.
     * Note, we ignore the parameters in the test method name. To avoid costly string operations,
     * we only recompute it when the test description changes.
     */
    @GuardedBy("sLock")
    private static String getNormalizedTestMethodName(@NonNull Description testDesc) {
        if (testDesc.equals(sLastTestDescription)) {
            return sLastNormalizedTestMethodName;
        }
        String testMethodName = testDesc.getMethodName();
        String testClassName = testDesc.getClassName();
        String normalizedMethodName = testMethodName.replaceAll("\\[.*\\]$", "");
        sLastNormalizedTestMethodName = testClassName + "#" + normalizedMethodName;
        sLastTestDescription = testDesc;
        return sLastNormalizedTestMethodName;
    }

    private static void maybeLogExperimentalApiCall(@NonNull MethodInfo mi) {
        int numCalled;
        Description testDesc = RavenwoodErrorHandler.getCurrentDescription();

        synchronized (sLock) {
            ApiUsageStats stats = sStats.computeIfAbsent(mi, k -> new ApiUsageStats());
            stats.mCallCount += 1;
            numCalled = stats.mCallCount;

            // Count the number of unique test classes and methods using this API.
            if (testDesc != null) {
                stats.mTestClasses.add(testDesc.getClassName());
                if (testDesc.isTest()) {
                    stats.mTestMethods.add(getNormalizedTestMethodName(testDesc));
                }
            }
        }
        var cutoff = sLogExperimentalApiCallCutoff;
        if (cutoff < 0) {
            cutoff = RavenwoodEnvironment.getInstance().getIntEnvVar(
                    "RAVENWOOD_LOG_EXP_API_CUTOFF", Integer.MAX_VALUE);
            sLogExperimentalApiCallCutoff = cutoff;
        }
        if (numCalled > sLogExperimentalApiCallCutoff) {
            // Called too many times; skip logging.
            return;
        }
        var enable = sLogExperimentalApiCall;
        if (enable < 0) {
            enable = RavenwoodEnvironment.getInstance().getIntEnvVar("RAVENWOOD_LOG_EXP_API", 0);
            sLogExperimentalApiCall = enable;
        }
        if (enable < 1) {
            return;
        }
        Log.i(TAG_EXP_CALL, mi.toString());
        if (enable < 2) {
            return;
        }
        RavenwoodImplUtils.dumpStack(TAG_EXP_CALL, 3);
    }

    /**
     * Check if experimental APIs are enabled, and if not, throws
     * {@link RavenwoodUnsupportedApiException}. HostStubGen inject calls to this method,
     * so it has to be public.
     */
    @SuppressWarnings("unused")
    public static boolean onExperimentalApiCalledFromHostStubGen(
            Class<?> clazz, String method, String desc, String reason) {
        // Special case: see the policy file -- if an exp-API has this as a reason, we
        // actually want to handle it as "throw".
        var expButThrow = reason.contains("exp-but-throw");

        // Even when experimental APIs are disabled, we don't want to throw from <clinit>.
        // because that'd make the class unloadable. Instead, we return false to skip the rest of
        // the code.
        if ("<clinit>".equals(method)) {
            if (!isExperimentalApiEnabled()) {
                // If exp-APIs are disabled, we skip class initializers without logging.
                return false;
            }
            if (expButThrow) {
                // "Throw" class'es <clinit> needs to be skipped.
                return false;
            }
        }
        var mi = new MethodInfo(clazz, method, desc);
        onExperimentalApiCalledInner(mi, expButThrow);
        return true;
    }

    @GuardedBy("sIsRavenwoodClassMap")
    private static final Map<Class<?>, Boolean> sIsRavenwoodClassMap = new HashMap<>();

    /**
     * Check if the given class is a Ravenwood runtime or helper class
     * that should be filtered out of stack traces.
     */
    private static boolean isRavenwoodClass(Class<?> clazz) {
        if (clazz == null) {
            return false;
        }
        synchronized (sIsRavenwoodClassMap) {
            var cached = sIsRavenwoodClassMap.get(clazz);
            if (cached != null) {
                return cached;
            }
        }
        var result = isRavenwoodClassInner(clazz);
        synchronized (sIsRavenwoodClassMap) {
            sIsRavenwoodClassMap.put(clazz, result);
        }
        return result;
    }

    private static boolean isRavenwoodClassInner(Class<?> clazz) {
        String name = clazz.getName();
        return name.startsWith("android.platform.test.ravenwood.")
                || name.startsWith("com.android.ravenwood.")
                || name.startsWith("android.app.Ravenwood")
                || name.contains("_ravenwood");
    }

    /**
     * Check if experimental APIs are enabled, and if not, throws
     * {@link RavenwoodUnsupportedApiException}.
     *
     * Internally, it logs all the experimental API uses. The method name is detected from the
     * stacktrace. This automatically skips Ravenwood related classes, including _ravenwood
     * classes.
     */
    public static void onExperimentalApiCalledAutoDetectMethod() {
        var walker = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
        var frame = walker.walk(s -> s
                .filter(f -> !isRavenwoodClass(f.getDeclaringClass()))
                .findFirst().orElse(null));
        onExperimentalApiCalled(frame);
    }

    /**
     * Similar to {link #onExperimentalApiCalled}, but this logs the calling method as-is,
     * without skipping "ravenwood" classes. Use it when the calling method is _not_ a redirection
     * target.
     */
    public static void onExperimentalApiCalledRawMethod() {
        var walker = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
        var frame = walker.walk(s -> s
                .skip(1)
                .findFirst().orElse(null));
        onExperimentalApiCalled(frame);
    }

    /**
     * Check if experimental APIs are enabled, and if not, throws
     * {@link RavenwoodUnsupportedApiException}.
     */
    private static void onExperimentalApiCalled(StackWalker.StackFrame frame) {
        if (frame != null) {
            var mi = new MethodInfo(frame);
            onExperimentalApiCalledInner(mi, false);
        }
    }

    /**
     * Check if experimental APIs are enabled, and if not, throws
     * {@link RavenwoodUnsupportedApiException}. Called from dynamically generated proxies.
     */
    public static void onExperimentalApiCalledFromProxy(Method method) {
        var mi = new MethodInfo(method);
        onExperimentalApiCalledInner(mi, false);
    }

    private static void onExperimentalApiCalledInner(MethodInfo mi, boolean expButThrow) {
        if (expButThrow || !isExperimentalApiEnabled()) {
            throw new RavenwoodUnsupportedApiException().setReason(mi.toShortString());
        }
        maybeLogExperimentalApiCall(mi);
    }

    /**
     * Print all experimental method call stats.
     */
    public static void dumpExperimentalApiUsage() {
        final var opener = sOpener.get();
        try (PrintWriter stats = opener.open()) {
            synchronized (sLock) {
                sStats.entrySet().stream()
                        .sorted((a, b) -> b.getValue().mCallCount - a.getValue().mCallCount)
                        .forEach(e -> {
                            ApiUsageStats u = e.getValue();
                            stats.printf("%s %d %d %d\n",
                                    e.getKey(),
                                    u.mCallCount,
                                    u.mTestClasses.size(),
                                    u.mTestMethods.size());
                        });
            }
            Log.i(TAG, "Experimental API access stats: file://" + opener.getStatsFilename());
        } catch (IOException e) {
            throw new RuntimeException("Failed to create file=" + opener.getStatsFilename(), e);
        }
    }

    private static void ensureCoreTest() {
        if (RavenwoodEnvironment.getInstance().getTestModuleName().equals("RavenwoodCoreTest")) {
            // Okay
            return;
        }
        throw new IllegalStateException("This method is only for internal testing");
    }

    /**
     * Override {@link #sExperimentalApiEnabled}. Only use it in internal testing.
     */
    public static void setExperimentalApiEnabledOnlyForTesting(boolean experimentalApiEnabled) {
        ensureCoreTest();
        sExperimentalApiEnabled = experimentalApiEnabled ? 1 : 0;
    }
}
