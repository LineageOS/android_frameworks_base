/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.os.UserHandle.SYSTEM;

import static org.junit.Assert.assertThrows;

import android.annotation.Nullable;
import android.app.ActivityManager_ravenwood;
import android.app.RavenwoodAppDriver;
import android.app.UiAutomation_ravenwood;
import android.graphics.Typeface;
import android.icu.util.ULocale;
import android.os.Binder;
import android.os.Build;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.MessageQueue;
import android.os.Process_ravenwood;
import android.os.SystemProperties;
import android.provider.DeviceConfig_ravenwood;
import android.system.ErrnoException;
import android.system.Os;
import android.text.Hyphenator;
import android.util.Log;
import android.util.Log_ravenwood;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.compat.CompatibilityRules;
import com.android.internal.os.ApplicationSharedMemory;
import com.android.internal.os.RuntimeInit;
import com.android.ravenwood.OpenJdkWorkaround;
import com.android.ravenwood.RavenwoodRuntimeNative;
import com.android.ravenwood.common.RavenwoodInternalUtils;
import com.android.ravenwood.common.SneakyThrow;
import com.android.server.LocalServices;

import org.junit.runner.Description;
import org.mockito.internal.progress.ThreadSafeMockingProgress;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Responsible for initializing and the environment.
 */
public class RavenwoodDriver {
    public static final String TAG = RavenwoodInternalUtils.TAG;

    private RavenwoodDriver() {
    }

    /**
     * The following 2 PrintStreams is a backup of the original stdin/stdout streams.
     * System.out/err will be modified after calling {@link RuntimeInit#redirectLogStreams()}.
     */
    public static final PrintStream sRawStdOut = System.out;
    public static final PrintStream sRawStdErr = System.err;

    /**
     * The current directory when the test started.
     */
    private static final File sInitialDirectory;
    static {
        try {
            sInitialDirectory = new File(".").getCanonicalFile();
        } catch (IOException e) {
            throw new RuntimeException("Unable to get the current directory", e);
        }
    }

    private static final String LIBRAVENWOOD_INITIALIZER_NAME = "ravenwood_initializer";
    private static final String RAVENWOOD_NATIVE_RUNTIME_NAME = "ravenwood_runtime";

    private static final String ANDROID_LOG_TAGS = "ANDROID_LOG_TAGS";
    private static final String RAVENWOOD_ANDROID_LOG_TAGS = "RAVENWOOD_" + ANDROID_LOG_TAGS;


    // TODO: expose packCallingIdentity function in libbinder and use it directly
    // See: packCallingIdentity in frameworks/native/libs/binder/IPCThreadState.cpp
    static long packBinderIdentityToken(
            boolean hasExplicitIdentity, int callingUid, int callingPid) {
        long res = ((long) callingUid << 32) | callingPid;
        if (hasExplicitIdentity) {
            res |= (0x1 << 30);
        } else {
            res &= ~(0x1 << 30);
        }
        return res;
    }

    private static final Object sInitializationLock = new Object();

    @GuardedBy("sInitializationLock")
    private static boolean sInitialized = false;

    @GuardedBy("sInitializationLock")
    private static Throwable sExceptionFromGlobalInit;

    /**
     * Initialize the global environment.
     */
    public static void globalInitOnce() {
        synchronized (sInitializationLock) {
            if (!sInitialized) {
                // globalInitOnce() is called from class initializer, which cause
                // this method to be called recursively,
                sInitialized = true;

                // This is the first call.
                final long start = System.currentTimeMillis();
                try {
                    globalInitInner();
                } catch (Throwable th) {
                    var msg = "globalInit() failed";
                    Log.e(TAG, msg, th);

                    sExceptionFromGlobalInit = th;

                    // Take a bugreport, but do not kill-self.
                    // Killing the self process would be reported as "infra error" on ATH
                    // and that'd be misleading since it's actually a test issue.
                    // We need to throw and make the first test fail, and rethrow the same
                    // exception from all the subsequent tests.
                    RavenwoodBugreportManager.doBugreport(msg, Thread.currentThread(), th, false);

                    SneakyThrow.sneakyThrow(th);
                }
                final long end = System.currentTimeMillis();
                // TODO Show user/system time too
                Log.e(TAG, "globalInit() took " + (end - start) + "ms");
            } else {
                // Subsequent calls. If the first call threw, just throw the same error, to prevent
                // the test from running.
                if (sExceptionFromGlobalInit != null) {
                    Log.e(TAG, "globalInit() failed re-throwing the same exception",
                            sExceptionFromGlobalInit);

                    SneakyThrow.sneakyThrow(sExceptionFromGlobalInit);
                }

                // If an uncaught exception has been detected, don't run subsequent test classes.
                RavenwoodErrorHandler.maybeThrowUnrecoverableUncaughtException();
            }
        }
    }

    private static void globalInitInner() throws Exception {
        var timings = new RavenwoodTimingLogger("Ravenwood globalInitInner()");

        // We haven't initialized liblog yet, so directly write to System.out here.
        RavenwoodInternalUtils.log(TAG, "globalInitInner()");

        // Registering the exit hook to flush log.
        Runtime.getRuntime().addShutdownHook(new Thread(RavenwoodLogManager::flush));

        // Parse ravenwood properties and initialize the "environment".
        // This also unlocks the ability to use android.util.Log.
        RavenwoodEnvironment.init();
        Log_ravenwood.setLogLevels(getLogTags());
        timings.mark("Env & Log Init");

        // Set up global error handling infrastructure
        RavenwoodErrorHandler.init();
        timings.mark("ErrorHandler Init");

        // Wire up http/https handling to okhttp
        URL.setURLStreamHandlerFactory(protocol -> switch (protocol) {
            case "http" -> new com.android.okhttp.HttpHandler();
            case "https" -> new com.android.okhttp.HttpsHandler();
            default -> null;
        });

        // Some process-wide initialization:
        // - maybe redirect stdout/stderr
        // - override native system property functions
        var lib = RavenwoodInternalUtils.getJniLibraryPath(LIBRAVENWOOD_INITIALIZER_NAME);
        System.load(lib);
        RavenwoodRuntimeNative.reloadNativeLibrary(lib);
        timings.mark("Load ravenwood_initializer JNI");

        // Redirect stdout/stdin to the Log API.
        RuntimeInit.redirectLogStreams();
        timings.mark("Redirect Log Streams");

        dumpRavenwoodProperties();
        dumpCommandLineArgs();
        dumpEnvironment();
        dumpJavaProperties();
        dumpOtherInfo();
        timings.mark("Dumping Info (Env/Props)");

        // Disable the built-in HostRuntime
        System.setProperty("use_base_native_hostruntime", "false");

        // Make sure libravenwood_runtime is loaded.
        System.load(RavenwoodInternalUtils.getJniLibraryPath(RAVENWOOD_NATIVE_RUNTIME_NAME));
        timings.mark("Load ravenwood_runtime JNI");

        RavenwoodLogManager.refreshShouldAutoFlush();

        // We can start to use native code
        Log_ravenwood.sUseNativeCode = true;

        // Do the basic set up for the android sysprops.
        RavenwoodSystemProperties.initialize();
        timings.mark("SystemProperties Init");

        // Enable all log levels for native logging, until we'll have a way to change the native
        // side log level at runtime.
        // Do this after loading RAVENWOOD_NATIVE_RUNTIME_NAME (which backs Os.setenv()),
        // before loadFrameworkNativeCode() (which uses $ANDROID_LOG_TAGS).
        // This would also prevent libbase from crashing the process (b/381112373) because
        // the string format it accepts is very limited.
        try {
            Os.setenv("ANDROID_LOG_TAGS", "*:v", true);
        } catch (ErrnoException e) {
            throw new RuntimeException(e);
        }

        // Make sure libandroid_runtime is loaded.
        RavenwoodNativeLoader.loadFrameworkNativeCode();
        timings.mark("Load android_runtime JNI");

        // Integrity check.
        RavenwoodIntegrityChecker.onFrameworkNativeInitialized();

        // Start method logging.
        RavenwoodMethodCallLogger.getInstance().enable(sRawStdOut);

        // Touch some references early to ensure they're <clinit>'ed
        Objects.requireNonNull(Build.TYPE);
        Objects.requireNonNull(Build.VERSION.SDK);
        timings.mark("Misc Framework Init");

        // Fonts can only be initialized once
        Typeface.init();
        timings.mark("Typeface.init()");
        Typeface.loadPreinstalledSystemFontMap();
        timings.mark("Typeface.loadPreinstalledSystemFontMap()");
        Typeface.loadNativeSystemFonts();
        timings.mark("Typeface.loadNativeSystemFonts()");

        // Initialize Hyphenator
        Hyphenator.init();
        timings.mark("Hyphenator.init()");

        // Do it after the framework is initialized.
        dumpFrameworkInfo();

        // This will let AndroidJUnit4 use the original runner.
        System.setProperty("android.junit.runner",
                "androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner");

        assertMockitoVersion();

        LocalServices.removeAllServicesForTest();
        ActivityManager_ravenwood.init(SYSTEM.getIdentifier());

        // Start the main thread.
        var mainThread = new HandlerThread(RavenwoodEnvironment.MAIN_THREAD_NAME);
        mainThread.start();
        Looper.setMainLooperForTest(mainThread.getLooper());
        timings.mark("Main Thread & Services Init");

        // Initialize compatibility rules.
        CompatibilityRules.loadSystemRules();
        timings.mark("CompatibilityRules Init");

        // Initialize ApplicationSharedMemory
        initApplicationSharedMemory();
        timings.mark("ApplicationSharedMemory Init");

        // Start app lifecycle.
        RavenwoodAppDriver.init();
        timings.mark("AppDriver Init");

        // `pkill -USR2 -f tradefed-isolation.jar` will interrupt the test thread.
        final Thread testThread = Thread.currentThread();
        OpenJdkWorkaround.registerSignalHandler("USR2", () -> {
            sRawStdErr.println("-----SIGUSR2 HANDLER-----");
            testThread.interrupt();
        });

        timings.dump(TAG);
    }

    /**
     * Get log tags from environmental variable.
     */
    @Nullable
    private static String getLogTags() {
        var logTags = System.getenv(RAVENWOOD_ANDROID_LOG_TAGS);
        if (logTags == null) {
            logTags = System.getenv(ANDROID_LOG_TAGS);
        }
        return logTags;
    }

    /**
     * Partially reset and reinitialize some global state before each test class invocation
     */
    public static void initForRunner() {
        UiAutomation_ravenwood.reset();
        Process_ravenwood.reset();
        DeviceConfig_ravenwood.reset();
        Binder.restoreCallingIdentity(
                RavenwoodEnvironment.getInstance().getDefaultCallingIdentity());

        // The following 2 resets only affect mocks on the test thread. We might need to do
        // something for other threads, but let's deal with that when actual issues arise.
        //
        // In theory these resets are unnecessary (as indicated by ThreadSafeMockingProgress
        // being in the org.mockito.internal package), however when running tests with
        // RAVENWOOD_RUN_DISABLED_TESTS=1, Mockito's internal errors may cause itself to be
        // left in an invalid state, which prevents any subsequent usage of Mockito on the same
        // thread. These mocking progress resets are the least hacky way to recover from that
        // situation, albeit still hacky in nature due to the fact that we are poking into
        // Mockito internal APIs.
        ThreadSafeMockingProgress.mockingProgress().clearListeners();
        ThreadSafeMockingProgress.mockingProgress().reset();

        SystemProperties.clearChangeCallbacksForTest();
    }

    /**
     * Called when a test method is about to be started.
     */
    public static void enterTestMethod(Description description) {
        // TODO(b/375272444): this is a hacky workaround to ensure binder identity
        Binder.restoreCallingIdentity(
                RavenwoodEnvironment.getInstance().getDefaultCallingIdentity());
    }

    private static final String MOCKITO_ERROR = "FATAL: Unsupported Mockito detected!"
            + " Your test or its dependencies use one of the \"mockito-target-*\""
            + " modules as static library, which is unusable on host side."
            + " Please switch over to use \"mockito-ravenwood-prebuilt\" as shared library, or"
            + " as a last resort, set `ravenizer: { strip_mockito: true }` in your test module.";

    /**
     * Assert the Mockito version at runtime to ensure no incorrect Mockito classes are loaded.
     */
    private static void assertMockitoVersion() {
        // DexMaker should not exist
        assertThrows(
                MOCKITO_ERROR,
                ClassNotFoundException.class,
                () -> Class.forName("com.android.dx.DexMaker"));
        // Mockito 2 should not exist
        assertThrows(
                MOCKITO_ERROR,
                ClassNotFoundException.class,
                () -> Class.forName("org.mockito.Matchers"));
    }

    private static void dumpCommandLineArgs() {
        StringBuilder sb = new StringBuilder();
        sb.append("JVM arguments:\n");
        for (var arg : RavenwoodImplUtils.getJvmArguments()) {
            sb.append("  ").append(arg).append("\n");
        }
        Log.i(TAG, sb.toString().trim());
    }

    private static void dumpRavenwoodProperties() {
        var env = RavenwoodEnvironment.getInstance();
        var state = RavenwoodVmState.getInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("Ravenwood properties:\n");
        sb.append("  moduleName=").append(env.getTestModuleName()).append("\n");
        sb.append("  targetPackageName=").append(env.getTargetPackageName()).append("\n");
        sb.append("  testPackageName=").append(env.getInstPackageName()).append("\n");
        sb.append("  targetSdkLevel=").append(state.getTargetSdkVersion()).append("\n");
        sb.append("  Exp-API=").append(RavenwoodExperimentalApiChecker.isExperimentalApiEnabled()
                ? "enabled" : "disabled").append("\n");
        Log.i(TAG, sb.toString().trim());
    }

    private static void dumpJavaProperties() {
        Log.i(TAG, "JVM properties:\n" + dumpMapToString(System.getProperties()).trim());
    }

    private static void dumpEnvironment() {
        java.util.Map<String, String> filteredEnv = System.getenv().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("ANDROID_")
                        || entry.getKey().startsWith("RAVENWOOD_"))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (oldValue, newValue) -> newValue,
                        HashMap::new
                ));
        Log.i(TAG, "Environment:\n" + dumpMapToString(filteredEnv).trim());
    }

    private static String dumpMapToString(java.util.Map<?, ?> map) {
        StringBuilder sb = new StringBuilder();
        for (var key : map.keySet().stream().sorted().toList()) {
            sb.append("  ").append(key).append("=").append(map.get(key)).append("\n");
        }
        return sb.toString();
    }

    private static void dumpOtherInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("Other key information:\n");
        var jloc = Locale.getDefault();
        sb.append("  java.util.Locale=").append(jloc)
                .append(" / ").append(jloc.toLanguageTag()).append("\n");
        var uloc = ULocale.getDefault();
        sb.append("  android.icu.util.ULocale=").append(uloc)
                .append(" / ").append(uloc.toLanguageTag()).append("\n");

        var jtz = java.util.TimeZone.getDefault();
        sb.append("  java.util.TimeZone=").append(jtz.getDisplayName())
                .append(" / ").append(jtz).append("\n");

        var itz = android.icu.util.TimeZone.getDefault();
        sb.append("  android.icu.util.TimeZone=").append(itz.getDisplayName())
                .append(" / ").append(itz).append("\n");
        Log.i(TAG, sb.toString().trim());
    }

    /**
     * Dump all non-daemon threads to help detect leaks.
     */
    public static void dumpNonDaemonThreads() {
        Thread current = Thread.currentThread();
        java.util.List<Thread> leaked = new java.util.ArrayList<>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (!t.isDaemon() && t != current) {
                leaked.add(t);
            }
        }
        if (!leaked.isEmpty()) {
            Log.w(TAG, "Active non-daemon threads after test class finished:");
            for (Thread t : leaked) {
                Log.w(TAG, "  Thread: " + t.getName() + " (state=" + t.getState() + ")");
            }
        }
    }

    private static void dumpFrameworkInfo() {
        Log.i(TAG, "MessageQueue implementation=" + MessageQueue.getImplName());
    }

    private static void initApplicationSharedMemory() throws IOException {
        // We need to create a mutable instance (gcInstance) first because we cannot
        // directly create a read-only shared memory region. We use this mutable instance
        // to obtain a read-only file descriptor, which is then used to initialize the
        // process-global read-only sInstance. The mutable gcInstance is closed immediately
        // after as it is no longer needed.
        ApplicationSharedMemory gcInstance = ApplicationSharedMemory.create();
        ApplicationSharedMemory.setInstance(ApplicationSharedMemory.fromFileDescriptor(
                        gcInstance.getReadOnlyFileDescriptor(), /* mutable= */ false));
        gcInstance.close();
    }
}
