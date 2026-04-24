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

package com.android.server.companion.datatransfer.continuity.shell;

import android.annotation.Nullable;
import android.os.ShellCommand;
import java.io.PrintWriter;

/** Shell command for Handoff feature. */
public class HandoffShellCommand extends ShellCommand {

    public HandoffShellCommand() {}

    @Override
    public int onCommand(@Nullable String cmd) {
        return handleDefaultCommands(cmd);
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Handoff feature commands:");
        pw.println("  help");
        pw.println("      Print this help message.");
        pw.println();
    }
}
