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

package com.android.ravenwoodtest.coretest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import android.app.ComponentCaller;
import android.content.Context;
import android.graphics.Point;
import android.os.Binder;
import android.os.Parcel;
import android.view.InputDevice;
import android.view.InsetsFlags;
import android.view.RoundedCorner;
import android.view.SearchEvent;
import android.view.ViewInvalidationTracer;
import android.view.ViewProtoLogGroups;
import android.view.WindowInsetsController;
import android.view.autofill.AutofillManager;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.mockito.Mockito;

/**
 * Basic tests for trivial APIs enabled on Ravenwood.
 */
public class RavenwoodTrivialApiTest {
    private static final Context sContext = InstrumentationRegistry.getInstrumentation()
            .getContext();

    @Test
    public void testViewProtoLogGroups() {
        assertNotNull(ViewProtoLogGroups.IME_TRACKER);
    }

    @Test
    public void testSearchEvent() {
        var inputDevice = Mockito.mock(InputDevice.class);
        var event = new SearchEvent(inputDevice);
        assertEquals(inputDevice, event.getInputDevice());
    }

    @Test
    public void testComponentCaller() {
        var activityToken = new Binder();
        var callerToken1 = new Binder();
        var callerToken2 = new Binder();

        var caller1 = new ComponentCaller(activityToken, callerToken1);
        var caller2 = new ComponentCaller(activityToken, callerToken1);
        var caller3 = new ComponentCaller(activityToken, callerToken2);

        assertEquals(caller1, caller2);
        assertEquals(caller1.hashCode(), caller2.hashCode());
        assertNotEquals(caller1, caller3);
    }

    @Test
    public void testInsetsFlags() {
        var flags = new InsetsFlags();
        assertEquals(0, flags.appearance);
        assertEquals(WindowInsetsController.BEHAVIOR_DEFAULT, flags.behavior);

        flags.appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
        flags.behavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;
        assertEquals(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, flags.appearance);
        assertEquals(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, flags.behavior);
    }

    @Test
    public void testRoundedCorner() {
        var rc1 = new RoundedCorner(RoundedCorner.POSITION_TOP_LEFT, 15, 10, 20);
        assertEquals(RoundedCorner.POSITION_TOP_LEFT, rc1.getPosition());
        assertEquals(15, rc1.getRadius());
        assertEquals(new Point(10, 20), rc1.getCenter());

        var rc2 = new RoundedCorner(RoundedCorner.POSITION_TOP_LEFT, 15, 10, 20);
        var rc3 = new RoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT, 15, 10, 20);

        assertEquals(rc1, rc2);
        assertEquals(rc1.hashCode(), rc2.hashCode());
        assertNotEquals(rc1, rc3);
        assertNotNull(rc1.toString());
        assertEquals(0, rc1.describeContents());

        // Test Parcelable round-trip
        var parcel = Parcel.obtain();
        try {
            rc1.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            var fromParcel = RoundedCorner.CREATOR.createFromParcel(parcel);
            assertEquals(rc1, fromParcel);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testViewInvalidationTracer() {
        var tracer = new ViewInvalidationTracer();
        assertNotNull(tracer);
        // Methods annotated with @RavenwoodIgnore should execute as safe no-ops
        tracer.recordInvalidation(null);
        tracer.traceTraversals("test");
    }

    @Test
    public void testAutofillManagerAccessible() {
        var afm = sContext.getSystemService(AutofillManager.class);
        assertNotNull(afm);

        // As of 2026-08, autofill is not supported on Ravenwood.
        assertFalse(afm.isAutofillSupported());
    }
}
