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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.Looper;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.IWindow;
import android.view.IWindowSession;
import android.view.SurfaceControl;
import android.window.SurfaceSyncGroup;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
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
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(org.junit.runners.JUnit4.class)
@EnableFlags(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
public class SharedAnimationControllerTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private SharedAnimationController mController;
    @Mock private IWindowSession mMockSession;
    @Mock private IWindow mMockWindow;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mController = new SharedAnimationController(Looper.getMainLooper());
    }

    @Test
    public void testAddProviderRequiresWindow() throws RemoteException {
        SharedAnimationProvider provider = createProvider("test");
        // Not attached
        mController.addSharedAnimationProvider(provider);
        waitHandlerIdle(mMainHandler);
        verify(mMockSession, never()).addSharedAnimationProvider(any(), any(), any(), any());
    }

    @Test
    public void testAddSharedAnimationProvider() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider = createProvider("test");

        mController.addSharedAnimationProvider(provider);
        waitHandlerIdle(mMainHandler);

        // Verify IPC call was made
        verify(mMockSession).addSharedAnimationProvider(
                eq(mMockWindow), any(ISharedAnimationProvider.class), any(), any());
    }

    @Test
    public void testAddSharedAnimationProviderDuplicate() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider = createProvider("test");

        mController.addSharedAnimationProvider(provider);
        mController.addSharedAnimationProvider(provider); // Duplicate
        waitHandlerIdle(mMainHandler);

        // Verify session called only once
        verify(mMockSession, times(1)).addSharedAnimationProvider(
                eq(mMockWindow), any(), any(), any());
    }

    @Test
    public void testValidateFiltersFailsOnDuplicateFilterAcrossProviders() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider1 = createProvider("test.pkg");
        mController.addSharedAnimationProvider(provider1);
        final SharedAnimationProvider provider2 = createProvider("test.pkg");
        mController.addSharedAnimationProvider(provider2);
        waitHandlerIdle(mMainHandler);
        // Only the first provider should have been added
        verify(mMockSession, times(1))
                .addSharedAnimationProvider(any(), any(), any(), any());
    }

    @Test
    public void testAddSharedAnimationProviderIPCExceptionRollsBack() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider = createProvider("test");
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

    @Test
    public void testUpdateFilterSuccess() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider = createProvider("test.pkg");
        mController.addSharedAnimationProvider(provider);
        waitHandlerIdle(mMainHandler);

        final SharedAnimationFilter newFilter = new SharedAnimationFilter
                .Builder()
                .setPackageName("new.pkg").setUserId(0).build();
        provider.addSharedAnimationFilter(newFilter);
        waitHandlerIdle(mMainHandler);
        verify(mMockSession, times(1)).updateSharedAnimationFilters(any(), any());
    }

    @Test
    public void testUpdateParamsSuccess() throws RemoteException {
        mController.attachOnWindow(mMockSession, mMockWindow);
        final SharedAnimationProvider provider = createProvider("test");
        mController.addSharedAnimationProvider(provider);

        final SharedAnimationParams params = new SharedAnimationParams();
        provider.updateSharedAnimationParams(params);

        mController.updateSharedAnimationParams(provider);
        waitHandlerIdle(mMainHandler);
        verify(mMockSession, times(1))
                .updateSharedAnimationParams(any(), eq(params));
    }

    private SharedAnimationProvider createProvider(String pkg) {
        final Executor mainExecutor = new HandlerExecutor(mMainHandler);
        final SharedAnimationProvider provider = new SharedAnimationProvider(mainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup ssg) {
                return new SharedSurfaceHandlerInfo(new Rect(0, 0, 100, 100), () -> {},
                        mainExecutor);
            }
        };


        final SharedAnimationFilter filter = new SharedAnimationFilter.Builder()
                .setPackageName(pkg)
                .setUserId(0)
                .build();
        provider.addSharedAnimationFilter(filter);
        return provider;
    }

    private void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> {}, 0);
    }
}
