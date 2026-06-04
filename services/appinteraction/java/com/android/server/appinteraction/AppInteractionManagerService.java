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

package com.android.server.appinteraction;

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionManager;
import android.app.IAppInteractionManager;
import android.content.Context;
import android.content.Intent;

import java.util.Objects;

import com.android.server.SystemService;

/** Service that manages app interactions access control. */
public class AppInteractionManagerService extends SystemService {
    public AppInteractionManagerService(Context context) {
        super(context);
    }

    @Override
    public void onStart() {
        publishBinderService(Context.APP_INTERACTION_SERVICE, new BinderService());
    }

    private final class BinderService extends IAppInteractionManager.Stub {
        @Override
        @RequiresNoPermission
        @NonNull
        public Intent createRequestAccessIntent(@NonNull String targetPackageName) {
            Objects.requireNonNull(targetPackageName);
            Intent intent = new Intent(AppInteractionManager.ACTION_REQUEST_APP_INTERACTION_ACCESS);
            intent.putExtra(Intent.EXTRA_PACKAGE_NAME, targetPackageName);
            intent.setPackage(
                    getContext().getPackageManager().getPermissionControllerPackageName());
            return intent;
        }
    }
}
