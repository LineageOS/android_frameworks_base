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

import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.os.LoggingPrintStream;

import java.io.BufferedOutputStream;
import java.io.PrintStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Manages log output.
 *
 * Only provides low level functionalities, so it's a static class
 */
public class RavenwoodLogManager {
    private RavenwoodLogManager() {
    }

    /**
     * Actual log output stream.
     * RavenwoodDriver.sRawStdOut is stdout. We enable buffering so that we can control
     * exact flush timing.
     */
    private static final PrintStream sLogOut = createBuffered(RavenwoodDriver.sRawStdOut);

    private static final Object sLock = new Object();

    @GuardedBy("sLock")
    private static boolean sIsLogDirty = false;

    @GuardedBy("sLock")
    private static ScheduledExecutorService sFlusherExecutor = null;

    private static void maybeStartFlusherThread() {
        synchronized (sLock) {
            if (sFlusherExecutor == null) {
                // When we disable auto-flushing, make sure to call flush() when the JVM stops
                Runtime.getRuntime().addShutdownHook(new Thread(RavenwoodLogManager::flush));

                sFlusherExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread t = new Thread(runnable, "RavenwoodLogFlusher");
                    t.setDaemon(true);
                    return t;
                });
                sFlusherExecutor.scheduleWithFixedDelay(
                        RavenwoodLogManager::flush, 5, 5, TimeUnit.SECONDS);
            }
        }
    }

    private static PrintStream createBuffered(PrintStream inner) {
        return new PrintStream(
                new BufferedOutputStream(inner, 64 * 1024),
                false // Turns off auto-flush on newlines
        );
    }

    /**
     * Provides a PrintStream interface to logcat.s
     */
    public static class RavenwoodLoggingPrintStream extends LoggingPrintStream {
        private final String mTag;
        private final int mLogLevel;

        RavenwoodLoggingPrintStream(String tag, int logLevel) {
            mTag = tag;
            this.mLogLevel = logLevel;
        }

        @Override
        protected void log(String line) {
            Log.println(mLogLevel, mTag, line);
        }

        /**
         * Flushes the current buffer, but don't flush the last line if it doesn't finish
         * with a new line.
         */
        @Override
        public synchronized void flush() {
            flush(false);
        }

        /**
         * Flush the buffer, even if the buffer doesn't end with a newline.
         */
        public void flushCompletely() {
            flush(true);
        }
    }

    /**
     * Create a {@link PrintStream} that prints as logcat.
     */
    public static RavenwoodLoggingPrintStream getLogcatOut(String tag, int logLevel) {
        return new RavenwoodLoggingPrintStream(tag, logLevel);
    }

    private static volatile boolean sShouldAutoFlush = true; // Default to true

    /**
     * Refresh the auto flush decision.
     * <p>
     * This must be called after native code initialization (redirection of FD 1) is complete,
     * so that we can accurately detect if the final output is a TTY. This also makes sure
     * we can use isatty(), which requires the native code to be loaded.
     */
    public static void refreshShouldAutoFlush() {
        try {
            var env = RavenwoodEnvironment.getInstance();
            int mode = env.getLogFlushMode();
            if (mode == 0) {
                sShouldAutoFlush = false;
            } else if (mode == 2) {
                sShouldAutoFlush = true;
            } else {
                // Mode 1 (auto)
                if (env.isInAgent()) {
                    sShouldAutoFlush = false;
                } else {
                    // Now we can use JNI because native is initialized when this is called.
                    sShouldAutoFlush = RavenwoodRuntimeNative.isatty(1);
                }
            }
        } catch (Throwable e) {
            // If anything fails (e.g. env not ready), default to true
            sShouldAutoFlush = true;
        }
        if (!sShouldAutoFlush) {
            printRawString("***Log buffering is enabled***"
                    + " Run with $RAVENWOOD_LOG_FLUSH_MODE=2 to force flushing\n");
            flush();

            maybeStartFlusherThread();
        }
    }

    /**
     * Print a raw string on stdout.
     */
    public static void printRawString(String message) {
        synchronized (sLock) {
            var out = sLogOut;
            out.print(message);
            if (sShouldAutoFlush) {
                out.flush();
                sIsLogDirty = false;
            } else {
                sIsLogDirty = true;
            }
        }
    }

    /**
     * Flush log stream, if dirty.
     */
    public static void flush() {
        synchronized (sLock) {
            if (sIsLogDirty) {
                sLogOut.flush();
                sIsLogDirty = false;
            }
        }
    }
}
