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

package com.android.server.companion.datatransfer.continuity.handoff;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.HandoffActivityData;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffActivityDataMessage;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.Objects;

public class HandoffActivityStarter {

    private static final String TAG = HandoffActivityStarter.class.getSimpleName();

    private final int mUserId;
    private final Context mContext;

    public HandoffActivityStarter(int userId, @NonNull Context context) {
        mUserId = userId;
        mContext = Objects.requireNonNull(context);
    }

    /**
     * Starts the activity specified by {@code handoffActivityDataMessage}.
     *
     * @param handoffActivityDataMessage the activity to start.
     * @return {@code true} if an activity was started (including web fallback), {@code false}
     *     otherwise.
     */
    public boolean start(@NonNull HandoffActivityDataMessage handoffActivityDataMessage) {

        Objects.requireNonNull(handoffActivityDataMessage);

        HandoffActivityData activityData = handoffActivityDataMessage.activity();
        if (activityData == null) {
            Slog.w(TAG, "No activity to start.");
            return false;
        }

        // Attempt to launch the activity natively.
        if (startNativeActivity(activityData)) {
            return true;
        }

        // Attempt to launch a web fallback.
        return startWebFallback(activityData.getFallbackUri());
    }

    private boolean startNativeActivity(@NonNull HandoffActivityData handoffActivityData) {

        Objects.requireNonNull(handoffActivityData);

        Intent intent = createIntent(handoffActivityData);
        if (intent == null) {
            Slog.w(TAG, "Activity cannot be launched.");
            return false;
        }

        return startIntent(intent);
    }

    private boolean startWebFallback(@Nullable Uri fallbackUri) {
        if (fallbackUri == null) {
            Slog.w(TAG, "No fallback URI specified.");
            return false;
        }

        Intent intent = new Intent(Intent.ACTION_VIEW, fallbackUri);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_IGNORE_EPHEMERAL);
        return startIntent(intent);
    }

    private boolean startIntent(@NonNull Intent intent) {
        Objects.requireNonNull(intent);

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            Configuration configuration = new Configuration();
            configuration.setToDefaults();
            int result =
                    LocalServices.getService(ActivityTaskManagerInternal.class)
                            .startActivityWithConfig(
                                    mContext.getBasePackageName(),
                                    mContext.getAttributionTag(),
                                    intent,
                                    configuration,
                                    mUserId);
            Slog.i(TAG, "Launched activity: " + result);
            return result == ActivityManager.START_SUCCESS;
        } catch (ActivityNotFoundException e) {
            Slog.w(TAG, "Unable to launch activity: " + e.getMessage());
            return false;
        }
    }

    @Nullable
    private Intent createIntent(@NonNull HandoffActivityData handoffActivityData) {

        Objects.requireNonNull(handoffActivityData);

        ComponentName componentName = handoffActivityData.getComponentName();
        if (componentName == null) {
            Slog.w(TAG, "No component name specified.");
            return null;
        }

        // Check if the package is installed on this device.
        PackageManagerInternal packageManagerInternal =
                LocalServices.getService(PackageManagerInternal.class);
        ActivityInfo activityInfo =
                packageManagerInternal.getActivityInfo(
                        componentName,
                        PackageManager.MATCH_DIRECT_BOOT_AWARE
                                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
                        Process.SYSTEM_UID,
                        mUserId);
        if (activityInfo == null) {
            Slog.w(
                    TAG,
                    "Package not installed on device for user "
                            + mUserId
                            + ": "
                            + componentName.getPackageName());
            return null;
        }

        if (!activityInfo.exported) {
            Slog.w(
                    TAG,
                    "Activity is not exported for user "
                            + mUserId
                            + ": "
                            + componentName.flattenToShortString());
            return null;
        }

        Intent intent = new Intent();
        intent.setComponent(componentName);
        intent.putExtras(new Bundle(handoffActivityData.getExtras()));
        return intent;
    }
}
