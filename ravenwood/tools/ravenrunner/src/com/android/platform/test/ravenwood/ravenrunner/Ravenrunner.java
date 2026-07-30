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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Main entry point for the ravenrunner parallel test runner.
 */
public class Ravenrunner {

    private static final boolean IS_TESTING = "1".equals(System.getenv("RAVENRUNNER_TESTING"));

    private static final int DEFAULT_CLASS_TIMEOUT_SEC = 300;

    private static final Set<String> sStartedModules =
            Collections.synchronizedSet(new java.util.HashSet<>());
    private static final List<String> sSummaryLines =
            Collections.synchronizedList(new ArrayList<>());
    private static final List<String> sFailedTests =
            Collections.synchronizedList(new ArrayList<>());
    private static final List<String> sCrashedClasses =
            Collections.synchronizedList(new ArrayList<>());
    private static volatile boolean sShowLogPath = false;
    private static volatile boolean sSummaryOnly = false;
    private static volatile boolean sProgressEnabled = TerminalUtils.isStdoutTerminal();
    private static volatile boolean sProgressOpsEnabled = false;
    private static final Map<String, ActiveClassStatus> sActiveClasses =
            new ConcurrentHashMap<>();
    private static int sTerminalColumns = 80;
    private static int sTerminalLines = 0;
    private static int sProgressHeight = 0;
    private static ScheduledExecutorService sProgressExecutor = null;
    private static volatile boolean sMarginsReset = false;
    private static int sMaxProgressHeight = 50;
    private static volatile int sTotalClasses = 0;
    private static int sCompletedClasses = 0;
    private static volatile int sClassTimeoutSeconds = DEFAULT_CLASS_TIMEOUT_SEC;
    private static final List<String> sTimedOutClasses =
            Collections.synchronizedList(new ArrayList<>());
    private static PrintWriter sLogWriter = null;
    private static File sLogDir = null;
    private static volatile String sStatFileMarker = null;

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
        sShowLogPath = parser.showLogPath();
        sColorMode = parser.getColorMode();
        sSummaryOnly = parser.isSummaryOnly();
        if (sSummaryOnly) {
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
        sClassTimeoutSeconds = classTimeout;

        Boolean progressEnabled = parser.getProgressEnabled();
        sProgressEnabled = (progressEnabled != null)
                ? progressEnabled : TerminalUtils.isStdoutTerminal();
        if (sSummaryOnly || (sProgressEnabled && (System.getenv("GEMINI_CLI") != null
                || System.getenv("ANTIGRAVITY_AGENT") != null
                || System.getenv("AI_AGENT") != null))) {
            sProgressEnabled = false;
        }
        log("Progress bar enabled: " + sProgressEnabled);
        sProgressOpsEnabled = sProgressEnabled && (TerminalUtils.isStdoutTerminal() || IS_TESTING);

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
        sLogDir = createLogDir();
        if (isFromEnv) {
            log(color("Ravenrunner log dir (from $RAVENRUNNER_LOG_DIR): file://"
                    + sLogDir.getAbsolutePath(), ANSI_BOLD_CYAN));
        } else {
            log(color("Ravenrunner log dir: file://"
                    + sLogDir.getAbsolutePath(), ANSI_BOLD_CYAN));
        }

        File ravenrunnerJar = getRavenrunnerJarFile();
        long initialJarLastModified = (ravenrunnerJar != null && ravenrunnerJar.exists())
                ? ravenrunnerJar.lastModified() : -1;

        // Build phase
        if (shouldBuild) {
            SoongBuilder builder = new SoongBuilder(androidBuildTop, sLogDir, IS_TESTING);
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

        File runnerLogFile = new File(sLogDir, "ravenrunner.log");
        try {
            sLogWriter = new PrintWriter(new FileWriter(runnerLogFile, true));
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (sLogWriter != null) {
                    sLogWriter.close();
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
                hostOutTestcasesDir, sLogDir, runtimeDir, sharding, IS_TESTING, sSummaryOnly);
        List<TestTask> tasks = scanner.scan(targets, allPassed);

        sTotalClasses = tasks.size();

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

    private static File createLogDir() {
        String envLogDir = System.getenv("RAVENRUNNER_LOG_DIR");
        if (envLogDir != null && !envLogDir.isEmpty()) {
            File logDir = new File(envLogDir);
            if (logDir.exists() || logDir.mkdirs()) {
                return logDir;
            }
        }
        File logBaseDir = new File("/tmp/ravenrunner/logs");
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
            if (sProgressOpsEnabled) {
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
            if (sProgressOpsEnabled) {
                System.out.println();
            }
            System.out.println("#RAVENRUNNER-UNSTABLE-END");
        }
    }

    private static boolean executeTaskOnSubprocess(SubprocessHandle handle, TestTask task) {
        String moduleName = task.mModuleName;
        String className = task.mClassName;
        String methodFilter = task.mMethodFilter;
        File logFile = handle.mLogFile;

        if (sProgressOpsEnabled) {
            sActiveClasses.put(className, new ActiveClassStatus(moduleName, className));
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
                    Thread.sleep(sClassTimeoutSeconds * 1000L);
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

            int passed = 0;
            int failed = 0;
            int skipped = 0;
            boolean sawClassFinish = false;
            ActiveClassStatus status = sProgressOpsEnabled
                    ? sActiveClasses.get(className) : null;

            try {
                String line;
                while ((line = handle.mFifoReader.readLine()) != null) {
                    String event = getJsonKeyValue(line, "event");
                    if (event == null) {
                        continue;
                    }
                    if ("class-start".equals(event)) {
                        // Class started
                    } else if ("test-start".equals(event)) {
                        String method = getJsonKeyValue(line, "method");
                        if (status != null) {
                            status.mCurrentMethod = method;
                            updateProgress();
                        }
                        log(moduleName + ":" + className + "#" + method + " "
                                + color("STARTED", ANSI_CYAN));
                    } else if ("test-finish".equals(event)) {
                        String method = getJsonKeyValue(line, "method");
                        String result = getJsonKeyValue(line, "result");
                        if (status != null) {
                            status.mCurrentMethod = null;
                            if ("pass".equals(result)) {
                                status.mPassed++;
                            } else if ("failure".equals(result)) {
                                status.mFailed++;
                            } else if ("skip".equals(result)) {
                                status.mSkipped++;
                            }
                            updateProgress();
                        }
                        if ("pass".equals(result)) {
                            passed++;
                            log(moduleName + ":" + className + "#" + method + " "
                                    + color("PASSED", ANSI_BOLD_GREEN));
                        } else if ("failure".equals(result)) {
                            failed++;
                            synchronized (sLogLock) {
                                log(moduleName + ":" + className + "#" + method + " "
                                        + color("FAILED", ANSI_BOLD_RED));
                                sFailedTests.add(moduleName + ":" + className + "#" + method);
                                String stack = getJsonKeyValue(line, "stack");
                                if (stack != null) {
                                    log("STACKTRACE:");
                                    log(unescapeJson(stack));
                                }
                            }
                        } else if ("skip".equals(result)) {
                            skipped++;
                            log(moduleName + ":" + className + "#" + method + " "
                                    + color("SKIPPED", ANSI_BOLD_YELLOW));
                        }
                    } else if ("class-finish".equals(event)) {
                        sawClassFinish = true;
                        break;
                    } else if ("process-finish".equals(event)) {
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
                if (timedOut.get()) {
                    String timeoutLine = String.format("%s:%s TIMEOUT!!  file://%s",
                            moduleName, className, logFile.getAbsolutePath());
                    timeoutLine = color(timeoutLine, ANSI_BOLD_RED);
                    log(timeoutLine);
                    sSummaryLines.add(timeoutLine);
                    sTimedOutClasses.add(moduleName + ":" + className);
                } else {
                    String crashLine = String.format("%s:%s CRASH!!  file://%s",
                            moduleName, className, logFile.getAbsolutePath());
                    crashLine = color(crashLine, ANSI_BOLD_RED);
                    log(crashLine);
                    sSummaryLines.add(crashLine);
                    sCrashedClasses.add(moduleName + ":" + className);
                }
                return false;
            }

            if (passed == 0 && failed == 0 && skipped == 0) {
                return true;
            }

            String passedLabel = color("PASSED", passed > 0 ? ANSI_BOLD_GREEN : ANSI_GRAY);
            String failedLabel = color("FAILED", failed > 0 ? ANSI_BOLD_RED : ANSI_GRAY);
            String skippedLabel = color("SKIPPED", skipped > 0 ? ANSI_BOLD_YELLOW : ANSI_GRAY);

            String summary = String.format("%s:%s %s: %d %s: %d %s: %d",
                    moduleName, className, passedLabel, passed,
                    failedLabel, failed, skippedLabel, skipped);
            if (sShowLogPath) {
                summary += "\n    file://" + logFile.getAbsolutePath();
            }
            log(summary);
            sSummaryLines.add(summary);

            return (failed == 0);
        } finally {
            if (sProgressOpsEnabled) {
                removeActiveClass(className);
                updateProgress();
            }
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
                        logErr("Warning: Runtime jar not found: " + jarFile.getAbsolutePath());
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
            String jniPath = "-Djava.library.path=" + String.join(File.pathSeparator, jniPaths);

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
            cmd.add("--process-reuse");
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

            File logFile = new File(logDir, moduleName + "_worker_" + workerId + ".log");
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
            String logMessage = "Starting reuse worker " + moduleName + " (#" + workerId + ")\n"
                    + "cd " + escapeShellArg(testDir) + " && " + sb.toString().trim();
            logToFile(logMessage);

            Process process = pb.start();
            BufferedWriter stdinWriter = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream()));

            final AtomicBoolean readerOpened = new AtomicBoolean(false);
            Thread watchdog = new Thread(() -> {
                try {
                    if (!process.waitFor(sClassTimeoutSeconds, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                    if (!Thread.currentThread().isInterrupted()) {
                        if (!readerOpened.get() && pipeFile.exists()) {
                            try (FileWriter writer = new FileWriter(pipeFile)) {
                                // No-op to unblock reader
                            }
                        }
                    }
                } catch (Exception e) {
                    // ignore
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();

            FileReader fr = new FileReader(pipeFile);
            readerOpened.set(true);
            watchdog.interrupt();
            BufferedReader fifoReader = new BufferedReader(fr);

            SubprocessHandle handle = new SubprocessHandle(
                    moduleName, process, pipeFile, logFile, stdinWriter, fifoReader);

            String line = fifoReader.readLine();
            if (line != null && "process-start".equals(getJsonKeyValue(line, "event"))) {
                if (sStartedModules.add(moduleName)) {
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
        if (sProgressEnabled) {
            sTerminalColumns = TerminalUtils.getTerminalColumns();
            sTerminalLines = TerminalUtils.getTerminalLines();
            if (sTerminalLines > 0) {
                int maxHeight = Math.min(sMaxProgressHeight, sTerminalLines * 2 / 3);
                sProgressHeight = Math.min(maxHeight, sharding + 1);
                if (sProgressHeight > 0) {
                    // 1. Print empty lines to scroll the screen and make room
                    for (int i = 0; i < sProgressHeight; i++) {
                        System.out.println();
                    }
                    System.out.flush();

                    // 2. Set scrolling region (top pane)
                    int scrollingHeight = sTerminalLines - sProgressHeight;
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

                    // Spawn progress updater thread
                    if (!IS_TESTING) {
                        sProgressExecutor = Executors.newSingleThreadScheduledExecutor(
                                r -> {
                                    Thread t = new Thread(r);
                                    t.setDaemon(true);
                                    return t;
                                });
                        sProgressExecutor.scheduleAtFixedRate(
                                Ravenrunner::updateProgress, 1, 1, TimeUnit.SECONDS);
                    }
                }
            }
        }
    }

    private static void cleanupProgressBar() {
        restoreTerminal();
    }

    private static void restoreTerminal() {
        if (sProgressEnabled && sTerminalLines > 0 && sProgressHeight > 0) {
            if (sProgressExecutor != null) {
                sProgressExecutor.shutdown();
                try {
                    sProgressExecutor.awaitTermination(1, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    // Ignore
                }
            }
            if (!sMarginsReset) {
                sMarginsReset = true;
                int scrollingHeight = sTerminalLines - sProgressHeight;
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
        synchronized (sSummaryLines) {
            Collections.sort(sSummaryLines);
            for (String line : sSummaryLines) {
                if (sSummaryOnly) {
                    System.out.println(line);
                }
                log(line);
            }
        }

        if (!sFailedTests.isEmpty()) {
            log("");
            log(color("Failed test methods:", ANSI_BOLD_CYAN));
            List<String> sortedFailures = new ArrayList<>(sFailedTests);
            Collections.sort(sortedFailures);
            for (String failure : sortedFailures) {
                log(failure + " " + color("FAILED", ANSI_BOLD_RED));
            }
        }

        if (!sCrashedClasses.isEmpty()) {
            log("");
            log(color("Crashed test classes:", ANSI_BOLD_CYAN));
            List<String> sortedCrashes = new ArrayList<>(sCrashedClasses);
            Collections.sort(sortedCrashes);
            for (String crash : sortedCrashes) {
                log(color(crash + " CRASH", ANSI_BOLD_RED));
            }
        }

        if (!sTimedOutClasses.isEmpty()) {
            log("");
            log(color("Timed out test classes:", ANSI_BOLD_CYAN));
            List<String> sortedTimeouts = new ArrayList<>(sTimedOutClasses);
            Collections.sort(sortedTimeouts);
            for (String timeout : sortedTimeouts) {
                log(color(timeout + " TIMEOUT", ANSI_BOLD_RED));
            }
        }

        log("");
        log(color("Ravenrunner log dir: file://" + sLogDir.getAbsolutePath(), ANSI_BOLD_CYAN));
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

    private static boolean runTestClass(String moduleName, File testJar,
            String className, File logDir, File runtimeDir,
            String methodFilter) throws Exception {
        if (sProgressOpsEnabled) {
            sActiveClasses.put(className, new ActiveClassStatus(moduleName, className));
            updateProgress();
        }
        try {
            // Create named pipe
            File pipeFile = File.createTempFile("ravenrunner-pipe-", ".fifo");
            pipeFile.delete(); // Delete the regular file so mkfifo can create it

            Process mkfifo = Runtime.getRuntime().exec(
                    new String[]{"mkfifo", pipeFile.getAbsolutePath()});
            if (mkfifo.waitFor() != 0) {
                throw new IOException("Failed to create named pipe: "
                        + pipeFile.getAbsolutePath());
            }

            // Construct classpath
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

            // JNI paths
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

            // Prepare command
            List<String> cmd = new ArrayList<>();
            cmd.add("java");
            cmd.add(jniPath);
            cmd.add("-Dandroid.ravenwood.version=1");
            cmd.add("-Dandroid.ravenwood.runtime_path=" + runtimeDir.getAbsolutePath() + "/");

            // Add JVM flags from Tradefed config if present
            File configFile = new File(testJar.getParentFile(), moduleName + ".config");
            List<String> configFlags = TestConfigReader.jvmFlagsFromConfig(configFile);
            cmd.addAll(configFlags);

            cmd.add("-cp");
            cmd.add(classpath);
            cmd.add("com.android.platform.test.ravenwood.ravenrunner.SubprocessRunner");
            cmd.add(moduleName);

            if (methodFilter != null) {
                cmd.add(className + "#" + methodFilter);
            } else {
                cmd.add(className);
            }

            cmd.add("-c");
            cmd.add(pipeFile.getAbsolutePath());

            ProcessBuilder pb = new ProcessBuilder(cmd);

            // Set LD_LIBRARY_PATH in subprocess environment to allow OS loader to find
            // dependent JNI libraries
            if (!jniPaths.isEmpty()) {
                String ldLibraryPath = String.join(File.pathSeparator, jniPaths);
                String existingLd = pb.environment().get("LD_LIBRARY_PATH");
                if (existingLd != null && !existingLd.isEmpty()) {
                    ldLibraryPath = ldLibraryPath + File.pathSeparator + existingLd;
                }
                pb.environment().put("LD_LIBRARY_PATH", ldLibraryPath);
            }

            // Set RAVENWOOD_RUNTIME_DIR to allow native code to get the path
            pb.environment().put("RAVENWOOD_RUNTIME_DIR", runtimeDir.getAbsolutePath() + "/");
            if (sStatFileMarker != null) {
                pb.environment().put("RAVENWOOD_STAT_FILE_MARKER", sStatFileMarker);
            } else {
                pb.environment().remove("RAVENWOOD_STAT_FILE_MARKER");
            }

            // Set working directory to test jar directory
            pb.directory(testJar.getParentFile());

            // Redirect stdout/stderr to log file
            File logFile = new File(logDir, moduleName + "_" + className + ".log");
            pb.redirectOutput(ProcessBuilder.Redirect.to(logFile));
            pb.redirectError(ProcessBuilder.Redirect.to(logFile));

            // Log the command line to ravenrunner.log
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
            String logMessage = "Running " + moduleName + ":" + className + "\n"
                    + "cd " + escapeShellArg(testDir) + " && " + sb.toString().trim();
            logToFile(logMessage);

            Process process = pb.start();

            final AtomicBoolean readerOpened = new AtomicBoolean(false);
            final AtomicBoolean timedOut = new AtomicBoolean(false);

            // Spawn watchdog thread to prevent deadlock if subprocess crashes before opening FIFO,
            // and to enforce per-process timeout.
            Thread watchdog = new Thread(() -> {
                try {
                    if (!process.waitFor(sClassTimeoutSeconds, TimeUnit.SECONDS)) {
                        timedOut.set(true);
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

            int passed = 0;
            int failed = 0;
            int skipped = 0;
            boolean sawClassFinish = false;
            String simpleClassName = className.substring(className.lastIndexOf('.') + 1);

            ActiveClassStatus status = sProgressOpsEnabled
                    ? sActiveClasses.get(className) : null;

            // Open the pipe.
            FileReader fileReader = new FileReader(pipeFile);
            readerOpened.set(true);
            try (FileReader fr = fileReader;
                    BufferedReader reader = new BufferedReader(fr)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String event = getJsonKeyValue(line, "event");
                    if (event == null) {
                        continue;
                    }
                    switch (event) {
                        case "process-start":
                            if (sStartedModules.add(moduleName)) {
                                log("Module start: " + moduleName);
                            }
                            break;
                        case "test-start":
                            String method = getJsonKeyValue(line, "method");
                            if (status != null) {
                                status.mCurrentMethod = method;
                                updateProgress();
                            }
                            log(moduleName + ":" + className + "#" + method + " "
                                    + color("STARTED", ANSI_CYAN));
                            break;
                        case "test-finish":
                            method = getJsonKeyValue(line, "method");
                            String result = getJsonKeyValue(line, "result");
                            if (status != null) {
                                status.mCurrentMethod = null;
                                if ("pass".equals(result)) {
                                    status.mPassed++;
                                } else if ("failure".equals(result)) {
                                    status.mFailed++;
                                } else if ("skip".equals(result)) {
                                    status.mSkipped++;
                                }
                                updateProgress();
                            }
                            if ("pass".equals(result)) {
                                passed++;
                                log(moduleName + ":" + className + "#" + method + " "
                                        + color("PASSED", ANSI_BOLD_GREEN));
                            } else if ("failure".equals(result)) {
                                failed++;
                                synchronized (sLogLock) {
                                    log(moduleName + ":" + className + "#" + method + " "
                                            + color("FAILED", ANSI_BOLD_RED));
                                    sFailedTests.add(moduleName + ":" + className + "#" + method);
                                    String stack = getJsonKeyValue(line, "stack");
                                    if (stack != null) {
                                        log("STACKTRACE:");
                                        log(unescapeJson(stack));
                                    }
                                }
                            } else if ("skip".equals(result)) {
                                skipped++;
                                log(moduleName + ":" + className + "#" + method + " "
                                        + color("SKIPPED", ANSI_BOLD_YELLOW));
                            }
                            break;
                        case "class-finish":
                            sawClassFinish = true;
                            break;
                    }
                }
            }

            watchdog.interrupt();
            int exitCode = process.waitFor();
            pipeFile.delete();

            if (!sawClassFinish) {
                if (timedOut.get()) {
                    String timeoutLine = String.format("%s:%s TIMEOUT!!  file://%s",
                            moduleName, className, logFile.getAbsolutePath());
                    timeoutLine = color(timeoutLine, ANSI_BOLD_RED);
                    log(timeoutLine);
                    sSummaryLines.add(timeoutLine);
                    sTimedOutClasses.add(moduleName + ":" + className);
                } else {
                    // Crash!
                    String crashLine = String.format("%s:%s CRASH!!  file://%s",
                            moduleName, className, logFile.getAbsolutePath());
                    crashLine = color(crashLine, ANSI_BOLD_RED);
                    log(crashLine);
                    sSummaryLines.add(crashLine);
                    sCrashedClasses.add(moduleName + ":" + className);
                }
                return false;
            }

            if (passed == 0 && failed == 0 && skipped == 0) {
                return (exitCode == 0);
            }

            // Print class summary
            String passedLabel = "PASSED";
            String failedLabel = "FAILED";
            String skippedLabel = "SKIPPED";

            if (failed > 0) {
                failedLabel = color("FAILED", ANSI_BOLD_RED);
            } else {
                failedLabel = color("FAILED", ANSI_GRAY);
            }
            if (skipped > 0) {
                skippedLabel = color("SKIPPED", ANSI_BOLD_YELLOW);
            } else {
                skippedLabel = color("SKIPPED", ANSI_GRAY);
            }
            if (passed > 0) {
                passedLabel = color("PASSED", ANSI_BOLD_GREEN);
            } else {
                passedLabel = color("PASSED", ANSI_GRAY);
            }

            String summary = String.format("%s:%s %s: %d %s: %d %s: %d",
                    moduleName, className, passedLabel, passed,
                    failedLabel, failed, skippedLabel, skipped);
            if (sShowLogPath) {
                summary += "\n    file://" + logFile.getAbsolutePath();
            }
            log(summary);
            sSummaryLines.add(summary);

            return (failed == 0) && (exitCode == 0);
        } finally {
            if (sProgressOpsEnabled) {
                removeActiveClass(className);
                updateProgress();
            }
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
        if (sLogWriter != null) {
            synchronized (sLogWriter) {
                String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS")
                        .format(new Date());
                sLogWriter.println("[" + timestamp + "] " + message);
                sLogWriter.flush();
            }
        }
    }

    private static final Object sLogLock = new Object();

    private static void log(String message) {
        synchronized (sLogLock) {
            if (!sSummaryOnly) {
                System.out.println(message);
            }
            logToFile(message);
        }
    }

    private static void logErr(String message) {
        synchronized (sLogLock) {
            if (!sSummaryOnly) {
                System.err.println(message);
            }
            logToFile("ERROR: " + message);
        }
    }

    private static void removeActiveClass(String className) {
        sActiveClasses.remove(className);
        sCompletedClasses++;
    }

    private static synchronized void updateProgress() {
        if (!sProgressEnabled || sTerminalLines <= 0 || sProgressHeight <= 0) {
            return;
        }
        // Save cursor
        System.out.print("\u001B7");

        int startRow = sTerminalLines - sProgressHeight + 1;
        // Clear progress area
        System.out.print("\u001B[" + startRow + ";1H\u001B[J");

        // 1. Print counter line (in gray)
        String counterMsg;
        if (sTotalClasses > 0) {
            counterMsg = String.format("Completed %d/%d classes, %d running",
                    sCompletedClasses, sTotalClasses, sActiveClasses.size());
        } else {
            counterMsg = "Preparing...";
        }
        System.out.print("\u001B[" + startRow + ";1H" + color(counterMsg, ANSI_GRAY));

        List<ActiveClassStatus> active = new ArrayList<>(sActiveClasses.values());
        // Sort active classes by start time (oldest first)
        active.sort(Comparator.comparingLong(a -> a.mStartTime));

        // Limit to available progress height minus counter line
        int maxRows = sProgressHeight - 1;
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
            if (visualLength > sTerminalColumns) {
                String visualLine = namePart + statsPart;
                String truncatedVisual = visualLine.substring(0, sTerminalColumns - 3) + "...";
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

    private static class ActiveClassStatus {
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
        if (sLogDir != null) {
            pb.environment().put("RAVENRUNNER_LOG_DIR", sLogDir.getAbsolutePath());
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
