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
import android.view.gesture.GestureIntentSubscriptionParams;
import android.view.gesture.GestureIntentSupport;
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

/** Test for {@link ListenerRecord}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class ListenerRecordTest {

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentListener mListener;

    @Before
    public void setUp() {
        when(mListener.asBinder()).thenReturn(new Binder());
    }

    @Test
    public void testGetListener() {
        ListenerRecord record = new ListenerRecord(mListener);
        assertEquals(mListener, record.getListener());
    }

    @Test
    public void testUpdateParams() {
        ListenerRecord record = new ListenerRecord(mListener);
        assertNull(record.getParams());

        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(new Binder(), 1 << 1, Display.DEFAULT_DISPLAY);

        assertTrue(record.updateParams(params));
        assertFalse(record.updateParams(params)); // params did not change
        assertEquals(params, record.getParams());

        // Check updating with new params
        params = new GestureIntentSubscriptionParams(new Binder(), 1 << 2, Display.DEFAULT_DISPLAY);
        assertTrue(record.updateParams(params));
        assertEquals(params, record.getParams());
    }

    @Test
    public void testIsSupportedBy() {
        ListenerRecord record = new ListenerRecord(mListener);
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        new Binder(), (1 << 1) | (1 << 2), Display.DEFAULT_DISPLAY);
        record.updateParams(params);

        assertTrue(
                record.isSupportedBy(
                        new GestureIntentSupport.Builder()
                                // Note that all actions in the params are not supported,
                                // but isSupportedBy returns true since at least one action
                                // in the params is supported by the detector.
                                .addSupportedActions(Display.DEFAULT_DISPLAY, (1 << 1) | (1 << 3))
                                .build()));
        assertFalse(
                record.isSupportedBy(
                        new GestureIntentSupport.Builder()
                                .addSupportedActions(Display.DEFAULT_DISPLAY, (1 << 3) | (1 << 4))
                                .build()));
    }
}
