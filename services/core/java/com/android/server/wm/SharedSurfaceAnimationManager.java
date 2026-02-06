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

import android.app.ActivityTaskManager;
import android.content.ComponentName;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.ArrayMap;
import android.util.Slog;
import android.window.WindowContainerToken;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import com.android.internal.protolog.ProtoLog;
import com.android.internal.protolog.WmProtoLogGroups;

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
        ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE,
                "Adding shared animation provider for window= %s", window);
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

    SharedSurfaceProviderInfo getMatchFilterProviderIfExist(Task task,
            ArrayList<Transition.ChangeInfo> sortedTargets) {
        final ActivityRecord topActivity = task.getTopMostActivity();
        if (topActivity == null) {
            return null;
        }
        int highestScore = 0;
        final ArrayList<AnimationProviderCandidate> candidates = new ArrayList<>();

        final ComponentName name = topActivity.mActivityComponent;
        final IBinder launchCookie = topActivity.mLaunchCookie;
        final int userId = topActivity.mUserId;
        final int taskId = topActivity.getTask().mTaskId;
        ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE,
                "Checking SharedSurface matching for: %s, user= %d", name, userId);
        for (int i = mRecorderMap.size() - 1; i >= 0; --i) {
            final SharedAnimationProviderRecorder recorder = mRecorderMap.valueAt(i);
            ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE,
                    " Provider from window: %s", recorder.mWindow.getName());
            if (recorder.mWindow.mSession.isClientDead()) {
                continue;
            }
            if (!isInTransition(sortedTargets, recorder.mWindow)) {
                continue;
            }
            for (int j = recorder.mFilters.size() - 1; j >= 0; --j) {
                final SharedAnimationFilter filter = recorder.mFilters.get(j);
                final int score = confidenceToHandle(filter, name,
                        launchCookie, taskId, userId);
                ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE,
                        "    Filter %s -> score= %d ", filter, score);
                if (score > highestScore) {
                    highestScore = score;
                    candidates.clear();
                    candidates.add(new AnimationProviderCandidate(recorder, filter, score));
                } else if (score > 0 && score == highestScore) {
                    candidates.add(new AnimationProviderCandidate(recorder, filter, score));
                }
            }
        }
        AnimationProviderCandidate preferCandidate = null;
        int highestOrder = -1;
        // Find highest window if multiple candidate exist.
        for (int i = candidates.size() - 1; i >= 0; --i) {
            final int order = candidates.get(i).mMatcher.mWindow.getPrefixOrderIndex();
            if (order > highestOrder) {
                preferCandidate = candidates.get(i);
                highestOrder = order;
            }
        }
        if (preferCandidate == null) {
            ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE, "  No matching provider found.");
            return null;
        }
        final AnimationProviderCandidate candidate = preferCandidate;
        final SharedAnimationProviderRecorder bestMatcher = candidate.mMatcher;
        final WindowState pivotWindow = bestMatcher.mWindow;

        WindowContainerToken pivotToken = null;
        for (int i = sortedTargets.size() - 1; i >= 0; --i) {
            final Transition.ChangeInfo changeInfo = sortedTargets.get(i);
            if (changeInfo.mContainer.asTask() != null
                    && pivotWindow.isDescendantOf(changeInfo.mContainer)) {
                pivotToken = changeInfo.mContainer.getOrCreateRemoteToken()
                        .toWindowContainerToken();
                break;
            }
        }
        if (pivotToken == null) {
            ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE, "  Cannot find pivot target.");
            return null;
        }

        ProtoLog.v(WmProtoLogGroups.WM_DEBUG_SHARED_SURFACE,
                "  Match found! Returning provider info.");
        final Rect targetBounds = topActivity.getBounds();
        final Rect pivotBounds = pivotWindow.getBounds();
        final Point offset = new Point(targetBounds.left - pivotBounds.left,
                targetBounds.top - pivotBounds.top);

        final SharedSurfaceProviderInfo providerInfo = new SharedSurfaceProviderInfo();
        providerInfo.mISharedAnimationProvider = bestMatcher.mISharedAnimationProvider;
        providerInfo.mSharedAnimationParams = bestMatcher.mSharedAnimationParams;
        providerInfo.mFilter = candidate.mFilter;
        providerInfo.mPivotToken = pivotToken;
        providerInfo.mOffsetToTarget = offset;
        return providerInfo;
    }

    boolean isInTransition(ArrayList<Transition.ChangeInfo> sortedTargets,
            WindowState pivotWindow) {
        for (int i = sortedTargets.size() - 1; i >= 0; --i) {
            final WindowContainer participant = sortedTargets.get(i).mContainer;
            if (pivotWindow.isDescendantOf(participant)) {
                return true;
            }
        }
        return false;
    }

    record AnimationProviderCandidate(SharedAnimationProviderRecorder mMatcher,
                                      SharedAnimationFilter mFilter, int mScore) { }
    /**
     * This score determines the priority. A higher score ensures the provider wins.
     * Higher scores can be given to local/non-remote providers to prioritize their specific
     * animations.
     */
    static int confidenceToHandle(SharedAnimationFilter filter, ComponentName name,
            IBinder launchCookie, int taskId, int userId) {
        if (filter.getUserId() != userId) {
            return 0;
        }
        if (filter.getTaskId() != ActivityTaskManager.INVALID_TASK_ID
                && filter.getTaskId() != taskId) {
            return 0;
        }
        int score = 0;
        if (filter.getLaunchCookie() != null && filter.getLaunchCookie().equals(launchCookie)) {
            score += 20;
        }
        if (filter.getComponentName() != null && filter.getComponentName().equals(name)) {
            score += 10;
        }  else if (filter.getPackageName() != null && name != null
                && filter.getPackageName().equals(name.getPackageName())) {
            score += 5; // Package match is a weaker match than exact component
        }
        return score;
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
