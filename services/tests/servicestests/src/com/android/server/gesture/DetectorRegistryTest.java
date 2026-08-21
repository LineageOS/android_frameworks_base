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

import static org.junit.Assert.assertFalse;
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

/** Test for {@link DetectorRegistry}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class DetectorRegistryTest {

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentDetector mDetector1;
    @Mock private IGestureIntentDetector mDetector2;

    private DetectorRegistry mRegistry;

    @Before
    public void setUp() {
        when(mDetector1.asBinder()).thenReturn(new Binder());
        when(mDetector2.asBinder()).thenReturn(new Binder());
        mRegistry = new DetectorRegistry();
    }

    @Test
    public void testRegisterOrUpdateAndUnregister() {
        GestureIntentSupport support1 = new GestureIntentSupport.Builder().build();
        GestureIntentSupport support2 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, (1 << 2))
                        .build();

        assertTrue(mRegistry.registerOrUpdate(mDetector1, support1));
        assertFalse(mRegistry.registerOrUpdate(mDetector1, support1));
        // New support for an existing detector
        assertTrue(mRegistry.registerOrUpdate(mDetector1, support2));
        // New detector
        assertTrue(mRegistry.registerOrUpdate(mDetector2, support1));
        assertFalse(mRegistry.registerOrUpdate(mDetector2, support1));
        // New support for an existing detector.
        assertTrue(mRegistry.registerOrUpdate(mDetector2, support2));

        assertTrue(mRegistry.unregisterKey(mDetector1));
        assertFalse(mRegistry.unregisterKey(mDetector1));
        assertTrue(mRegistry.unregisterKey(mDetector2));
        assertFalse(mRegistry.unregisterKey(mDetector2));
    }
}
