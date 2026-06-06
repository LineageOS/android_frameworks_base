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

package com.android.server.wm;

import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

import android.os.IBinder;
import android.os.RemoteException;
import android.window.sharedsurface.ISharedAnimationProvider;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

/**
 * Tests for the {@link SharedSurfaceAnimationManager} class.
 * <p>
 * Build/Install/Run:
 *  atest WmTests:SharedSurfaceAnimationManagerTest
 */
@SmallTest
@RunWith(WindowTestRunner.class)
public class SharedSurfaceAnimationManagerTest extends WindowTestsBase {
    private SharedSurfaceAnimationManager mManager;
    @Mock private ISharedAnimationProvider mMockProvider;
    @Mock private IBinder mMockBinder;
    private WindowState mWindow;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mManager = new SharedSurfaceAnimationManager(mWm);
        doReturn(mMockBinder).when(mMockProvider).asBinder();

        // Create a valid WindowState using WindowTestsBase helper.
        // This automatically associates it with a valid Session.
        mWindow = newWindowBuilder("TestWindow", TYPE_APPLICATION).build();
        spyOn(mWindow.mSession);
    }

    @Test
    public void testAddSharedAnimationProviderLinksToDeath() throws RemoteException {
        mManager.addSharedAnimationProvider(mMockProvider, mWindow, null, Collections.emptyList());

        // Verify linkToDeath was called on the provider's binder
        verify(mMockBinder).linkToDeath(any(IBinder.DeathRecipient.class), eq(0));
    }


    @Test
    public void testBinderDiedCleansUp() throws RemoteException {
        final ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);

        mManager.addSharedAnimationProvider(mMockProvider, mWindow, null, Collections.emptyList());

        // Capture the death recipient passed to linkToDeath
        verify(mMockBinder).linkToDeath(recipientCaptor.capture(), eq(0));

        // Simulate binder death
        recipientCaptor.getValue().binderDied(mMockBinder);

        // Verify that the manager cleans up by calling the session
        verify(mWindow.mSession).onSharedAnimationProviderBinderDiedLocked(mMockBinder);
    }
}
