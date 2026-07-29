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

package com.android.server.am;

import static com.android.server.am.AmReflectionUtils.setField;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import android.app.IApplicationThread;
import android.app.ProfilerInfo;
import android.content.pm.ApplicationInfo;
import android.os.HandlerThread;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.ArrayList;

@RunWith(JUnit4.class)
public final class AppProfilerTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_PACKAGE = "com.victim";
    private static final String TEST_PROFILE_FILE = "test_file";

    private HandlerThread mHandlerThread;
    private AppProfiler mProfiler;
    private IApplicationThread mThread;

    @Before
    public void setUp() {
        mHandlerThread = new HandlerThread("AppProfilerTestThread");
        mHandlerThread.start();
        mThread = mock(IApplicationThread.class);
    }

    private AppProfiler setUpAppProfiler(boolean buildIsDebuggable) {
        ActivityManagerService ams = mock(ActivityManagerService.class);
        ActivityManagerGlobalLock procLock = new ActivityManagerGlobalLock() {};
        setField(ams, "mProcLock", procLock);
        setField(ams, "mActiveInstrumentation", new ArrayList<>());
        AppProfiler profiler = new AppProfiler(ams, mHandlerThread.getLooper(),
                /* detector= */ null, buildIsDebuggable);

        ProfilerInfo profilerInfo = new ProfilerInfo(TEST_PROFILE_FILE, null, 1000, false,
                false, null, false, 0, false, 0);
        synchronized (profiler.mProfilerLock) {
            profiler.setProfileAppLPf(TEST_PACKAGE, profilerInfo,
                    ProfilerInfo.PROFILE_TYPE_REGULAR);
        }
        return profiler;
    }

    @After
    public void tearDown() {
        if (mHandlerThread != null) {
            mHandlerThread.quitSafely();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void setupProfilerInfo_nonDebuggable_buildNonDebuggable_ignoresProfiler()
            throws Exception {
        mProfiler = setUpAppProfiler(/* buildIsDebuggable= */ false);

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.flags = 0; // Not debuggable

        final ProcessRecord app = createMockProcessRecord(false, appInfo);
        final ProfilerInfo result = mProfiler.setupProfilerInfoLocked(mThread,
                app, /* profileApp= */ null);

        assertThat(result).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void setupProfilerInfo_nonDebuggable_buildDebuggable_allowsProfiler()
            throws Exception {
        mProfiler = setUpAppProfiler(/* buildIsDebuggable= */ true);

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.flags = 0; // Not debuggable

        final ProcessRecord app = createMockProcessRecord(false, appInfo);
        final ProfilerInfo result = mProfiler.setupProfilerInfoLocked(mThread,
                app, /* profileApp= */ null);

        assertThat(result).isNotNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void setupProfilerInfo_debuggable_allowsProfiler() throws Exception {
        mProfiler = setUpAppProfiler(/* buildIsDebuggable= */ false);

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.flags = ApplicationInfo.FLAG_DEBUGGABLE;

        final ProcessRecord app = createMockProcessRecord(true, appInfo);
        final ProfilerInfo result = mProfiler.setupProfilerInfoLocked(mThread,
                app, /* profileApp= */ null);

        assertThat(result).isNotNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void setupProfilerInfo_profileable_allowsProfiler() throws Exception {
        mProfiler = setUpAppProfiler(/* buildIsDebuggable= */ false);

        // Spy on ApplicationInfo so we can mock isProfileableByShell
        final ApplicationInfo appInfo = spy(new ApplicationInfo());
        appInfo.packageName = TEST_PACKAGE;
        appInfo.flags = 0;
        doReturn(true).when(appInfo).isProfileableByShell();

        final ProcessRecord app = createMockProcessRecord(false, appInfo);
        final ProfilerInfo result = mProfiler.setupProfilerInfoLocked(mThread,
                app, /* profileApp= */ null);

        assertThat(result).isNotNull();
    }

    @Test
    @DisableFlags(Flags.FLAG_PREVENT_DEBUGGING_BYPASS)
    public void setupProfilerInfo_nonDebuggable_buildNonDebuggable_allowsProfiler_flagDisabled()
            throws Exception {
        mProfiler = setUpAppProfiler(/* buildIsDebuggable= */ false);

        final ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_PACKAGE;
        appInfo.flags = 0; // Not debuggable

        final ProcessRecord app = createMockProcessRecord(false, appInfo);
        final ProfilerInfo result = mProfiler.setupProfilerInfoLocked(mThread,
                app, /* profileApp= */ null);

        assertThat(result).isNotNull();
    }

    private ProcessRecord createMockProcessRecord(boolean debuggable, ApplicationInfo appInfo) {
        final ProcessRecord app = mock(ProcessRecord.class);
        setField(app, "processName", TEST_PACKAGE);
        doReturn(debuggable).when(app).isDebuggable();
        setField(app, "info", appInfo);
        return app;
    }
}
