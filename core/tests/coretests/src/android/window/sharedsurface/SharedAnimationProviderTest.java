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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.SurfaceControl;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tests for {@link sharedsurface.SharedAnimationProvider}
 *
 * <p>Build/Install/Run:
 * atest FrameworksCoreTests:android.window.sharedsurface.SharedAnimationProviderTest
 */
@Presubmit
@EnableFlags(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
public class SharedAnimationProviderTest {

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Executor mMainExecutor = new HandlerExecutor(mMainHandler);

    @Test
    public void testCreateSurfaceHandlerAndNotifies()
            throws RemoteException, InterruptedException {
        final ISharedAnimationReady mockReady = mock(ISharedAnimationReady.class);
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter("com.test.app",
                null, 10);
        final SurfaceControl fakeCanvas = new SurfaceControl.Builder()
                .setName("FakeLeash")
                .build();

        final SurfaceControl.Transaction[] fakeT = new SurfaceControl.Transaction[1];
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t) {
                fakeT[0] = t;
                return new SharedSurfaceHandlerInfo(new Rect(0, 0, 100, 100), () -> {},
                        mMainExecutor);
            }
        };

        final SharedAnimationProvider.SharedAnimationProviderWrapper wrapper =
                new SharedAnimationProvider.SharedAnimationProviderWrapper(provider);

        wrapper.createSurfaceHandler(mockFilter, fakeCanvas, 100, 100, mockReady);

        final CountDownLatch latch = new CountDownLatch(1);
        verify(mockReady, never()).onHandlerReady(any());
        waitHandlerIdle(mMainHandler);
        assertNotNull(fakeT[0]);
        fakeT[0].addTransactionCompletedListener(Runnable::run, state -> {
            latch.countDown();
        });
        fakeT[0].apply();
        if (!latch.await(500, TimeUnit.MILLISECONDS)) {
            fail("Not receive transaction complete");
        }
        verify(mockReady, times(1)).onHandlerReady(any(SharedSurfaceHandlerInfo.class));
    }

    @Test
    public void testHandlerInfoTriggersCleanup() {
        AtomicBoolean cleanupCalled = new AtomicBoolean(false);
        Runnable cleanupTask = () -> cleanupCalled.set(true);
        Rect bounds = new Rect(0, 0, 50, 50);

        SharedSurfaceHandlerInfo info = new SharedSurfaceHandlerInfo(bounds, cleanupTask,
                mMainExecutor);

        // Simulate system server calling remove
        info.onRemoveSharingSurface();
        waitHandlerIdle(mMainHandler);
        assertTrue("Cleanup Runnable was not executed", cleanupCalled.get());
    }

    @Test
    public void testSharedAnimationFilterParcelable() {
        ComponentName activity = new ComponentName("com.test", "MainActivity");
        IBinder cookie = new Binder();
        int userId = 10;

        SharedAnimationFilter original = new SharedAnimationFilter(activity, cookie, userId);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0); // Reset for reading

        SharedAnimationFilter createdFromParcel = SharedAnimationFilter.CREATOR
                .createFromParcel(parcel);

        assertEquals(original.getComponentName(), createdFromParcel.getComponentName());
        assertEquals(original.getLaunchCookie(), createdFromParcel.getLaunchCookie());
        assertEquals(original.getUserId(), createdFromParcel.getUserId());
        assertEquals(original, createdFromParcel);
        parcel.recycle();
    }

    @Test
    public void testSharedAnimationParamsParceling() {
        SharedAnimationParams params = new SharedAnimationParams();
        // Assuming you add a public API to add params in the next patch,
        // or test the internal AnimationDescription.

        Parcel parcel = Parcel.obtain();
        params.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        SharedAnimationParams fromParcel = SharedAnimationParams.CREATOR.createFromParcel(parcel);
        assertEquals(params, fromParcel);
        assertEquals(params.hashCode(), fromParcel.hashCode());
        parcel.recycle();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSharedSurfaceHandlerInfoThrowsOnEmptyBounds() {
        Rect emptyRect = new Rect(); // 0,0,0,0 is invalid/empty
        new SharedSurfaceHandlerInfo(emptyRect, () -> {}, mMainExecutor);
    }

    @Test(expected = NullPointerException.class)
    public void testSharedSurfaceHandlerInfoNoCallback() {
        new SharedSurfaceHandlerInfo(new Rect(0, 0, 10, 10), null, mMainExecutor);
    }

    @Test(expected = NullPointerException.class)
    public void testSharedSurfaceHandlerInfoNoExecutor() {
        new SharedSurfaceHandlerInfo(new Rect(0, 0, 10, 10), () -> {}, null);
    }

    @Test
    public void testProviderAddRemoveFilters() {
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter m,
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t) {
                return null;
            }
        };

        SharedAnimationFilter filter = new SharedAnimationFilter("test.pkg", null, 0);

        provider.addSharedAnimationFilter(filter);
        assertEquals(provider.getSharedAnimationFilters().size(), 1);

        // Test deduplication
        provider.addSharedAnimationFilter(filter);
        assertEquals(provider.getSharedAnimationFilters().size(), 1);

        provider.removeSharedAnimationFilter(filter);
        assertTrue(provider.getSharedAnimationFilters().isEmpty());
    }

    @Test
    public void testGetAnimationParameters() {
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter m,
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t) {
                return null;
            }
        };
        SharedAnimationParams params = new SharedAnimationParams();
        provider.updateSharedAnimationParams(params);
        assertEquals(params, provider.getAnimationParameters());
    }

    @Test
    public void testRemoveSharedAnimationParams() {
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter m,
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t) {
                return null;
            }
        };
        SharedAnimationParams params = new SharedAnimationParams();
        provider.updateSharedAnimationParams(params);
        provider.removeSharedAnimationParams();
        assertNull(provider.getAnimationParameters());
    }

    @Test
    public void testCreateSurfaceHandlerReturnsNullRemoteException() throws RemoteException {
        final ISharedAnimationReady mockReady = mock(ISharedAnimationReady.class);
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter(
                "com.test.app", null, 10);
        SharedAnimationProvider provider = new SharedAnimationProvider(Runnable::run) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t) {
                return null;
            }
        };
        final SharedAnimationProvider.SharedAnimationProviderWrapper wrapper =
                new SharedAnimationProvider.SharedAnimationProviderWrapper(provider);
        final SurfaceControl fakeCanvas = new SurfaceControl.Builder()
                .setName("FakeLeash")
                .build();

        org.mockito.Mockito.doThrow(new RemoteException())
                .when(mockReady).onHandlerReady(null);

        wrapper.createSurfaceHandler(mockFilter, fakeCanvas, 100, 100, mockReady);
    }

    @Test
    public void testCreateSurfaceHandlerReturnsNull() throws RemoteException {
        final ISharedAnimationReady mockReady = mock(ISharedAnimationReady.class);
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter(
                "com.test.app", null, 10);
        SharedAnimationProvider provider = new SharedAnimationProvider(Runnable::run) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t) {
                return null;
            }
        };
        final SharedAnimationProvider.SharedAnimationProviderWrapper wrapper =
                new SharedAnimationProvider.SharedAnimationProviderWrapper(provider);

        final SurfaceControl fakeCanvas = new SurfaceControl.Builder()
                .setName("FakeLeash")
                .build();

        wrapper.createSurfaceHandler(mockFilter, fakeCanvas, 100, 100, mockReady);

        verify(mockReady, times(1)).onHandlerReady(null);
    }

    @Test
    public void testSharedAnimationFilterPackageNameParcelable() {
        SharedAnimationFilter original = new SharedAnimationFilter("com.test", null, 10);
        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        SharedAnimationFilter createdFromParcel = SharedAnimationFilter.CREATOR
                .createFromParcel(parcel);
        assertEquals(original.getPackageName(), createdFromParcel.getPackageName());
        assertEquals(original, createdFromParcel);
        parcel.recycle();
    }

    @Test
    public void testSharedSurfaceHandlerInfoParcelable() {
        Rect bounds = new Rect(0, 0, 50, 50);
        SharedSurfaceHandlerInfo original = new SharedSurfaceHandlerInfo(bounds, () -> {},
                mMainExecutor);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        SharedSurfaceHandlerInfo createdFromParcel = SharedSurfaceHandlerInfo.CREATOR
                .createFromParcel(parcel);
        assertEquals(original.getSharedSurfaceBounds(), createdFromParcel.getSharedSurfaceBounds());
        parcel.recycle();
    }

    @Test
    public void testSharedSurfaceHandlerInfoGetBounds() {
        Rect bounds = new Rect(0, 0, 50, 50);
        SharedSurfaceHandlerInfo info = new SharedSurfaceHandlerInfo(bounds, () -> {},
                mMainExecutor);
        assertEquals(bounds, info.getSharedSurfaceBounds());
    }

    private void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> {}, 0);
    }
}
