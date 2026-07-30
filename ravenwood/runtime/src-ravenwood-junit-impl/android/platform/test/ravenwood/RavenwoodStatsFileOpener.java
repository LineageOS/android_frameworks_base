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
package android.platform.test.ravenwood;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.annotations.VisibleForTesting.Visibility;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.PrintWriter;
import java.util.Locale;

/**
 * Helper to create a "stat" file. Normally, it just creates filename with the test module name in
 * it, but if it's a sharded run (i.e. when a filename "marker" is provided), we need to
 * create a unique file for each process, and also writhe the header line in a separate file.
 *
 * - Non-sharded run:
 *   - header filename: null (header is written in the main stat file)
 *   - stat filename:   prefix-MODULE_NAME-suffix
 *
 * - Sharded run
 *   - header filename: prefix-MODULE_NAME-MARKER-000000-0000-suffix
 *                      (If "header line" is null, header filename will also be null.)
 *   - stat filename:   prefix-MODULE_NAME-MARKER-[pid]-[timestamp]-suffix
 *
 *   - This allows to create a merged file with a simple cat, like:
 *     `cat *MODULE_NAME-MARKER-* > merged-file`
 *
 */
public class RavenwoodStatsFileOpener {
    private static final String TAG = RavenwoodDriver.TAG;

    @NonNull
    private final String mFilenameTemplate;

    @Nullable
    private final String mFilenameMarker;

    @Nullable
    private final String mHeaderLine;

    @Nullable
    private final File mHeaderFileName;

    @NonNull
    private final File mStatsFilename;

    public RavenwoodStatsFileOpener(
            @NonNull String filenameTemplate,
            @Nullable String headerLine
    ) {
        this(filenameTemplate, headerLine, RavenwoodEnvironment.getInstance().getStatFileMarker());
    }

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    public RavenwoodStatsFileOpener(
            @NonNull String filenameTemplate,
            @Nullable String headerLine,
            @Nullable String filenameMarker
    ) {
        mHeaderLine = headerLine;
        mFilenameTemplate = filenameTemplate;
        mFilenameMarker = filenameMarker;

        mStatsFilename = generateFilename(generateStatsFileStem());
        mHeaderFileName = (mHeaderLine == null || !isShardedRun())
                ? null : generateFilename(generateHeaderFileStem());

        Log.v(TAG, "Stat file: " + mStatsFilename);
        Log.v(TAG, "Stat header file: " + mHeaderFileName);
    }

    private boolean isShardedRun() {
        return mFilenameMarker != null;
    }

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    public long getPid() {
        return RavenwoodEnvironment.getCurrentPid();
    }

    @VisibleForTesting(visibility = Visibility.PRIVATE)
    public long getTimestamp() {
        return System.currentTimeMillis();
    }

    @NonNull
    private String generateShardStem(long pid, long timestamp) {
        var module = RavenwoodEnvironment.getInstance().getTestModuleName();
        return String.format(Locale.ROOT,
                "%s-%s-%010d-%013d", module, mFilenameMarker, pid, timestamp);
    }

    @Nullable
    private String generateHeaderFileStem() {
        if (!isShardedRun()) {
            return null; // Not a sharded run, no separate header file needed.
        }
        return generateShardStem(0, 0) + "-header";
    }

    @NonNull
    private String generateStatsFileStem() {
        if (!isShardedRun()) {
            // Not a sharded run, just use the module name as the stem.
            return RavenwoodEnvironment.getInstance().getTestModuleName();
        }
        return generateShardStem(getPid(), getTimestamp());
    }

    @Nullable
    private File generateFilename(@NonNull String stem) {
        return new File(String.format(mFilenameTemplate, stem));
    }

    private void writeHeader(PrintWriter wr) {
        wr.write(mHeaderLine);
        wr.write('\n');
    }

    /**
     * Open the stat file for writing.
     */
    @NonNull
    public PrintWriter open() throws FileNotFoundException {
        var ret = new PrintWriter(mStatsFilename);
        if (mHeaderLine != null) {
            if (isShardedRun()) {
                try (PrintWriter wr = new PrintWriter(mHeaderFileName)) {
                    writeHeader(wr);
                }
            } else {
                writeHeader(ret);
            }
        }
        return ret;
    }

    @Nullable
    public File getHeaderFileName() {
        return mHeaderFileName;
    }

    @Nullable
    public File getStatsFilename() {
        return mStatsFilename;
    }
}
