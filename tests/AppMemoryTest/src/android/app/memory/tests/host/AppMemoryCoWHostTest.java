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

package android.app.memory.tests.host;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.android.tradefed.device.ITestDevice;
import com.android.tradefed.log.LogUtil.CLog;
import com.android.tradefed.result.FileInputStreamSource;
import com.android.tradefed.result.LogDataType;
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner;
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner.TestLogData;
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner.TestMetrics;
import com.android.tradefed.testtype.junit4.BaseHostJUnit4Test;
import com.android.tradefed.util.CommandResult;
import com.android.tradefed.util.CommandStatus;
import com.android.tradefed.util.RunUtil;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RunWith(DeviceJUnit4ClassRunner.class)
public class AppMemoryCoWHostTest extends BaseHostJUnit4Test {
    private static final String HELPER_PACKAGE = "android.app.memory.testhelper";
    private static final String HELPER_ACTIVITY = HELPER_PACKAGE + "/.EmptyActivity";

    private static final String TMP_DIR = "/data/local/tmp/appmemorytest";
    private static final String PERF_DATA_PATH = TMP_DIR + "/perf.data";
    private static final String COW_MAP_PATH = TMP_DIR + "/cow_map.txt";
    private static final String READY_FIFO_PATH = TMP_DIR + "/simpleperf_ready";
    private static final String ESTIMATOR_PATH = "/data/local/tmp/cow_estimator_helper";

    private static final int RECORD_DURATION_SECS = 15;
    private static final int DEFAULT_PAGE_SIZE = 4096;

    @Rule public TestMetrics metrics = new TestMetrics();

    @Rule public TestLogData logs = new TestLogData();

    private ITestDevice mDevice;
    private ExecutorService mExecutor;
    private int mPageSize = DEFAULT_PAGE_SIZE;

    @Before
    public void setUp() throws Exception {
        mDevice = getDevice();
        assertNotNull("Device not connected", mDevice);

        // Ensure device is running as root. Linux kernel 4.0+ requires CAP_SYS_ADMIN (root)
        // to inspect Page Frame Numbers (PFNs) in /proc/<pid>/pagemap. Without root,
        // kernel zero-fills PFNs, causing false 0 CoW page calculations.
        assertTrue("Failed to enable ADB root", mDevice.enableAdbRoot());

        mExecutor = Executors.newSingleThreadExecutor();

        // Query device page size dynamically
        String pageSizeStr = mDevice.executeShellCommand("getconf PAGESIZE").trim();
        try {
            mPageSize = Integer.parseInt(pageSizeStr);
            CLog.i("Detected device page size: " + mPageSize);
        } catch (NumberFormatException e) {
            CLog.w(
                    "Failed to parse page size: '"
                            + pageSizeStr
                            + "', using default "
                            + DEFAULT_PAGE_SIZE);
        }

        // Ensure temp directory exists
        mDevice.executeShellCommand("mkdir -p " + TMP_DIR);

        // Create FIFO for simpleperf synchronization
        mDevice.executeShellCommand("rm -f " + READY_FIFO_PATH + " && mkfifo " + READY_FIFO_PATH);

        // Ensure estimator binary is executable
        mDevice.executeShellCommand("chmod a+rx " + ESTIMATOR_PATH);
    }

    @After
    public void tearDown() throws Exception {
        if (mDevice != null) {
            // Ensure simpleperf is killed and clean up temp files
            mDevice.executeShellCommand("killall simpleperf");
            mDevice.executeShellCommand("rm -rf " + TMP_DIR);
        }
        if (mExecutor != null) {
            mExecutor.shutdownNow();
        }
    }

    @Test
    public void testAppCoW() throws Exception {
        // Start simpleperf in background before the fork and app start
        CLog.i("Starting simpleperf in background...");
        Future<String> simpleperfFuture =
                mExecutor.submit(
                        () -> {
                            try {
                                String cmd = getSimpleperfCommand();
                                CLog.d("Executing simpleperf cmd: " + cmd);
                                return mDevice.executeShellCommand(cmd);
                            } catch (Exception e) {
                                CLog.e("Error running simpleperf: " + e.getMessage());
                                return null;
                            }
                        });

        // Wait for simpleperf to start and be ready
        CLog.i("Waiting for simpleperf to start...");
        String status = mDevice.executeShellCommand("timeout 5 cat " + READY_FIFO_PATH).trim();
        assertTrue("simpleperf failed to start or write ready status: " + status,
                "STARTED".equals(status));
        CLog.i("simpleperf is ready!");

        // Start helper activity (cold start)
        String startCmd = "am start-activity -S -W -n " + HELPER_ACTIVITY;
        CLog.i("Starting helper activity: %s", startCmd);
        String startResult = mDevice.executeShellCommand(startCmd);
        CLog.i("Start activity result: %s", startResult.trim());

        // Wait for simpleperf to finish recording
        CLog.i("Waiting for simpleperf to finish...");
        String simpleperfOutput = simpleperfFuture.get(RECORD_DURATION_SECS + 5, TimeUnit.SECONDS);
        CLog.i("simpleperf output:\n%s", simpleperfOutput);

        // Get PIDs
        String appPid = mDevice.executeShellCommand("pidof -s " + HELPER_PACKAGE).trim();
        assertNotNull("Could not get PID for package " + HELPER_PACKAGE, appPid);
        assertTrue("App PID is not a valid number: " + appPid, appPid.matches("\\d+"));

        String zygotePid = mDevice.executeShellCommand("pidof -s zygote64").trim();
        if (zygotePid.isEmpty()) {
            zygotePid = mDevice.executeShellCommand("pidof -s zygote").trim();
        }
        assertNotNull("Could not get Zygote PID", zygotePid);
        assertTrue("Zygote PID is not a valid number: " + zygotePid, zygotePid.matches("\\d+"));

        // Baseline guard: App PID must be distinct from Zygote PID to avoid same-page comparison.
        assertTrue(
                "App PID (" + appPid + ") must not equal Zygote PID (" + zygotePid + ")",
                !appPid.equals(zygotePid));

        // Run cow_estimator_helper and output the page map
        CLog.i(
                "Running cow_estimator_helper for Zygote PID: %s, App PID: %s, output map: %s",
                zygotePid, appPid, COW_MAP_PATH);
        String estimatorCmd =
                String.format("%s %s %s %s", ESTIMATOR_PATH, zygotePid, appPid, COW_MAP_PATH);
        String estimatorOutput = mDevice.executeShellCommand(estimatorCmd);
        CLog.i("cow_estimator_helper output:\n%s", estimatorOutput);

        // Parse metrics from output
        long cowPages = 0;
        long redundantPages = 0;
        long mostlyRedundantPages = 0;

        Pattern cowPattern = Pattern.compile("Both present, diff PFN \\(CoW'ed\\): (\\d+)");
        Pattern redundantPattern = Pattern.compile("0 bytes changed \\(Redundant CoW\\): (\\d+)");
        Pattern mostlyRedundantPattern = Pattern.compile("1-8 bytes changed:\\s+(\\d+)");

        for (String line : estimatorOutput.split("\n")) {
            Matcher cowMatcher = cowPattern.matcher(line);
            if (cowMatcher.find()) {
                cowPages = Long.parseLong(cowMatcher.group(1));
            }
            Matcher redundantMatcher = redundantPattern.matcher(line);
            if (redundantMatcher.find()) {
                redundantPages = Long.parseLong(redundantMatcher.group(1));
            }
            Matcher mostlyRedundantMatcher = mostlyRedundantPattern.matcher(line);
            if (mostlyRedundantMatcher.find()) {
                mostlyRedundantPages = Long.parseLong(mostlyRedundantMatcher.group(1));
            }
        }

        long cowBytes = cowPages * mPageSize;
        long redundantBytes = redundantPages * mPageSize;

        CLog.i(
                "Parsed CoW Bytes: %d, Redundant CoW Bytes: %d, Mostly Redundant CoW Bytes: %d",
                cowBytes, redundantBytes, mostlyRedundantPages * mPageSize);

        // Report metrics
        metrics.addTestMetric("appmemorytest_zygote_cow_bytes", String.valueOf(cowBytes));
        metrics.addTestMetric(
                "appmemorytest_zygote_cow_redundant_bytes", String.valueOf(redundantBytes));
        metrics.addTestMetric(
                "appmemorytest_zygote_cow_mostly_redundant_bytes",
                String.valueOf(mostlyRedundantPages * mPageSize));

        // Pull perf.data and cow_map.txt to host
        File localPerfData = mDevice.pullFile(PERF_DATA_PATH);
        assertNotNull("Failed to pull perf.data", localPerfData);
        CLog.i("Pulled perf.data to: %s", localPerfData.getAbsolutePath());

        File localCowMap = mDevice.pullFile(COW_MAP_PATH);
        assertNotNull("Failed to pull cow_map.txt", localCowMap);
        CLog.i("Pulled cow_map.txt to: %s", localCowMap.getAbsolutePath());

        // Save raw logs
        try (FileInputStreamSource stream = new FileInputStreamSource(localPerfData)) {
            logs.addTestLog("perf.data", LogDataType.UNKNOWN, stream);
        }
        try (FileInputStreamSource stream = new FileInputStreamSource(localCowMap)) {
            logs.addTestLog("cow_map.txt", LogDataType.TEXT, stream);
        }

        // Find generate_cow_profiles binary using Tradefed dependency resolution
        File generatorBinary = null;
        try {
            generatorBinary =
                    getTestInformation().getDependencyFile("generate_cow_profiles", false);
        } catch (Exception e) {
            CLog.w("Failed to find generate_cow_profiles binary: " + e.getMessage());
        }

        if (generatorBinary == null || !generatorBinary.exists()) {
            fail("Could not find generate_cow_profiles binary dependency");
        }

        File localOutFull = new File(localPerfData.getParentFile(), "cow_full.profile");
        File localOutRedundant = new File(localPerfData.getParentFile(), "cow_redundant.profile");
        File localOutMostlyRedundant =
                new File(localPerfData.getParentFile(), "cow_mostly_redundant.profile");

        // Ensure the packaged binary is executable
        generatorBinary.setExecutable(true);

        // Execute the self-contained python binary to generate pprof profiles
        String[] cmd = {
            generatorBinary.getAbsolutePath(),
            "--perf_data",
            localPerfData.getAbsolutePath(),
            "--cow_map",
            localCowMap.getAbsolutePath(),
            "--out_full",
            localOutFull.getAbsolutePath(),
            "--out_redundant",
            localOutRedundant.getAbsolutePath(),
            "--out_mostly_redundant",
            localOutMostlyRedundant.getAbsolutePath(),
            "--page_size",
            String.valueOf(mPageSize)
        };

        CLog.i("Running profile generator: " + String.join(" ", cmd));
        CommandResult result = RunUtil.getDefault().runTimedCmd(60000, cmd);
        CLog.i("Generator stdout:\n" + result.getStdout());
        if (result.getStatus() != CommandStatus.SUCCESS) {
            CLog.e("Generator stderr:\n" + result.getStderr());
            fail("Failed to generate pprof profiles: " + result.getStderr());
        }

        // Save generated profiles as artifacts
        try (FileInputStreamSource stream = new FileInputStreamSource(localOutFull)) {
            logs.addTestLog("cow_full.profile", LogDataType.UNKNOWN, stream);
        }
        try (FileInputStreamSource stream = new FileInputStreamSource(localOutRedundant)) {
            logs.addTestLog("cow_redundant.profile", LogDataType.UNKNOWN, stream);
        }
        try (FileInputStreamSource stream = new FileInputStreamSource(localOutMostlyRedundant)) {
            logs.addTestLog("cow_mostly_redundant.profile", LogDataType.UNKNOWN, stream);
        }
        CLog.i(
                "Successfully generated and logged cow_full.profile, cow_redundant.profile"
                        + " and cow_mostly_redundant.profile");
    }

    // Field offset of 'address' within kernel struct vm_fault:
    // - 64-bit kernels (arm64, x86_64): +24 bytes
    //   (valid for modern Linux kernels 4.x through 6.x+)
    // - 32-bit kernels (arm, x86): +16 bytes
    // Note: Dynamic resolution via bpftool is not universally available
    // across target devices/emulators.
    private int getKprobeAddressOffset() {
        try {
            String arch = mDevice.executeShellCommand("uname -m").trim();
            CLog.i("Detected target device architecture: %s", arch);
            if (!arch.contains("64")) {
                return 16;
            }
            return 24;
        } catch (Exception e) {
            CLog.w(
                    "Failed to query kernel arch for kprobe offset: %s, defaulting to 24",
                    e.getMessage());
            return 24;
        }
    }

    private String getSimpleperfCommand() {
        int addressOffset = getKprobeAddressOffset();
        return String.format(
                "simpleperf record "
                        // Record system-wide (-a)
                        + "-a "
                        // Register a kprobe on do_wp_page (Write-Protect Page Fault).
                        // - 'do_wp_page' signature:
                        //     vm_fault_t do_wp_page(struct vm_fault *vmf)
                        // - '$arg1' is the pointer to 'struct vm_fault' (first argument).
                        // - '+24($arg1)' or dynamic offset accesses the 'address' field
                        //   in struct vm_fault.
                        // - 'addr=' assigns this faulting virtual address to the 'addr'
                        //   field in the trace event.
                        + "--kprobe 'p:mm_fault_wp do_wp_page addr=+%d($arg1)' "
                        // Trace the registered kprobe event.
                        + "-e kprobes:mm_fault_wp "
                        // Enable call graphs (-g) for stack traces.
                        + "-g "
                        // Sample every single event occurrence (-c 1) to avoid missing
                        // any CoW.
                        + "-c 1 "
                        // Use a large internal buffer (-m 8192 pages) to prevent
                        // sample drops under load.
                        + "-m 8192 "
                        // Defer stack unwinding to post-processing on host to minimize
                        // recording overhead.
                        + "--post-unwind=yes "
                        // Limit recording duration.
                        + "--duration %d "
                        // Output path.
                        + "-o %s "
                        // Signal ready status by writing to FD 3, which is redirected to the FIFO.
                        // This allows the host to block-read the FIFO and synchronize start.
                        + "--start_profiling_fd 3 3>%s",
                addressOffset, RECORD_DURATION_SECS, PERF_DATA_PATH, READY_FIFO_PATH);
    }
}
