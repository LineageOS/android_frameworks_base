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

package android.os;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class BatteryStateTest {

    @Test
    public void testBatteryStateFilterBuilderAndGetters() {
        BatteryStateFilter filter = new BatteryStateFilter.Builder()
                .setBatteryLevelIncluded(true)
                .setBatteryStatusIncluded(true)
                .build();

        assertTrue(filter.isBatteryLevelIncluded());
        assertTrue(filter.isBatteryStatusIncluded());

        BatteryStateFilter filterOnlyLevel = new BatteryStateFilter.Builder()
                .setBatteryLevelIncluded(true)
                .build();
        assertTrue(filterOnlyLevel.isBatteryLevelIncluded());
        assertFalse(filterOnlyLevel.isBatteryStatusIncluded());

        BatteryStateFilter filterOnlyStatus = new BatteryStateFilter.Builder()
                .setBatteryStatusIncluded(true)
                .build();
        assertFalse(filterOnlyStatus.isBatteryLevelIncluded());
        assertTrue(filterOnlyStatus.isBatteryStatusIncluded());

        BatteryStateFilter filterNone = new BatteryStateFilter.Builder()
                .build();
        assertFalse(filterNone.isBatteryLevelIncluded());
        assertFalse(filterNone.isBatteryStatusIncluded());
    }

    @Test
    public void testBatteryStateBuilderAndGetters() {
        BatteryState state = new BatteryState.Builder()
                .setBatteryLevel(80)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_CHARGING)
                .build();

        assertEquals(80, state.getBatteryLevel());
        assertEquals(BatteryManager.BATTERY_STATUS_CHARGING, state.getBatteryStatus());
    }

    @Test
    public void testBatteryStateParcelable() {
        BatteryState state = new BatteryState.Builder()
                .setBatteryLevel(50)
                .setBatteryStatus(BatteryManager.BATTERY_STATUS_FULL)
                .build();

        Parcel parcel = Parcel.obtain();
        state.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        BatteryState parceledState = BatteryState.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(state.getBatteryLevel(), parceledState.getBatteryLevel());
        assertEquals(state.getBatteryStatus(), parceledState.getBatteryStatus());
    }
}
