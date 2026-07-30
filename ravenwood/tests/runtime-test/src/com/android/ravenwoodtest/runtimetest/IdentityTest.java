/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static android.platform.test.ravenwood.RavenwoodVmState.DEFAULT_APPLICATION_UID;

import static org.junit.Assert.assertEquals;

import android.os.Binder;
import android.os.Process;
import android.platform.test.ravenwood.RavenwoodVmState;
import android.system.Os;

import dalvik.system.VMRuntime;

import org.junit.Test;

public class IdentityTest {

    @Test
    public void testUid() {
        assertEquals(DEFAULT_APPLICATION_UID, RavenwoodVmState.getInstance().getUid());
        assertEquals(DEFAULT_APPLICATION_UID, Os.getuid());
        assertEquals(DEFAULT_APPLICATION_UID, Process.myUid());
        assertEquals(DEFAULT_APPLICATION_UID, Binder.getCallingUid());
    }

    @Test
    public void testPid() {
        int pid = Os.getpid();
        assertEquals(pid, Process.myPid());
        assertEquals(pid, Binder.getCallingPid());
    }

    @Test
    public void testTargetSdkLevel() {
        assertEquals(RavenwoodVmState.getInstance().getTargetSdkVersion(),
                VMRuntime.getRuntime().getTargetSdkVersion());
    }
}
