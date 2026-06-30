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

import org.junit.Assert;
import org.junit.Test;

/**
 * Dummy test class to verify Ravenwood core exception (known failures) hosting.
 * This class tests class-level disabling.
 */
public class RavenwoodCoreExceptionClassTest {

    @Test
    public void testMethod1() {
        Assert.fail("Should be skipped by ravenwood.core_exception policy (class-level)");
    }

    @Test
    public void testMethod2() {
        Assert.fail("Should be skipped by ravenwood.core_exception policy (class-level)");
    }
}
