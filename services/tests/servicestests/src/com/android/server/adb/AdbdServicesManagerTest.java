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

package com.android.server.adb;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class AdbdServicesManagerTest {
    private static final int API_LEVEL_NO_MULTICAST_LOCK_NEEDED = 202504;
    private static final int API_LEVEL_FUTURE = 202505;
    private static final int API_LEVEL_LEGACY = 202503;

    @Test
    public void testShouldManageMulticastLock_default() {
        assertTrue(AdbdServicesManager.shouldManageMulticastLock(0, 0));
    }

    @Test
    public void testShouldManageMulticastLock_boardFirstApiLevelNotNeeded() {
        assertFalse(AdbdServicesManager.shouldManageMulticastLock(
                API_LEVEL_NO_MULTICAST_LOCK_NEEDED, 0));
        assertFalse(AdbdServicesManager.shouldManageMulticastLock(API_LEVEL_FUTURE, 0));
    }

    @Test
    public void testShouldManageMulticastLock_boardApiLevelNotNeeded() {
        assertFalse(AdbdServicesManager.shouldManageMulticastLock(
                0, API_LEVEL_NO_MULTICAST_LOCK_NEEDED));
        assertFalse(AdbdServicesManager.shouldManageMulticastLock(0, API_LEVEL_FUTURE));
    }

    @Test
    public void testShouldManageMulticastLock_boardApiLevelsLegacy() {
        assertTrue(AdbdServicesManager.shouldManageMulticastLock(
                API_LEVEL_LEGACY, API_LEVEL_LEGACY));
    }
}
