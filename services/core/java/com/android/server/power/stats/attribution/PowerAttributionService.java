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

package com.android.server.power.stats.attribution;

import android.app.ActivityManagerInternal;
import android.bpfprogs.flags.Flags;
import android.content.Context;
import android.os.Binder;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.ShellCommand;
import android.os.SystemClock;
import android.os.Trace;
import android.util.LongSparseArray;
import android.util.LruCache;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.os.ProcStatsUtil;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.IndentingPrintWriter;
import com.android.server.LocalServices;
import com.android.server.SystemService;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileReader;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Service that monitors SoC energy consumption using eBPF.
 */
public class PowerAttributionService extends SystemService {
    private static final String TAG = "PowerAttributionService";
    private static final long POLLING_INTERVAL_MS = TimeUnit.MINUTES.toMillis(1);
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final int KEY_PID_SHIFT = 32;
    @VisibleForTesting static final int MAX_CPUS = 16;
    @VisibleForTesting int mMaxStatsSize = 2048;

    public static class CpuEnergyAttributionStats {
        public long duration;
        public long energy;
        public String name;
    }

    private final Context mContext;
    @GuardedBy("mProcessStats")
    final LruCache<Long, CpuEnergyAttributionStats> mProcessStats =
            new LruCache<>(mMaxStatsSize);
    @VisibleForTesting boolean mEnabled = false;
    private long mSessionStartTimeNs = 0;
    private final Binder mService = new Binder() {
        @Override
        protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            PowerAttributionService.this.dump(fd, pw, args);
        }

        @Override
        public void onShellCommand(FileDescriptor in, FileDescriptor out, FileDescriptor err,
                String[] args, ShellCallback callback, ResultReceiver resultReceiver) {
            if (!isCallerShell()) {
                Slog.w(TAG, "Only shell is allowed to call power_attribution shell commands");
                return;
            }
            (new PowerAttributionShellCommand())
                    .exec(this, in, out, err, args, callback, resultReceiver);
        }
    };

    boolean isCallerShell() {
        final int callingUid = Binder.getCallingUid();
        return callingUid == Process.SHELL_UID || callingUid == Process.ROOT_UID;
    }

    public PowerAttributionService(Context context) {
        super(context);
        mContext = context;
    }

    @Override
    public void onStart() {
        Slog.v(TAG, "PowerAttributionService starting...");
        mSessionStartTimeNs = SystemClock.elapsedRealtimeNanos();
        publishBinderService("power_attribution", mService);

        BackgroundThread.getHandler().post(this::initPolling);
    }

    private void initPolling() {
        if (!Flags.wattsonOnDevice()) {
            Slog.v(TAG, "PowerAttribution feature flag is disabled.");
            return;
        }
        try {
            if (!nativeInit()) {
                Slog.v(TAG, "PowerAttribution is unsupported on this device. Disabling.");
                return;
            }
            mEnabled = true;
            nativeSetTopology(discoverTopology("/sys/devices/system/cpu/cpufreq"));
        } catch (Throwable t) {
            Slog.e(TAG, "Exception during BPF initialization", t);
            return;
        }

        pollAndScheduleEnergyData();
    }

    private void pollAndScheduleEnergyData() {
        pollEnergyDataInternal();
        BackgroundThread.getHandler().removeCallbacks(this::pollAndScheduleEnergyData);
        BackgroundThread.getHandler().postDelayed(
                this::pollAndScheduleEnergyData, POLLING_INTERVAL_MS);
    }

    void clearEnergyStats() {
        synchronized (mProcessStats) {
            // Poll once to clear the BPF map
            nativePollEnergy();

            mProcessStats.evictAll();
            mSessionStartTimeNs = SystemClock.elapsedRealtimeNanos();
        }
    }

    void parseRelatedCpus(int clusterId, String line, int[] cpuToClusterMap) {
        if (line == null) {
            return;
        }
        String[] cpuStrings = line.trim().split("\\s+");
        for (String cpuStr : cpuStrings) {
            if (cpuStr.isEmpty()) {
                continue;
            }
            try {
                int cpuIdx = Integer.parseInt(cpuStr);
                if (cpuIdx >= 0 && cpuIdx < MAX_CPUS) {
                    cpuToClusterMap[cpuIdx] = clusterId;
                }
            } catch (NumberFormatException e) {
                Slog.e(TAG, "Failed to parse CPU index: " + cpuStr, e);
            }
        }
    }

    int[] discoverTopology(String cpufreqPath) {
        int[] cpuToClusterMap = new int[MAX_CPUS];
        Arrays.fill(cpuToClusterMap, -1);

        try {
            File cpufreqDir = new File(cpufreqPath);
            if (!cpufreqDir.exists()) {
                return cpuToClusterMap;
            }

            File[] policies = cpufreqDir.listFiles(f -> f.getName().startsWith("policy"));
            if (policies == null) {
                return cpuToClusterMap;
            }

            for (File policy : policies) {
                int clusterId = Integer.parseInt(policy.getName().replace("policy", ""));
                File relatedCpusFile = new File(policy, "related_cpus");
                if (relatedCpusFile.exists()) {
                    try (BufferedReader reader =
                                    new BufferedReader(new FileReader(relatedCpusFile))) {
                        parseRelatedCpus(clusterId, reader.readLine(), cpuToClusterMap);
                    }
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to discover CPU topology", e);
        }

        StringBuilder sb = new StringBuilder("Discovered Topology: [");
        for (int i = 0; i < MAX_CPUS; i++) {
            sb.append(cpuToClusterMap[i]).append(i == MAX_CPUS - 1 ? "" : ", ");
        }
        sb.append("]");
        Slog.v(TAG, sb.toString());

        return cpuToClusterMap;
    }

    void pollEnergyDataInternal() {
        Trace.beginSection("PowerAttributionService#pollEnergyDataInternal");
        try {
            synchronized (mProcessStats) {
                // Data is flattened into tuple of (key, energy, duration)
                long[] flattened = nativePollEnergy();
                if (flattened == null) {
                    Slog.d(TAG, "Failed to poll deltas from BPF");
                    return;
                }
                for (int i = 0; i < flattened.length; i += 3) {
                    long key = flattened[i];
                    long energy = flattened[i + 1];
                    long duration = flattened[i + 2];
                    int pid = (int) (key >>> KEY_PID_SHIFT);

                    CpuEnergyAttributionStats stats = mProcessStats.get(key);
                    if (stats == null) {
                        stats = new CpuEnergyAttributionStats();
                        mProcessStats.put(key, stats);
                    }
                    stats.energy += energy;
                    stats.duration += duration;

                    if (stats.name == null || "unknown".equals(stats.name)) {
                        String resolvedName = getProcessName(pid);
                        if (!"unknown".equals(resolvedName)) {
                            stats.name = resolvedName;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Slog.e(TAG, "Error polling energy data", t);
        } finally {
            Trace.endSection();
        }
    }

    boolean checkDumpPermission(PrintWriter pw) {
        return DumpUtils.checkDumpAndUsageStatsPermission(mContext, TAG, pw);
    }

    private static final int PROCESS_NAME_COLUMN_WIDTH = 80;

    static String truncateName(String name, int maxLen) {
        if (name == null) {
            return "unknown";
        }
        if (name.length() <= maxLen) {
            return name;
        }
        if (maxLen <= 3) {
            return name.substring(0, maxLen);
        }
        return name.substring(0, maxLen - 3) + "...";
    }

    enum SortBy { ENERGY, POWER, DURATION, PID }

    void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!checkDumpPermission(pw)) {
            return;
        }

        if (!mEnabled) {
            pw.println("PowerAttribution is disabled on this device.");
            return;
        }

        dumpInternal(pw, SortBy.ENERGY);
    }

    void dumpInternal(PrintWriter pw, SortBy sortBy) {
        // Get snapshot while holding lock, then do processing/formatting
        Map<Long, CpuEnergyAttributionStats> snapshot;
        synchronized (mProcessStats) {
            snapshot = mProcessStats.snapshot();
        }

        IndentingPrintWriter ipw = new IndentingPrintWriter(pw, "  ");
        if (snapshot.isEmpty()) {
            ipw.println("No data collected yet.");
            return;
        }

        List<Map.Entry<Long, CpuEnergyAttributionStats>> entries = new ArrayList<>();
        for (Map.Entry<Long, CpuEnergyAttributionStats> entry : snapshot.entrySet()) {
            if (entry.getValue().duration > 0) {
                entries.add(entry);
            }
        }

        if (sortBy != null) {
            switch (sortBy) {
                case POWER:
                    entries.sort((a, b) -> {
                        double powerA = a.getValue().duration > 0
                                ? (double) a.getValue().energy / a.getValue().duration
                                : 0;
                        double powerB = b.getValue().duration > 0
                                ? (double) b.getValue().energy / b.getValue().duration
                                : 0;
                        return Double.compare(powerB, powerA);
                    });
                    break;
                case DURATION:
                    entries.sort(
                            (a, b) -> Long.compare(b.getValue().duration, a.getValue().duration));
                    break;
                case PID:
                    entries.sort((a, b)
                                         -> Integer.compare((int) (a.getKey() >>> KEY_PID_SHIFT),
                                                 (int) (b.getKey() >>> KEY_PID_SHIFT)));
                    break;
                case ENERGY:
                default:
                    entries.sort((a, b) -> Long.compare(b.getValue().energy, a.getValue().energy));
                    break;
            }
        }

        long nowNs = SystemClock.elapsedRealtimeNanos();
        ipw.println("PowerAttribution SoC Energy Statistics:");
        ipw.increaseIndent();
        ipw.println("Session Start (ns): " + mSessionStartTimeNs);
        ipw.println("Current Time  (ns): " + nowNs);
        ipw.println("Total Window   (s): "
                + String.format(
                        Locale.ROOT, "%.3f", (nowNs - mSessionStartTimeNs) / NANOS_PER_SECOND));
        ipw.println("");
        ipw.println(String.format("%-6s | %-80s | %-12s | %-12s | %-10s", "PID", "Process Name",
                "Energy (mWs)", "Duration (s)", "Power (mW)"));
        ipw.println("--------------------------------------------------------------------------"
                + "------------------------------------------------------------------------");
        for (Map.Entry<Long, CpuEnergyAttributionStats> entry : entries) {
            long key = entry.getKey();
            CpuEnergyAttributionStats stats = entry.getValue();
            int pid = (int) (key >>> KEY_PID_SHIFT);
            double energyMws = stats.energy / (NANOS_PER_SECOND * 1000);
            double durationSec = stats.duration / NANOS_PER_SECOND;
            double powerMw = (durationSec > 0) ? (energyMws / durationSec) : 0;

            String name = truncateName(stats.name, PROCESS_NAME_COLUMN_WIDTH);

            ipw.println(String.format(Locale.ROOT, "%-6d | %-80s | %-12.3f | %-12.3f | %-10.3f",
                    pid, name, energyMws, durationSec, powerMw));
        }
        ipw.decreaseIndent();
    }

    class PowerAttributionShellCommand extends ShellCommand {
        @Override
        public int onCommand(String cmd) {
            if (cmd == null) {
                return handleDefaultCommands(cmd);
            }

            final PrintWriter err = getErrPrintWriter();
            if (!mEnabled) {
                err.println("PowerAttribution is disabled on this device.");
                return -1;
            }

            switch (cmd) {
                case "dump":
                    return runDump();
                case "reset":
                    return runReset();
                default:
                    return handleDefaultCommands(cmd);
            }
        }

        private int runDump() {
            SortBy sortBy = SortBy.ENERGY;
            String opt;
            while ((opt = getNextOption()) != null) {
                if ("--sort".equals(opt) || "-s".equals(opt)) {
                    String val = getNextArgRequired().toLowerCase(Locale.ROOT);
                    switch (val) {
                        case "power" -> sortBy = SortBy.POWER;
                        case "duration" -> sortBy = SortBy.DURATION;
                        case "pid" -> sortBy = SortBy.PID;
                        case "energy" -> sortBy = SortBy.ENERGY;
                        default -> {
                            getErrPrintWriter().println("Unknown sort option: " + val);
                            return -1;
                        }
                    }
                } else {
                    getErrPrintWriter().println("Unknown option: " + opt);
                    return -1;
                }
            }

            final long token = Binder.clearCallingIdentity();
            try {
                pollAndScheduleEnergyData();
                final PrintWriter pw = getOutPrintWriter();
                dumpInternal(pw, sortBy);
                return 0;
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        private int runReset() {
            final long token = Binder.clearCallingIdentity();
            try {
                clearEnergyStats();
                final PrintWriter pw = getOutPrintWriter();
                pw.println("PowerAttribution energy statistics cleared.");
                return 0;
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }

        @Override
        public void onHelp() {
            final PrintWriter pw = getOutPrintWriter();
            pw.println("Power attribution (power_attribution) commands:");
            pw.println("  help");
            pw.println("    Print this help text.");
            pw.println("");
            pw.println("  dump [--sort|-s <energy|power|duration|pid>]");
            pw.println("    Polls fresh energy data from BPF and dumps statistics (default sort: "
                    + "energy).");
            pw.println("  reset");
            pw.println("    Clears accumulated energy statistics.");
            pw.println();
        }
    }

    @VisibleForTesting
    void setMaxStatsSize(int maxStatsSize) {
        mMaxStatsSize = maxStatsSize;
        synchronized (mProcessStats) {
            mProcessStats.resize(maxStatsSize);
        }
    }

    @VisibleForTesting
    Map<Long, CpuEnergyAttributionStats> getProcessStatsForTest() {
        synchronized (mProcessStats) {
            return mProcessStats.snapshot();
        }
    }

    String getProcessName(int pid) {
        if (pid == 0) {
            return "[idle]";
        }

        // Option 1: canonical package name from Android
        ActivityManagerInternal ami = LocalServices.getService(ActivityManagerInternal.class);
        if (ami != null) {
            String pkgName = ami.getPackageNameByPid(pid);
            if (pkgName != null && !pkgName.isEmpty()) {
                return pkgName;
            }
        }

        // Option 2: binary name launched in userspace
        String cmdline = ProcStatsUtil.readNullSeparatedFile("/proc/" + pid + "/cmdline");
        if (cmdline != null) {
            String[] parts = cmdline.trim().split("\\s+");
            if (parts.length > 0 && !parts[0].isEmpty()) {
                return parts[0];
            }
        }

        // Option 3: kernel thread name
        String comm = ProcStatsUtil.readSingleLineProcFile("/proc/" + pid + "/comm");
        if (comm != null) {
            comm = comm.trim();
            if (!comm.isEmpty()) {
                return "[" + comm + "]";
            }
        }

        return "unknown";
    }
    native boolean nativeInit();
    native long[] nativePollEnergy();
    native void nativeSetTopology(int[] cpuToPolicy);
}
