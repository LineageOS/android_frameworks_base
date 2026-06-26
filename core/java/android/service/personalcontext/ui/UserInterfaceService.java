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

package android.service.personalcontext.ui;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.service.personalcontext.PersonalContextManager;

/**
 * Base class for the user interface service.
 */
@Hide
public abstract class UserInterfaceService extends Service {
    /**
     * The {@link Intent} that must be declared as an intent-filter in the
     * service's manifest.
     */
    public static final String SERVICE_INTERFACE =
            "android.service.personalcontext.ui.UserInterfaceService";

    private final ServiceBinder mBinder = new ServiceBinder();

    @Override
    @Nullable
    public IBinder onBind(@NonNull Intent intent) {
        if (SERVICE_INTERFACE.equals(intent.getAction())) {
            return mBinder;
        }
        return null;
    }

    /**
     * Shows the consent UI for Understander registration.
     *
     * @param componentName The component name of the understander requesting consent.
     * @param understanderType The type of the understander.
     */
    public abstract void onShowUnderstanderRegistrationConsent(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int understanderType);

    private final class ServiceBinder extends IUserInterface.Stub {
        @Override
        public void showUnderstanderRegistrationConsent(
                ComponentName componentName,
                @PersonalContextManager.UnderstanderType int understanderType) {
            if (Binder.getCallingUid() != Process.SYSTEM_UID
                    && Binder.getCallingUid() != Process.myUid()) {
                throw new SecurityException("Calling UID is not system UID");
            }
            UserInterfaceService.this.onShowUnderstanderRegistrationConsent(
                    componentName, understanderType);
        }
    }
}
