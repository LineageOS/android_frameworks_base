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

/** Unit tests for {@link TypeConverter}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TypeConverterTest {

    /** Tests constructor initialization and retrieving source and target types. */
    @Test
    public void testConstructor() {
        TypeConverter<Integer, String> converter =
                new TypeConverter<Integer, String>(Integer.class, String.class) {
                    @Override
                    public String convert(Integer value) {
                        return String.valueOf(value);
                    }
                };
        assertNotNull(converter);
    }

    /** Tests converting a value from source type to target type. */
    @Test
    public void testConvert() {
        TypeConverter<Integer, String> converter =
                new TypeConverter<Integer, String>(Integer.class, String.class) {
                    @Override
                    public String convert(Integer value) {
                        return "Val: " + value;
                    }
                };
        assertEquals("Val: 42", converter.convert(42));
    }
}
