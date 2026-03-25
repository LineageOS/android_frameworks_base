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

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.UserHandle;

/**
 * Interface for creating a pending intent for a computer control session.
 */
public interface ComputerControlPendingIntentFactory {
    /**
     * Creates a new pending intent.
     */
    PendingIntent create(Context context, int uid, Intent intent);

    /**
     * Default implementation of {@link ComputerControlPendingIntentFactory}.
     */
    ComputerControlPendingIntentFactory DEFAULT = (context, uid, intent) ->
            Binder.withCleanCallingIdentity(() ->
                    PendingIntent.getActivityAsUser(
                            context, /*requestCode= */ uid, intent,
                            FLAG_ONE_SHOT | FLAG_CANCEL_CURRENT | FLAG_IMMUTABLE,
                            ActivityOptions.makeBasic()
                                    .setPendingIntentCreatorBackgroundActivityStartMode(
                                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                                    .toBundle(),
                            UserHandle.CURRENT));
}
