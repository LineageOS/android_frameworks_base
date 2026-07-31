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
import android.os.Binder;
import android.provider.Settings;
import android.service.contentsafety.ContentSafetyService;
import android.service.contentsafety.IContentSafetyService;

import com.android.internal.infra.ServiceConnector;
import com.android.server.LocalServices;

import java.util.concurrent.TimeUnit;

/**
 * Manages the connection to the remote content safety service. Also, handles unbinding logic set by
 * the service implementation via a secure settings flag.
 */
public class RemoteContentSafetyService extends ServiceConnector.Impl<IContentSafetyService> {
    private static final long LONG_TIMEOUT = TimeUnit.HOURS.toMillis(1);
    private static final String TAG = RemoteContentSafetyService.class.getSimpleName();

    private int mCallingUid;

    RemoteContentSafetyService(Context context, ComponentName serviceName, int userId) {
        super(
                context,
                new Intent(ContentSafetyService.SERVICE_INTERFACE).setComponent(serviceName),
                BIND_FOREGROUND_SERVICE | BIND_INCLUDE_CAPABILITIES,
                userId,
                binder -> IContentSafetyService.Stub.asInterface(Binder.allowBlocking(binder)));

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
                Settings.Secure.CONTENT_SAFETY_UNBIND_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(5),
                mContext.getUserId());
    }
}
