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

package com.android.server.security.applock;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.Process;
import android.os.UserHandle;
import android.security.applock.IPackageLockedStateListener;

import androidx.test.filters.SmallTest;

import com.android.server.am.AppLockLocalService;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;
import com.google.testing.junit.testparameterinjector.TestParameterValuesProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

/**
 * Test class for {@link AppLockService}.
 */
@SmallTest
@RunWith(TestParameterInjector.class)
public class AppLockServiceTest {

    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final int TEST_USER_ID = 10;
    private static final int APP_UID = 12345;

    @Mock
    private AppLockLocalService mLocalService;
    @Mock
    private IPackageLockedStateListener mListener;
    @Mock
    private AppLockService.Injector mInjector;

    private AppLockService mAppLockService;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        AppLockService.setInjectorForTesting(mInjector);
        mAppLockService = new AppLockService(mLocalService);
    }

    @After
    public void tearDown() {
        AppLockService.setInjectorForTesting(null);
    }

    @Test
    public void isPackageLocked_delegatesToLocalService(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);
        when(mLocalService.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID)).thenReturn(true);

        final boolean isLocked = mAppLockService.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID);

        assertThat(isLocked).isTrue();
        verify(mLocalService).isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @Test
    public void isPackageLocked_unauthorizedUid_throwsException(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class,
                () -> mAppLockService.isPackageLocked(TEST_PACKAGE_NAME, TEST_USER_ID));
    }

    @Test
    public void setAppLockAuth_delegatesToLocalService(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        mAppLockService.setAppLockEnabledPackageSuccessfullyAuthenticated(TEST_PACKAGE_NAME,
                TEST_USER_ID);

        verify(mLocalService).setAppLockEnabledPackageSuccessfullyAuthenticated(
                TEST_PACKAGE_NAME, TEST_USER_ID);
    }

    @Test
    public void setAppLockAuth_unauthorizedUid_throwsException(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class,
                () -> mAppLockService.setAppLockEnabledPackageSuccessfullyAuthenticated(
                        TEST_PACKAGE_NAME, TEST_USER_ID));
    }

    @Test
    public void registerPackageLockedStateListener_delegatesToLocalService(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        mAppLockService.registerPackageLockedStateListener(mListener);

        verify(mLocalService).registerPackageLockedStateListener(mListener);
    }

    @Test
    public void registerPackageLockedStateListener_unauthorizedUid_throwsException(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class,
                () -> mAppLockService.registerPackageLockedStateListener(mListener));
    }

    @Test
    public void unregisterPackageLockedStateListener_delegatesToLocalService(
            @TestParameter(valuesProvider = AuthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        mAppLockService.unregisterPackageLockedStateListener(mListener);

        verify(mLocalService).unregisterPackageLockedStateListener(mListener);
    }

    @Test
    public void unregisterPackageLockedStateListener_unauthorizedUid_throwsException(
            @TestParameter(valuesProvider = UnauthorizedUidProvider.class) int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class,
                () -> mAppLockService.unregisterPackageLockedStateListener(mListener));
    }

    private static class UnauthorizedUidProvider extends TestParameterValuesProvider {
        @Override
        public List<Integer> provideValues(Context context) {
            return List.of(Process.INVALID_UID, APP_UID, UserHandle.getUid(TEST_USER_ID, APP_UID));
        }
    }

    private static class AuthorizedUidProvider extends TestParameterValuesProvider {
        @Override
        public List<Integer> provideValues(Context context) {
            return List.of(
                    Process.SYSTEM_UID,
                    Process.ROOT_UID,
                    UserHandle.getUid(TEST_USER_ID, Process.SYSTEM_UID),
                    UserHandle.getUid(TEST_USER_ID, Process.ROOT_UID));
        }
    }
}
