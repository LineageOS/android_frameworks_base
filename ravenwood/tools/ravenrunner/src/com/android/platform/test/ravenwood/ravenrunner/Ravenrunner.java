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

import com.google.common.annotations.VisibleForTesting;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Main entry point for the ravenrunner parallel test runner.
 */
public class Ravenrunner {

    private static final boolean IS_TESTING = "1".equals(System.getenv("RAVENRUNNER_TESTING"));

    private static final int DEFAULT_CLASS_TIMEOUT_SEC = 300;

    private static volatile String sStatFileMarker = null;

    static final RavenrunnerState sState = new RavenrunnerState();

    private static volatile CommandLineParser.ColorMode sColorMode =
            CommandLineParser.ColorMode.AUTO;

    private static final String ANSI_RESET = "\u001B[0m";
    private static final String ANSI_BOLD_GREEN = "\u001B[1;32m";
    private static final String ANSI_BOLD_YELLOW = "\u001B[1;33m";
    private static final String ANSI_BOLD_RED = "\u001B[1;31m";
    private static final String ANSI_BOLD_CYAN = "\u001B[1;36m";
    private static final String ANSI_CYAN = "\u001B[36m";
    private static final String ANSI_GRAY = "\u001B[90m";

    private static boolean shouldUseColor() {
        switch (sColorMode) {
            case ALWAYS:
                return true;
            case NEVER:
                return false;
            case AUTO:
            default:
                return TerminalUtils.isStdoutTerminal();
        }
    }

    private static String color(String text, String ansiCode) {
        if (shouldUseColor()) {
            return ansiCode + text + ANSI_RESET;
        }
        return text;
    }

    private static String unescapeJson(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case '"': sb.append('"'); i++; break;
                    case '\\': sb.append('\\'); i++; break;
                    case 'b': sb.append('\b'); i++; break;
                    case 'f': sb.append('\f'); i++; break;
                    case 'n': sb.append('\n'); i++; break;
                    case 'r': sb.append('\r'); i++; break;
                    case 't': sb.append('\t'); i++; break;
                    case 'u':
                        if (i + 5 < s.length()) {
                            String hex = s.substring(i + 2, i + 6);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 5;
                            } catch (NumberFormatException e) {
                                sb.append(ch);
                            }
                        } else {
                            sb.append(ch);
                        }
                        break;
                    default:
                        sb.append(ch);
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /**
     * Main execution loop of the runner. Parses args, builds targets, scans tests,
     * executes them concurrently, and prints the final summary.
     *
     * @param args Command-line arguments.
     */
    public static void main(String[] args) throws IOException {
        CommandLineParser parser = new CommandLineParser();
        try {
            parser.parse(args);
        } catch (CommandLineParseException e) {
            System.err.println("Error: " + e.getMessage());
            System.err.println();
            CommandLineParser.printHelp();
            System.exit(1);
        }

        if (parser.showBashCompletion()) {
            BashCompletionGenerator.printScript();
            System.exit(0);
        }

        if (parser.showHelp()) {
            CommandLineParser.printHelp();
            System.exit(0);
        }

        List<TestTarget> targets = parser.getTargets();
        int sharding = parser.getSharding();
        if (sharding > 1) {
            sStatFileMarker =
                    "x" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + "x";
        } else {
            sStatFileMarker = null;
        }
        sState.mShowLogPath = parser.showLogPath();
        sColorMode = parser.getColorMode();
        sState.mSummaryOnly = parser.isSummaryOnly();
        if (sState.mSummaryOnly) {
            sColorMode = CommandLineParser.ColorMode.NEVER;
        }

        int classTimeout = DEFAULT_CLASS_TIMEOUT_SEC;
        Integer cmdTimeout = parser.getClassTimeout();
        if (cmdTimeout != null) {
            classTimeout = cmdTimeout;
        } else {
            String envTimeout = System.getenv("RAVENRUNNER_CLASS_TIMEOUT");
            if (envTimeout != null) {
                try {
                    classTimeout = Integer.parseInt(envTimeout);
                    if (classTimeout <= 0) {
                        System.err.println("Warning: Invalid RAVENRUNNER_CLASS_TIMEOUT value: "
                                + envTimeout + ". Using default "
                                + DEFAULT_CLASS_TIMEOUT_SEC + "s.");
                        classTimeout = DEFAULT_CLASS_TIMEOUT_SEC;
                    }
                } catch (NumberFormatException e) {
                    System.err.println("Warning: Invalid RAVENRUNNER_CLASS_TIMEOUT value: "
                            + envTimeout + ". Using default "
                            + DEFAULT_CLASS_TIMEOUT_SEC + "s.");
                    classTimeout = DEFAULT_CLASS_TIMEOUT_SEC;
                }
            }
        }
        sState.mClassTimeoutSeconds = classTimeout;

        Boolean progressEnabled = parser.getProgressEnabled();
        sState.mProgressEnabled = (progressEnabled != null)
                ? progressEnabled : TerminalUtils.isStdoutTerminal();
        if (sState.mSummaryOnly || (sState.mProgressEnabled && (System.getenv("GEMINI_CLI") != null
                || System.getenv("ANTIGRAVITY_AGENT") != null
                || System.getenv("AI_AGENT") != null))) {
            sState.mProgressEnabled = false;
        }
        log("Progress bar enabled: " + sState.mProgressEnabled);
        sState.mProgressOpsEnabled = sState.mProgressEnabled
                && (TerminalUtils.isStdoutTerminal() || IS_TESTING);

        boolean shouldBuild = parser.shouldBuild();
        boolean shouldRun = parser.shouldRun();

        String androidBuildTop = System.getenv("ANDROID_BUILD_TOP");
        if (shouldBuild && androidBuildTop == null) {
            System.err.println("Error: ANDROID_BUILD_TOP environment variable not set.");
            System.exit(1);
        }

        String hostOutTestcases = System.getenv("ANDROID_HOST_OUT_TESTCASES");
        if (hostOutTestcases == null) {
            if (androidBuildTop != null) {
                hostOutTestcases = androidBuildTop + "/out/host/linux-x86/testcases";
            } else {
                System.err.println("Error: ANDROID_HOST_OUT_TESTCASES environment variable not set "
                        + "and ANDROID_BUILD_TOP is not set.");
                System.exit(1);
            }
        }

        File hostOutTestcasesDir = new File(hostOutTestcases);

        boolean isFromEnv = System.getenv("RAVENRUNNER_LOG_DIR") != null
                && !System.getenv("RAVENRUNNER_LOG_DIR").isEmpty();
        sState.mLogDir = createLogDir();
        if (isFromEnv) {
            log(color("Ravenrunner log dir (from $RAVENRUNNER_LOG_DIR): file://"
                    + sState.mLogDir.getAbsolutePath(), ANSI_BOLD_CYAN));
        } else {
            log(color("Ravenrunner log dir: file://"
                    + sState.mLogDir.getAbsolutePath(), ANSI_BOLD_CYAN));
        }

        File ravenrunnerJar = getRavenrunnerJarFile();
        long initialJarLastModified = (ravenrunnerJar != null && ravenrunnerJar.exists())
                ? ravenrunnerJar.lastModified() : -1;

        // Build phase
        if (shouldBuild) {
            SoongBuilder builder = new SoongBuilder(androidBuildTop, sState.mLogDir, IS_TESTING);
            if (!builder.build(targets, parser.buildRavenwoodRuntime())) {
                System.exit(3);
            }
        }

        if (!shouldRun) {
            System.out.println("Build successful. Skipping tests as requested.");
            System.exit(0);
        }

        if (shouldBuild && ravenrunnerJar != null && ravenrunnerJar.exists()) {
            long newLastModified = ravenrunnerJar.lastModified();
            if (initialJarLastModified != -1 && newLastModified != initialJarLastModified) {
                restartSelf(args);
            }
        }

        File runtimeDir = new File(hostOutTestcasesDir, "ravenwood-runtime");
        if (!runtimeDir.exists()) {
            System.err.println("Error: Ravenwood runtime directory not found: "
                    + runtimeDir.getAbsolutePath());
            System.exit(1);
        }

        // Validate targets exist after build
        validateTargetsExist(hostOutTestcasesDir, targets);

        File runnerLogFile = new File(sState.mLogDir, "ravenrunner.log");
        try {
            sState.mLogWriter = new PrintWriter(new FileWriter(runnerLogFile, true));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (sState.mLogWriter != null) {
                    sState.mLogWriter.close();
                }
            }));
        } catch (IOException e) {
            System.err.println("Warning: Failed to create ravenrunner.log: " + e.getMessage());
        }

        // Setup special terminal mode right before starting the test
        setupTerminalMode(sharding);

        final AtomicBoolean allPassed = new AtomicBoolean(true);

        // Scan phase
        TestScanner scanner = new TestScanner(
                hostOutTestcasesDir, sState.mLogDir, runtimeDir, sharding, IS_TESTING,
                sState.mSummaryOnly);
        List<TestTask> tasks = scanner.scan(targets, allPassed);

        sState.mTotalClasses = tasks.size();

        if (tasks.isEmpty()) {
            log("No tests to run.");
            System.exit(allPassed.get() ? 0 : 1);
        }



        // Execution phase
        if (parser.isProcessReuseEnabled()) {
            runTestsWithProcessReuse(tasks, sharding, allPassed);
        } else {
            runTests(tasks, sharding, allPassed);
        }

        // Print final summary
        cleanupProgressBar();

        if (sStatFileMarker != null) {
            collectStatFiles(androidBuildTop, sStatFileMarker, targets);
        }

        log("");
        log(color("All tests finished!!", ANSI_BOLD_CYAN));

        // Print sorted summary
        printSummary(allPassed.get());
    }

    @VisibleForTesting
    static File getDefaultLogBaseDir(String hostOut) {
        if (hostOut != null && !hostOut.isEmpty()) {
            return new File(hostOut, "ravenwood-temp/ravenrunner/logs");
        } else {
            return new File("/tmp/ravenrunner/logs");
        }
    }

    private static File createLogDir() {
        String envLogDir = System.getenv("RAVENRUNNER_LOG_DIR");
        if (envLogDir != null && !envLogDir.isEmpty()) {
            File logDir = new File(envLogDir);
            if (logDir.exists() || logDir.mkdirs()) {
                return logDir;
            }
        }
        File logBaseDir = getDefaultLogBaseDir(System.getenv("ANDROID_HOST_OUT"));
        String timestamp = new SimpleDateFormat("yyyy-MM-dd-HH-mm-ss").format(new Date());
        String uniqueId = UUID.randomUUID().toString().substring(0, 8);
        File logDir = new File(logBaseDir, timestamp + "-" + uniqueId);
        if (!logDir.mkdirs()) {
            System.err.println("Failed to create log directory: " + logDir.getAbsolutePath());
            System.exit(1);
        }
        return logDir;
    }

    private static void validateTargetsExist(File hostOutTestcasesDir, List<TestTarget> targets) {
        for (TestTarget target : targets) {
            File jarFile = new File(hostOutTestcasesDir,
                    target.mModuleName + "/" + target.mModuleName + ".jar");
            if (!jarFile.exists()) {
                System.err.println("Error: Jar file not found for module "
                        + target.mModuleName + ": " + jarFile.getAbsolutePath());
                System.exit(2);
            }
            File configFile = new File(hostOutTestcasesDir,
                    target.mModuleName + "/" + target.mModuleName + ".config");
            if (!configFile.exists()) {
                System.err.println("Error: Config file not found for module "
                        + target.mModuleName + ": " + configFile.getAbsolutePath());
                System.exit(2);
            }
        }
    }

    private static void runTests(List<TestTask> tasks, int sharding, AtomicBoolean allPassed) {
        log("Running " + tasks.size() + " test classes with sharding=" + sharding);
        if (IS_TESTING) {
            System.out.println("#RAVENRUNNER-UNSTABLE-START");
        }
        ExecutorService executor = Executors.newFixedThreadPool(sharding);
        try {
            List<Future<Boolean>> futures = executor.invokeAll(tasks);
            for (Future<Boolean> future : futures) {
                try {
                    if (!future.get()) {
                        allPassed.set(false);
                    }
                } catch (Exception e) {
                    logErr("Error getting test result: " + e.getMessage());
                    allPassed.set(false);
                }
            }
        } catch (InterruptedException e) {
            logErr("Execution interrupted: " + e.getMessage());
            allPassed.set(false);
        } finally {
            executor.shutdown();
        }
        if (IS_TESTING) {
            if (sState.mProgressOpsEnabled) {
                System.out.println();
            }
            System.out.println("#RAVENRUNNER-UNSTABLE-END");
        }
    }

    private static void runTestsWithProcessReuse(List<TestTask> tasks, int sharding,
            AtomicBoolean allPassed) {
        log("Running " + tasks.size() + " test classes with process reuse and sharding="
                + sharding);
        if (IS_TESTING) {
            System.out.println("#RAVENRUNNER-UNSTABLE-START");
        }
        Map<String, ConcurrentLinkedQueue<TestTask>> moduleQueues = new ConcurrentHashMap<>();
        List<String> moduleNames = new ArrayList<>();
        for (TestTask task : tasks) {
            moduleQueues.computeIfAbsent(task.mModuleName, k -> {
                synchronized (moduleNames) {
                    if (!moduleNames.contains(k)) {
                        moduleNames.add(k);
                    }
                }
                return new ConcurrentLinkedQueue<>();
            }).add(task);
        }

        int totalWorkers = Math.min(sharding, tasks.size());
        ExecutorService executor = Executors.newFixedThreadPool(totalWorkers);
        List<Future<Void>> futures = new ArrayList<>();
        Map<String, AtomicInteger> workerCounters = new ConcurrentHashMap<>();
        for (String mod : moduleNames) {
            workerCounters.put(mod, new AtomicInteger(0));
        }
        AtomicInteger moduleIndex = new AtomicInteger(0);

        for (int i = 0; i < totalWorkers; i++) {
            futures.add(executor.submit(() -> {
                SubprocessHandle activeSubprocess = null;
                try {
                    while (true) {
                        TestTask nextTask = null;
                        if (activeSubprocess != null) {
                            ConcurrentLinkedQueue<TestTask> queue =
                                    moduleQueues.get(activeSubprocess.mModuleName);
                            if (queue != null) {
                                nextTask = queue.poll();
                            }
                            if (nextTask == null) {
                                activeSubprocess.close();
                                activeSubprocess = null;
                            }
                        }

                        if (activeSubprocess == null) {
                            int numModules = moduleNames.size();
                            for (int m = 0; m < numModules; m++) {
                                int idx = Math.abs(moduleIndex.getAndIncrement()) % numModules;
                                String candidateModule = moduleNames.get(idx);
                                ConcurrentLinkedQueue<TestTask> queue =
                                        moduleQueues.get(candidateModule);
                                if (queue != null && !queue.isEmpty()) {
                                    nextTask = queue.poll();
                                    if (nextTask != null) {
                                        break;
                                    }
                                }
                            }
                        }

                        if (nextTask == null) {
                            break;
                        }

                        if (activeSubprocess == null || !activeSubprocess.mModuleName.equals(
                                nextTask.mModuleName)) {
                            if (activeSubprocess != null) {
                                activeSubprocess.close();
                                activeSubprocess = null;
                            }
                            int workerId = workerCounters.get(nextTask.mModuleName)
                                    .incrementAndGet();
                            activeSubprocess = SubprocessHandle.start(
                                    nextTask.mModuleName, nextTask.mTestJar, nextTask.mLogDir,
                                    nextTask.mRuntimeDir, workerId);
                        }

                        boolean pass = executeTaskOnSubprocess(activeSubprocess, nextTask);
                        if (!pass) {
                            allPassed.set(false);
                        }
                        if (!activeSubprocess.isAlive()) {
                            activeSubprocess = null;
                        }
                    }
                } catch (Exception e) {
                    logErr("Error in reusable worker thread: " + e.getMessage());
                    e.printStackTrace();
                    allPassed.set(false);
                } finally {
                    if (activeSubprocess != null) {
                        activeSubprocess.close();
                    }
                }
                return null;
            }));
        }

        for (Future<Void> f : futures) {
            try {
                f.get();
            } catch (Exception e) {
                logErr("Error getting worker result: " + e.getMessage());
                allPassed.set(false);
            }
        }
        executor.shutdown();

        if (IS_TESTING) {
            if (sState.mProgressOpsEnabled) {
                System.out.println();
            }
            System.out.println("#RAVENRUNNER-UNSTABLE-END");
        }
    }

    static class ClassResultCounts {
        int mPassed = 0;
        int mFailed = 0;
        int mSkipped = 0;
    }

    enum EventResult {
        CONTINUE,
        CLASS_FINISH,
        PROCESS_FINISH,
    }

    static EventResult processTestEvent(String line, String moduleName, String className,
            ActiveClassStatus status, ClassResultCounts counts, RavenrunnerState state) {
        String event = getJsonKeyValue(line, "event");
        if (event == null) {
            return EventResult.CONTINUE;
        }
        switch (event) {
            case "process-start":
                if (state.mStartedModules.add(moduleName)) {
                    log("Module start: " + moduleName);
                }
                break;
            case "class-start":
                break;
            case "test-start":
                String method = getJsonKeyValue(line, "method");
                if (status != null) {
                    status.mCurrentMethod = method;
                    updateProgress(state);
                }
                log(moduleName + ":" + className + "#" + method + " "
                        + color("STARTED", ANSI_CYAN));
                break;
            case "test-finish":
                method = getJsonKeyValue(line, "method");
                String result = getJsonKeyValue(line, "result");
                if ("pass".equals(result)) {
                    state.mPassedTestsCount.incrementAndGet();
                } else if ("failure".equals(result)) {
                    state.mFailedTestsCount.incrementAndGet();
                }
                if (status != null) {
                    status.mCurrentMethod = null;
                    if ("pass".equals(result)) {
                        status.mPassed++;
                    } else if ("failure".equals(result)) {
                        status.mFailed++;
                    } else if ("skip".equals(result)) {
                        status.mSkipped++;
                    }
                    updateProgress(state);
                }
                if ("pass".equals(result)) {
                    counts.mPassed++;
                    log(moduleName + ":" + className + "#" + method + " "
                            + color("PASSED", ANSI_BOLD_GREEN));
                } else if ("failure".equals(result)) {
                    counts.mFailed++;
                    synchronized (sLogLock) {
                        log(moduleName + ":" + className + "#" + method + " "
                                + color("FAILED", ANSI_BOLD_RED));
                        state.mFailedTests.add(moduleName + ":" + className + "#" + method);
                        String stack = getJsonKeyValue(line, "stack");
                        if (stack != null) {
                            log("STACKTRACE:");
                            log(unescapeJson(stack));
                        }
                    }
                } else if ("skip".equals(result)) {
                    counts.mSkipped++;
                    log(moduleName + ":" + className + "#" + method + " "
                            + color("SKIPPED", ANSI_BOLD_YELLOW));
                }
                break;
            case "class-finish":
                return EventResult.CLASS_FINISH;
            case "process-finish":
                return EventResult.PROCESS_FINISH;
        }
        return EventResult.CONTINUE;
    }

    static EventResult processTestEvent(String line, String moduleName, String className,
            ActiveClassStatus status, ClassResultCounts counts) {
        return processTestEvent(line, moduleName, className, status, counts, sState);
    }

    static void handleAbnormalTermination(String moduleName, String className,
            File logFile, boolean timedOut, RavenrunnerState state) {
        if (timedOut) {
            String timeoutLine = String.format("%s:%s TIMEOUT!!  file://%s",
                    moduleName, className, logFile.getAbsolutePath());
            timeoutLine = color(timeoutLine, ANSI_BOLD_RED);
            log(timeoutLine);
            state.mSummaryLines.add(timeoutLine);
            state.mTimedOutClasses.add(moduleName + ":" + className);
        } else {
            String crashLine = String.format("%s:%s CRASH!!  file://%s",
                    moduleName, className, logFile.getAbsolutePath());
            crashLine = color(crashLine, ANSI_BOLD_RED);
            log(crashLine);
            state.mSummaryLines.add(crashLine);
            state.mCrashedClasses.add(moduleName + ":" + className);
        }
    }

    static void handleAbnormalTermination(String moduleName, String className,
            File logFile, boolean timedOut) {
        handleAbnormalTermination(moduleName, className, logFile, timedOut, sState);
    }

    static void printClassSummary(String moduleName, String className,
            ClassResultCounts counts, File logFile, RavenrunnerState state) {
        String passedLabel = color("PASSED", counts.mPassed > 0 ? ANSI_BOLD_GREEN : ANSI_GRAY);
        String failedLabel = color("FAILED", counts.mFailed > 0 ? ANSI_BOLD_RED : ANSI_GRAY);
        String skippedLabel = color("SKIPPED", counts.mSkipped > 0 ? ANSI_BOLD_YELLOW : ANSI_GRAY);

        String summary = String.format("%s:%s %s: %d %s: %d %s: %d",
                moduleName, className, passedLabel, counts.mPassed,
                failedLabel, counts.mFailed, skippedLabel, counts.mSkipped);
        if (state.mShowLogPath) {
            summary += "\n    file://" + logFile.getAbsolutePath();
        }
        log(summary);
        state.mSummaryLines.add(summary);
    }

    static void printClassSummary(String moduleName, String className,
            ClassResultCounts counts, File logFile) {
        printClassSummary(moduleName, className, counts, logFile, sState);
    }

    static void finishClassProgress(String className, RavenrunnerState state) {
        if (state.mProgressOpsEnabled) {
            removeActiveClass(className, state);
            updateProgress(state);
        }
    }

    static void finishClassProgress(String className) {
        finishClassProgress(className, sState);
    }

    private static boolean executeTaskOnSubprocess(SubprocessHandle handle, TestTask task) {
        String moduleName = task.mModuleName;
        String className = task.mClassName;
        String methodFilter = task.mMethodFilter;
        File logFile = handle.mLogFile;

        if (sState.mProgressOpsEnabled) {
            sState.mActiveClasses.put(className, new ActiveClassStatus(moduleName, className));
            updateProgress();
        }
        try {
            StringBuilder cmdJson = new StringBuilder();
            cmdJson.append("{\"command\":\"run\", \"class\":\"").append(className).append("\"");
            if (methodFilter != null && !methodFilter.isEmpty() && !"null".equals(methodFilter)) {
                cmdJson.append(", \"method\":\"").append(methodFilter).append("\"");
            }
            cmdJson.append("}");

            try {
                handle.mStdinWriter.write(cmdJson.toString());
                handle.mStdinWriter.newLine();
                handle.mStdinWriter.flush();
            } catch (IOException e) {
                logErr("Failed to send command to worker: " + e.getMessage());
                handle.markDead();
                return false;
            }

            final AtomicBoolean finished = new AtomicBoolean(false);
            final AtomicBoolean timedOut = new AtomicBoolean(false);
            Thread watchdog = new Thread(() -> {
                try {
                    Thread.sleep(sState.mClassTimeoutSeconds * 1000L);
                    if (!finished.get()) {
                        timedOut.set(true);
                        handle.markDead();
                    }
                } catch (InterruptedException e) {
                    // Completed normally
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();

            ClassResultCounts counts = new ClassResultCounts();
            boolean sawClassFinish = false;
            ActiveClassStatus status = sState.mProgressOpsEnabled
                    ? sState.mActiveClasses.get(className) : null;

            try {
                String line;
                while ((line = handle.mFifoReader.readLine()) != null) {
                    EventResult ev = processTestEvent(
                            line, moduleName, className, status, counts);
                    if (ev == EventResult.CLASS_FINISH) {
                        sawClassFinish = true;
                        break;
                    } else if (ev == EventResult.PROCESS_FINISH) {
                        break;
                    }
                }
            } catch (IOException e) {
                // Read failure (process crashed or watchdog killed it)
            } finally {
                finished.set(true);
                watchdog.interrupt();
            }

            if (!sawClassFinish) {
                handle.markDead();
                handleAbnormalTermination(moduleName, className, logFile, timedOut.get());
                return false;
            }

            if (counts.mPassed == 0 && counts.mFailed == 0 && counts.mSkipped == 0) {
                return true;
            }

            printClassSummary(moduleName, className, counts, logFile);
            return (counts.mFailed == 0);
        } finally {
            finishClassProgress(className);
        }
    }

    private static class SubprocessHandle {
        final String mModuleName;
        final Process mProcess;
        final File mPipeFile;
        final File mLogFile;
        final BufferedWriter mStdinWriter;
        final BufferedReader mFifoReader;
        private volatile boolean mAlive = true;

        SubprocessHandle(String moduleName, Process process, File pipeFile, File logFile,
                BufferedWriter stdinWriter, BufferedReader fifoReader) {
            mModuleName = moduleName;
            mProcess = process;
            mPipeFile = pipeFile;
            mLogFile = logFile;
            mStdinWriter = stdinWriter;
            mFifoReader = fifoReader;
        }

        boolean isAlive() {
            return mAlive && mProcess.isAlive();
        }

        void markDead() {
            mAlive = false;
            mProcess.destroyForcibly();
            try {
                mStdinWriter.close();
            } catch (IOException e) {
                // ignore
            }
            try {
                mFifoReader.close();
            } catch (IOException e) {
                // ignore
            }
            if (mPipeFile.exists()) {
                mPipeFile.delete();
            }
        }

        void close() {
            if (!isAlive()) {
                markDead();
                return;
            }
            try {
                mStdinWriter.write("{\"command\":\"exit\"}");
                mStdinWriter.newLine();
                mStdinWriter.flush();
            } catch (IOException e) {
                // ignore
            }
            try {
                String line;
                while ((line = mFifoReader.readLine()) != null) {
                    if ("process-finish".equals(getJsonKeyValue(line, "event"))) {
                        break;
                    }
                }
            } catch (IOException e) {
                // ignore
            }
            try {
                mProcess.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                // ignore
            }
            markDead();
        }

        static SubprocessHandle start(String moduleName, File testJar, File logDir,
                File runtimeDir, int workerId) throws Exception {
            File logFile = new File(logDir, moduleName + "_worker_" + workerId + ".log");
            String logHeader = "Starting reuse worker " + moduleName + " (#" + workerId + ")";
            StartedSubprocess sub = startSubprocess(moduleName, testJar, runtimeDir, logFile,
                    logHeader, Collections.singletonList("--process-reuse"), null);

            BufferedWriter stdinWriter = new BufferedWriter(
                    new OutputStreamWriter(sub.mProcess.getOutputStream()));

            FileReader fr = new FileReader(sub.mPipeFile);
            sub.markReaderOpened();
            sub.mWatchdog.interrupt();
            BufferedReader fifoReader = new BufferedReader(fr);

            SubprocessHandle handle = new SubprocessHandle(
                    moduleName, sub.mProcess, sub.mPipeFile, logFile, stdinWriter, fifoReader);

            String line = fifoReader.readLine();
            if (line != null && "process-start".equals(getJsonKeyValue(line, "event"))) {
                if (sState.mStartedModules.add(moduleName)) {
                    log("Module start: " + moduleName);
                }
            } else {
                handle.markDead();
                throw new IOException("Worker failed to emit process-start handshake. Log: file://"
                        + logFile.getAbsolutePath());
            }
            return handle;
        }
    }

    private static void setupTerminalMode(int sharding) {
        // Setup progress bar if enabled (mimicking Soong UI)
        if (sState.mProgressEnabled) {
            sState.mTerminalColumns = TerminalUtils.getTerminalColumns();
            sState.mTerminalLines = TerminalUtils.getTerminalLines();
            if (sState.mTerminalLines > 0) {
                int maxHeight = Math.min(
                        sState.mMaxProgressHeight, sState.mTerminalLines * 2 / 3);
                sState.mProgressHeight = Math.min(maxHeight, sharding + 1);
                if (sState.mProgressHeight > 0) {
                    // 1. Print empty lines to scroll the screen and make room
                    for (int i = 0; i < sState.mProgressHeight; i++) {
                        System.out.println();
                    }
                    System.out.flush();

                    // 2. Set scrolling region (top pane)
                    int scrollingHeight = sState.mTerminalLines - sState.mProgressHeight;
                    System.out.print("\u001B[1;" + scrollingHeight + "r");

                    // 3. Move cursor to the last line of the scrolling region
                    System.out.print("\u001B[" + scrollingHeight + ";1H");
                    System.out.flush();

                    // Hide cursor
                    System.out.print("\u001B[?25l");
                    System.out.flush();

                    // Add shutdown hook to restore terminal on exit
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                        restoreTerminal();
                    }));
                }
            }
        }
    }

    private static void cleanupProgressBar() {
        restoreTerminal();
    }

    private static void restoreTerminal() {
        if (sState.mProgressEnabled && sState.mTerminalLines > 0 && sState.mProgressHeight > 0) {
            if (!sState.mMarginsReset) {
                sState.mMarginsReset = true;
                int scrollingHeight = sState.mTerminalLines - sState.mProgressHeight;
                // 1. Clear the progress area (move to start of progress area and clear to bottom)
                System.out.print("\u001B[" + (scrollingHeight + 1) + ";1H\u001B[J");
                // 2. Reset margins
                System.out.print("\u001B[r");
                // 3. Move cursor to the start of the now-blank progress area
                System.out.print("\u001B[" + (scrollingHeight + 1) + ";1H");
                // 4. Show cursor
                System.out.print("\u001B[?25h");
                System.out.flush();
            }
        }
    }

    private static void printSummary(boolean allPassed) {
        synchronized (sState.mSummaryLines) {
            Collections.sort(sState.mSummaryLines);
            for (String line : sState.mSummaryLines) {
                if (sState.mSummaryOnly) {
                    System.out.println(line);
                }
                log(line);
            }
        }

        if (!sState.mFailedTests.isEmpty()) {
            log("");
            log(color("Failed test methods:", ANSI_BOLD_CYAN));
            List<String> sortedFailures = new ArrayList<>(sState.mFailedTests);
            Collections.sort(sortedFailures);
            for (String failure : sortedFailures) {
                log(failure + " " + color("FAILED", ANSI_BOLD_RED));
            }
        }

        if (!sState.mCrashedClasses.isEmpty()) {
            log("");
            log(color("Crashed test classes:", ANSI_BOLD_CYAN));
            List<String> sortedCrashes = new ArrayList<>(sState.mCrashedClasses);
            Collections.sort(sortedCrashes);
            for (String crash : sortedCrashes) {
                log(color(crash + " CRASH", ANSI_BOLD_RED));
            }
        }

        if (!sState.mTimedOutClasses.isEmpty()) {
            log("");
            log(color("Timed out test classes:", ANSI_BOLD_CYAN));
            List<String> sortedTimeouts = new ArrayList<>(sState.mTimedOutClasses);
            Collections.sort(sortedTimeouts);
            for (String timeout : sortedTimeouts) {
                log(color(timeout + " TIMEOUT", ANSI_BOLD_RED));
            }
        }

        log("");
        log(color("Ravenrunner log dir: file://" + sState.mLogDir.getAbsolutePath(),
                ANSI_BOLD_CYAN));
        System.exit(allPassed ? 0 : 1);
    }

    static List<String> readClasspathConfig(File runtimeDir) throws IOException {
        File configFile = new File(runtimeDir, "ravenwood-data/ravenwood-classpath.txt");
        List<String> jars = new ArrayList<>();
        if (!configFile.exists()) {
            throw new IOException("Classpath config file not found: "
                    + configFile.getAbsolutePath());
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(configFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                jars.add(line);
            }
        }
        return jars;
    }

    static ClassLoader createRuntimeClassLoader(File runtimeDir) throws IOException {
        if (runtimeDir == null || !runtimeDir.exists()) {
            return Ravenrunner.class.getClassLoader();
        }
        List<URL> urlList = new ArrayList<>();
        List<String> runtimeJars = readClasspathConfig(runtimeDir);
        for (String jar : runtimeJars) {
            if ("{TEST_JARS}".equals(jar)) {
                continue;
            }
            File runtimeJarFile = new File(runtimeDir, jar);
            if (runtimeJarFile.exists()) {
                urlList.add(runtimeJarFile.toURI().toURL());
            }
        }
        return URLClassLoader.newInstance(urlList.toArray(new URL[0]),
                Ravenrunner.class.getClassLoader());
    }

    private static class StartedSubprocess {
        final Process mProcess;
        final File mPipeFile;
        final AtomicBoolean mReaderOpened;
        final Thread mWatchdog;

        StartedSubprocess(Process process, File pipeFile, AtomicBoolean readerOpened,
                Thread watchdog) {
            this.mProcess = process;
            this.mPipeFile = pipeFile;
            this.mReaderOpened = readerOpened;
            this.mWatchdog = watchdog;
        }

        void markReaderOpened() {
            mReaderOpened.set(true);
        }
    }

    private static StartedSubprocess startSubprocess(String moduleName, File testJar,
            File runtimeDir, File logFile, String logHeader, List<String> extraArgs,
            AtomicBoolean timedOut) throws Exception {
        File pipeFile = File.createTempFile("ravenrunner-pipe-", ".fifo");
        pipeFile.delete();
        Process mkfifo = Runtime.getRuntime().exec(
                new String[]{"mkfifo", pipeFile.getAbsolutePath()});
        if (mkfifo.waitFor() != 0) {
            throw new IOException("Failed to create named pipe: "
                    + pipeFile.getAbsolutePath());
        }

        List<String> classpathElements = new ArrayList<>();
        String selfClasspath = System.getProperty("java.class.path");

        List<String> runtimeJars = readClasspathConfig(runtimeDir);
        boolean testJarsAppended = false;

        for (String jar : runtimeJars) {
            if ("{TEST_JARS}".equals(jar)) {
                classpathElements.add(testJar.getAbsolutePath());
                classpathElements.add(selfClasspath);
                testJarsAppended = true;
            } else {
                File jarFile = new File(runtimeDir, jar);
                if (!jarFile.exists()) {
                    logErr("Warning: Runtime jar not found: "
                            + jarFile.getAbsolutePath());
                    continue;
                }
                classpathElements.add(jarFile.getAbsolutePath());
            }
        }

        if (!testJarsAppended) {
            classpathElements.add(testJar.getAbsolutePath());
            classpathElements.add(selfClasspath);
        }

        String classpath = String.join(File.pathSeparator, classpathElements);

        List<String> jniPaths = new ArrayList<>();
        File testJniDir = new File(testJar.getParentFile(), "lib64");
        if (testJniDir.exists()) {
            jniPaths.add(testJniDir.getAbsolutePath());
        }
        File runtimeJniDir = new File(runtimeDir, "lib64");
        if (runtimeJniDir.exists()) {
            jniPaths.add(runtimeJniDir.getAbsolutePath());
        }
        String jniPath = "-Djava.library.path="
                + String.join(File.pathSeparator, jniPaths);

        List<String> cmd = new ArrayList<>();
        cmd.add("java");
        cmd.add(jniPath);
        cmd.add("-Dandroid.ravenwood.version=1");
        cmd.add("-Dandroid.ravenwood.runtime_path=" + runtimeDir.getAbsolutePath() + "/");

        File configFile = new File(testJar.getParentFile(), moduleName + ".config");
        List<String> configFlags = TestConfigReader.jvmFlagsFromConfig(configFile);
        cmd.addAll(configFlags);

        cmd.add("-cp");
        cmd.add(classpath);
        cmd.add("com.android.platform.test.ravenwood.ravenrunner.SubprocessRunner");
        cmd.add(moduleName);
        cmd.addAll(extraArgs);
        cmd.add("-c");
        cmd.add(pipeFile.getAbsolutePath());

        ProcessBuilder pb = new ProcessBuilder(cmd);

        if (!jniPaths.isEmpty()) {
            String ldLibraryPath = String.join(File.pathSeparator, jniPaths);
            String existingLd = pb.environment().get("LD_LIBRARY_PATH");
            if (existingLd != null && !existingLd.isEmpty()) {
                ldLibraryPath = ldLibraryPath + File.pathSeparator + existingLd;
            }
            pb.environment().put("LD_LIBRARY_PATH", ldLibraryPath);
        }

        pb.environment().put("RAVENWOOD_RUNTIME_DIR", runtimeDir.getAbsolutePath() + "/");
        if (sStatFileMarker != null) {
            pb.environment().put("RAVENWOOD_STAT_FILE_MARKER", sStatFileMarker);
        } else {
            pb.environment().remove("RAVENWOOD_STAT_FILE_MARKER");
        }

        pb.directory(testJar.getParentFile());

        pb.redirectOutput(ProcessBuilder.Redirect.to(logFile));
        pb.redirectError(ProcessBuilder.Redirect.to(logFile));

        StringBuilder sb = new StringBuilder();
        if (!jniPaths.isEmpty()) {
            String ldLibraryPath = pb.environment().get("LD_LIBRARY_PATH");
            if (ldLibraryPath != null) {
                sb.append("LD_LIBRARY_PATH=")
                        .append(escapeShellArg(ldLibraryPath)).append(" ");
            }
        }
        sb.append("RAVENWOOD_RUNTIME_DIR=")
                .append(escapeShellArg(runtimeDir.getAbsolutePath() + "/")).append(" ");
        if (sStatFileMarker != null) {
            sb.append("RAVENWOOD_STAT_FILE_MARKER=")
                    .append(escapeShellArg(sStatFileMarker)).append(" ");
        }
        for (String arg : cmd) {
            sb.append(escapeShellArg(arg)).append(" ");
        }
        String testDir = testJar.getParentFile().getAbsolutePath();
        String logMessage = logHeader + "\n"
                + "cd " + escapeShellArg(testDir) + " && " + sb.toString().trim();
        logToFile(logMessage);

        Process process;
        try {
            process = pb.start();
        } catch (Exception e) {
            if (pipeFile.exists()) {
                pipeFile.delete();
            }
            throw e;
        }

        final AtomicBoolean readerOpened = new AtomicBoolean(false);

        Thread watchdog = new Thread(() -> {
            try {
                if (!process.waitFor(sState.mClassTimeoutSeconds, TimeUnit.SECONDS)) {
                    if (timedOut != null) {
                        timedOut.set(true);
                    }
                    process.destroyForcibly();
                }
                if (!Thread.currentThread().isInterrupted()) {
                    if (!readerOpened.get() && pipeFile.exists()) {
                        try (FileWriter writer = new FileWriter(pipeFile)) {
                            // No-op, just open and close to unblock the reader
                        }
                    }
                }
            } catch (InterruptedException e) {
                // Interrupted by main thread, exit cleanly
            } catch (Exception e) {
                // Ignore
            }
        });
        watchdog.setDaemon(true);
        watchdog.start();

        return new StartedSubprocess(process, pipeFile, readerOpened, watchdog);
    }

    private static boolean runTestClass(String moduleName, File testJar,
            String className, File logDir, File runtimeDir,
            String methodFilter) throws Exception {
        if (sState.mProgressOpsEnabled) {
            sState.mActiveClasses.put(className, new ActiveClassStatus(moduleName, className));
            updateProgress();
        }
        try {
            File logFile = new File(logDir, moduleName + "_" + className + ".log");
            String logHeader = "Running " + moduleName + ":" + className;
            List<String> extraArgs = new ArrayList<>();
            if (methodFilter != null) {
                extraArgs.add(className + "#" + methodFilter);
            } else {
                extraArgs.add(className);
            }

            final AtomicBoolean timedOut = new AtomicBoolean(false);
            StartedSubprocess sub = startSubprocess(moduleName, testJar, runtimeDir, logFile,
                    logHeader, extraArgs, timedOut);

            ClassResultCounts counts = new ClassResultCounts();
            boolean sawClassFinish = false;
            ActiveClassStatus status = sState.mProgressOpsEnabled
                    ? sState.mActiveClasses.get(className) : null;

            int exitCode = -1;
            try {
                // Open the pipe.
                FileReader fileReader = new FileReader(sub.mPipeFile);
                sub.markReaderOpened();
                try (FileReader fr = fileReader;
                        BufferedReader reader = new BufferedReader(fr)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        EventResult ev = processTestEvent(
                                line, moduleName, className, status, counts);
                        if (ev == EventResult.CLASS_FINISH) {
                            sawClassFinish = true;
                            break;
                        } else if (ev == EventResult.PROCESS_FINISH) {
                            break;
                        }
                    }
                }

                sub.mWatchdog.interrupt();
                exitCode = sub.mProcess.waitFor();
            } finally {
                if (sub.mPipeFile.exists()) {
                    sub.mPipeFile.delete();
                }
            }

            if (!sawClassFinish) {
                handleAbnormalTermination(moduleName, className, logFile, timedOut.get());
                return false;
            }

            if (counts.mPassed == 0 && counts.mFailed == 0 && counts.mSkipped == 0) {
                return (exitCode == 0);
            }

            printClassSummary(moduleName, className, counts, logFile);
            return (counts.mFailed == 0) && (exitCode == 0);
        } finally {
            finishClassProgress(className);
        }
    }

    private static String getJsonKeyValue(String json, String key) {
        String searchKey = "\"" + key + "\":\"";
        int start = json.indexOf(searchKey);
        if (start == -1) {
            return null;
        }
        start += searchKey.length();
        int end = start;
        while (end < json.length()) {
            end = json.indexOf("\"", end);
            if (end == -1) {
                break;
            }
            // Count backslashes before the quote to check if it's escaped
            int backslashes = 0;
            for (int i = end - 1; i >= start; i--) {
                if (json.charAt(i) == '\\') {
                    backslashes++;
                } else {
                    break;
                }
            }
            if (backslashes % 2 == 0) {
                break; // Not escaped
            }
            end++; // Skip the escaped quote
        }
        if (end == -1) {
            return null;
        }
        return json.substring(start, end);
    }

    private static String escapeShellArg(String arg) {
        if (arg.matches("^[a-zA-Z0-9_./:-]+$")) {
            return arg;
        }
        return "'" + arg.replace("'", "'\\''") + "'";
    }

    private static void logToFile(String message) {
        if (sState.mLogWriter != null) {
            synchronized (sState.mLogWriter) {
                String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS")
                        .format(new Date());
                sState.mLogWriter.println("[" + timestamp + "] " + message);
                sState.mLogWriter.flush();
            }
        }
    }

    private static final Object sLogLock = new Object();

    private static void log(String message) {
        synchronized (sLogLock) {
            if (!sState.mSummaryOnly) {
                System.out.println(message);
            }
            logToFile(message);
        }
    }

    private static void logErr(String message) {
        synchronized (sLogLock) {
            if (!sState.mSummaryOnly) {
                System.err.println(message);
            }
            logToFile("ERROR: " + message);
        }
    }

    static void removeActiveClass(String className, RavenrunnerState state) {
        state.mActiveClasses.remove(className);
        state.mCompletedClasses++;
    }

    static void removeActiveClass(String className) {
        removeActiveClass(className, sState);
    }

    static String formatStatusLine(int completedClasses, int totalClasses, int activeClasses,
            int passedTests, int failedTests) {
        if (totalClasses > 0) {
            return String.format(
                    "Completed %d/%d classes, %d running  (%d tests passed, %d failed)",
                    completedClasses, totalClasses, activeClasses, passedTests, failedTests);
        } else {
            return "Preparing...";
        }
    }

    static synchronized void updateProgress(RavenrunnerState state) {
        if (!state.mProgressEnabled || state.mTerminalLines <= 0 || state.mProgressHeight <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - state.mLastProgressUpdateMs < 1000) {
            return;
        }
        state.mLastProgressUpdateMs = now;
        // Save cursor
        System.out.print("\u001B7");

        int startRow = state.mTerminalLines - state.mProgressHeight + 1;
        // Clear progress area
        System.out.print("\u001B[" + startRow + ";1H\u001B[J");

        // 1. Print counter line (in gray)
        String counterMsg = formatStatusLine(state.mCompletedClasses, state.mTotalClasses,
                state.mActiveClasses.size(), state.mPassedTestsCount.get(),
                state.mFailedTestsCount.get());
        System.out.print("\u001B[" + startRow + ";1H" + color(counterMsg, ANSI_GRAY));

        List<ActiveClassStatus> active = new ArrayList<>(state.mActiveClasses.values());
        // Sort active classes by start time (oldest first)
        active.sort(Comparator.comparingLong(a -> a.mStartTime));

        // Limit to available progress height minus counter line
        int maxRows = state.mProgressHeight - 1;
        for (int i = 0; i < Math.min(active.size(), maxRows); i++) {
            ActiveClassStatus a = active.get(i);
            long elapsed = (System.currentTimeMillis() - a.mStartTime) / 1000;
            String methodSuffix = a.mCurrentMethod != null ? "#" + a.mCurrentMethod : "";

            // Format progress details (default color for names, stats in gray)
            String namePart = String.format("  [%s] %s%s",
                    a.mModuleName, a.mClassName, methodSuffix);
            String statsPart = String.format(" (Pass: %d, Fail: %d, Skip: %d) [%ds]",
                    a.mPassed, a.mFailed, a.mSkipped, elapsed);

            String rowMsg;
            int visualLength = namePart.length() + statsPart.length();
            if (visualLength > state.mTerminalColumns) {
                String visualLine = namePart + statsPart;
                String truncatedVisual = visualLine.substring(
                        0, state.mTerminalColumns - 3) + "...";
                if (truncatedVisual.length() > namePart.length()) {
                    String nameSub = truncatedVisual.substring(0, namePart.length());
                    String statsSub = truncatedVisual.substring(namePart.length());
                    rowMsg = nameSub + color(statsSub, ANSI_GRAY);
                } else {
                    rowMsg = truncatedVisual;
                }
            } else {
                rowMsg = namePart + color(statsPart, ANSI_GRAY);
            }
            System.out.print("\u001B[" + (startRow + 1 + i) + ";1H" + rowMsg);
        }

        // Restore cursor
        System.out.print("\u001B8");
        System.out.flush();
    }

    static synchronized void updateProgress() {
        updateProgress(sState);
    }

    static class TestTask implements Callable<Boolean> {
        final String mModuleName;
        final File mTestJar;
        final String mClassName;
        final File mLogDir;
        final File mRuntimeDir;
        final String mMethodFilter; // Nullable

        TestTask(String moduleName, File testJar, String className,
                File logDir, File runtimeDir, String methodFilter) {
            mModuleName = moduleName;
            mTestJar = testJar;
            mClassName = className;
            mLogDir = logDir;
            mRuntimeDir = runtimeDir;
            mMethodFilter = methodFilter;
        }

        @Override
        public Boolean call() {
            try {
                return runTestClass(mModuleName, mTestJar, mClassName,
                        mLogDir, mRuntimeDir, mMethodFilter);
            } catch (Exception e) {
                System.err.println("Error running test class " + mClassName
                        + " in module " + mModuleName + ": " + e.getMessage());
                e.printStackTrace();
                return false;
            }
        }
    }

    static class ActiveClassStatus {
        final String mModuleName;
        final String mClassName;
        final long mStartTime;
        volatile String mCurrentMethod; // Nullable
        volatile int mPassed = 0;
        volatile int mFailed = 0;
        volatile int mSkipped = 0;

        ActiveClassStatus(String moduleName, String className) {
            this.mModuleName = moduleName;
            this.mClassName = className;
            this.mStartTime = System.currentTimeMillis();
        }
    }

    private static File getRavenrunnerJarFile() {
        try {
            URL url = Ravenrunner.class.getProtectionDomain().getCodeSource().getLocation();
            if (url != null) {
                File file = new File(url.toURI());
                if (file.exists()) {
                    return file;
                }
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }

    private static List<String> buildRestartCommand(String[] originalArgs) {
        List<String> cmd = new ArrayList<>();

        String javaBinary = ProcessHandle.current().info().command()
                .orElse(System.getProperty("java.home") + "/bin/java");
        cmd.add(javaBinary);

        List<String> jvmArgs =
                java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments();
        cmd.addAll(jvmArgs);

        String classpath = System.getProperty("java.class.path");
        if (classpath != null && !classpath.isEmpty()) {
            cmd.add("-cp");
            cmd.add(classpath);
        }

        cmd.add(Ravenrunner.class.getName());

        cmd.add("-t");
        for (String arg : originalArgs) {
            if ("-b".equals(arg) || "--build".equals(arg)
                    || "-t".equals(arg) || "--test".equals(arg)) {
                continue;
            }
            cmd.add(arg);
        }

        return cmd;
    }

    private static void restartSelf(String[] originalArgs) {
        System.out.println("Ravenrunner update detected. Restarting...");
        List<String> restartCmd = buildRestartCommand(originalArgs);
        ProcessBuilder pb = new ProcessBuilder(restartCmd);
        if (sState.mLogDir != null) {
            pb.environment().put("RAVENRUNNER_LOG_DIR", sState.mLogDir.getAbsolutePath());
        }
        pb.inheritIO();
        try {
            Process process = pb.start();
            int exitCode = process.waitFor();
            System.exit(exitCode);
        } catch (Exception e) {
            System.err.println("Error restarting ravenrunner: " + e.getMessage());
            System.exit(1);
        }
    }

    private static void collectStatFiles(
            String androidBuildTop, String statFileMarker, List<TestTarget> targets) {
        File script = findCollectStatFilesScript(androidBuildTop);
        if (script == null) {
            logErr("collect-stat-files script not found");
            return;
        }

        Set<String> moduleNames = new LinkedHashSet<>();
        for (TestTarget target : targets) {
            moduleNames.add(target.mModuleName);
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(script.getAbsolutePath());
        cmd.add(statFileMarker);
        cmd.addAll(moduleNames);

        log("Running: " + String.join(" ", cmd));
        System.out.flush();
        System.err.flush();

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        try {
            Process process = pb.start();
            // In order to respect sSummaryOnly, we proxy stdout via log().
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log(line);
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                logErr("collect-stat-files failed with exit code " + exitCode);
            }
        } catch (Exception e) {
            logErr("Failed to run collect-stat-files: " + e.getMessage());
        }
    }

    private static File findCollectStatFilesScript(String androidBuildTop) {
        String overrideCmd = System.getenv("RAVENRUNNER_COLLECT_STAT_FILES_CMD");
        if (overrideCmd != null && !overrideCmd.isEmpty()) {
            File f = new File(overrideCmd);
            if (f.exists()) {
                return f;
            }
        }
        if (androidBuildTop != null && !androidBuildTop.isEmpty()) {
            File f = new File(
                    androidBuildTop, "frameworks/base/ravenwood/scripts/collect-stat-files");
            if (f.exists()) {
                return f;
            }
        }
        File fRelative = new File("frameworks/base/ravenwood/scripts/collect-stat-files");
        if (fRelative.exists()) {
            return fRelative;
        }
        File fCurrent = new File("collect-stat-files");
        if (fCurrent.exists()) {
            return fCurrent;
        }
        return null;
    }
}
