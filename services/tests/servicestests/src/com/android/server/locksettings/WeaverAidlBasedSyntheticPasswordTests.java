/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.server.locksettings;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class WeaverAidlBasedSyntheticPasswordTests extends WeaverBasedSyntheticPasswordTests {

    @Before
    public void setup() {
        mSpManager.enableWeaverAidl();
    }

    /**
     * Tests that if the Weaver service fails to initialize due to getConfig() failing, the
     * registered death recipient can be called without causing a NullPointerException.
     */
    @Test
    public void testWeaverInitializationFailureAndDeath() throws Exception {
        ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        mSpManager.injectWeaverGetConfigException(new RemoteException("injected exception"));

        // This should encounter the Weaver exception, but it should still succeed due to the
        // Gatekeeper fallback.
        mService.initializeSyntheticPassword(SECONDARY_USER_ID);

        // Verify that the Weaver death recipient was registered and that it can be called without
        // throwing a NullPointerException.
        verify(mSpManager.getWeaverMockBinder()).linkToDeath(recipientCaptor.capture(), eq(0));
        recipientCaptor.getValue().binderDied();
    }
}
