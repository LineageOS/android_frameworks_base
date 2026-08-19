/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.ondeviceintelligence;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayService;
import android.service.ondeviceintelligence.OnDeviceIntelligenceGatewayService;

import java.util.concurrent.TimeUnit;

/**
 * Manages the connection to the remote AI gateway backend service.
 */
public class RemoteGatewayBackend
        extends ServiceConnector.Impl<IOnDeviceIntelligenceGatewayService> {

    RemoteGatewayBackend(
            Context context, ComponentName serviceName, int bindingFlags, Handler handler) {
        super(
                context,
                new Intent(OnDeviceIntelligenceGatewayService.SERVICE_INTERFACE)
                        .setComponent(serviceName),
                bindingFlags,
                UserHandle.SYSTEM.getIdentifier(),
                IOnDeviceIntelligenceGatewayService.Stub::asInterface,
                handler);
    }

    @Override
    protected long getAutoDisconnectTimeoutMs() {
        final long identity = Binder.clearCallingIdentity();
        try {
            return Settings.Secure.getLongForUser(
                    mContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INTELLIGENCE_GATEWAY_SESSION_TIMEOUT_MS,
                    TimeUnit.MINUTES.toMillis(30),
                    mContext.getUserId());
        } catch (SecurityException | IllegalStateException e) {
            return TimeUnit.MINUTES.toMillis(30);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
