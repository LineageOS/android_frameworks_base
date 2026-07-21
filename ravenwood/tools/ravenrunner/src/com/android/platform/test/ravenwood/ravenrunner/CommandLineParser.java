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

import java.util.ArrayList;
import java.util.List;

/**
 * Parser for command-line arguments.
 */
public class CommandLineParser {
    /**
     * Color output mode options.
     */
    public enum ColorMode {
        AUTO,
        ALWAYS,
        NEVER
    }

    private final List<TestTarget> mTargets = new ArrayList<>();
    // In testing mode, default to 1 shard for deterministic test output across machines.
    private int mSharding = "1".equals(System.getenv("RAVENRUNNER_TESTING"))
            ? 1 : Math.min(Runtime.getRuntime().availableProcessors(), 20);
    private boolean mShowLogPath = false;
    private ColorMode mColorMode = ColorMode.AUTO;
    private Boolean mProgressEnabled = null; // Nullable
    private Integer mClassTimeout = null;
    private boolean mBuild = true;
    private boolean mRun = true;
    private boolean mBuildRavenwoodRuntime = true;
    private boolean mShowHelp = false;
    private boolean mShowBashCompletion = false;
    private boolean mProcessReuse = true;
    private boolean mSummaryOnly = false;

    // LINT.IfChange
    /**
     * Parses the command-line arguments.
     *
     * @param args The raw command-line arguments.
     * @throws CommandLineParseException If parsing fails or arguments are invalid.
     */
    public void parse(String[] args) throws CommandLineParseException {
        // First check for help and bash completion
        for (String arg : args) {
            if ("--bash-completion".equals(arg)) {
                mShowBashCompletion = true;
                return;
            }
            if ("-h".equals(arg) || "--help".equals(arg)) {
                mShowHelp = true;
                return;
            }
        }

        boolean hasTestFlag = false;
        boolean hasBuildFlag = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--sharding".equals(arg)) {
                if (i + 1 < args.length) {
                    String val = args[++i];
                    try {
                        mSharding = Integer.parseInt(val);
                        if (mSharding <= 0) {
                            throw new CommandLineParseException(
                                    "Invalid value for --sharding: " + val + " (must be positive)");
                        }
                    } catch (NumberFormatException e) {
                        throw new CommandLineParseException(
                                "Invalid value for --sharding: " + val);
                    }
                } else {
                    throw new CommandLineParseException("Missing value for --sharding");
                }
            } else if ("--show-log-path".equals(arg)) {
                mShowLogPath = true;
            } else if ("--process-reuse".equals(arg)) {
                mProcessReuse = true;
            } else if ("--no-process-reuse".equals(arg)) {
                mProcessReuse = false;
            } else if ("--summary-only".equals(arg)) {
                mSummaryOnly = true;
            } else if ("--color".equals(arg) || "--colors".equals(arg)) {
                mColorMode = ColorMode.ALWAYS;
            } else if ("--no-color".equals(arg) || "--no-colors".equals(arg)) {
                mColorMode = ColorMode.NEVER;
            } else if ("--progress".equals(arg)) {
                mProgressEnabled = true;
            } else if ("--no-progress".equals(arg)) {
                mProgressEnabled = false;
            } else if ("-t".equals(arg) || "--test".equals(arg)) {
                hasTestFlag = true;
            } else if ("-b".equals(arg) || "--build".equals(arg)) {
                hasBuildFlag = true;
            } else if ("--no-build-ravenwood-runtime".equals(arg)) {
                mBuildRavenwoodRuntime = false;
            } else if ("--class-timeout".equals(arg)) {
                if (i + 1 < args.length) {
                    String val = args[++i];
                    try {
                        mClassTimeout = Integer.parseInt(val);
                        if (mClassTimeout <= 0) {
                            throw new CommandLineParseException(
                                    "Invalid value for --class-timeout: "
                                    + val + " (must be positive)");
                        }
                    } catch (NumberFormatException e) {
                        throw new CommandLineParseException(
                                "Invalid value for --class-timeout: " + val);
                    }
                } else {
                    throw new CommandLineParseException("Missing value for --class-timeout");
                }
            } else {
                if (arg.startsWith("-")) {
                    throw new CommandLineParseException("Unknown option: " + arg);
                }
                TestTarget target = TestTarget.parse(arg);
                for (TestTarget t : mTargets) {
                    if (t.mModuleName.equals(target.mModuleName)) {
                        throw new CommandLineParseException(
                                "Duplicate test module: " + target.mModuleName);
                    }
                }
                mTargets.add(target);
            }
        }

        if (mTargets.isEmpty()) {
            throw new CommandLineParseException("No test targets specified.");
        }

        if (hasTestFlag && !hasBuildFlag) {
            mBuild = false;
            mRun = true;
        } else if (hasBuildFlag && !hasTestFlag) {
            mBuild = true;
            mRun = false;
        } else {
            mBuild = true;
            mRun = true;
        }
    }
    // LINT.ThenChange(../../../../../../../README.md, BashCompletionGenerator.java)

    /**
     * Gets the parsed test targets.
     *
     * @return The list of parsed test targets.
     */
    public List<TestTarget> getTargets() {
        return mTargets;
    }

    /**
     * Gets the sharding thread pool size.
     *
     * @return The number of shards to run concurrently.
     */
    public int getSharding() {
        return mSharding;
    }

    /**
     * Checks if the log path should be appended to the class summary.
     *
     * @return True if log path should be shown, false otherwise.
     */
    public boolean showLogPath() {
        return mShowLogPath;
    }

    /**
     * Checks if worker subprocesses should be reused across test classes in the same module.
     *
     * @return True if process reuse is enabled, false otherwise.
     */
    public boolean isProcessReuseEnabled() {
        return mProcessReuse;
    }

    /**
     * Checks if only the final summary should be printed without real-time logs or formatting.
     *
     * @return True if summary only mode is enabled, false otherwise.
     */
    public boolean isSummaryOnly() {
        return mSummaryOnly;
    }

    /**
     * Gets the color output mode.
     *
     * @return The color mode (AUTO, ALWAYS, NEVER).
     */
    public ColorMode getColorMode() {
        return mColorMode;
    }

    /**
     * Checks if dynamic terminal progress is explicitly enabled.
     *
     * @return True if progress is enabled, false if disabled, null if default.
     */
    public Boolean getProgressEnabled() {
        return mProgressEnabled;
    }

    /**
     * Checks if target modules should be built.
     *
     * @return True if Soong build is required, false otherwise.
     */
    public boolean shouldBuild() {
        return mBuild;
    }

    /**
     * Checks if tests should be executed after build.
     *
     * @return True if tests should run, false otherwise.
     */
    public boolean shouldRun() {
        return mRun;
    }

    /**
     * Checks if the 'ravenwood-runtime' target should be built.
     *
     * @return True if runtime should be compiled, false otherwise.
     */
    public boolean buildRavenwoodRuntime() {
        return mBuildRavenwoodRuntime;
    }

    /**
     * Gets the per-class timeout in seconds.
     *
     * @return The timeout in seconds, or null if not specified.
     */
    public Integer getClassTimeout() {
        return mClassTimeout;
    }

    /**
     * Checks if the help message should be shown.
     *
     * @return True if help is requested, false otherwise.
     */
    public boolean showHelp() {
        return mShowHelp;
    }

    /**
     * Checks if the bash completion script should be printed.
     *
     * @return True if completion script is requested, false otherwise.
     */
    public boolean showBashCompletion() {
        return mShowBashCompletion;
    }

    /**
     * Prints the help message showing usage and options to stdout.
     */
    public static void printHelp() {
        System.out.println("Ravenrunner - A fast, parallel runner for Ravenwood tests.");
        System.out.println();
        System.out.println("Usage:");
        System.out.println("  ravenrunner [OPTIONS] TEST-MODULE[:CLASS[#METHOD]] "
                + "[TEST-MODULE ...]");
        System.out.println();
        System.out.println("Options:");
        System.out.println("  --sharding NUMBER           "
                + "Number of parallel shards (threads) to use. "
                + "Default is min(Runtime.getRuntime().availableProcessors(), 20).");
        System.out.println("  --show-log-path             "
                + "Append the log file path to each class summary line.");
        System.out.println("  --process-reuse             "
                + "Reuse worker subprocesses across test classes (enabled by default).");
        System.out.println("  --no-process-reuse          "
                + "Disable reusing worker subprocesses across test classes.");
        System.out.println("  --summary-only              "
                + "Print only the sorted final summary lines without real-time logs "
                + "or formatting.");
        System.out.println("  --color, --colors           "
                + "Force enable colored output (even when redirected).");
        System.out.println("  --no-color, --no-colors     "
                + "Force disable colored output.");
        System.out.println("  --progress                  "
                + "Force enable advanced terminal progress bar (only in terminal).");
        System.out.println("  --no-progress               "
                + "Force disable advanced terminal progress bar.");
        System.out.println("  --class-timeout SECONDS     "
                + "Timeout for each test class in seconds. Default is 300 (5 minutes).");
        System.out.println("  -t, --test                  "
                + "Test only: Skip building target modules.");
        System.out.println("  -b, --build                 "
                + "Build only: Skip running tests after build.");
        System.out.println("  --no-build-ravenwood-runtime "
                + "Skip building 'ravenwood-runtime' framework libraries.");
        System.out.println("  -h, --help                  "
                + "Show this help message and exit.");
        System.out.println("  --bash-completion           "
                + "Print the bash completion script and exit.");
    }
}
