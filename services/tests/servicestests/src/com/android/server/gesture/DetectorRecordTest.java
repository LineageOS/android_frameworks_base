/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.gesture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.os.Binder;
import android.platform.test.annotations.Presubmit;
import android.view.Display;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentDetector;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

/** Test for {@link DetectorRecord}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class DetectorRecordTest {

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentDetector mDetector;

    @Before
    public void setUp() {
        when(mDetector.asBinder()).thenReturn(new Binder());
    }

    @Test
    public void testGetDetector() {
        DetectorRecord record = new DetectorRecord(mDetector);
        assertEquals(mDetector, record.getDetector());
    }

    @Test
    public void testUpdateSupport() {
        DetectorRecord record = new DetectorRecord(mDetector);
        assertNull(record.getSupport());

        GestureIntentSupport support = new GestureIntentSupport.Builder().build();

        assertTrue(record.updateSupport(support));
        assertEquals(support, record.getSupport());
        assertFalse(record.updateSupport(support));

        support =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, (1 << 2) | (1 << 3))
                        .build();
        assertTrue(record.updateSupport(support));
        assertEquals(support, record.getSupport());
        assertFalse(record.updateSupport(support));
    }
}
