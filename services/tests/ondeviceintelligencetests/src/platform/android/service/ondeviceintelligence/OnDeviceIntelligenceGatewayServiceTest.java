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

package android.service.ondeviceintelligence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.timeout;

import android.content.Intent;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.RemoteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

@RunWith(AndroidJUnit4.class)
public class OnDeviceIntelligenceGatewayServiceTest {

    private IBinder mMockGatewayBinder;
    private PersistableBundle mMetadata;
    private TestGatewayService mService;

    private static class TestGatewayService extends OnDeviceIntelligenceGatewayService {
        private final IBinder mGatewayBinder;
        private final PersistableBundle mServiceMetadata;

        TestGatewayService(IBinder gatewayBinder, PersistableBundle serviceMetadata) {
            mGatewayBinder = gatewayBinder;
            mServiceMetadata = serviceMetadata;
        }

        @Override
        public IBinder onBindGateway() {
            return mGatewayBinder;
        }

        @Override
        public PersistableBundle onGetServiceMetadata() {
            return mServiceMetadata;
        }
    }

    @Before
    public void setUp() {
        mMockGatewayBinder = mock(IBinder.class);
        mMetadata = new PersistableBundle();
        mMetadata.putLong(OnDeviceIntelligenceGatewayService.KEY_SERVICE_VERSION, 100L);

        mService = new TestGatewayService(mMockGatewayBinder, mMetadata);
    }

    @Test
    public void testOnBind_correctAction_returnsBinder() {
        Intent intent = new Intent(OnDeviceIntelligenceGatewayService.SERVICE_INTERFACE);
        IBinder binder = mService.onBind(intent);
        assertNotNull(binder);
    }

    @Test
    public void testOnBind_incorrectAction_returnsNull() {
        Intent intent = new Intent("android.service.ondeviceintelligence.INCORRECT_ACTION");
        IBinder binder = mService.onBind(intent);
        assertNull(binder);

        IBinder binderNull = mService.onBind(null);
        assertNull(binderNull);
    }

    @Test
    public void testGetServiceDetails_invokesCallbackWithDetails() throws Exception {
        Intent intent = new Intent(OnDeviceIntelligenceGatewayService.SERVICE_INTERFACE);
        IOnDeviceIntelligenceGatewayService gatewayService =
                IOnDeviceIntelligenceGatewayService.Stub.asInterface(mService.onBind(intent));

        IOnDeviceIntelligenceGatewayServiceCallback mockCallback =
                mock(IOnDeviceIntelligenceGatewayServiceCallback.class);

        gatewayService.getServiceDetails(mockCallback);

        ArgumentCaptor<PersistableBundle> metadataCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mockCallback, timeout(2000))
                .onServiceDetailsReceived(
                        eq(mMockGatewayBinder), metadataCaptor.capture());

        assertEquals(
                100L,
                metadataCaptor
                        .getValue()
                        .getLong(OnDeviceIntelligenceGatewayService.KEY_SERVICE_VERSION));
    }

    @Test
    public void testGetServiceDetails_handlesRemoteException() throws Exception {
        Intent intent = new Intent(OnDeviceIntelligenceGatewayService.SERVICE_INTERFACE);
        IOnDeviceIntelligenceGatewayService gatewayService =
                IOnDeviceIntelligenceGatewayService.Stub.asInterface(mService.onBind(intent));

        IOnDeviceIntelligenceGatewayServiceCallback mockCallback =
                mock(IOnDeviceIntelligenceGatewayServiceCallback.class);

        doThrow(new RemoteException("Simulated callback crash"))
                .when(mockCallback)
                .onServiceDetailsReceived(any(), any());

        // This should not crash the service, but log the error
        gatewayService.getServiceDetails(mockCallback);

        verify(mockCallback, timeout(2000)).onServiceDetailsReceived(any(), any());
    }
}
