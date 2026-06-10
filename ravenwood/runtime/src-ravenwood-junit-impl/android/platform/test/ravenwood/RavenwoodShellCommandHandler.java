/*
 * Copyright (C) 2025 The Android Open Source Project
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
package android.platform.test.ravenwood;

import android.app.UiAutomation;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.IOException;

/**
 * Backend to {@link UiAutomation#executeShellCommand}.
 */
public class RavenwoodShellCommandHandler {
    private static final String TAG = "RavenwoodShellCommandHandler";

    /**
     * Exception for unsupported shell commands.
     */
    public static class RavenwoodUnsupportedShellCommandException
            extends RavenwoodUnsupportedApiException {
        private final String mCommand;

        public RavenwoodUnsupportedShellCommandException(String command) {
            super("Shell command not supported: " + command);
            mCommand = command;
        }

        /**
         * Actual command line.
         */
        public String getCommand() {
            return mCommand;
        }

        @Override
        public String getMessage() {
            return getCustomMessage();
        }
    }

    private static final RavenwoodShellCommandHandler sInstance =
            new RavenwoodShellCommandHandler();

    /**
     * @return singleton instance
     */
    public static RavenwoodShellCommandHandler getInstance() {
        return sInstance;
    }

    private RavenwoodShellCommandHandler() {
    }

    /**
     * Backend of UiAutomation.executeShellCommand.
     */
    public ParcelFileDescriptor executeShellCommand(UiAutomation self, String command) {
        var warning = "ExecuteShellCommand detected: " + command;
        Log.w(TAG, warning);
        RavenwoodErrorHandler.onWarningDetected(warning);

        throw new RavenwoodUnsupportedShellCommandException(command);

        // TODO: Do it only for the shell commands that we know are safe to ignore.
//        return writeStringToPfd(String.format(
//                "Ravenwood: warning: command \"%s\" unsupported on Ravenwood, ignoring",
//                command));
    }

    private static ParcelFileDescriptor writeStringToPfd(String str) {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            try (ParcelFileDescriptor.AutoCloseOutputStream os =
                         new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                os.write(str.getBytes());
            }
            return pipe[0];
        } catch (IOException e) {
            throw new RuntimeException("Failed to create pipe", e);
        }
    }
}
