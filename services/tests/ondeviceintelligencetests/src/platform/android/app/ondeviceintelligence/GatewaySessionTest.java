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

package android.app.ondeviceintelligence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class GatewaySessionTest {

    private IGatewaySession mMockToken;
    private IBinder mMockServiceBinder;
    private PersistableBundle mMetadata;
    private GatewaySession mSession;

    @Before
    public void setUp() {
        mMockToken = mock(IGatewaySession.class);
        mMockServiceBinder = mock(IBinder.class);
        mMetadata = new PersistableBundle();
        mMetadata.putString("key", "value");

        mSession = new GatewaySession(mMockToken, mMockServiceBinder, mMetadata);
    }

    @Test
    public void testGetServiceBinder_returnsCorrectBinder() {
        assertEquals(mMockServiceBinder, mSession.getServiceBinder());
    }

    @Test
    public void testGetServiceMetadata_returnsCorrectMetadata() {
        assertNotNull(mSession.getServiceMetadata());
        assertEquals("value", mSession.getServiceMetadata().getString("key"));
    }

    @Test
    public void testClose_delegatesToToken() throws Exception {
        mSession.close();
        verify(mMockToken).close();
    }

    @Test
    public void testClose_throwsRuntimeExceptionOnRemoteException() throws Exception {
        doThrow(new RemoteException("Simulated IPC failure")).when(mMockToken).close();

        try {
            mSession.close();
            fail("Expected RuntimeException");
        } catch (RuntimeException e) {
            // Expected
        }
    }
}
