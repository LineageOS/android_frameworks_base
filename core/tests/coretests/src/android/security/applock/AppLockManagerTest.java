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

package android.security.applock;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.RemoteException;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Test class for {@link AppLockManager}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AppLockManagerTest {

    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final int TEST_USER_ID = 10;

    @Mock
    private IAppLockManager mService;
    @Mock
    private AppLockManager.PackageLockedStateListener mListener;
    @Mock
    private Executor mExecutor;

    private AppLockManager mAppLockManager;
    private AutoCloseable mAutoCloseable;

    @Before
    public void setUp() {
        mAutoCloseable = MockitoAnnotations.openMocks(this);
        mAppLockManager = new AppLockManager(mService);
    }

    @After
    public void tearDown() throws Exception {
        if (mAutoCloseable != null) {
            mAutoCloseable.close();
        }
    }

    @Test
    public void isPackageLocked_delegatesToService() throws RemoteException {
        when(mService.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(true);

        assertThat(mAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).isTrue();
        verify(mService).isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @Test
    public void setAppLockEnabledPackageSuccessfullyAuthenticated_delegatesToService()
            throws RemoteException {
        mAppLockManager.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_NAME,
                TEST_USER_ID);

        verify(mService).setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_NAME,
                TEST_USER_ID);
    }

    @Test
    public void registerPackageLockedStateListener_registersIpcListener()
            throws RemoteException {
        mAppLockManager.registerPackageLockedStateListener(mExecutor, mListener);

        verify(mService).registerPackageLockedStateListener(any(
                IPackageLockedStateListener.class));
    }

    @Test
    public void unregisterPackageLockedStateListener_unregistersIpcListener()
            throws RemoteException {
        mAppLockManager.registerPackageLockedStateListener(mExecutor, mListener);
        final ArgumentCaptor<IPackageLockedStateListener> captor = ArgumentCaptor.forClass(
                IPackageLockedStateListener.class);
        verify(mService).registerPackageLockedStateListener(captor.capture());
        final IPackageLockedStateListener ipcListener = captor.getValue();

        mAppLockManager.unregisterPackageLockedStateListener(mListener);

        verify(mService).unregisterPackageLockedStateListener(eq(ipcListener));
    }

    @Test
    public void ipcListener_onPackageLockedStateChanged_notifiesListenerOnExecutor()
            throws RemoteException {
        mAppLockManager.registerPackageLockedStateListener(mExecutor, mListener);
        final ArgumentCaptor<IPackageLockedStateListener> captor = ArgumentCaptor.forClass(
                IPackageLockedStateListener.class);
        verify(mService).registerPackageLockedStateListener(captor.capture());
        final IPackageLockedStateListener ipcListener = captor.getValue();

        ipcListener.onPackageLockedStateChanged(TEST_PACKAGE_NAME, TEST_USER_ID, true);

        final ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mExecutor).execute(runnableCaptor.capture());
        runnableCaptor.getValue().run();

        verify(mListener).onPackageLockedStateChanged(TEST_PACKAGE_NAME, TEST_USER_ID, true);
    }

    @Test
    public void isPackageLocked_remoteException_rethrows() throws RemoteException {
        when(mService.isPackageLocked(anyString(), anyInt())).thenThrow(new RemoteException());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID));
    }

    @Test
    public void setAppLockEnabledPackageSuccessfullyAuthenticated_remoteException_rethrows()
            throws RemoteException {
        doThrow(new RemoteException()).when(mService)
                .setAppLockEnabledPackageSuccessfullyAuthenticated(anyString(), anyInt());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager.setAppLockEnabledPackageSuccessfullyAuthenticated(
                        TEST_PACKAGE_NAME, TEST_USER_ID));
    }

    @Test
    public void registerPackageLockedStateListener_remoteException_rethrows()
            throws RemoteException {
        doThrow(new RemoteException()).when(mService)
                .registerPackageLockedStateListener(any());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager
                        .registerPackageLockedStateListener(mExecutor, mListener));
    }

    @Test
    public void unregisterPackageLockedStateListener_remoteException_rethrows()
            throws RemoteException {
        mAppLockManager.registerPackageLockedStateListener(mExecutor, mListener);
        doThrow(new RemoteException()).when(mService)
                .unregisterPackageLockedStateListener(any());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager.unregisterPackageLockedStateListener(mListener));
    }

    @Test
    public void isAppLockSupportedForDevice_delegatesToService() throws RemoteException {
        when(mService.isAppLockSupportedForDevice()).thenReturn(true);

        assertThat(mAppLockManager.isAppLockSupportedForDevice()).isTrue();
        verify(mService).isAppLockSupportedForDevice();
    }

    @Test
    public void isAppLockSupportedForDevice_remoteException_rethrows() throws RemoteException {
        when(mService.isAppLockSupportedForDevice()).thenThrow(new RemoteException());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager.isAppLockSupportedForDevice());
    }

    @Test
    public void isAppLockSupportedForUser_delegatesToService() throws RemoteException {
        when(mService.isAppLockSupportedForUser(TEST_USER_ID)).thenReturn(true);

        assertThat(mAppLockManager.isAppLockSupportedForUser(TEST_USER_ID)).isTrue();
        verify(mService).isAppLockSupportedForUser(TEST_USER_ID);
    }

    @Test
    public void isAppLockSupportedForUser_remoteException_rethrows() throws RemoteException {
        when(mService.isAppLockSupportedForUser(anyInt())).thenThrow(new RemoteException());

        assertThrows(RuntimeException.class,
                () -> mAppLockManager.isAppLockSupportedForUser(TEST_USER_ID));
    }

    @Test
    public void getPackagesWithVisibleAppLockOverlay_delegatesToService() throws RemoteException {
        when(mService.getPackagesWithVisibleAppLockOverlay(TEST_USER_ID)).thenReturn(Arrays.asList(
                TEST_PACKAGE_NAME));

        final Set<String> packages = mAppLockManager.getPackagesWithVisibleAppLockOverlay(
                TEST_USER_ID);
        assertThat(packages).containsExactly(TEST_PACKAGE_NAME);
        verify(mService).getPackagesWithVisibleAppLockOverlay(TEST_USER_ID);
    }

    @Test
    public void getPackagesWithVisibleAppLockOverlay_remoteException_rethrows()
            throws RemoteException {
        when(mService.getPackagesWithVisibleAppLockOverlay(anyInt())).thenThrow(
                new RemoteException());

        assertThrows(RuntimeException.class, () -> mAppLockManager
                .getPackagesWithVisibleAppLockOverlay(TEST_USER_ID));
    }
}
