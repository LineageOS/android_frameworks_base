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

package com.android.server.companion.virtual.computercontrol;

import static android.app.PendingIntent.FLAG_CANCEL_CURRENT;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_ONE_SHOT;

import android.annotation.NonNull;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.view.Display;

import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import java.util.List;

/**
 * Interface for creating a pending intent for a computer control session.
 */
public interface ComputerControlPendingIntentFactory {
    /**
     * Creates a new pending intent.
     */
    PendingIntent create(@NonNull Context context, int uid, @NonNull Intent intent);

    /**
     * Creates a new pending intent for the user consent dialog.
     */
    default PendingIntent createConsentPendingIntent(@NonNull Context context, int agentUid,
            @NonNull String agentPackageName, @NonNull List<String> targetPackages,
            @NonNull ResultReceiver resultReceiver) {
        final Intent intent = new Intent(ComputerControlSession.ACTION_REQUEST_ACCESS)
                .setComponent(ComponentName.createRelative("com.android.virtualdevicemanager",
                        ".RequestComputerControlAccessActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Intent.EXTRA_UID, agentUid)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, agentPackageName)
                .putExtra(Intent.EXTRA_PACKAGES, targetPackages.toArray(new String[0]))
                .putExtra(Intent.EXTRA_RESULT_RECEIVER, resultReceiver);
        return create(context, agentUid, intent);
    }

    /**
     * Default implementation of {@link ComputerControlPendingIntentFactory}.
     */
    ComputerControlPendingIntentFactory DEFAULT = (context, uid, intent) -> {
        int displayId = context.getDisplayId();
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        Display display = dm != null ? dm.getDisplay(displayId) : null;
        if (display == null || display.getType() == Display.TYPE_VIRTUAL) {
            // Fallback to user main display if the context is from a virtual display
            int userId = UserHandle.getUserId(uid);
            UserManagerInternal umInternal = LocalServices.getService(UserManagerInternal.class);
            if (umInternal != null) {
                displayId = umInternal.getMainDisplayAssignedToUser(userId);
            }
            if (displayId == Display.INVALID_DISPLAY) {
                displayId = Display.DEFAULT_DISPLAY;
            }
        }

        int finalDisplayId = displayId;
        return Binder.withCleanCallingIdentity(() ->
                PendingIntent.getActivityAsUser(
                        context, /*requestCode= */ uid, intent,
                        FLAG_ONE_SHOT | FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE,
                        ActivityOptions.makeBasic()
                                .setPendingIntentCreatorBackgroundActivityStartMode(
                                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                                .setLaunchDisplayId(finalDisplayId)
                                .toBundle(),
                        UserHandle.CURRENT));
    };
}
