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

package com.android.server.companion.virtual.computercontrol;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.IApplicationThread;
import android.app.NotificationManager;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.IComputerControlSessionCallback;
import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.IBinder;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.view.Display;

import java.util.Objects;

/**
 * Data class encapsulating a request for the creation of a new
 * {@link android.companion.virtual.computercontrol.ComputerControlSession}
 */
public record ComputerControlSessionRequest(
        // Provided fields
        @NonNull IApplicationThread appThread,
        @NonNull AttributionSource attributionSource,
        int callerDisplayId,
        @NonNull ComputerControlSessionParams params,
        @NonNull IComputerControlSessionCallback callback,

        // Derived fields
        @NonNull String name,
        @NonNull IBinder appToken,
        @NonNull UserHandle ownerUser,
        @UserIdInt int ownerUserId,
        int ownerUid,
        @NonNull String ownerPackageName,
        @NonNull Context ownerContext,
        @NonNull PackageManager ownerPackageManager,
        @NonNull NotificationManager ownerNotificationManager,
        @Nullable CrossDeviceAuthenticatedMessage crossDeviceAuthenticatedMessage) {

    /** Creates a new request. */
    public static ComputerControlSessionRequest create(
            @NonNull Context context,
            @NonNull IApplicationThread appThread,
            @NonNull AttributionSource attributionSource,
            @NonNull ComputerControlSessionParams params,
            @NonNull IComputerControlSessionCallback callback) {
        int callerDisplayId = params.getDisplayId();
        UserHandle ownerUser = UserHandle.getUserHandleForUid(attributionSource.getUid());
        Context ownerContext = Objects.requireNonNull(Binder.withCleanCallingIdentity(() -> {
            Context userContext = context.createContextAsUser(ownerUser, /* flags= */ 0);
            DisplayManager displayManager = Objects.requireNonNull(
                    userContext.getSystemService(DisplayManager.class));
            if (callerDisplayId == Display.INVALID_DISPLAY) {
                return userContext;
            }
            Display display = displayManager.getDisplay(callerDisplayId);
            return display != null ? userContext.createDisplayContext(display) : userContext;
        }));

        return new ComputerControlSessionRequest(
                appThread,
                attributionSource,
                callerDisplayId,
                params,
                callback,
                /* name= */ params.getName(),
                /* appToken= */ callback.asBinder(),
                ownerUser,
                /* ownerUserId= */ ownerUser.getIdentifier(),
                /* ownerUid= */ attributionSource.getUid(),
                /* ownerPackageName= */ Objects.requireNonNull(attributionSource.getPackageName()),
                ownerContext,
                /* ownerPackageManager= */ ownerContext.getPackageManager(),
                /* ownerNotificationManager= */ ownerContext.getSystemService(
                        NotificationManager.class),
                /* crossDeviceAuthenticatedMessage= */ null);
    }

    /** Creates a new request with the given CrossDeviceAuthenticatedMessage. */
    ComputerControlSessionRequest withCrossDeviceAuthenticatedMessage(
            @NonNull CrossDeviceAuthenticatedMessage message) {
        if (this.crossDeviceAuthenticatedMessage != null) {
            throw new IllegalStateException("CrossDeviceAuthenticatedMessage is already set");
        }
        return new ComputerControlSessionRequest(
                appThread, attributionSource, callerDisplayId, params, callback, name, appToken,
                ownerUser, ownerUserId, ownerUid, ownerPackageName, ownerContext,
                ownerPackageManager, ownerNotificationManager, message);
    }

    /** Returns whether this request contains cross device authentication payload. */
    boolean containsRemoteDeviceAuthToken() {
        return android.companion.virtualdevice.flags.Flags
                .computerControlCrossDeviceAuthentication()
                && params.getRemoteDeviceAuthToken() != null;
    }

    @Override
    public String toString() {
        return "ComputerControlSessionRequest{"
                + "name='" + name + '\''
                + ", ownerPackageName='" + ownerPackageName + '\''
                + ", ownerUserId=" + ownerUserId
                + ", ownerUid=" + ownerUid
                + ", params=" + params
                + (containsRemoteDeviceAuthToken() ? (", crossDeviceAuthenticatedMessage="
                + crossDeviceAuthenticatedMessage) : "")
                + '}';
    }
}
