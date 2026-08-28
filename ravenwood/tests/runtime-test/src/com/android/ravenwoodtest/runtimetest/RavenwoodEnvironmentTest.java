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

package com.android.ravenwoodtest.runtimetest;

import static org.junit.Assert.assertEquals;

import android.platform.test.ravenwood.RavenwoodEnvironment;

import org.junit.Test;

public class RavenwoodEnvironmentTest {

    @Test
    public void testGetDefaultTempDir() {
        assertEquals("/path/to/host_out/ravenwood-temp",
                RavenwoodEnvironment.getDefaultTempDir("/path/to/host_out", "/tmp"));
        assertEquals("/tmp",
                RavenwoodEnvironment.getDefaultTempDir(null, "/tmp"));
        assertEquals("/tmp",
                RavenwoodEnvironment.getDefaultTempDir("", "/tmp"));
    }
}
