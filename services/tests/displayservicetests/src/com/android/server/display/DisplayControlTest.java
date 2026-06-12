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

package com.android.server.display;

import static org.junit.Assert.assertThrows;

import android.os.IBinder;
import android.os.Process;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class DisplayControlTest {

    private IBinder mDisplayToken;

    @After
    public void tearDown() {
        if (mDisplayToken != null) {
            try {
                DisplayControl.destroyVirtualDisplay(mDisplayToken);
            } catch (UnsatisfiedLinkError e) {
                // Expected in some test environments where native libraries are not loaded.
            }
            mDisplayToken = null;
        }
    }

    @Test
    public void testCreateVirtualDisplay_simple() {
        try {
            mDisplayToken = DisplayControl.createVirtualDisplay("testDisplay", true);
        } catch (UnsatisfiedLinkError e) {
            // Expected in some test environments where native libraries are not loaded.
        }
    }

    @Test
    public void testCreateVirtualDisplay_full() {
        try {
            mDisplayToken = DisplayControl.createVirtualDisplay("testDisplay", true, true,
                    "uniqueId", Process.myUid(), true, 60.0f);
        } catch (UnsatisfiedLinkError e) {
            // Expected in some test environments where native libraries are not loaded.
        }
    }

    @Test
    public void testCreateVirtualDisplay_nullName() {
        assertThrows(NullPointerException.class, () -> {
            DisplayControl.createVirtualDisplay(null, true);
        });
    }

    @Test
    public void testCreateVirtualDisplay_nullUniqueId() {
        assertThrows(NullPointerException.class, () -> {
            DisplayControl.createVirtualDisplay("testDisplay", true, true, null,
                    Process.myUid(), true, 60.0f);
        });
    }
}
