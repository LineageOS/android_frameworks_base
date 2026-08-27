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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.hardware.weaver.IWeaver;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.security.weaver.WeaverConnectionTestable;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class WeaverAidlBasedSyntheticPasswordTests extends WeaverBasedSyntheticPasswordTests {

    @Before
    public void setup() {
        mSpManager.enableWeaverAidl();
    }

    @Test
    public void testWeaverInitializationFailure_doesNotRegisterDeathRecipient() throws Exception {
        mSpManager.injectWeaverGetConfigException(new RemoteException("injected exception"));

        mService.initializeSyntheticPassword(SECONDARY_USER_ID);

        verify(mSpManager.getWeaverMockBinder(), never()).linkToDeath(any(), anyInt());
    }

    @Test
    public void testOnWeaverDied_staleNotification_ignored() throws Exception {
        WeaverConnectionTestable connection = mSpManager.getWeaverConnectionTestable();

        IWeaver oldWeaver = mock(IWeaver.class);
        connection.setWeaverForTesting(oldWeaver);

        IWeaver newWeaver = mock(IWeaver.class);
        connection.setWeaverForTesting(newWeaver);

        connection.onWeaverDied(oldWeaver);

        assertEquals(newWeaver, connection.getWeaverForTesting());
    }

    @Test
    public void testOnWeaverDied_clearsWeaver() throws Exception {
        WeaverConnectionTestable connection = mSpManager.getWeaverConnectionTestable();

        IWeaver weaver = mock(IWeaver.class);
        connection.setWeaverForTesting(weaver);

        connection.onWeaverDied(weaver);

        assertNull(connection.getWeaverForTesting());
    }


    @Test
    public void testWeaverLinkToDeathFailure_clearsWeaver() throws Exception {
        doThrow(new RemoteException("injected exception"))
            .when(mSpManager.getWeaverMockBinder())
            .linkToDeath(any(), anyInt());

        mService.initializeSyntheticPassword(SECONDARY_USER_ID);

        WeaverConnectionTestable connection = mSpManager.getWeaverConnectionTestable();
        assertNull(connection.getWeaverForTesting());
    }

}
