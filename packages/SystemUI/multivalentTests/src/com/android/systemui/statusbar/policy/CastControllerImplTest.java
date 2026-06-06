package com.android.systemui.statusbar.policy;


import static com.android.systemui.log.LogBufferHelperKt.logcatLogBuffer;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaRouter;
import android.media.projection.MediaProjectionInfo;
import android.media.projection.MediaProjectionManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.testing.TestableLooper;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.systemui.SysuiTestCase;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.statusbar.policy.CastController.Callback;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ConcurrentModificationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@SmallTest
@RunWith(AndroidJUnit4.class)
@TestableLooper.RunWithLooper
public class CastControllerImplTest extends SysuiTestCase {

    @Mock
    MediaRouter mMediaRouter;
    @Mock
    MediaProjectionManager mMediaProjectionManager;
    @Mock
    MediaProjectionInfo mProjection;

    private CastControllerImpl mController;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mContext.addMockSystemService(MediaRouter.class, mMediaRouter);
        mContext.addMockSystemService(MediaProjectionManager.class, mMediaProjectionManager);
        when(mMediaProjectionManager.getActiveProjectionInfo()).thenReturn(mProjection);
        when(mProjection.getPackageName()).thenReturn("fake.package");

        mController = new CastControllerImpl(
                mContext,
                mock(PackageManager.class),
                mock(DumpManager.class),
                new CastControllerLogger(logcatLogBuffer("CastControllerImplTest")));
    }

    @Test
    public void testAddCallback() {
        Callback mockCallback = mock(Callback.class);

        mController.addCallback(mockCallback);
        verify(mockCallback, times(1)).onCastDevicesChanged();
    }

    @Test
    public void testRemoveCallback() {
        Callback mockCallback = mock(Callback.class);

        mController.addCallback(mockCallback);
        verify(mockCallback, times(1)).onCastDevicesChanged();

        mController.removeCallback(mockCallback);
        verify(mockCallback, times(1)).onCastDevicesChanged();
    }

    @Test
    public void testRemoveCallbackFromEmptyList() {
        Callback mockCallback = mock(Callback.class);

        mController.removeCallback(mockCallback);
        verify(mockCallback, never()).onCastDevicesChanged();
    }

    @Test
    public void testAddCallbackRemoveCallback_concurrently() throws InterruptedException {
        int callbackCount = 20;
        int numThreads = 2 * callbackCount;
        CountDownLatch startThreadsLatch = new CountDownLatch(1);
        CountDownLatch threadsDone = new CountDownLatch(numThreads);
        Callback[] callbackList = new Callback[callbackCount];
        mController.setDiscovering(true);
        AtomicBoolean error = new AtomicBoolean(false);
        for (int cbIndex = 0; cbIndex < callbackCount; cbIndex++) {
            callbackList[cbIndex] = mock(Callback.class);
        }
        for (int i = 0; i < numThreads; i++) {
            final Callback mCallback = callbackList[i / 2];
            final boolean shouldAdd = (i % 2 == 0);
            new Thread() {
                public void run() {
                    try {
                        startThreadsLatch.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                    try {
                        if (shouldAdd) {
                            mController.addCallback(mCallback);
                        } else {
                            mController.removeCallback(mCallback);
                        }
                        mController.fireOnCastDevicesChanged();
                    } catch (ConcurrentModificationException exc) {
                        error.compareAndSet(false, true);
                    } finally {
                        threadsDone.countDown();
                    }
                }
            }.start();
        }
        startThreadsLatch.countDown();
        threadsDone.await(10, TimeUnit.SECONDS);
        if (error.get()) {
            fail("Concurrent modification exception");
        }
    }

    /** Regression test for b/317700495 */
    @Test
    public void removeCallbackWhileIterating_doesntCrash() {
        final AtomicBoolean remove = new AtomicBoolean(false);
        Callback callback = new Callback() {
            @Override
            public void onCastDevicesChanged() {
                if (remove.get()) {
                    mController.removeCallback(this);
                }
            }
        };
        mController.addCallback(callback);
        // Add another callback so the iteration continues
        mController.addCallback(() -> {});
        remove.set(true);
        mController.fireOnCastDevicesChanged();
    }

    @Test
    public void hasConnectedCastDevice_connected() {
        MediaRouter.RouteInfo mockRoute = mock(MediaRouter.RouteInfo.class);
        MediaRouter.Callback capturedCallback = setupMockRouteAndCaptureCallback(
                mockRoute, MediaRouter.RouteInfo.STATUS_CONNECTED);

        CastDevice castDevice = new CastDevice(
                "id",
                /* name= */ "fakeRouteName",
                /* description= */ null,
                /* state= */ CastDevice.CastState.Connected,
                /* origin= */ CastDevice.CastOrigin.MediaRouter,
                /* tag= */ mockRoute);
        mController.startCasting(castDevice);

        capturedCallback.onRouteSelected(
                mMediaRouter, MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY, mockRoute);

        assertTrue(mController.hasConnectedCastDevice());
    }

    @Test
    public void hasConnectedCastDevice_connecting_returnsFalse() {
        MediaRouter.RouteInfo mockRoute = mock(MediaRouter.RouteInfo.class);
        MediaRouter.Callback capturedCallback = setupMockRouteAndCaptureCallback(
                mockRoute, MediaRouter.RouteInfo.STATUS_CONNECTING);

        CastDevice castDevice = new CastDevice(
                "id",
                /* name= */ "fakeRouteName",
                /* description= */ null,
                /* state= */ CastDevice.CastState.Connecting,
                /* origin= */ CastDevice.CastOrigin.MediaRouter,
                /* tag= */ mockRoute);
        mController.startCasting(castDevice);

        capturedCallback.onRouteSelected(
                mMediaRouter, MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY, mockRoute);

        assertFalse(mController.hasConnectedCastDevice());
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_QS_CAST_TILE_FILTER_MEDIA_PROJECTION)
    public void hasConnectedCastDevice_projectionActiveAndFlagEnabled_returnsFalse() {
        assertFalse(mController.hasConnectedCastDevice());
    }

    @Test
    @DisableFlags(com.android.systemui.Flags.FLAG_QS_CAST_TILE_FILTER_MEDIA_PROJECTION)
    public void hasConnectedCastDevice_projectionActiveAndFlagDisabled_returnsTrue() {
        assertTrue(mController.hasConnectedCastDevice());
    }

    private MediaRouter.Callback setupMockRouteAndCaptureCallback(
            MediaRouter.RouteInfo mockRoute, int statusCode) {
        when(mMediaProjectionManager.getActiveProjectionInfo()).thenReturn(null);
        mController = new CastControllerImpl(
                mContext,
                mock(PackageManager.class),
                mock(DumpManager.class),
                new CastControllerLogger(logcatLogBuffer("CastControllerImplTest")));

        when(mockRoute.getTag()).thenReturn("fakeRouteTag");
        when(mockRoute.getName(any(Context.class))).thenReturn("fakeRouteName");
        when(mockRoute.getStatusCode()).thenReturn(statusCode);
        when(mockRoute.matchesTypes(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY)).thenReturn(true);
        when(mockRoute.isEnabled()).thenReturn(true);
        when(mockRoute.isDefault()).thenReturn(false);

        when(mMediaRouter.getSelectedRoute(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY))
                .thenReturn(mockRoute);

        ArgumentCaptor<MediaRouter.Callback> callbackCaptor =
                ArgumentCaptor.forClass(MediaRouter.Callback.class);

        mController.addCallback(mock(Callback.class));

        verify(mMediaRouter).addCallback(
                eq(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY),
                callbackCaptor.capture(),
                anyInt());

        return callbackCaptor.getValue();
    }
}
