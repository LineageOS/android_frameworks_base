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

package com.android.wm.shell.sharedsurface;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.SurfaceControl;
import android.window.TransitionInfo;
import android.window.WindowContainerToken;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.ISharedAnimationReady;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceHandlerInfo;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.testing.wm.util.TransitionInfoBuilder;

/**
 * Utility class for shared surface unit tests.
 */
class SharedSurfaceTestUtil {

    static TransitionInfo createTransitionInfo(SharedSurfaceProviderInfo providerInfo) {
        final TransitionInfoBuilder builder = new TransitionInfoBuilder(
                android.view.WindowManager.TRANSIT_OPEN, 0);
        final TransitionInfo.Change change = new TransitionInfo.Change(
                mock(WindowContainerToken.class), mock(SurfaceControl.class));
        change.setMode(android.view.WindowManager.TRANSIT_OPEN);
        change.setStartAbsBounds(new Rect(0, 0, 100, 100));

        final SurfaceControl leash = mock(SurfaceControl.class);
        doReturn(true).when(leash).isValid();
        change.setLeash(leash);

        final TransitionInfo.AnimationOptions options =
                TransitionInfo.AnimationOptions.makeCommonAnimOptions("test");
        options.setSharedAnimationProvider(providerInfo);
        change.setAnimationOptions(options);

        final SurfaceControl pivotLeash = mock(SurfaceControl.class);
        doReturn(true).when(pivotLeash).isValid();
        final TransitionInfo.Change pivotChange = new TransitionInfo.Change(
                providerInfo.mPivotToken, pivotLeash);

        builder.addChange(change);
        builder.addChange(pivotChange);
        return builder.build();
    }

    static SharedSurfaceProviderInfo createProviderInfo(ISharedAnimationProvider provider) {
        final SharedSurfaceProviderInfo providerInfo = new SharedSurfaceProviderInfo();
        providerInfo.mISharedAnimationProvider = provider;
        providerInfo.mFilter = new SharedAnimationFilter.Builder().setPackageName("test").build();
        providerInfo.mSharedAnimationParams = new SharedAnimationParams();
        providerInfo.mPivotToken = mock(WindowContainerToken.class);
        if (org.mockito.Mockito.mockingDetails(provider).isMock()) {
            when(provider.asBinder()).thenReturn(mock(IBinder.class));
        }
        return providerInfo;
    }

    static class TestSharedAnimationProvider extends ISharedAnimationProvider.Stub {

        private final IBinder mBinder = new Binder();
        private boolean mSimulateTimeout = false;
        private SharedSurfaceHandlerInfo mHandlerInfo;
        private ISharedAnimationReady mReadyCallback;

        TestSharedAnimationProvider() {
            mHandlerInfo = mock(SharedSurfaceHandlerInfo.class);
            when(mHandlerInfo.getSharedSurfaceBounds()).thenReturn(new Rect(0, 0, 100, 100));
        }

        void setSimulateTimeout(boolean simulateTimeout) {
            mSimulateTimeout = simulateTimeout;
        }

        void setHandlerInfo(@Nullable SharedSurfaceHandlerInfo handlerInfo) {
            mHandlerInfo = handlerInfo;
        }

        ISharedAnimationReady getReadyCallback() {
            return mReadyCallback;
        }

        @Override
        public IBinder asBinder() {
            return mBinder;
        }

        @Override
        public void createSurfaceHandler(@NonNull SharedAnimationFilter filter,
                @NonNull SurfaceControl canvas, int width, int height,
                @NonNull ISharedAnimationReady ready) throws RemoteException {
            mReadyCallback = ready;
            if (!mSimulateTimeout) {
                ready.onHandlerReady(mHandlerInfo);
            }
        }
    }
}
