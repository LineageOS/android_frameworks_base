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

import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Slog;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;

import java.util.ArrayList;
import java.util.List;

public class SharedSurfaceAnimationManager implements IBinder.DeathRecipient {

    private static final String TAG = "SharedSurfaceAnimation";

    final WindowManagerService mService;
    private final ArrayMap<IBinder, SharedAnimationProviderRecorder> mRecorderMap =
            new ArrayMap<>();

    SharedSurfaceAnimationManager(final WindowManagerService wms) {
        mService = wms;
    }

    @Override
    public void binderDied() {  }

    @Override
    public void binderDied(IBinder who) {
        synchronized (mService.mGlobalLock) {
            final SharedAnimationProviderRecorder record = mRecorderMap.get(who);
            if (record != null && record.mWindow != null && record.mWindow.mSession != null) {
                record.mWindow.mSession.onSharedAnimationProviderBinderDiedLocked(who);
            }
            removeAnimationProviderInternal(who);
        }
    }

    void addSharedAnimationProvider(ISharedAnimationProvider provider, WindowState window,
            SharedAnimationParams animationParams,
            List<SharedAnimationFilter> filters) {
        final IBinder token = provider.asBinder();
        try {
            token.linkToDeath(this, 0 /* flag */);
        } catch (RemoteException re) {
            Slog.e(TAG, "Failed to link to death " + re);
            return;
        }
        mRecorderMap.put(token, new SharedAnimationProviderRecorder(provider, window,
                animationParams, filters));
    }

    private void removeAnimationProviderInternal(IBinder providerToken) {
        final SharedAnimationProviderRecorder record = mRecorderMap.remove(providerToken);
        if (record == null) {
            return;
        }

        try {
            record.mISharedAnimationProvider.asBinder().unlinkToDeath(
                    this, 0);
        } catch (RuntimeException re) {
            // Already unlinked or process is gone
        }
    }

    void removeAnimationProvider(ISharedAnimationProvider provider) {
        if (provider != null) {
            removeAnimationProviderInternal(provider.asBinder());
        }
    }

    void updateAnimationFilters(ISharedAnimationProvider provider,
            List<SharedAnimationFilter> filters) {
        final SharedAnimationProviderRecorder recorder = mRecorderMap.get(provider.asBinder());
        if (recorder == null) {
            return;
        }
        recorder.mFilters.clear();
        recorder.mFilters.addAll(filters);
    }

    void updateAnimationParams(ISharedAnimationProvider provider,
            SharedAnimationParams params) {
        final SharedAnimationProviderRecorder recorder = mRecorderMap.get(provider.asBinder());
        if (recorder == null) {
            return;
        }
        recorder.mSharedAnimationParams = params;
    }

    private static class SharedAnimationProviderRecorder {
        final ISharedAnimationProvider mISharedAnimationProvider;
        final WindowState mWindow;
        SharedAnimationParams mSharedAnimationParams;
        final List<SharedAnimationFilter> mFilters;

        SharedAnimationProviderRecorder(ISharedAnimationProvider iSharedAnimationProvider,
                WindowState window,
                SharedAnimationParams sharedAnimationParams,
                List<SharedAnimationFilter> filters) {
            mISharedAnimationProvider = iSharedAnimationProvider;
            mWindow = window;
            mSharedAnimationParams = sharedAnimationParams;
            mFilters = new ArrayList<>(filters);
        }
    }
}
