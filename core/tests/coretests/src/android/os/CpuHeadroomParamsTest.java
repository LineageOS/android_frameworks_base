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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CpuHeadroomParamsTest {

    @Test
    public void testBuilder_defaultsAndSetters() {
        CpuHeadroomParams params = new CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_AVERAGE)
                .setCalculationWindowMillis(250)
                .setTids(101, 102)
                .build();

        assertEquals(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_AVERAGE,
                params.getCalculationType());
        assertEquals(250, params.getCalculationWindowMillis());
        assertArrayEquals(new int[]{101, 102}, params.getTids());
    }

    @Test
    public void testEqualsAndHashCode() {
        CpuHeadroomParams params1 = new CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(500)
                .setTids(10, 20)
                .build();

        CpuHeadroomParams params2 = new CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(500)
                .setTids(10, 20)
                .build();

        CpuHeadroomParams params3 = new CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_AVERAGE)
                .setCalculationWindowMillis(500)
                .setTids(10, 20)
                .build();

        assertEquals(params1, params2);
        assertEquals(params1.hashCode(), params2.hashCode());
        assertNotEquals(params1, params3);
        assertNotNull(params1.toString());
    }

    @Test
    public void testToBuilder() {
        CpuHeadroomParams original = new CpuHeadroomParams.Builder()
                .setCalculationType(CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(300)
                .setTids(1)
                .build();

        CpuHeadroomParams copied = original.toBuilder()
                .setCalculationWindowMillis(600)
                .build();

        assertEquals(
                CpuHeadroomParams.CPU_HEADROOM_CALCULATION_TYPE_MIN,
                copied.getCalculationType());
        assertEquals(600, copied.getCalculationWindowMillis());
        assertArrayEquals(new int[]{1}, copied.getTids());
    }
}
