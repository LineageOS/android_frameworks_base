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

package com.android.server.contentsafety;

import static android.content.Context.BIND_FOREGROUND_SERVICE;
import static android.content.Context.BIND_INCLUDE_CAPABILITIES;

import android.annotation.NonNull;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.provider.Settings;
import android.service.contentsafety.ContentSafetySettingsService;
import android.service.contentsafety.IContentSafetySettingsService;

import com.android.internal.infra.ServiceConnector;
import com.android.server.LocalServices;

import java.util.concurrent.TimeUnit;

/**
 * Manages the connection to the remote content safety ssettings service. Also, handles unbinding
 * logic set by the service implementation via a SecureSettings flag.
 */
public class RemoteContentSafetySettingsService
        extends ServiceConnector.Impl<IContentSafetySettingsService> {
    private static final long LONG_TIMEOUT = TimeUnit.HOURS.toMillis(1);

    private int mCallingUid;

    /**
     * Creates an instance of {@link ServiceConnector}
     *
     * <p>See {@code protected} methods for optional parameters you can override.
     *
     * @param context to be used for {@link Context#bindServiceAsUser binding} and {@link
     *     Context#unbindService unbinding}
     * @param userId to be used for {@link Context#bindServiceAsUser binding}
     */
    RemoteContentSafetySettingsService(Context context, ComponentName serviceName, int userId) {
        super(
                context,
                new Intent(ContentSafetySettingsService.SERVICE_INTERFACE)
                        .setComponent(serviceName),
                BIND_FOREGROUND_SERVICE | BIND_INCLUDE_CAPABILITIES,
                userId,
                IContentSafetySettingsService.Stub::asInterface);

        PackageManagerInternal packageManagerInternal =
                LocalServices.getService(PackageManagerInternal.class);
        mCallingUid =
                packageManagerInternal.getPackageUid(
                        serviceName.getPackageName(), PackageManager.MATCH_ANY_USER, userId);
        // Bind right away
        var unused = connect();
    }

    @Override
    protected boolean bindService(@NonNull android.content.ServiceConnection serviceConnection) {
        return super.bindService(serviceConnection);
    }

    /** Returns the UID of the caller that initiated the service binding. */
    public int getCallingUid() {
        return mCallingUid;
    }

    @Override
    protected long getRequestTimeoutMs() {
        return LONG_TIMEOUT;
    }

    @Override
    protected long getAutoDisconnectTimeoutMs() {
        return Settings.Secure.getLongForUser(
                mContext.getContentResolver(),
                Settings.Secure.CONTENT_SAFETY_SETTINGS_UNBIND_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(5),
                mContext.getUserId());
    }
}
