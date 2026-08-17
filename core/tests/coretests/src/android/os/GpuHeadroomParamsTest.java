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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class GpuHeadroomParamsTest {

    @Test
    public void testBuilder_defaultsAndSetters() {
        GpuHeadroomParams params = new GpuHeadroomParams.Builder()
                .setCalculationType(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_AVERAGE)
                .setCalculationWindowMillis(500)
                .build();

        assertEquals(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_AVERAGE,
                params.getCalculationType());
        assertEquals(500, params.getCalculationWindowMillis());
    }

    @Test
    public void testEqualsAndHashCode() {
        GpuHeadroomParams params1 = new GpuHeadroomParams.Builder()
                .setCalculationType(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(200)
                .build();

        GpuHeadroomParams params2 = new GpuHeadroomParams.Builder()
                .setCalculationType(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(200)
                .build();

        GpuHeadroomParams params3 = new GpuHeadroomParams.Builder()
                .setCalculationType(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_AVERAGE)
                .setCalculationWindowMillis(200)
                .build();

        assertEquals(params1, params2);
        assertEquals(params1.hashCode(), params2.hashCode());
        assertNotEquals(params1, params3);
        assertNotNull(params1.toString());
    }

    @Test
    public void testCopyConstructor() {
        GpuHeadroomParams original = new GpuHeadroomParams.Builder()
                .setCalculationType(GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_MIN)
                .setCalculationWindowMillis(150)
                .build();

        GpuHeadroomParams copy = new GpuHeadroomParams.Builder(original)
                .setCalculationWindowMillis(300)
                .build();

        assertEquals(
                GpuHeadroomParams.GPU_HEADROOM_CALCULATION_TYPE_MIN,
                copy.getCalculationType());
        assertEquals(300, copy.getCalculationWindowMillis());
    }
}
