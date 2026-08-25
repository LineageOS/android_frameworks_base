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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.window.SurfaceSyncGroup;

import org.junit.Rule;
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
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@EnableFlags(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
public class SharedAnimationProviderTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Executor mMainExecutor = new HandlerExecutor(mMainHandler);

    @Test
    public void testCreateSurfaceHandlerAndNotifies()
            throws RemoteException, InterruptedException {
        final ISharedAnimationReady mockReady = mock(ISharedAnimationReady.class);
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter.Builder()
                .setPackageName("com.test.app")
                .setUserId(10).build();
        final SurfaceControl fakeCanvas = new SurfaceControl.Builder()
                .setName("FakeLeash")
                .build();

        final SurfaceControl.Transaction[] fakeT = new SurfaceControl.Transaction[1];
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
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
    public void testCreateSurfaceHandler_withInfo_waitsSyncGroup()
            throws RemoteException, InterruptedException {
        runCreateSurfaceHandlerTest(false /* returnNullInfo */, true /* addChildSync */);
    }

    @Test
    public void testCreateSurfaceHandler_nullInfo_notifiesImmediately()
            throws RemoteException, InterruptedException {
        runCreateSurfaceHandlerTest(true /* returnNullInfo */, false /* addChildSync */);
    }

    @Test
    public void testCreateSurfaceHandler_nullInfo_waitsSyncGroup_notifiesImmediately()
            throws RemoteException, InterruptedException {
        runCreateSurfaceHandlerTest(true /* returnNullInfo */, true /* addChildSync */);
    }

    private void runCreateSurfaceHandlerTest(boolean returnNullInfo, boolean addChildSync)
            throws RemoteException, InterruptedException {
        final ISharedAnimationReady mockReady = mock(ISharedAnimationReady.class);
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter.Builder()
                .setPackageName("com.test.app")
                .setUserId(10).build();
        final SurfaceControl fakeCanvas = new SurfaceControl.Builder()
                .setName("FakeLeash")
                .build();

        final SurfaceSyncGroup[] childSsgRef = new SurfaceSyncGroup[1];
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
                if (addChildSync) {
                    childSsgRef[0] = new SurfaceSyncGroup("testChild");
                    syncGroup.add(childSsgRef[0], null /* runnable */);
                }
                return returnNullInfo ? null
                        : new SharedSurfaceHandlerInfo(new Rect(0, 0, 100, 100), () -> {},
                                mMainExecutor);
            }
        };

        final CountDownLatch latch = new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            latch.countDown();
            return null;
        }).when(mockReady).onHandlerReady(any());

        final SharedAnimationProvider.SharedAnimationProviderWrapper wrapper =
                new SharedAnimationProvider.SharedAnimationProviderWrapper(provider);
        wrapper.createSurfaceHandler(mockFilter, fakeCanvas, 100, 100, mockReady);
        waitHandlerIdle(mMainHandler);

        if (returnNullInfo) {
            // When onSharingSurface returns null, ready is notified right away without waiting
            // for the SurfaceSyncGroup.
            if (!latch.await(1000, TimeUnit.MILLISECONDS)) {
                fail("Did not receive onHandlerReady(null) callback right away when "
                        + "onSharingSurface returned null");
            }
            verify(mockReady, times(1)).onHandlerReady(null);
        } else {
            // Verify callback is not invoked yet because childSsg has not been marked ready.
            verify(mockReady, never()).onHandlerReady(any());
        }

        if (addChildSync) {
            assertNotNull(childSsgRef[0]);
            childSsgRef[0].markSyncReady();
            waitHandlerIdle(mMainHandler);
        }

        if (!returnNullInfo) {
            if (!latch.await(1000, TimeUnit.MILLISECONDS)) {
                fail("Did not receive onHandlerReady callback after marking child SurfaceSyncGroup "
                        + "ready");
            }
            verify(mockReady, times(1)).onHandlerReady(any(SharedSurfaceHandlerInfo.class));
        } else {
            // Verify no second invocation occurred when the child SurfaceSyncGroup completed.
            verify(mockReady, times(1)).onHandlerReady(null);
        }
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

        final SharedAnimationFilter original = new SharedAnimationFilter.Builder()
                .setComponent(activity)
                .setLaunchCookie(cookie)
                .setUserId(userId).build();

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

    @Test
    public void testSharedAnimationParamsMixedParceling() {
        final SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationSpring(SharedAnimationParams.ANIMATION_SCALE, 300f, 0.8f);
        params.addAnimationInterpolated(SharedAnimationParams.ANIMATION_X_TRANSLATION, 400,
                SharedAnimationParams.INTERPOLATOR_ACCELERATE);
        params.addAnimationPath(SharedAnimationParams.ANIMATION_Y_TRANSLATION, 500,
                "M 0,0 L 1,1");

        final Parcel parcel = Parcel.obtain();
        params.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final SharedAnimationParams fromParcel = SharedAnimationParams.CREATOR
                .createFromParcel(parcel);
        assertEquals(params, fromParcel);
        assertEquals(params.hashCode(), fromParcel.hashCode());
        parcel.recycle();
    }

    @Test
    public void testSharedAnimationParamsSpringEquality() {
        final SharedAnimationParams params1 = new SharedAnimationParams();
        params1.addAnimationSpring(SharedAnimationParams.ANIMATION_SCALE, 300f, 0.8f);

        final SharedAnimationParams params2 = new SharedAnimationParams();
        params2.addAnimationSpring(SharedAnimationParams.ANIMATION_SCALE, 300f, 0.8f);

        final SharedAnimationParams params3 = new SharedAnimationParams();
        params3.addAnimationSpring(SharedAnimationParams.ANIMATION_SCALE, 500f, 0.8f);

        assertEquals(params1, params2);
        assertEquals("Params with same values should be equal", params1, params2);
        assertNotEquals("Params with different spring values should not be equal", params1,
                params3);
        assertEquals(params1.hashCode(), params2.hashCode());
    }

    @Test
    public void testSharedAnimationParamsInterpolatorEquality() {
        final SharedAnimationParams params1 = new SharedAnimationParams();
        params1.addAnimationInterpolated(SharedAnimationParams.ANIMATION_X_TRANSLATION, 400,
                SharedAnimationParams.INTERPOLATOR_ACCELERATE);

        final SharedAnimationParams params2 = new SharedAnimationParams();
        params2.addAnimationInterpolated(SharedAnimationParams.ANIMATION_X_TRANSLATION, 400,
                SharedAnimationParams.INTERPOLATOR_ACCELERATE);

        final SharedAnimationParams params3 = new SharedAnimationParams();
        params3.addAnimationPath(SharedAnimationParams.ANIMATION_X_TRANSLATION, 400, "M 0,0 L 1,1");

        assertEquals(params1, params2);
        assertNotEquals("Params with different interpolator types should not be equal", params1,
                params3);
        assertEquals(params1.hashCode(), params2.hashCode());
    }

    @Test
    public void testSharedAnimationParamsValuePreservedAfterParceling() {
        final SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationSpring(SharedAnimationParams.ANIMATION_X_TRANSLATION, 300f, 0.8f);
        params.addAnimationSpring(SharedAnimationParams.ANIMATION_Y_TRANSLATION, 300f, 0.8f);

        final Parcel parcel = Parcel.obtain();
        params.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final SharedAnimationParams fromParcel = SharedAnimationParams.CREATOR
                .createFromParcel(parcel);

        final SparseArray<CommonAnimator> animators = fromParcel.createAnimators();
        final CommonAnimator xAnimator =
                animators.get(SharedAnimationParams.ANIMATION_X_TRANSLATION);
        final CommonAnimator yAnimator =
                animators.get(SharedAnimationParams.ANIMATION_Y_TRANSLATION);

        assertNotNull(xAnimator);
        assertSame("Descriptions must result in the same animator instance",
                xAnimator, yAnimator);
        parcel.recycle();
    }

    @Test
    public void testCreateAnimatorsSharesInstances() {
        final SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationInterpolated(SharedAnimationParams.ANIMATION_SCALE
                        | SharedAnimationParams.ANIMATION_CROSS_FADE,
                400, SharedAnimationParams.INTERPOLATOR_ACCELERATE);

        final SparseArray<CommonAnimator> animators = params.createAnimators();

        final CommonAnimator scaleAnimator =
                animators.get(SharedAnimationParams.ANIMATION_SCALE);
        final CommonAnimator fadeAnimator =
                animators.get(SharedAnimationParams.ANIMATION_CROSS_FADE);

        assertNotNull(scaleAnimator);
        assertSame("Animators must be shared for shared descriptions",
                scaleAnimator, fadeAnimator);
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

    @Test(expected = IllegalArgumentException.class)
    public void testAddAnimationExcessiveDuration() {
        SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationInterpolated(SharedAnimationParams.ANIMATION_SCALE, 10000,
                SharedAnimationParams.INTERPOLATOR_LINEAR);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testValidatePath() {
        final String badPath = "M 0,0 0.5 L 0.1,0.6 L 1,1";
        final SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationPath(SharedAnimationParams.ANIMATION_SCALE, 300, badPath);
    }

    @Test
    public void testProviderAddRemoveFilters() {
        SharedAnimationProvider provider = new SharedAnimationProvider(mMainExecutor) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter m,
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
                return null;
            }
        };

        final SharedAnimationFilter filter = new SharedAnimationFilter.Builder()
                .setPackageName("test.pkg").setUserId(0).build();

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
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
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
                    SurfaceControl c, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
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
        final SharedAnimationFilter mockFilter = new SharedAnimationFilter.Builder()
                .setPackageName("com.test.app")
                .setUserId(10).build();
        final SharedAnimationProvider provider = new SharedAnimationProvider(Runnable::run) {
            @Override
            public SharedSurfaceHandlerInfo onSharingSurface(SharedAnimationFilter filter,
                    SurfaceControl canvas, int w, int h, SurfaceControl.Transaction t,
                    SurfaceSyncGroup syncGroup) {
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
    public void testSharedAnimationFilterPackageNameParcelable() {
        final SharedAnimationFilter original = new SharedAnimationFilter.Builder()
                .setPackageName("com.test.app")
                .setUserId(10).build();
        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        final SharedAnimationFilter createdFromParcel = SharedAnimationFilter.CREATOR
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

    @Test
    public void testInterpolatorVelocityLinearIsConstant() throws InterruptedException {
        final long duration = 500;
        // Expected velocity = 1.0 / 0.5 = 2.0 units/sec, means it can complete twice a second.
        final float expectedVelocity = 2.0f;

        final SharedAnimationParams params = new SharedAnimationParams();
        params.addAnimationInterpolated(SharedAnimationParams.ANIMATION_SCALE,
                duration, SharedAnimationParams.INTERPOLATOR_LINEAR);

        final CommonAnimator animator =
                params.createAnimators().get(SharedAnimationParams.ANIMATION_SCALE);

        final CountDownLatch latch = new CountDownLatch(1);
        final float[] capturedVelocity = new float[] {-1f};

        animator.addUpdateListener((value, velocity) -> {
            capturedVelocity[0] = velocity;
            latch.countDown();
        });

        // ValueAnimator must be started on a thread with a Looper (Main Thread)
        mMainHandler.post(animator::start);

        try {
            assertTrue("Animation update timed out", latch.await(1, TimeUnit.SECONDS));
            // Allow a small epsilon for float precision
            assertEquals(expectedVelocity, capturedVelocity[0], 0.01f);
        } finally {
            mMainHandler.post(animator::cancel);
        }
    }

    @Test
    public void testSharedAnimationFilterBuilder() {
        final String packageName = "com.test";
        final ComponentName component = new ComponentName(packageName, "MainActivity");
        final IBinder cookie = new Binder();
        final int userId = 10;
        final int taskId = 5;

        final SharedAnimationFilter filter =
                new SharedAnimationFilter.Builder()
                .setComponent(component)
                .setPackageName(packageName)
                .setLaunchCookie(cookie)
                .setUserId(userId)
                .setTaskId(taskId)
                .build();

        assertNotNull(filter);
        assertEquals(component, filter.getComponentName());
        assertEquals(packageName, filter.getPackageName());
        assertEquals(cookie, filter.getLaunchCookie());
        assertEquals(userId, filter.getUserId());
        assertEquals(taskId, filter.getTaskId());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSharedAnimationFilterBuilderInvalid() {
        new SharedAnimationFilter.Builder().build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSharedAnimationFilterBuilderConflictComponent() {
        new SharedAnimationFilter.Builder()
                .setPackageName("com.package.a")
                .setComponent(new ComponentName("com.package.b", "Activity"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSharedAnimationFilterBuilderConflictPackage() {
        new SharedAnimationFilter.Builder()
                .setComponent(new ComponentName("com.package.a", "Activity"))
                .setPackageName("com.package.b");
    }

    private void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> {}, 0);
    }
}
