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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class NullVibratorTest {

    @Test
    public void testGetInstance_returnsSingleton() {
        NullVibrator instance1 = NullVibrator.getInstance();
        NullVibrator instance2 = NullVibrator.getInstance();
        assertNotNull(instance1);
        assertSame(instance1, instance2);
    }

    @Test
    public void testNoOpOperations() {
        NullVibrator vibrator = NullVibrator.getInstance();
        assertFalse(vibrator.hasVibrator());
        assertFalse(vibrator.isVibrating());
        assertFalse(vibrator.hasAmplitudeControl());

        // Should not throw
        vibrator.cancel();
        vibrator.cancel(0);
        vibrator.vibrate(1000, "pkg", null, "reason", null);
    }
}
