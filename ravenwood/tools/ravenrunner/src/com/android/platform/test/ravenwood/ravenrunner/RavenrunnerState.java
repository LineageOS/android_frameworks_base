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

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Holds execution state for ravenrunner runs, allowing isolated unit testing
 * without relying on global static state.
 */
public class RavenrunnerState {
    public final Set<String> mStartedModules =
            Collections.synchronizedSet(new HashSet<>());
    public final List<String> mSummaryLines =
            Collections.synchronizedList(new ArrayList<>());
    public final List<String> mFailedTests =
            Collections.synchronizedList(new ArrayList<>());
    public final List<String> mCrashedClasses =
            Collections.synchronizedList(new ArrayList<>());
    public final List<String> mTimedOutClasses =
            Collections.synchronizedList(new ArrayList<>());
    public final Map<String, Ravenrunner.ActiveClassStatus> mActiveClasses =
            new ConcurrentHashMap<>();
    public final AtomicInteger mPassedTestsCount = new AtomicInteger(0);
    public final AtomicInteger mFailedTestsCount = new AtomicInteger(0);

    public volatile boolean mShowLogPath = false;
    public volatile boolean mSummaryOnly = false;
    public volatile boolean mProgressEnabled = TerminalUtils.isStdoutTerminal();
    public volatile boolean mProgressOpsEnabled = false;
    public volatile int mTerminalColumns = 80;
    public volatile int mTerminalLines = 0;
    public volatile int mProgressHeight = 0;
    public volatile boolean mMarginsReset = false;
    public volatile int mMaxProgressHeight = 50;
    public volatile int mTotalClasses = 0;
    public volatile int mCompletedClasses = 0;
    public volatile int mClassTimeoutSeconds = 300;
    public volatile PrintWriter mLogWriter = null;
    public volatile File mLogDir = null;
    public volatile long mLastProgressUpdateMs = 0;
}
