/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.os.ShellCommand;
import android.os.UserHandle;

import java.io.PrintWriter;

/**
 * Shell command implementation for {@link AppWidgetServiceImpl}.
 */
class AppWidgetShellCommand extends ShellCommand {

    private final AppWidgetServiceImpl mService;

    AppWidgetShellCommand(@NonNull AppWidgetServiceImpl service) {
        mService = service;
    }

    @Override
    public int onCommand(@Nullable String cmd) {
        if (cmd == null) {
            return handleDefaultCommands(cmd);
        }
        return switch (cmd) {
            case "grantbind" -> runSetBindAppWidgetPermission(true);
            case "revokebind" -> runSetBindAppWidgetPermission(false);
            default -> handleDefaultCommands(cmd);
        };
    }

    @Override
    public void onHelp() {
        try (PrintWriter pw = getOutPrintWriter()) {
            pw.println("""
                AppWidget (appwidget) commands:
                  help
                    Print this help text.

                  grantbind --package <PACKAGE> [--user <USER_ID> | current]
                    Grant the package permission to bind app widgets.

                  revokebind --package <PACKAGE> [--user <USER_ID> | current]
                    Revoke the package permission to bind app widgets.
                """);
        }
    }

    private int runSetBindAppWidgetPermission(boolean granted) {
        final PrintWriter errPw = getErrPrintWriter();
        String opt;
        String packageName = null;
        int userId = UserHandle.USER_SYSTEM;

        try {
            while ((opt = getNextOption()) != null) {
                switch (opt) {
                    case "--package", "-p" -> packageName = getNextArgRequired();
                    case "--user", "-u" -> userId = UserHandle.parseUserArg(getNextArgRequired());
                    default -> {
                        errPw.println("Error: Unknown option: " + opt);
                        return -1;
                    }
                }
            }

            if (packageName == null) {
                packageName = getNextArg();
            }

            if (packageName == null) {
                errPw.println(
                        "Error: Package name not specified. Did you specify --package argument?");
                return -1;
            }

            if (userId == UserHandle.USER_CURRENT) {
                userId = ActivityManager.getCurrentUser();
            }

            mService.setBindAppWidgetPermission(packageName, userId, granted);
        } catch (Exception e) {
            errPw.println("Error: " + e.getMessage());
            return -1;
        }

        return 0;
    }
}
