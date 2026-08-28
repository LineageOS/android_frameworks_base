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

import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ALLOWED;
import static android.app.AppInteractionManager.REQUEST_ACCESS_RESULT_ONE_TIME;
import static android.app.PendingIntent.FLAG_CANCEL_CURRENT;
import static android.app.PendingIntent.FLAG_IMMUTABLE;
import static android.app.PendingIntent.FLAG_ONE_SHOT;
import static android.companion.virtualdevice.flags.Flags.computerControlConsentMigration;
import static android.permission.flags.Flags.appInteractionAccessControlEnabled;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AppInteractionAccessServiceInterface;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.view.Display;

import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Interface for creating a pending intent for a computer control session.
 */
public interface ComputerControlPendingIntentFactory {
    /**
     * Creates a new pending intent.
     */
    PendingIntent create(@NonNull Context context, int uid, @NonNull Intent intent);

    /**
     * Creates a new IntentSender for the user consent dialog, automatically routing to
     * {@link AppInteractionAccessServiceInterface} if flags are enabled and service is available,
     * or falling back to the legacy consent dialog PendingIntent.
     *
     * @param consentResultCallback receives {@code true} if consent was granted for all requested
     *     target packages, or {@code false} otherwise.
     */
    @Nullable
    default IntentSender createConsentIntentSender(
            @NonNull Context context, int agentUid, @NonNull String agentPackageName,
            @NonNull List<String> targetPackages, int userId, boolean hasCrossDeviceAuthMessage,
            @NonNull Executor executor, @NonNull Consumer<Boolean> consentResultCallback) {
        final boolean useAppInteractionService = appInteractionAccessControlEnabled()
                && computerControlConsentMigration();
        if (useAppInteractionService) {
            final AppInteractionAccessServiceInterface service =
                    Objects.requireNonNull(
                            LocalServices.getService(AppInteractionAccessServiceInterface.class));
            int resolvedDisplayId = resolveDisplayId(context, agentUid);
            // App interaction service adds NEW_TASK flag if we pass "displayId". We need to pass
            // display ID for cases where agent is on virtual display or in background (i.e. cross
            // device scenarios), so that consent appears on the main display.
            // But for other cases where agent app and consent belong to the same display, we
            // should avoid using "NEW_TASK" for accessibility and talkback reasons, hence passing
            // "INVALID_DISPLAY".
            int displayId = hasCrossDeviceAuthMessage ? resolvedDisplayId
                    : ((resolvedDisplayId == context.getDisplayId())
                            ? Display.INVALID_DISPLAY
                            : resolvedDisplayId);
            return Binder.withCleanCallingIdentity(() ->
                    service.createRequestAccessIntentSender(
                            agentPackageName,
                            targetPackages.toArray(new String[0]),
                            userId,
                            displayId,
                            executor,
                            accessResults -> handleAppInteractionAccessResults(
                                    accessResults, consentResultCallback,
                                    targetPackages.size())));
        } else {
            ResultReceiver resultReceiver = new ResultReceiver(null) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle resultData) {
                    executor.execute(() -> consentResultCallback.accept(
                            resultCode == Activity.RESULT_OK));
                }
            };
            Parcel parcel = Parcel.obtain();
            resultReceiver.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            ResultReceiver ipcFriendlyReceiver = ResultReceiver.CREATOR.createFromParcel(parcel);
            parcel.recycle();

            final Intent intent = new Intent(ComputerControlSession.ACTION_REQUEST_ACCESS)
                    .setComponent(ComponentName.createRelative("com.android.virtualdevicemanager",
                            ".RequestComputerControlAccessActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(Intent.EXTRA_UID, agentUid)
                    .putExtra(Intent.EXTRA_PACKAGE_NAME, agentPackageName)
                    .putExtra(Intent.EXTRA_PACKAGES, targetPackages.toArray(new String[0]))
                    .putExtra(Intent.EXTRA_RESULT_RECEIVER, ipcFriendlyReceiver);
            PendingIntent pendingIntent = create(context, agentUid, intent);
            return pendingIntent != null ? pendingIntent.getIntentSender() : null;
        }
    }

    /**
     * Resolves the display ID for the given context and UID, falling back to the user's main
     * display if the context display is null or a virtual display.
     */
    static int resolveDisplayId(@NonNull Context context, int uid) {
        int displayId = context.getDisplayId();
        DisplayManager dm = context.getSystemService(DisplayManager.class);
        Display display = dm != null ? dm.getDisplay(displayId) : null;
        if (display == null || display.getType() == Display.TYPE_VIRTUAL) {
            int userId = UserHandle.getUserId(uid);
            UserManagerInternal umInternal = LocalServices.getService(UserManagerInternal.class);
            if (umInternal != null) {
                displayId = umInternal.getMainDisplayAssignedToUser(userId);
            }
            if (displayId == Display.INVALID_DISPLAY) {
                displayId = Display.DEFAULT_DISPLAY;
            }
        }
        return displayId;
    }

    /**
     * Default implementation of {@link ComputerControlPendingIntentFactory}.
     */
    ComputerControlPendingIntentFactory DEFAULT = (context, uid, intent) -> {
        int finalDisplayId = resolveDisplayId(context, uid);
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

    private static void handleAppInteractionAccessResults(int[] accessResults,
            Consumer<Boolean> consentResultCallback, int expectedTargetCount) {
        if (accessResults == null || accessResults.length != expectedTargetCount) {
            consentResultCallback.accept(false);
            return;
        }
        boolean allAllowed = true;
        for (int result : accessResults) {
            if (result != REQUEST_ACCESS_RESULT_ALLOWED
                    && result != REQUEST_ACCESS_RESULT_ONE_TIME) {
                allAllowed = false;
                break;
            }
        }
        consentResultCallback.accept(allAllowed);
    }
}
