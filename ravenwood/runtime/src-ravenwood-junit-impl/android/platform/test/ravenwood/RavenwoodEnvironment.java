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

import static com.android.ravenwood.common.RavenwoodInternalUtils.withDefault;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityThread;
import android.app.LoadedApk;
import android.app.RavenwoodAppDriver;
import android.system.Os;
import android.text.TextUtils;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.ravenwood.common.RavenwoodInternalUtils;
import com.android.ravenwood.common.RavenwoodInternalUtils.BoolCache;
import com.android.ravenwood.common.RavenwoodInternalUtils.IntCache;
import com.android.ravenwood.common.RavenwoodInternalUtils.RefCache;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A singleton class that manages various "static" states about the test
 * (test package name, UID, etc) and things that can be inferred from them.
 * (e.g. app data directory path, resources, etc)
 * <p>
 * For details about the environment variables that configure this environment, see:
 * {@code $ANDROID_BUILD_TOP/frameworks/base/ravenwood/doc/Ravenwood-Env-Vars.md}
 *
 * This class's constructor has no external dependencies, so we can instantiate this class
 * at an early stage of initialization. Various other classes such as the {@code *_ravenwood}
 * classes often get information from this class.
 *
 * More dynamic states are managed by {@link RavenwoodAppDriver}, whose constructor has a lot
 * more complicated initialization logic that involves
 * {@link ActivityThread}, {@link LoadedApk}, etc, and their {@code *_ravenwood}
 * counterpart. Such code is allowed to access {@link RavenwoodEnvironment} but not
 * {@link RavenwoodAppDriver} yet, since it's not initialized yet.
 */
public final class RavenwoodEnvironment {
    public static final String TAG = "RavenwoodEnvironment";

    private static final AtomicReference<RavenwoodEnvironment> sInstance = new AtomicReference<>();

    /**
     * Returns the singleton instance.
     */
    public static RavenwoodEnvironment getInstance() {
        return Objects.requireNonNull(sInstance.get(), "RavenwoodEnvironment not initialized");
    }

    private static final File RAVENWOOD_EMPTY_RESOURCES_APK =
            new File(RavenwoodInternalUtils.getRavenwoodRuntimePath(),
                    "/ravenwood-data/ravenwood-empty-res.apk");

    public static final String MAIN_THREAD_NAME = "Ravenwood:Main";
    private static final String TEST_THREAD_NAME = "Ravenwood:Test";

    private final Object mLock = new Object();

    @NonNull
    private final String mModuleName;

    @Nullable
    private final String mResourceApk;

    @Nullable
    private final String mTargetResourceApk;

    /** Represents the filesystem root. */
    @NonNull
    private final File mRootDir;

    @NonNull
    private final File mTempDir;

    @NonNull
    private final File mArtifactsDir;

    @GuardedBy("mLock")
    private final Map<String, File> mAppDataDirs = new HashMap<>();

    /**
     * Constructor. There should be only simple initialization here. More complicated
     * initialization logic should be done its methods, or by RavenwoodAppDriver.
     */
    private RavenwoodEnvironment(
            @NonNull String moduleName,
            @Nullable String resourceApk,
            @Nullable String targetResourceApk
    ) throws IOException {
        mModuleName = Objects.requireNonNull(moduleName);
        mResourceApk = resourceApk;
        mTargetResourceApk = targetResourceApk;

        mTempDir = new File(getDefaultTempDir());
        mTempDir.mkdirs();

        mRootDir = Files.createTempDirectory(mTempDir.toPath(), "ravenwood-root-dir-").toFile();

        // Create the artifact directory. The path is passed by tradefed.
        // Note, after running each test, tradefed will upload all files in it
        // and delete the whole directory.
        var artifactsDir = System.getProperty("android.ravenwood.artifacts_path");
        if (artifactsDir == null) {
            artifactsDir = Files.createTempDirectory("ravenwood-artifacts-default")
                    .toAbsolutePath().toString();
        }
        mArtifactsDir = new File(artifactsDir);
        mArtifactsDir.mkdirs();
    }

    /**
     * Create and initialize the singleton instance.
     */
    public static void init() throws IOException {
        final var propFile = System.getProperty(
                "android.ravenwood.prop_file", "ravenwood.properties");

        final Map<String, String> props;
        if (propFile.isEmpty()) {
            // If the filename is explicitly set to "", then don't read from a file.
            // In that case, properties need to be set via java system properties; see below.
            props = new HashMap<>();
        } else {
            props = RavenwoodSystemProperties.readProperties(propFile);
        }

        // Set the values from Java's android.ravenwood.prop_override.xxx properties, if any.
        // For example, to override the package name, run the JVM
        // with `-Dandroid.ravenwood.prop_override.packageName=PACKAGE_NAME`.
        RavenwoodSystemProperties.overrideWithJavaProperties(
                props, "android.ravenwood.prop_override.");

        var resourceApk = withDefault(props.get("resourceApk"), null);
        var targetResourceApk = withDefault(props.get("targetResourceApk"), null);
        var moduleName = withDefault(props.get("moduleName"),
                RavenwoodVmState.DEFAULT_PACKAGE_NAME);

        Thread.currentThread().setName(TEST_THREAD_NAME);
        final var instance = new RavenwoodEnvironment(
                moduleName,
                resourceApk,
                targetResourceApk
        );
        if (!sInstance.compareAndSet(null, instance)) {
            throw new RuntimeException("RavenwoodEnvironment already initialized!");
        }
    }

    @Nullable
    public String getResourceApk() {
        return mResourceApk;
    }

    @Nullable
    public String getTargetResourceApk() {
        return mTargetResourceApk;
    }

    public String getTestModuleName() {
        return mModuleName;
    }

    /**
     * @return the directory that we use as the "root" directory.
     */
    @NonNull
    public File getRootDir() {
        return mRootDir;
    }

    @NonNull
    public File getTempDir() {
        return mTempDir;
    }

    @NonNull
    public File getBugreportDir() {
        return new File(getEnvVar("RAVENWOOD_BUGREPORT_DIR", mTempDir.toString()));
    }

    @NonNull
    public File getArtifactsDir() {
        return mArtifactsDir;
    }

    public long getDefaultCallingIdentity() {
        return RavenwoodDriver.packBinderIdentityToken(false,
                RavenwoodVmState.getInstance().getUid(), Os.getpid());
    }

    /**
     * Returns a data dir for a given package. The package must be "known" to the environment.
     * (Note "android" doesn't work because in reality too, the system server doesn't have
     * an app data directory.)
     */
    @NonNull
    public File getAppDataDir(@NonNull String packageName) {
        synchronized (mLock) {
            var cached = mAppDataDirs.get(packageName);
            if (cached != null) {
                return cached;
            }

            // Create a directory, but only if it's a known package.
            var state = RavenwoodVmState.getInstance();
            if (!packageName.equals(state.getInstPackageName())
                    && !packageName.equals(state.getTargetPackageName())) {
                throw new RuntimeException("Unknown package " + packageName);
            }

            var dir = new File(mRootDir, "data/app/" + packageName + "-appdatadir/");
            dir.mkdirs();

            mAppDataDirs.put(packageName, dir);
            return dir;
        }
    }

    public static RuntimeException makeUnknownPackageException(@Nullable String packageName) {
        return new RuntimeException("Unknown package name: " + packageName);
    }

    /**
     * Get the resource APK file for a given package's resources.
     * @param packageName package name, or "android" to load the system resources.
     */
    public File getResourcesApkFile(@NonNull String packageName) {
        var state = RavenwoodVmState.getInstance();
        if (packageName.equals(state.getInstPackageName())) {
            if (mResourceApk != null) {
                return new File(mResourceApk);
            }
            // fall-through and use the default resources.
        } else if (packageName.equals(state.getTargetPackageName())) {
            if (mTargetResourceApk != null) {
                return new File(mTargetResourceApk);
            }
            // fall-through and use the default resources.
        } else if (packageName.equals(RavenwoodInternalUtils.ANDROID_PACKAGE_NAME)) {
            // fall-through and use the default resources.

        } else {
            throw makeUnknownPackageException(packageName);
        }
        return RAVENWOOD_EMPTY_RESOURCES_APK;
    }

    /** Reads a per-module environmental variable. */
    public String getEnvVar(String keyName, String defValue) {
        var value = System.getenv(keyName + "_" + getTestModuleName());
        if (value == null) {
            value = System.getenv(keyName);
        }
        if (value == null) {
            value = defValue;
        }
        return value;
    }

    /** Reads a per-module environmental boolean variable. */
    public boolean getBoolEnvVar(String keyName) {
        return getBoolEnvVar(keyName, false);
    }

    /**
     * Reads a per-module environmental boolean variable with a default value.
     */
    public boolean getBoolEnvVar(String keyName, boolean defValue) {
        return "1".equals(getEnvVar(keyName, defValue ? "1" : ""));
    }

    /**
     * Return if $RAVENWOOD_HIDE_DISABLED_TESTS is set to 1, in which case we don't show
     * @DisabledOnRavenwood tests in log or in atest output.
     */
    public boolean isHidingDisabledTests() {
        return getBoolEnvVar("RAVENWOOD_HIDE_DISABLED_TESTS") && !isDumpingTestsOnly();
    }

    /**
     * Returns a regex that can filter what tests to run.
     */
    public String getRunFilterRegex() {
        return getEnvVar("RAVENWOOD_FILTER_REGEX", null);
    }



    /**
     * If true, and when we're running disabled tests, a failure from a disabled test will be
     * reported as "skip" in the result.
     * (but it'll still be reported as "failure" in the test stats file.)
     */
    public boolean shouldReportFailedDisabledTestAsSkip() {
        return getBoolEnvVar("RAVENWOOD_REPORT_DISABLED_TESTS_AS_SKIP");
    }

    /**
     * If this is true, we skip all test methods, while still keeping the classes enabled.
     *
     * This is used to just dump all test names. If this is true, {@link #isHidingDisabledTests}
     * will always false.
     */
    public boolean isDumpingTestsOnly() {
        return getBoolEnvVar("RAVENWOOD_DUMP_TESTS_ONLY");
    }

    /**
     * @return method trace log level, when --method-enter/exit-hook is enbled.
     * 0: suppress.
     * 1: log method enter only
     * 2: (default) log method enter and exit.
     * 3: log method enter, exit and stacktrace.
     */
    public int getMethodTraceLogLevel() {
        return mMethodTraceLevel.get();
    }

    public static final int TRACE_LEVEL_NONE = 0;
    public static final int TRACE_LEVEL_ENTER = 1;
    public static final int TRACE_LEVEL_EXIT = 2;
    public static final int TRACE_LEVEL_STACK = 3;

    private final IntCache mMethodTraceLevel = IntCache.with(
            () -> getIntEnvVar("RAVENWOOD_METHOD_TRACE_LOG", TRACE_LEVEL_EXIT));

    private final IntCache mMaxBugreportsPerTest = IntCache.with(
            () -> getIntEnvVar("RAVENWOOD_MAX_BUGREPORTS_PER_TEST", 1));

    /**
     * Returns the maximum number of bugreports allowed per test method.
     */
    public int getMaxBugreportsPerTest() {
        return mMaxBugreportsPerTest.get();
    }

    private static final int DEFAULT_SLOW_TEST_BUGREPORT_TIMEOUT_SECONDS = 20;

    private final IntCache mSlowTestBugreportTimeoutSeconds = IntCache.with(() -> {
        if (RavenwoodImplUtils.isDebuggerAttached()) {
            // If the debugger is attached, never do it.
            return 0;
        }
        var valSec = System.getProperty("android.ravenwood.prop.slow_test_bugreport_sec");
        if (valSec != null && !valSec.isEmpty()) {
            try {
                return Integer.parseInt(valSec);
            } catch (NumberFormatException ignore) {
            }
        }
        return getIntEnvVar("RAVENWOOD_SLOW_TIMEOUT_SECONDS",
                DEFAULT_SLOW_TEST_BUGREPORT_TIMEOUT_SECONDS);
    });

    /**
     * If a test takes more time than this timeout, we'll dump all the thread stacks at this
     * timeout.
     *
     * Note, this timeout will _not_ stop the test, as there isn't really a clean way to do it.
     * It'll merely print stacktraces.
     *
     * Returns 0 if the timeout should be disabled.
     */
    public int getSlowTestBugreportTimeoutSeconds() {
        return mSlowTestBugreportTimeoutSeconds.get();
    }

    private static final int DEFAULT_DIE_TIMEOUT_SECONDS = 60 * 60 * 1; // 1 hour

    private final IntCache mDieTimeoutSeconds = IntCache.with(() -> {
        if (RavenwoodImplUtils.isDebuggerAttached()) {
            // If the debugger is attached, never do it.
            return 0;
        }
        var valSec = System.getProperty("android.ravenwood.prop.slow_test_die_sec");
        if (valSec != null && !valSec.isEmpty()) {
            try {
                return Integer.parseInt(valSec);
            } catch (NumberFormatException ignore) {
            }
        }
        return getIntEnvVar("RAVENWOOD_DIE_TIMEOUT_SECONDS", DEFAULT_DIE_TIMEOUT_SECONDS);
    });

    /**
     * If a test takes more time than this timeout, we'll dump all the thread stacks at this
     * timeout _and crash the current process_.
     *
     * Returns 0 if the timeout should be disabled.
     */
    public int getDieTimeoutSeconds() {
        return mDieTimeoutSeconds.get();
    }

    private static final int DEFAULT_SLOW_TEST_FAILURE_TIMEOUT_SECONDS = 5 * 60;

    private final IntCache mSlowTestFailureTimeoutSeconds = IntCache.with(() -> {
        var valSec = System.getProperty("android.ravenwood.prop.slow_test_sec");
        if (valSec != null && !valSec.isEmpty()) {
            try {
                return Integer.parseInt(valSec);
            } catch (NumberFormatException ignore) {
            }
        }
        return getIntEnvVar("RAVENWOOD_SLOW_TEST_FAILURE_TIMEOUT_SECONDS",
                DEFAULT_SLOW_TEST_FAILURE_TIMEOUT_SECONDS);
    });

    /**
     *  If a test took longer than this threshold, we report the test as a failure.
     *  Unlike the other timeouts
     *  ({@link #getSlowTestBugreportTimeoutSeconds} and {@link #getDieTimeoutSeconds}),
     *  which we use a BG thread to measure the timeout, we only run this check after each
     *  test completes. So if there's a test that's taking really long time, we can't detect it,
     *  and in the meantime, tradefed may detect a scoket timeout and report the whole test module
     *  as a failure, which is not ideal because ATH won't show useful test result.
     *
     *  TODO: For the above reason, we may wan to detect it using a BG thrad too, but doing so
     *  means we'd need to explicitly call JUnit test failure (and other) callbacks, so it may be
     *  tricker.
     */
    public int getSlowTestFailureTimeoutSeconds() {
        return mSlowTestFailureTimeoutSeconds.get();
    }

    /**
     * When calling a dump() method on the main thread, we use this timeout.
     */
    public int getDumpTimeoutSeconds() {
        return getIntEnvVar("RAVENWOOD_DUMP_TIMEOUT_SECONDS", 4);
    }

    private final BoolCache mIsOnCiServer = BoolCache.with(() ->
            "1".equals(System.getProperty("ravenwood.ci_mode"))
                    || getBoolEnvVar("RAVENWOOD_SIMULATE_CI_MODE"));

    /**
     * @return TRUE if we're running on the CI server. NOTE: We shouldn't change the behavior
     * on a local run and on a CI run, so we really shouldn't overuse it.
     */
    public boolean isOnCiServer() {
        return mIsOnCiServer.get();
    }

    /** Reads a per-module environmental int variable. */
    public int getIntEnvVar(String keyName, int defValue) {
        var v = getEnvVar(keyName, "");
        try {
            if (!v.isEmpty()) {
                return Integer.parseInt(v);
            }
        } catch (NumberFormatException ignore) {
        }
        return defValue;
    }

    /**
     * Reads a per-module environmental string variable, and split it with whitespace.
     * Default is an empty array;
     */
    public String[] getArrayEnvVar(String keyName) {
        var val = getEnvVar(keyName, "");
        if (val.isEmpty()) {
            return new String[0];
        }
        return val.split("\\s+");
    }

    /**
     * Default filename of the per-test {@link android.os.SystemProperties} override.
     */
    private static final String PER_TEST_SYSPROP = "ravenwood.sysprop";

    /**
     * @return Filename of the per-test {@link android.os.SystemProperties} override.
     * Default is {@link #PER_TEST_SYSPROP}.
     */
    public String perTestSyspropFile() {
        return System.getProperty("android.ravenwood.per_test_prop_file", PER_TEST_SYSPROP);
    }

    private final BoolCache mInAgent = BoolCache.with(() ->
            System.getenv("GEMINI_CLI") != null
            || System.getenv("ANTIGRAVITY_AGENT") != null
            || System.getenv("AI_AGENT") != null
    );

    /**
     * @return whether the test is running inside an AI agent environment.
     * Detected by checking if any of $GEMINI_CLI, $ANTIGRAVITY_AGENT, or $AI_AGENT is set.
     */
    public boolean isInAgent() {
        return mInAgent.get();
    }

    private final IntCache mLogFlushMode = IntCache.with(
            () -> getIntEnvVar("RAVENWOOD_LOG_FLUSH_MODE", 1));

    /**
     * Returns the log flush mode.
     * <ul>
     *   <li>0: no flushing</li>
     *   <li>1: auto (suppress flushing if output is not a TTY or if running in an agent)</li>
     *   <li>2: always flush</li>
     * </ul>
     * Read from $RAVENWOOD_LOG_FLUSH_MODE (default to 1).
     */
    public int getLogFlushMode() {
        return mLogFlushMode.get();
    }

    private final BoolCache mSkipExpectedFailureStack = BoolCache.with(() ->
            getBoolEnvVar("RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK")
    );

    /**
     * @return whether we want to skip the stack traces from expected failures
     * (to shrink log size).
     */
    public boolean shouldSkipExpectedFailureStack() {
        return mSkipExpectedFailureStack.get();
    }

    private final BoolCache mExcludeFlakyTests = BoolCache.with(() ->
            getBoolEnvVar("RAVENWOOD_EXCLUDE_FLAKY_TESTS")
    );

    private final BoolCache mExcludeLargeTests = BoolCache.with(() ->
            getBoolEnvVar("RAVENWOOD_EXCLUDE_LARGE_TESTS")
    );

    private final BoolCache mSkipBadTests = BoolCache.with(() ->
            getBoolEnvVar("RAVENWOOD_SKIP_BAD_TESTS")
    );

    /**
     * @return whether we want to exclude flaky tests.
     */
    public boolean isExcludingFlakyTests() {
        return mExcludeFlakyTests.get();
    }

    /**
     * @return whether we want to exclude large tests.
     */
    public boolean isExcludingLargeTests() {
        return mExcludeLargeTests.get();
    }

    /**
     * @return whether we want to skip known bad tests.
     */
    public boolean shouldSkipBadTests() {
        return mSkipBadTests.get();
    }

    private final IntCache mMaxAllowedWarnings = IntCache.with(
            () -> getIntEnvVar("RAVENWOOD_MAX_ALLOWED_WARNINGS", 10000));

    /**
     * If we detect more than this many warnings, we crash the process.
     */
    public int getMaxAllowedWarnings() {
        return mMaxAllowedWarnings.get();
    }

    private final IntCache mMaxTestAllowedWarnings = IntCache.with(
            () -> getIntEnvVar("RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS", 10));

    /**
     * If we detect more than this many warnings in a single test, we crash the process.
     */
    public int getMaxTestAllowedWarnings() {
        return mMaxTestAllowedWarnings.get();
    }

    /**
     * @return stat file "maker", which is set in a sharded run, to collect files from the
     * same module.
     */
    @Nullable
    public String getStatFileMarker() {
        return mStatFileMarker.get();
    }

    private final RefCache<String> mStatFileMarker = RefCache.with(
            () -> getEnvVar("RAVENWOOD_STAT_FILE_MARKER", null));

    /**
     * @return true if $RAVENWOOD_STATFILE_MARKER is set, in which case we assume it's a sharded
     * run.
     */
    public boolean isShardedRun() {
        return !TextUtils.isEmpty(mStatFileMarker.get());
    }

    /**
     * Determine the temporary directory path to use.
     */
    @VisibleForTesting
    public static String getDefaultTempDir(
            @Nullable String hostOut, @NonNull String defaultTempDir) {
        if (hostOut != null && !hostOut.isEmpty()) {
            return hostOut + "/ravenwood-temp";
        } else {
            return defaultTempDir;
        }
    }

    private static String getDefaultTempDir() {
        return getDefaultTempDir(System.getenv("ANDROID_HOST_OUT"),
                System.getProperty("java.io.tmpdir"));
    }

    /**
     * Gets the current PID from ProcessHandle but using reflections, because
     * ProcessHandle isn't visible to use at the build time.
     * (And Os.pid() isn't accessible until we load the native code.)
     *
     * @return the PID, or 123456 if it cannot be determined.
     */
    public static long getCurrentPid() {
        try {
            Class<?> processHandleClass = Class.forName("java.lang.ProcessHandle");
            Method currentMethod = processHandleClass.getMethod("current");
            Object processHandleInstance = currentMethod.invoke(null);
            Method pidMethod = processHandleClass.getMethod("pid");
            return (Long) pidMethod.invoke(processHandleInstance);

        } catch (Exception e) {
            Log.w(TAG, "java.lang.ProcessHandle.pid() not accessible: ", e);
            // ProcessHandle doesn't exist
            return 123456;
        }
    }
}
