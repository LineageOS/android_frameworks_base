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

package com.android.server.companion.virtual;

import android.annotation.NonNull;

/**
 * Local service interface for computer control peripheral operations.
 * Only for use within system server.
 */
public abstract class ComputerControlPeripheralManagerInternal {

    /**
     * Returns whether there is a computer control peripheral notification set by an agent with
     * the given {@code packageName} running on the given {@code userId} with a connected device
     * having the given {@code associationId}.
     */
    public abstract boolean hasComputerControlPeripheralNotification(@NonNull String packageName,
            int userId, int associationId);

    /**
     * Returns whether the given {@code channelId} is a notification channel owned by a computer
     * control peripheral agent with the given {@code packageName} running on the given
     * {@code userId}.
     */
    public abstract boolean hasComputerControlPeripheralNotificationChannel(
            @NonNull String packageName, int userId, @NonNull String channelId);
}
