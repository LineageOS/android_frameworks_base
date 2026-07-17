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

package com.android.server.appinteraction;

import android.os.Handler;
import android.os.ShellCommand;

import com.android.internal.os.BackgroundThread;

import java.io.PrintWriter;
import java.util.concurrent.atomic.AtomicLong;

/** Shell commands for the AppInteractionManagerService. */
public class AppInteractionManagerServiceShellCommand extends ShellCommand {

    public AppInteractionManagerServiceShellCommand() {}

    @Override
    public int onCommand(String cmd) {
        if (cmd == null) {
            return handleDefaultCommands(cmd);
        }
        try {
            switch (cmd) {
                case "set-test-session-timeout":
                    return setTestSessionTimeout();
                case "reset-test-session-timeout":
                    return resetTestSessionTimeout();
                default:
                    return handleDefaultCommands(cmd);
            }
        } catch (Exception e) {
            getOutPrintWriter().println("Exception: " + e);
        }
        return -1;
    }

    @Override
    public void onHelp() {
        PrintWriter pw = getOutPrintWriter();
        pw.println("AppInteractionManagerService commands:");
        pw.println("  help");
        pw.println("    Print this help text.");
        pw.println("  set-test-session-timeout --timeout <TIMEOUT_MS>");
        pw.println("    Sets the session timeout for testing.");
        pw.println("  reset-test-session-timeout");
        pw.println("    Resets the session timeout for testing.");
        pw.println();
    }

    private int setTestSessionTimeout() {
        final PrintWriter pw = getOutPrintWriter();
        long timeout = -1;
        String opt;
        while ((opt = getNextOption()) != null) {
            if (opt.equals("--timeout")) {
                try {
                    timeout = Long.parseLong(getNextArgRequired());
                } catch (NumberFormatException e) {
                    pw.println("Fail to parse timeout");
                    return -1;
                }
            } else {
                pw.println("Unknown option: " + opt);
                return -1;
            }
        }
        if (timeout <= 0) {
            pw.println("Invalid timeout of " + timeout);
            return -1;
        }
        setTestOverrideWithTimeout(ServiceConfig.sTestSessionTimeoutMillis, timeout);
        pw.println("Set test session timeout to " + timeout);
        return 0;
    }

    private int resetTestSessionTimeout() {
        ServiceConfig.sTestSessionTimeoutMillis.set(0);
        BackgroundThread.getHandler()
                .removeCallbacksAndMessages(ServiceConfig.sTestSessionTimeoutMillis);
        return 0;
    }

    private void setTestOverrideWithTimeout(AtomicLong target, long value) {
        target.set(value);
        Handler handler = BackgroundThread.getHandler();
        handler.removeCallbacksAndMessages(target);
        handler.postDelayed(
                () -> {
                    target.compareAndSet(value, 0);
                },
                target,
                10 * 60 * 1000L);
    }
}
