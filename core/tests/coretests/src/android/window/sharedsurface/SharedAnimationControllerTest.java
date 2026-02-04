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
package android.window.sharedsurface;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.Looper;
import android.os.RemoteException;
import android.view.IWindow;
import android.view.IWindowSession;
import android.view.SurfaceControl;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.Executor;

/**
 * Tests for {@link SharedAnimationController} class.
 *
 * <p>Build/Install/Run:
 * atest FrameworksCoreTests:android.window.sharedsurface.SharedAnimationControllerTest
 */
@SmallTest
@RunWith(org.junit.runners.JUnit4.class)
public class SharedAnimationControllerTest {
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private SharedAnimationController mController;
    @Mock private IWindowSession mMockSession;
    @Mock private IWindow mMockWindow;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mController = new SharedAnimationController(Looper.getMainLooper());
        mController.attachOnWindow(mMockSession, mMockWindow);
    }

    @Test
    public void testAddSharedAnimationProvider() throws RemoteException {
        final SharedAnimationProvider provider = createProvider();

        mController.addSharedAnimationProvider(provider);
        waitHandlerIdle(mMainHandler);

        // Verify IPC call was made
        verify(mMockSession).addSharedAnimationProvider(
                eq(mMockWindow), any(), any(), any());
    }

    @Test
    public void testAddSharedAnimationProviderDuplicate() throws RemoteException {
        final SharedAnimationProvider provider = createProvider();

        mController.addSharedAnimationProvider(provider);
        mController.addSharedAnimationProvider(provider); // Duplicate
        waitHandlerIdle(mMainHandler);

        // Verify session called only once
        verify(mMockSession, times(1)).addSharedAnimationProvider(
                eq(mMockWindow), any(), any(), any());
    }

    @Test
    public void testAddSharedAnimationProviderIPCExceptionRollsBack() throws RemoteException {
        final SharedAnimationProvider provider = createProvider();
        doThrow(new RemoteException("Binder failed"))
                .when(mMockSession)
                .addSharedAnimationProvider(any(), any(), any(), any());

        try {
            mController.addSharedAnimationProvider(provider);
            waitHandlerIdle(mMainHandler);
        } catch (RuntimeException e) {
            // Expected
        }

        // If rolled back successfully, adding it again should trigger another IPC call
        // rather than being ignored as a duplicate.
        mController.addSharedAnimationProvider(provider);
        waitHandlerIdle(mMainHandler);

        verify(mMockSession, times(2)).addSharedAnimationProvider(
                eq(mMockWindow), any(), any(), any());
    }

    private SharedAnimationProvider createProvider() {
        final Executor mainExecutor = new HandlerExecutor(mMainHandler);
        final SharedAnimationProvider provider = new SharedAnimationProvider(mainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t) {
                return new SharedSurfaceHandlerInfo(new Rect(0, 0, 100, 100), () -> {},
                        mainExecutor);
            }
        };

        final SharedAnimationFilter filter = new SharedAnimationFilter.Builder()
                .setPackageName("test")
                .setUserId(0)
                .build();
        provider.addSharedAnimationFilter(filter);
        return provider;
    }

    private void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> {}, 0);
    }
}
