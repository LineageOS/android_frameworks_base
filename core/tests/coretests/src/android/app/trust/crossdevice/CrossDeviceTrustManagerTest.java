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

package android.app.trust.crossdevice;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/** Unit tests for {@link CrossDeviceTrustManager}. */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class CrossDeviceTrustManagerTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int TEST_USER_ID = 10;
    private static final int TEST_ASSOCIATION_ID = 100;

    @Mock private Context mMockContext;
    @Mock private ICrossDeviceTrustManager mMockService;

    private CrossDeviceTrustManager mCrossDeviceTrustManager;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockContext.getUserId()).thenReturn(TEST_USER_ID);
        mCrossDeviceTrustManager = new CrossDeviceTrustManager(mMockContext, mMockService);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void enrollUnlock_callsServiceWithCorrectParameters() throws Exception {
        mCrossDeviceTrustManager.enrollUnlock(TEST_ASSOCIATION_ID);

        verify(mMockService).enroll(TEST_USER_ID, TEST_ASSOCIATION_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void enrollUnlock_serviceThrowsRemoteException_rethrowsRuntimeException()
            throws Exception {
        doThrow(new RemoteException("Service error")).when(mMockService).enroll(anyInt(), anyInt());

        assertThrows(
                RuntimeException.class,
                () -> mCrossDeviceTrustManager.enrollUnlock(TEST_ASSOCIATION_ID));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void unenrollUnlock_callsServiceWithCorrectParameters() throws Exception {
        mCrossDeviceTrustManager.unenrollUnlock(TEST_ASSOCIATION_ID);

        verify(mMockService).unenroll(TEST_USER_ID, TEST_ASSOCIATION_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void unenrollUnlock_serviceThrowsRemoteException_rethrowsRuntimeException()
            throws Exception {
        doThrow(new RemoteException("Service error"))
                .when(mMockService)
                .unenroll(anyInt(), anyInt());

        assertThrows(
                RuntimeException.class,
                () -> mCrossDeviceTrustManager.unenrollUnlock(TEST_ASSOCIATION_ID));
    }
}
