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

package android.app;

import static com.android.internal.util.FrameworkStatsLog.PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_LEGACY;

import static org.junit.Assert.assertEquals;

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ProcessMemoryStateTest {

    @Test
    public void testParcelable() {
        ProcessMemoryState state = new ProcessMemoryState(
                1000, 2000, "com.android.test", 100,
                ActivityManager.PROCESS_STATE_TOP, true, 1, 2,
                3000L, 4000L,
                PROCESS_START_TIME__HOSTING_ZYGOTE_VARIANT__HOSTING_ZYGOTE_VARIANT_LEGACY);

        Parcel parcel = Parcel.obtain();
        state.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ProcessMemoryState parceledState = ProcessMemoryState.CREATOR.createFromParcel(parcel);

        assertEquals(state.uid, parceledState.uid);
        assertEquals(state.pid, parceledState.pid);
        assertEquals(state.processName, parceledState.processName);
        assertEquals(state.oomScore, parceledState.oomScore);
        assertEquals(state.procState, parceledState.procState);
        assertEquals(state.hasForegroundServices, parceledState.hasForegroundServices);
        assertEquals(state.mHostingComponentTypes, parceledState.mHostingComponentTypes);
        assertEquals(state.mHistoricalHostingComponentTypes,
                parceledState.mHistoricalHostingComponentTypes);
        assertEquals(state.currentTimeInStateMs, parceledState.currentTimeInStateMs);
        assertEquals(state.totalProcessDurationMs, parceledState.totalProcessDurationMs);
        assertEquals(state.hostingZygoteVariant, parceledState.hostingZygoteVariant);

        parcel.recycle();
    }
}
