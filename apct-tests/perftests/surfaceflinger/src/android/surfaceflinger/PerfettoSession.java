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

import android.app.UiAutomation;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import androidx.test.InstrumentationRegistry;
import androidx.test.uiautomator.UiDevice;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * A session manager for collecting Perfetto system traces during a test run.
 *
 * Handles writing a Perfetto configuration file, starting the `perfetto`
 * command-line tool in a background thread, and moving the generated trace file to the
 * requested output directory upon completion. We need to use a temporary file because
 * perfetto has restricted permissions and can only read and write to certain directories.
 *
 *
 * Example usage:
 * <pre>{@code
 * try (PerfettoSession session = new PerfettoSession(
 *         uiDevice, testName, runIndex, outputDir, durationMs)) {
 *     // Run test workload
 * }
 * // Trace file is now available in outputDir
 * }</pre>
 */
public class PerfettoSession implements AutoCloseable {
    private static final String TAG = "PerfettoSession";
    private static final String CONFIG_TEMPLATE = """
            buffers {
              size_kb: 65536
              fill_policy: DISCARD
            }
            buffers {
              size_kb: 4096
              fill_policy: DISCARD
            }
            data_sources {
              config {
                name: "linux.ftrace"
                ftrace_config {
                  ftrace_events: "task/task_newtask"
                  ftrace_events: "task/task_rename"
                  ftrace_events: "power/*"
                  ftrace_events: "sched/sched_switch"
                  ftrace_events: "power/suspend_resume"
                  ftrace_events: "sched/sched_process_exit"
                  ftrace_events: "sched/sched_process_free"
                  ftrace_events: "sched/sched_blocked_reason"
                  ftrace_events: "sched/sched_wakeup"
                  ftrace_events: "sched/sched_wakeup_new"
                  ftrace_events: "sched/sched_waking"
                  ftrace_events: "power/cpu_frequency"
                  ftrace_events: "power/cpu_idle"
                  ftrace_events: "power/gpu_frequency"
                  ftrace_events: "gpu_mem/gpu_mem_total"
                  ftrace_events: "power/gpu_work_period"
                  ftrace_events: "ftrace/print"
                  atrace_categories: "aidl"
                  atrace_categories: "am"
                  atrace_categories: "binder_driver"
                  atrace_categories: "gfx"
                  atrace_categories: "hal"
                  atrace_categories: "idle"
                  atrace_categories: "input"
                  atrace_categories: "memory"
                  atrace_categories: "power"
                  atrace_categories: "sched"
                  atrace_categories: "thermal"
                  atrace_categories: "view"
                  atrace_categories: "webview"
                  atrace_categories: "wm"
                  atrace_categories: "workq"
                  atrace_apps: "*"
                  symbolize_ksyms: true
                  disable_generic_events: true
                }
              }
            }
            data_sources {
              config {
                name: "linux.process_stats"
                target_buffer: 1
                process_stats_config {
                  scan_all_processes_on_start: true
                  proc_stats_poll_ms: 1000
                }
              }
            }
            data_sources {
              config {
                name: "linux.sys_stats"
                sys_stats_config {
                  stat_period_ms: 1000
                  stat_counters: STAT_CPU_TIMES
                  stat_counters: STAT_FORK_COUNT
                  cpufreq_period_ms: 1000
                }
              }
            }
            data_sources {
              config {
                name: "android.gpu.memory"
              }
            }
            data_sources {
              config {
                name: "android.surfaceflinger.frametimeline"
              }
            }
            duration_ms: %d
            """;

    private final UiDevice mUiDevice;
    private final String mOutputFile;
    private final String mTempOutputFile;
    private final Thread mThread;

    public PerfettoSession(final UiDevice uiDevice, final String testName, final int runIndex,
            final String outputDir, final long durationMs) {
        mUiDevice = uiDevice;
        final String nameWithRun = testName + (runIndex >= 0 ? "_run_" + runIndex : "");
        mOutputFile = outputDir + "/perfetto_" + nameWithRun + ".trace";
        mTempOutputFile = "/data/misc/perfetto-traces/perfetto_" + nameWithRun + ".trace";

        try {
            mUiDevice.executeShellCommand("mkdir -p " + outputDir);
            mUiDevice.executeShellCommand("rm -f " + mOutputFile);
            final String config = CONFIG_TEMPLATE.formatted(durationMs);
            final String perfettoCmd = "perfetto --txt -c - -o " + mTempOutputFile;
            mThread = new Thread(() -> {
                try {
                    Log.d(TAG, "Running perfetto cmd: " + perfettoCmd);
                    final UiAutomation uiAutomation =
                            InstrumentationRegistry.getInstrumentation().getUiAutomation();
                    final ParcelFileDescriptor[] fds =
                            uiAutomation.executeShellCommandRw(perfettoCmd);
                    try (ParcelFileDescriptor.AutoCloseOutputStream os =
                                 new ParcelFileDescriptor.AutoCloseOutputStream(fds[1])) {
                        os.write(config.getBytes(StandardCharsets.UTF_8));
                    }
                    try (ParcelFileDescriptor.AutoCloseInputStream is =
                                 new ParcelFileDescriptor.AutoCloseInputStream(fds[0])) {
                        is.readAllBytes();
                    }
                } catch (final IOException e) {
                    Log.e(TAG, "Failed to run perfetto", e);
                }
            });
            mThread.start();
        } catch (final IOException e) {
            throw new RuntimeException("Failed to initialize perfetto session", e);
        }
    }

    @Override
    public void close() throws Exception {
        mThread.join();
        mUiDevice.executeShellCommand("mv " + mTempOutputFile + " " + mOutputFile);
    }
}
