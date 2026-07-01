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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Utility class for retrieving terminal metrics and TTY status.
 */
public class TerminalUtils {
    /**
     * Checks if standard output is a TTY (terminal).
     *
     * @return True if stdout is a terminal, false otherwise.
     */
    public static boolean isStdoutTerminal() {
        try {
            Path stdoutPath = Paths.get("/proc/self/fd/1");
            if (Files.isSymbolicLink(stdoutPath)) {
                Path target = Files.readSymbolicLink(stdoutPath);
                String targetStr = target.toString();
                return targetStr.startsWith("/dev/pts/") || targetStr.startsWith("/dev/tty");
            }
        } catch (Exception e) {
            // Fallback
        }
        return false;
    }

    /**
     * Gets the number of columns in the active terminal.
     *
     * @return The column width, defaulting to 80 if it cannot be determined.
     */
    public static int getTerminalColumns() {
        String columnsEnv = System.getenv("COLUMNS");
        if (columnsEnv != null) {
            try {
                return Integer.parseInt(columnsEnv);
            } catch (NumberFormatException e) {
                // Ignore
            }
        }
        try {
            ProcessBuilder pb = new ProcessBuilder("tput", "cols");
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process process = pb.start();
            if (process.waitFor() == 0) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    return Integer.parseInt(reader.readLine().trim());
                }
            }
        } catch (Exception e) {
            // Ignore
        }
        return 80;
    }

    /**
     * Gets the number of lines/rows in the active terminal.
     *
     * @return The row height, defaulting to -1 if it cannot be determined.
     */
    public static int getTerminalLines() {
        String linesEnv = System.getenv("LINES");
        if (linesEnv != null) {
            try {
                return Integer.parseInt(linesEnv);
            } catch (NumberFormatException e) {
                // Ignore
            }
        }
        try {
            ProcessBuilder pb = new ProcessBuilder("tput", "lines");
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            Process process = pb.start();
            if (process.waitFor() == 0) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    return Integer.parseInt(reader.readLine().trim());
                }
            }
        } catch (Exception e) {
            // Ignore
        }
        return -1;
    }
}
