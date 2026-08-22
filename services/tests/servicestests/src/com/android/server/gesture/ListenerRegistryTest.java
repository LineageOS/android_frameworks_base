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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.os.Binder;
import android.platform.test.annotations.Presubmit;
import android.view.Display;
import android.view.gesture.GestureIntentSubscriptionParams;
import android.view.gesture.IGestureIntentListener;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

/** Test for {@link ListenerRegistry}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class ListenerRegistryTest {

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentListener mListener1;
    @Mock private IGestureIntentListener mListener2;

    private ListenerRegistry mRegistry;

    @Before
    public void setUp() {
        when(mListener1.asBinder()).thenReturn(new Binder());
        when(mListener2.asBinder()).thenReturn(new Binder());
        mRegistry = new ListenerRegistry();
    }

    @Test
    public void testRegisterOrUpdateAndUnregister() {
        GestureIntentSubscriptionParams params1 =
                new GestureIntentSubscriptionParams(new Binder(), 1 << 1, Display.DEFAULT_DISPLAY);
        GestureIntentSubscriptionParams params2 =
                new GestureIntentSubscriptionParams(new Binder(), 1 << 2, Display.DEFAULT_DISPLAY);

        assertNotNull(mRegistry.registerOrUpdate(mListener1, params1));
        assertNull(mRegistry.registerOrUpdate(mListener1, params1));
        // Different param for an existing listener
        assertNotNull(mRegistry.registerOrUpdate(mListener1, params2));
        // New listener
        assertNotNull(mRegistry.registerOrUpdate(mListener2, params1));
        assertNull(mRegistry.registerOrUpdate(mListener2, params1));
        // Different param for an existing listener
        assertNotNull(mRegistry.registerOrUpdate(mListener2, params2));

        assertTrue(mRegistry.unregisterKey(mListener1));
        assertFalse(mRegistry.unregisterKey(mListener1));
        assertTrue(mRegistry.unregisterKey(mListener2));
        assertFalse(mRegistry.unregisterKey(mListener2));
    }
}
