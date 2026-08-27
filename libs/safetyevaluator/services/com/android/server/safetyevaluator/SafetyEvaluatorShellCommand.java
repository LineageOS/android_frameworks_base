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

package com.android.server.safetyevaluator;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.os.ShellCommand;

import java.io.PrintWriter;

/**
 * Shell command handler for the Safety Evaluator service.
 *
 * <p>Supports CTS and developer shell operations via {@code adb shell cmd safety_evaluator ...}.
 */
public final class SafetyEvaluatorShellCommand extends ShellCommand {

    private final SafetyEvaluatorManagerService mService;

    public SafetyEvaluatorShellCommand(@NonNull SafetyEvaluatorManagerService service) {
        this.mService = service;
    }

    @Override
    public int onCommand(String cmd) {
        if (cmd == null) {
            return handleDefaultCommands(null);
        }

        final PrintWriter pw = getOutPrintWriter();
        try {
            switch (cmd) {
                case "set" -> {
                    return handleSet(pw);
                }
                case "get" -> {
                    return handleGet(pw);
                }
                case "reset" -> {
                    return handleReset(pw);
                }
                case "help" -> {
                    onHelp();
                    return 0;
                }
                default -> {
                    return handleDefaultCommands(cmd);
                }
            }
        } catch (IllegalArgumentException e) {
            pw.println("Error: " + e.getMessage());
            return -1;
        } catch (Exception e) {
            final PrintWriter errPw = getErrPrintWriter();
            errPw.println("Unexpected error: " + e.getMessage());
            e.printStackTrace(errPw);
            return -1;
        }
    }

    private int handleSet(PrintWriter pw) {
        String what = getNextArgRequired();
        switch (what) {
            case "temporary-service" -> {
                int userId = parseUserId(getNextArgRequired());
                String componentName = getNextArgRequired();
                int durationMs = Integer.parseInt(getNextArgRequired());
                mService.setTemporaryService(userId, componentName, durationMs);
                pw.println(
                        "Temporary safety evaluator service set to '"
                                + componentName
                                + "' for "
                                + durationMs
                                + "ms on user "
                                + userId);
                return 0;
            }
            case "default-service-enabled" -> {
                int userId = parseUserId(getNextArgRequired());
                boolean enabled = Boolean.parseBoolean(getNextArgRequired());
                mService.setDefaultServiceEnabled(userId, enabled);
                pw.println(
                        "Default safety evaluator service enabled="
                                + enabled
                                + " for user "
                                + userId);
                return 0;
            }
            default -> {
                getErrPrintWriter().println("Invalid set command: " + what);
                return -1;
            }
        }
    }

    private int handleGet(PrintWriter pw) {
        String what = getNextArgRequired();
        switch (what) {
            case "current-service" -> {
                int userId = parseUserId(getNextArgRequired());
                String service = mService.getServiceName(userId);
                pw.println(service != null ? service : "");
                return 0;
            }
            case "default-service" -> {
                int userId = parseUserId(getNextArgRequired());
                String service = mService.getDefaultServiceName(userId);
                pw.println(service != null ? service : "");
                return 0;
            }
            default -> {
                getErrPrintWriter().println("Invalid get command: " + what);
                return -1;
            }
        }
    }

    private int handleReset(PrintWriter pw) {
        String what = getNextArgRequired();
        switch (what) {
            case "temporary-service" -> {
                int userId = parseUserId(getNextArgRequired());
                mService.resetTemporaryService(userId);
                pw.println("Reset temporary safety evaluator service for user " + userId);
                return 0;
            }
            default -> {
                getErrPrintWriter().println("Invalid reset command: " + what);
                return -1;
            }
        }
    }

    private int parseUserId(String arg) {
        if ("current".equalsIgnoreCase(arg) || "cur".equalsIgnoreCase(arg)) {
            return ActivityManager.getCurrentUser();
        }
        return Integer.parseInt(arg);
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Safety Evaluator Manager (safety_evaluator_manager) commands:");
        pw.println("  help");
        pw.println("    Prints this help text.");
        pw.println("");
        pw.println("  set temporary-service <USER_ID> <COMPONENT_NAME> <DURATION_MS>");
        pw.println(
                "    Temporarily sets the safety evaluator service implementation for the given"
                        + " user.");
        pw.println("    Automatically resets after DURATION_MS expires.");
        pw.println("");
        pw.println("  reset temporary-service <USER_ID>");
        pw.println("    Clears any temporary service override and restores the default component.");
        pw.println("");
        pw.println("  get current-service <USER_ID>");
        pw.println("    Prints the active safety evaluator service component name.");
        pw.println("");
        pw.println("  get default-service <USER_ID>");
        pw.println(
                "    Prints the default safety evaluator service component name configured in"
                        + " framework resources.");
        pw.println("");
        pw.println("  set default-service-enabled <USER_ID> <true|false>");
        pw.println("    Enables or disables the default safety evaluator service.");
    }
}
