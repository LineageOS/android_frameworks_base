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

package android.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link BidirectionalTypeConverter}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class BidirectionalTypeConverterTest {

    private static class FloatToIntConverter extends BidirectionalTypeConverter<Float, Integer> {
        FloatToIntConverter() {
            super(Float.class, Integer.class);
        }

        @Override
        public Integer convert(Float value) {
            return value != null ? value.intValue() : 0;
        }

        @Override
        public Float convertBack(Integer value) {
            return value != null ? value.floatValue() : 0f;
        }
    }

    @Test
    public void testConstructorAndConvert() {
        FloatToIntConverter converter = new FloatToIntConverter();
        assertEquals(Integer.valueOf(42), converter.convert(42.5f));
    }

    @Test
    public void testConvertBack() {
        FloatToIntConverter converter = new FloatToIntConverter();
        assertEquals(Float.valueOf(100f), converter.convertBack(100));
    }

    @Test
    public void testInvert() {
        FloatToIntConverter converter = new FloatToIntConverter();
        BidirectionalTypeConverter<Integer, Float> inverted = converter.invert();
        assertNotNull(inverted);

        // Verify forward and backward conversions on the inverted converter.
        assertEquals(Float.valueOf(50f), inverted.convert(50));
        assertEquals(Integer.valueOf(50), inverted.convertBack(50f));
    }
}
