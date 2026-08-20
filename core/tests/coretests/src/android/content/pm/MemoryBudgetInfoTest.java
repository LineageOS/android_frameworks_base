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

package android.content.pm;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.graphics.Rect;
import android.os.Parcel;
import android.platform.test.annotations.Presubmit;
import android.view.WindowInsets;
import android.view.WindowMetrics;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
public class MemoryBudgetInfoTest {

    @Test
    public void testConstructor_valid() {
        MemoryBudgetInfo budget = new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_LEANBACK, 10, 20);
        assertThat(budget.getMaxMb()).isEqualTo(100);
        assertThat(budget.getState()).isEqualTo(MemoryBudgetInfo.STATE_FOREGROUND);
        assertThat(budget.getFeature()).isEqualTo(MemoryBudgetInfo.FEATURE_LEANBACK);
        assertThat(budget.getAdditionalBytesPerDisplayPixel()).isEqualTo(10);
        assertThat(budget.getAdditionalMbPerDensity()).isEqualTo(20);
    }

    @Test
    public void testConstructor_invalidMaxMb() {
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(0, MemoryBudgetInfo.STATE_FOREGROUND));
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(-1, MemoryBudgetInfo.STATE_FOREGROUND));
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(MemoryBudgetInfo.MAX_MAXMB + 1,
                        MemoryBudgetInfo.STATE_FOREGROUND));
    }

    @Test
    public void testConstructor_invalidAdditionalBytesPerDisplayPixel() {
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND, -1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND,
                        MemoryBudgetInfo.MAX_ADDITIONAL_BYTES_PER_DISPLAY_PIXEL + 1, 0));
    }

    @Test
    public void testConstructor_invalidAdditionalMbPerDensity() {
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND, 0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND, 0,
                                       MemoryBudgetInfo.MAX_ADDITIONAL_MB_PER_DENSITY + 1));
    }

    @Test
    public void testCalculateBudgetInBytes() {
        MemoryBudgetInfo budget = new MemoryBudgetInfo(10, MemoryBudgetInfo.STATE_FOREGROUND, 5, 2);
        Rect bounds = new Rect(0, 0, 100, 200); // area = 20,000
        WindowMetrics wm = new WindowMetrics(bounds, new WindowInsets.Builder().build(), 2.5f);

        // Expected: 10 * 1MB + 5 * 20,000 + 2 * 2.5 * 1MB
        // 10,485,760 + 100,000 + 5,242,880 = 15,828,640
        long expected = 10 * 1024 * 1024L + 5 * 20000L + (long) (2 * 2.5f * 1024 * 1024L);
        assertThat(budget.calculateBudgetInBytes(wm)).isEqualTo(expected);
    }

    @Test
    public void testCalculateBudgetInBytes_nullWindowMetrics() {
        // Verifies that when WindowMetrics is null, the budget is calculated using only the maxMb.
        MemoryBudgetInfo budget = new MemoryBudgetInfo(10, MemoryBudgetInfo.STATE_FOREGROUND, 5, 2);

        // Expected: 10 * 1MB (additional bytes per pixel and density are ignored)
        long expected = 10 * 1024 * 1024L;
        assertThat(budget.calculateBudgetInBytes(null)).isEqualTo(expected);
    }

    @Test
    public void testParceling() {
        MemoryBudgetInfo budget = new MemoryBudgetInfo(50, MemoryBudgetInfo.STATE_PERCEPTIBLE,
                MemoryBudgetInfo.FEATURE_WATCH, 100, 5);
        Parcel parcel = Parcel.obtain();
        budget.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        MemoryBudgetInfo fromParcel = MemoryBudgetInfo.CREATOR.createFromParcel(parcel);
        assertThat(fromParcel).isEqualTo(budget);
        assertThat(fromParcel.hashCode()).isEqualTo(budget.hashCode());
        parcel.recycle();
    }

    @Test
    public void testEqualsAndHashCode() {
        MemoryBudgetInfo b1 = new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 10, 20);
        MemoryBudgetInfo b2 = new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 10, 20);
        MemoryBudgetInfo b3 = new MemoryBudgetInfo(101, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 10, 20);

        assertThat(b1).isEqualTo(b2);
        assertThat(b1.hashCode()).isEqualTo(b2.hashCode());
        assertThat(b1).isNotEqualTo(b3);
        assertThat(b1.hashCode()).isNotEqualTo(b3.hashCode());
    }

    @Test
    public void testAddBudget_replace() {
        List<MemoryBudgetInfo> list = new ArrayList<>();
        MemoryBudgetInfo b1 = new MemoryBudgetInfo(100, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 0, 0);
        MemoryBudgetInfo b2 = new MemoryBudgetInfo(200, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 0, 0);
        MemoryBudgetInfo b3 = new MemoryBudgetInfo(150, MemoryBudgetInfo.STATE_BACKGROUND,
                MemoryBudgetInfo.FEATURE_UNSPECIFIED, 0, 0);

        MemoryBudgetInfo.addBudget(list, b1);
        assertThat(list).containsExactly(b1);

        MemoryBudgetInfo.addBudget(list, b2);
        assertThat(list).containsExactly(b2); // Replaces b1

        MemoryBudgetInfo.addBudget(list, b3);
        assertThat(list).containsExactly(b2, b3); // Different state
    }

    @Test
    public void testAddBudget_limit() {
        List<MemoryBudgetInfo> list = new ArrayList<>();
        for (int i = 0; i < MemoryBudgetInfo.MAX_BUDGETS; i++) {
            MemoryBudgetInfo.addBudget(list,
                    new MemoryBudgetInfo(1, MemoryBudgetInfo.STATE_FOREGROUND, i, 0, 0));
        }

        MemoryBudgetInfo extra = new MemoryBudgetInfo(1, MemoryBudgetInfo.STATE_FOREGROUND,
                MemoryBudgetInfo.MAX_BUDGETS, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> MemoryBudgetInfo.addBudget(list, extra));
    }

}
