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
package com.android.server.utils;

import static com.android.internal.util.Preconditions.checkState;

import static java.io.FileDescriptor.in;

import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.ShellCommand;
import android.util.Log;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * Helper to encapsulate a {@link ShellCommand} call.
 */
public final class ShellCommandInvocation {

    private static final String TAG = ShellCommandInvocation.class.getSimpleName();

    private Integer mResult;
    private String mOut;
    private String mErr;

    /** Gets the result of the call. */
    public int getResult() {
        return getPostRunField(mResult);
    }

    /** Gets the output stream of the call. */
    public String getOut() {
        return getPostRunField(mOut);
    }

    /** Gets the error stream of the call. */
    public String getErr() {
        return getPostRunField(mErr);
    }

    private ShellCommandInvocation run(ShellCommand shellCommand, String[] cmd) throws IOException {
        // Shouldn't happen as it's a private method, but it doesn't hurt to check...
        checkState(mResult == null, "already ran");

        // These objects are not (currently) used
        Binder binder = new Binder();
        ShellCallback callback = new ShellCallback();
        ResultReceiver receiver = new ResultReceiver(new Handler(Looper.getMainLooper()));

        ParcelFileDescriptor[] outPipe = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor[] errPipe = ParcelFileDescriptor.createPipe();
        try {
            // NOTE: If the output is too large for the pipe buffer, this will hang. This is fine
            // for now, but if the output grows larger (especially on help), we'll need to refactor
            // this logic.
            mResult = shellCommand.exec(binder, in, outPipe[1].getFileDescriptor(),
                    errPipe[1].getFileDescriptor(),
                    cmd, callback, receiver);

            outPipe[1].close();
            outPipe[1] = null;
            errPipe[1].close();
            errPipe[1] = null;

            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(outPipe[0])) {
                outPipe[0] = null; // Successfully handed off to AutoCloseInputStream
                byte[] bytes = new byte[1024];
                int len = is.read(bytes);
                mOut = new String(bytes, 0, Math.max(0, len)).trim();
            }

            try (FileInputStream is = new ParcelFileDescriptor.AutoCloseInputStream(errPipe[0])) {
                errPipe[0] = null; // Successfully handed off to AutoCloseInputStream
                byte[] bytes = new byte[1024];
                int len = is.read(bytes);
                mErr = new String(bytes, 0, Math.max(0, len)).trim();
            }
        } finally {
            if (outPipe[0] != null) outPipe[0].close();
            if (outPipe[1] != null) outPipe[1].close();
            if (errPipe[0] != null) errPipe[0].close();
            if (errPipe[1] != null) errPipe[1].close();
        }

        return this;
    }

    /**
     * Returns the given field, which is set on {@link #run(ShellCommand, String[])}.
     *
     * @throws IllegalStateException if called before {@link #run(ShellCommand, String[])}.
     */
    private static <T> T getPostRunField(T field) {
        checkState(field != null, "run(...) not called yet (or threw)");
        return field;
    }

    /** Runs the given shell cmd. */
    public static ShellCommandInvocation call(ShellCommand shellCommand, String... cmd)
            throws IOException {
        Log.d(TAG, "calling " + Arrays.toString(cmd));
        return new ShellCommandInvocation().run(shellCommand, cmd);
    }
}
