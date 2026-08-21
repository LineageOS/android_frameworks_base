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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import android.app.ComponentCaller;
import android.os.Binder;
import android.view.InputDevice;
import android.view.SearchEvent;
import android.view.ViewProtoLogGroups;

import org.junit.Test;
import org.mockito.Mockito;

/**
 * Basic tests for trivial APIs enabled on Ravenwood.
 */
public class RavenwoodTrivialApiTest {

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
}
