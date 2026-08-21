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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import android.content.Context;
import android.os.UserManager;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

/**
 * Tests for system service availability and stub behavior under Ravenwood.
 */
public class RavenwoodSystemServiceTests {

    @Test
    public void testGetSystemService_userManager() {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        UserManager userManagerByClass = context.getSystemService(UserManager.class);
        assertNotNull(userManagerByClass);

        UserManager userManagerByName = (UserManager) context.getSystemService(
                Context.USER_SERVICE);
        assertNotNull(userManagerByName);
        assertSame(userManagerByClass, userManagerByName);
    }
}
