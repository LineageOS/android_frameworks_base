/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.companion.Flags;
import android.content.ClipData;
import android.content.Context;

import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.clipboard.ClipboardManagerInternal;
import com.android.server.companion.datatransfer.continuity.handoff.HandoffControllerCache;
import com.android.server.companion.datatransfer.continuity.handoff.settings.HandoffPreferenceStore;
import com.android.server.companion.datatransfer.continuity.handoff.settings.HandoffSettingsManager;
import com.android.server.companion.datatransfer.continuity.internal.TaskContinuityManagerServiceInternal;
import com.android.server.companion.datatransfer.continuity.internal.TaskContinuityManagerServiceInternalImpl;
import com.android.server.companion.datatransfer.continuity.universalclipboard.UniversalClipboardController;
import com.android.server.companion.datatransfer.continuity.universalclipboard.UniversalClipboardControllerCache;
import com.android.server.companion.datatransfer.continuity.universalclipboard.settings.UniversalClipboardSettingsManager;

/** Service to handle task continuity features */
@Hide
public final class TaskContinuityManagerService extends SystemService {

    private static final String TAG = TaskContinuityManagerService.class.getSimpleName();

    private final HandoffControllerCache mHandoffControllerCache;
    private final MultiUserResourceCache<UniversalClipboardController>
            mUniversalClipboardControllerCache;
    private UniversalClipboardSettingsManager mUniversalClipboardSettingsManager;
    private HandoffPreferenceStore mHandoffPreferenceStore;
    private HandoffSettingsManager mHandoffSettingsManager;
    private TaskContinuityManagerServiceImpl mTaskContinuityManagerServiceImpl;

    private ClipboardManagerInternal mClipboardManagerInternal;

    private final ClipboardManagerInternal.PrimaryClipListener mPrimaryClipListener =
            new ClipboardManagerInternal.PrimaryClipListener() {
                @Override
                public void onPrimaryClipChanged(ClipData clip, int userId) {
                    UniversalClipboardController controller =
                            mUniversalClipboardControllerCache.getOrCreateResource(userId);
                    controller.sendClip(clip);
                }

                @Override
                public void onPrimaryClipAccessed(
                        String packageName, int uid, int userId, int clipAccessFlags) {
                    UniversalClipboardController controller =
                            mUniversalClipboardControllerCache.getOrCreateResource(userId);
                    controller.onPrimaryClipAccessed(packageName, clipAccessFlags);
                }
            };

    public TaskContinuityManagerService(Context context) {
        super(context);

        mHandoffPreferenceStore = new HandoffPreferenceStore();
        mHandoffSettingsManager = new HandoffSettingsManager(mHandoffPreferenceStore);
        mHandoffControllerCache = new HandoffControllerCache(context);
        mUniversalClipboardControllerCache = new UniversalClipboardControllerCache(context);
        mUniversalClipboardSettingsManager = new UniversalClipboardSettingsManager(context);
    }

    @Override
    public void onBootPhase(@BootPhase int phase) {
        if (phase == PHASE_SYSTEM_SERVICES_READY) {
            if (android.companion.Flags.universalClipboard()) {
                mClipboardManagerInternal =
                        LocalServices.getService(ClipboardManagerInternal.class);
                if (mClipboardManagerInternal != null) {
                    mClipboardManagerInternal.addPrimaryClipListener(mPrimaryClipListener);
                }
            }
        }
    }

    @Override
    public void onUserUnlocked(@NonNull TargetUser user) {
        if (mTaskContinuityManagerServiceImpl != null) {
            mTaskContinuityManagerServiceImpl.updateHandoffEnablementForUser(
                    user.getUserIdentifier());
        }
        if (Flags.universalClipboard()) {
            int userId = user.getUserIdentifier();
            if (mUniversalClipboardSettingsManager.isUniversalClipboardAllowed(userId)) {
                mUniversalClipboardControllerCache.getOrCreateResource(userId).enable();
            } else {
                mUniversalClipboardControllerCache.getOrCreateResource(userId).disable();
            }
        }
    }

    @Override
    public void onUserStopped(@NonNull TargetUser user) {
        int userId = user.getUserIdentifier();
        mHandoffControllerCache.removeResource(userId);
        mUniversalClipboardControllerCache.removeResource(userId);
    }

    @Override
    public void onStart() {
        mTaskContinuityManagerServiceImpl =
                new TaskContinuityManagerServiceImpl(
                        getContext(), mHandoffControllerCache, mHandoffSettingsManager);
        publishBinderService(Context.TASK_CONTINUITY_SERVICE, mTaskContinuityManagerServiceImpl);
        publishLocalService(
                TaskContinuityManagerServiceInternal.class,
                new TaskContinuityManagerServiceInternalImpl(mHandoffControllerCache));
    }
}
