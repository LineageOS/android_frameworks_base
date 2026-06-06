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

package android.surfaceflinger;

import android.util.Log;

import androidx.test.uiautomator.UiDevice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A session manager for collecting performance metrics using `simpleperf` during a test run.
 *
 * This class handles executing `simpleperf record` and `simpleperf stat` commands in the background
 * to profile a specific process (e.g., surfaceflinger) during a test iteration. It provides
 * functionality to:
 * <ul>
 *   <li>Start recording instruction traces and call graphs.</li>
 *   <li>Collect execution statistics like total instruction counts.</li>
 *   <li>Parse the output files to extract metrics.</li>
 *   <li>Calculate statistics across multiple runs, including outlier removal.</li>
 * </ul>
 *
 * Example usage:
 * <pre>{@code
 * try (SimpleperfSession session = new SimpleperfSession(
 *         uiDevice, pid, runIndex, testName, outputDir)) {
 *     // Run test workload
 * }
 * Double instructionCounts = session.getInstructionCounts();
 * }</pre>
 */
public class SimpleperfSession implements AutoCloseable {
    private static final String TAG = "SimpleperfSession";
    private final UiDevice mUiDevice;
    private final String mRecordOutputFile;
    private final String mStatOutputFile;
    private final int mRunIndex;
    private final String mTestName;
    private final Thread mRecordThread;
    private final Thread mStatThread;

    private static final Pattern INSTRUCTIONS_PATTERN =
            Pattern.compile("\\s*([0-9,]+)\\s+instructions");
    private static final Pattern TIME_PATTERN = Pattern.compile("Total test time:\\s*([0-9.]+)");

    /**
     * Get the record output file path.
     */
    public static String getRecordOutputFile(String outputDir, String testName, int runIndex) {
        return outputDir + "/perf_" + testName + "_run_" + runIndex + ".data";
    }

    /**
     * Get the stat output file path.
     */
    public static String getStatOutputFile(String outputDir, String testName, int runIndex) {
        return outputDir + "/stat_" + testName + "_" + runIndex + ".txt";
    }

    public SimpleperfSession(UiDevice uiDevice, String pid, int runIndex, String testName,
            String outputDir) {
        mUiDevice = uiDevice;
        mRunIndex = runIndex;
        mTestName = testName;
        mRecordOutputFile = getRecordOutputFile(outputDir, testName, runIndex);
        mStatOutputFile = getStatOutputFile(outputDir, testName, runIndex);

        try {
            mUiDevice.executeShellCommand("mkdir -p " + outputDir);
            mUiDevice.executeShellCommand("rm -f " + mRecordOutputFile);
            mUiDevice.executeShellCommand("rm -f " + mStatOutputFile);
        } catch (IOException e) {
            Log.w(TAG, "Failed to create dir or pre-clean stale simpleperf files", e);
        }

        String recordCmd = "simpleperf record -e instructions -p " + pid + " -g -o "
                + mRecordOutputFile;
        String statCmd = "simpleperf stat -e instructions -p " + pid
                + " -o " + mStatOutputFile;

        mRecordThread = new Thread(() -> {
            try {
                mUiDevice.executeShellCommand(recordCmd);
            } catch (IOException e) {
                Log.e(TAG, "Failed to run simpleperf record", e);
            }
        });
        mRecordThread.start();

        mStatThread = new Thread(() -> {
            try {
                mUiDevice.executeShellCommand(statCmd);
            } catch (IOException e) {
                Log.e(TAG, "Failed to run simpleperf stat", e);
            }
        });
        mStatThread.start();
    }

    @Override
    public void close() throws Exception {
        mUiDevice.executeShellCommand("pkill -INT -f " + mRecordOutputFile);
        mUiDevice.executeShellCommand("pkill -INT -f " + mStatOutputFile);
        mRecordThread.join();
        mStatThread.join();
    }

    public Double getInstructionCounts() throws IOException {
        String output = mUiDevice.executeShellCommand("cat " + mStatOutputFile);
        Log.d(TAG, "Simpleperf stat output for " + mTestName + " run " + mRunIndex
                + ":\n" + output);
        Double result = parseSimpleperfOutput(output);
        return result;
    }

    /**
     * Get the simpleperf session result.
     */
    public Optional<Result> getResult() throws IOException {
        Double instructionCount = getInstructionCounts();
        if (instructionCount == null) {
            return Optional.empty();
        }
        return Optional.of(new Result(instructionCount / 1_000_000.0, mRunIndex));
    }

    private static Double parseSimpleperfOutput(String output) {
        long metricVal = 0;
        double actualDuration = 0;

        try (BufferedReader reader = new BufferedReader(new StringReader(output))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("instructions")) {
                    Matcher m = INSTRUCTIONS_PATTERN.matcher(line);
                    if (m.find()) {
                        String valStr = m.group(1).replace(",", "");
                        metricVal = Long.parseLong(valStr);
                    }
                } else if (line.contains("Total test time:")) {
                    Matcher m = TIME_PATTERN.matcher(line);
                    if (m.find()) {
                        actualDuration = Double.parseDouble(m.group(1));
                    }
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to parse simpleperf output", e);
        }

        if (metricVal > 0 && actualDuration > 0) {
            return metricVal / actualDuration;
        }
        return null;
    }

    public static class Result {
        public final double mValue;
        public final int mRunIndex;
        public Result(double value, int runIndex) {
            mValue = value;
            mRunIndex = runIndex;
        }
    }

    public static class Stats {
        public final double mMean;
        public final double mStdDev;
        public final double mCv;
        public final double mVariance;
        public final int mHighestRun;
        public final int mLowestRun;
        public final List<Result> mRuns;

        public Stats(double mean, double stdDev, double cv, double variance,
                int highestRun, int lowestRun, List<Result> runs) {
            this.mMean = mean;
            this.mStdDev = stdDev;
            this.mCv = cv;
            this.mVariance = variance;
            this.mHighestRun = highestRun;
            this.mLowestRun = lowestRun;
            this.mRuns = runs;
        }

        /**
         * Calculate stats for the run.
         */
        public static Stats calculateStats(List<Result> values, String name) {
            List<Result> runs = new java.util.ArrayList<>(values);
            removeOutliers(runs, name);
            double mean = getMean(runs);
            double stdDev = getStdDev(runs, mean);
            double variance = getVariance(runs, mean);
            double cv = getCoefficientOfVariation(runs, mean);

            int highestRun = -1;
            int lowestRun = -1;
            double highest = Double.MIN_VALUE;
            double lowest = Double.MAX_VALUE;
            for (Result data : runs) {
                if (data.mValue > highest) {
                    highest = data.mValue;
                    highestRun = data.mRunIndex;
                }
                if (data.mValue < lowest) {
                    lowest = data.mValue;
                    lowestRun = data.mRunIndex;
                }
            }
            return new Stats(mean, stdDev, cv, variance, highestRun, lowestRun, runs);
        }

        private static void removeOutliers(List<Result> results, String testName) {
            if (results.size() < 4) return;

            results.sort((a, b) -> Double.compare(a.mValue, b.mValue));
            int n = results.size();
            double q1 = results.get(n / 4).mValue;
            double q3 = results.get((n * 3) / 4).mValue;
            double iqr = q3 - q1;
            double lowerBound = q1 - 1.5 * iqr;
            double upperBound = q3 + 1.5 * iqr;

            results.removeIf(val -> {
                boolean isOutlier = val.mValue < lowerBound || val.mValue > upperBound;
                if (isOutlier) {
                    Log.i(TAG, testName + " - Removing outlier (IQR): " + val.mValue);
                }
                return isOutlier;
            });
        }

        private static double getMean(List<Result> results) {
            double sum = 0;
            for (Result val : results) {
                sum += val.mValue;
            }
            return sum / results.size();
        }

        private static double getVariance(List<Result> results, double mean) {
            double sumSquaredDiffs = 0;
            for (Result val : results) {
                sumSquaredDiffs += Math.pow(val.mValue - mean, 2);
            }
            return sumSquaredDiffs / results.size();
        }

        private static double getStdDev(List<Result> results, double mean) {
            return Math.sqrt(getVariance(results, mean));
        }

        private static double getCoefficientOfVariation(List<Result> results, double mean) {
            return getStdDev(results, mean) / mean;
        }
    }
}
