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

package com.android.server.dreams;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import androidx.test.runner.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.util.FrameworkStatsLog;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DreamUiEventLoggerImplTest {
    private DreamUiEventLoggerImpl mLogger;
    private static final String[] LOGGABLE_PREFIXES = new String[] {"com.android.server.dreams"};

    @Mock private DreamUiEventLoggerImpl.Injector mInjector;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mLogger = new DreamUiEventLoggerImpl(LOGGABLE_PREFIXES, mInjector);
    }

    @Test
    public void testLog_whenAngleIsInvalid_doesNotBucket() {
        mLogger.log(
                DreamUiEventLogger.DreamUiEventEnum.DREAM_START,
                "com.android.server.dreams.TestDream",
                DreamUiEventLogger.INVALID_ANGLE);
        verify(mInjector)
                .write(
                        eq(FrameworkStatsLog.DREAM_UI_EVENT_REPORTED),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyString(),
                        eq(DreamUiEventLogger.INVALID_ANGLE));
    }

    @Test
    public void testLog_extremeNegative_clampedToZero() {
        mLogger.log(
                DreamUiEventLogger.DreamUiEventEnum.DREAM_START,
                "com.android.server.dreams.TestDream",
                -10);
        verify(mInjector)
                .write(
                        eq(FrameworkStatsLog.DREAM_UI_EVENT_REPORTED),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyString(),
                        eq(0));
    }

    @Test
    public void testLog_boundaryAngles() {
        // 0 degrees
        mLogger.log(DreamUiEventLogger.DreamUiEventEnum.DREAM_START, "dream", 0);
        verify(mInjector).write(anyInt(), anyInt(), anyInt(), anyInt(), anyString(), eq(0));
        // 360 degrees
        mLogger.log(DreamUiEventLogger.DreamUiEventEnum.DREAM_START, "dream", 360);
        verify(mInjector).write(anyInt(), anyInt(), anyInt(), anyInt(), anyString(), eq(360));

        // Over 360
        mLogger.log(DreamUiEventLogger.DreamUiEventEnum.DREAM_START, "dream", 370);
        verify(mInjector, times(2))
                .write(anyInt(), anyInt(), anyInt(), anyInt(), anyString(), eq(360));
    }

    @Test
    public void testLog_firstPartyDream_kept() {
        String dream = "com.android.server.dreams.TestDream";
        mLogger.log(DreamUiEventLogger.DreamUiEventEnum.DREAM_START, dream, 45);
        verify(mInjector)
                .write(
                        eq(FrameworkStatsLog.DREAM_UI_EVENT_REPORTED),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        eq(dream),
                        anyInt());
    }

    @Test
    public void testLog_thirdPartyDream_sanitized() {
        String dream = "com.thirdparty.dream";
        mLogger.log(DreamUiEventLogger.DreamUiEventEnum.DREAM_START, dream, 45);
        verify(mInjector)
                .write(
                        eq(FrameworkStatsLog.DREAM_UI_EVENT_REPORTED),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        eq("other"),
                        anyInt());
    }
}
