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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.os.Binder;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.Presubmit;
import android.view.Display;
import android.view.gesture.GestureIntentSubscriptionParams;
import android.view.gesture.GestureIntentSupport;
import android.view.gesture.IGestureIntentDetector;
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

/** Test for the {@link GestureIntentService} class. */
@SmallTest
@RunWith(AndroidJUnit4.class)
@Presubmit
public final class GestureIntentServiceTest {

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private IGestureIntentDetector mDetector1;
    @Mock private IGestureIntentDetector mDetector2;
    @Mock private IGestureIntentDetector mDetector3;
    @Mock private IGestureIntentListener mListener;

    private FakePermissionEnforcer mFakePermissionEnforcer;
    private GestureIntentService mService;

    private static final int ACTION_1 = 1;
    private static final int ACTION_2 = 2;
    private static final int ACTION_3 = 3;

    @Before
    public void setUp() throws Exception {
        when(mDetector1.asBinder()).thenReturn(new Binder());
        when(mDetector2.asBinder()).thenReturn(new Binder());
        when(mDetector3.asBinder()).thenReturn(new Binder());
        when(mListener.asBinder()).thenReturn(new Binder());

        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mFakePermissionEnforcer.grant(Manifest.permission.INJECT_GESTURE_INTENTS);

        mService = new GestureIntentService(mFakePermissionEnforcer);
    }

    @Test
    public void testAddGestureIntentDetector_aggregatesSupport() throws Exception {
        GestureIntentSupport support1 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, 1 << ACTION_1)
                        .addSupportedActions(1, 1 << ACTION_2)
                        .build();

        GestureIntentSupport support2 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, 1 << ACTION_2)
                        .addSupportedActions(2, 1 << ACTION_3)
                        .build();

        GestureIntentSupport support3 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(1, 1 << ACTION_1 | 1 << ACTION_2)
                        .build();

        mService.addGestureIntentDetector(mDetector1, support1.getAidlObject());
        mService.addGestureIntentDetector(mDetector2, support2.getAidlObject());
        mService.addGestureIntentDetector(mDetector3, support3.getAidlObject());

        GestureIntentSupport combined =
                new GestureIntentSupport(mService.getGestureIntentSupport());

        // Display.DEFAULT_DISPLAY: ACTION_1 (from detector1), ACTION_2 (from detector2)
        assertTrue(combined.isActionSupported(Display.DEFAULT_DISPLAY, ACTION_1));
        assertTrue(combined.isActionSupported(Display.DEFAULT_DISPLAY, ACTION_2));
        assertFalse(combined.isActionSupported(Display.DEFAULT_DISPLAY, ACTION_3));

        // Display 1: ACTION_2 (from detector1 and 3), ACTION_1 (from detector3)
        assertTrue(combined.isActionSupported(1, ACTION_1));
        assertTrue(combined.isActionSupported(1, ACTION_2));
        assertFalse(combined.isActionSupported(1, ACTION_3));

        // Display 2: ACTION_3 (from detector2)
        assertFalse(combined.isActionSupported(2, ACTION_1));
        assertFalse(combined.isActionSupported(2, ACTION_2));
        assertTrue(combined.isActionSupported(2, ACTION_3));
    }

    @Test
    public void testRemoveGestureIntentDetector_removesSupport() throws Exception {
        GestureIntentSupport support1 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, 1 << ACTION_1)
                        .build();

        mService.addGestureIntentDetector(mDetector1, support1.getAidlObject());
        mService.removeGestureIntentDetector(mDetector1);

        GestureIntentSupport combined =
                new GestureIntentSupport(mService.getGestureIntentSupport());
        assertFalse(combined.isActionSupported(Display.DEFAULT_DISPLAY, ACTION_1));
    }

    @Test
    public void testAddListener_forwardsToSupportedDetectors() throws Exception {
        GestureIntentSupport support1 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, 1 << ACTION_1)
                        .build();

        GestureIntentSupport support2 =
                new GestureIntentSupport.Builder()
                        .addSupportedActions(Display.DEFAULT_DISPLAY, 1 << ACTION_2)
                        .build();

        mService.addGestureIntentDetector(mDetector1, support1.getAidlObject());
        mService.addGestureIntentDetector(mDetector2, support2.getAidlObject());

        // Client requests ACTION_1
        GestureIntentSubscriptionParams params =
                new GestureIntentSubscriptionParams(
                        new Binder(), 1 << ACTION_1, Display.DEFAULT_DISPLAY);

        mService.addGestureIntentListener(mListener, params.getAidlObject());

        // Should only go to detector 1
        verify(mDetector1)
                .addGestureIntentListener(
                        any(IGestureIntentListener.class), eq(params.getAidlObject()));
        verify(mDetector2, never())
                .addGestureIntentListener(
                        any(IGestureIntentListener.class), eq(params.getAidlObject()));
    }

    @Test
    public void testAddGestureIntentDetector_withoutPermission_throwsSecurityException()
            throws Exception {
        denyInjectGestureIntentPermission();
        GestureIntentSupport support = new GestureIntentSupport.Builder().build();

        assertThrows(
                SecurityException.class,
                () -> mService.addGestureIntentDetector(mDetector1, support.getAidlObject()));
    }

    @Test
    public void testRemoveGestureIntentDetector_withoutPermission_throwsSecurityException()
            throws Exception {
        denyInjectGestureIntentPermission();

        assertThrows(
                SecurityException.class, () -> mService.removeGestureIntentDetector(mDetector1));
    }

    private void denyInjectGestureIntentPermission() {
        mFakePermissionEnforcer.revoke(Manifest.permission.INJECT_GESTURE_INTENTS);
    }
}
