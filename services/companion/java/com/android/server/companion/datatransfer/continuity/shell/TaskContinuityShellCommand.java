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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.ShellCommand;

import java.io.PrintWriter;
import java.util.Objects;

/** ADB commands for [TaskContinuityManagerService]. */
public class TaskContinuityShellCommand extends ShellCommand {

    private final HandoffShellCommand mHandoffShellCommand;

    public TaskContinuityShellCommand(@NonNull HandoffShellCommand handoffShellCommand) {
        mHandoffShellCommand = Objects.requireNonNull(handoffShellCommand);
    }

    @Override
    public int onCommand(@Nullable String cmd) {
        if (cmd == null) {
            return handleDefaultCommands(cmd);
        }

        switch (cmd) {
            case "handoff":
                return deferToSubCommand(mHandoffShellCommand);
            default:
                return handleDefaultCommands(cmd);
        }
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Task Continuity Manager Service (task_continuity) commands:");
        pw.println();
        pw.println("Available commands:");
        pw.println("  handoff");
        pw.println("    Handoff feature commands.");
        pw.println();
        pw.println("  help");
        pw.println("    Print this help text.");
        pw.println();
    }

    private int deferToSubCommand(ShellCommand subCommand) {
        return subCommand.exec(
                getTarget(),
                getInFileDescriptor(),
                getOutFileDescriptor(),
                getErrFileDescriptor(),
                peekRemainingArgs());
    }
}
