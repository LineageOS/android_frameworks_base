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

package com.android.server.print;

import android.os.Environment;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.XmlUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Manages persistent user print state storage in {@code system_ce}.
 *
 * <p>This class is thread-safe and assumes a single instance owns the state file per user to
 * maintain in-memory cache consistency.
 */
class PrintUserStateStore {
    private static final String LOG_TAG = "PrintUserStateStore";

    private static final String DIR_PRINT = "print";
    private static final String FILE_NAME = "print_user_state.xml";

    private static final String TAG_PRINT_USER_STATE = "print-user-state";
    private static final String ATTR_HAS_PRINT_JOBS = "has-print-jobs";

    private final Object mLock = new Object();
    private final AtomicFile mStateFile;

    @GuardedBy("mLock")
    private Boolean mHasPrintJobsToPrune;

    PrintUserStateStore(int userId) {
        this(getFileForUser(userId));
    }

    @VisibleForTesting
    PrintUserStateStore(File stateFile) {
        mStateFile = new AtomicFile(stateFile);
    }

    private static File getFileForUser(int userId) {
        File dir = new File(Environment.getDataSystemCeDirectory(userId), DIR_PRINT);
        return new File(dir, FILE_NAME);
    }

    private static void throwIfCalledOnMainThread() {
        if (Looper.getMainLooper().isCurrentThread()) {
            throw new IllegalStateException("Cannot invoke on the main thread");
        }
    }

    /**
     * Returns whether print jobs require pruning.
     *
     * <p>Reads from disk on initial call and caches the value in memory for subsequent calls. Must
     * not be called on the main thread.
     */
    boolean hasPrintJobsToPrune() {
        throwIfCalledOnMainThread();
        synchronized (mLock) {
            if (mHasPrintJobsToPrune != null) {
                return mHasPrintJobsToPrune;
            }
            mHasPrintJobsToPrune = readHasPrintJobsFromDiskLocked();
            return mHasPrintJobsToPrune;
        }
    }

    @GuardedBy("mLock")
    private boolean readHasPrintJobsFromDiskLocked() {
        if (!mStateFile.getBaseFile().exists()) {
            return false;
        }
        try (FileInputStream in = mStateFile.openRead()) {
            TypedXmlPullParser parser = Xml.resolvePullParser(in);
            XmlUtils.beginDocument(parser, TAG_PRINT_USER_STATE);
            return XmlUtils.readBooleanAttribute(parser, ATTR_HAS_PRINT_JOBS, true);
        } catch (Exception e) {
            Slog.w(LOG_TAG, "Failed to read print user state file", e);
            return true;
        }
    }

    /**
     * Updates the prune state in memory and persists it to disk.
     *
     * <p>Synchronously writes or deletes the state file on disk. Must not be called on the main
     * thread.
     */
    void writeHasPrintJobs(boolean hasPrintJobs) {
        throwIfCalledOnMainThread();
        synchronized (mLock) {
            if (mHasPrintJobsToPrune != null && mHasPrintJobsToPrune == hasPrintJobs) {
                return;
            }
            mHasPrintJobsToPrune = hasPrintJobs;
            writeHasPrintJobsToDiskLocked(hasPrintJobs);
        }
    }

    /**
     * Persists the prune state to disk while holding {@link #mLock}.
     *
     * <p>When {@code hasPrintJobs} is {@code true}, creates or updates the XML file. When {@code
     * false}, deletes the file. Deleting the file is semantically equivalent to writing {@code
     * false}, but serves as an optimization since no other keys are currently stored in this file.
     */
    @GuardedBy("mLock")
    private void writeHasPrintJobsToDiskLocked(boolean hasPrintJobs) {
        if (!hasPrintJobs) {
            mStateFile.delete();
            return;
        }
        File dir = mStateFile.getBaseFile().getParentFile();
        if (dir != null && !dir.exists()) {
            if (!dir.mkdirs()) {
                Slog.e(LOG_TAG, "Failed to create print user state directory " + dir);
                return;
            }
        }
        FileOutputStream out = null;
        try {
            out = mStateFile.startWrite();
            TypedXmlSerializer serializer = Xml.resolveSerializer(out);
            serializer.startDocument(null, true);
            serializer.startTag(null, TAG_PRINT_USER_STATE);
            XmlUtils.writeBooleanAttribute(serializer, ATTR_HAS_PRINT_JOBS, true);
            serializer.endTag(null, TAG_PRINT_USER_STATE);
            serializer.endDocument();
            mStateFile.finishWrite(out);
        } catch (IOException e) {
            Slog.e(LOG_TAG, "Failed to write print user state", e);
            mStateFile.failWrite(out);
        }
    }
}
