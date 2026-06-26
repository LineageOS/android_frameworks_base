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

package com.android.ravenwoodtest.ravenrunner.manual;

import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Ignore;
import org.junit.Test;

public class Test3 {
    @Test
    public void testPass() {
        assertTrue(true);
    }

    @Test
    @Ignore("Intentional ignore for testing")
    public void testIgnored() {
        assertTrue(true);
    }

    @Test
    public void testAssumptionFailed() {
        Assume.assumeTrue("Intentional assumption failure", false);
    }

    @Test
    public void testPass2() {
        assertTrue(true);
    }

    @Test
    public void testFail() {
        org.junit.Assert.fail("Intentional failure in Test3");
    }
}
