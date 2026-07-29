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

package com.android.server.appfunctions;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.UriGrantsManager;

import android.app.AppInteractionManagerInternal;
import android.app.appfunctions.AppFunctionManagerConfiguration;
import android.app.appfunctions.flags.Flags;
import android.content.Context;
import android.content.pm.PackageManagerInternal;

import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader;
import com.android.server.appfunctions.allowlist.SystemAppFunctionAllowlistReader;
import com.android.server.appfunctions.dynamic.MultiUserDynamicAppFunctionRegistry;
import com.android.server.appfunctions.reader.AppFunctionMetadataReader;
import com.android.server.appfunctions.reader.AppFunctionsMetadataCache;
import com.android.server.appinteraction.AppInteractionService;
import com.android.server.appinteraction.AppInteractionServiceImpl;
import com.android.server.uri.UriGrantsManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.Objects;

/** Service that manages app functions. */
public class AppFunctionManagerService extends SystemService {
    private final AppFunctionManagerServiceImpl mServiceImpl;
    private final AppFunctionManagerInternal mLocalService;

    @Nullable private AppInteractionService mAppInteractionService = null;
    @Nullable private AppInteractionManagerInternal mAppInteractionManagerInternal = null;

    public AppFunctionManagerService(Context context) {
        super(context);

        if (Flags.enableAppInteractionApi()) {
            mAppInteractionService = new AppInteractionServiceImpl(context);
        }
        AppFunctionAllowlistReader allowlistReader =
                SystemAppFunctionAllowlistReader.getInstance(context);
        AppFunctionMetadataReader metadataReader =
                new AppFunctionMetadataReader(
                        MultiUserDynamicAppFunctionRegistry.getInstance(),
                        new AppFunctionsMetadataCache(context),
                        new ServiceConfigImpl());
        mLocalService =
                new AppFunctionManagerInternalImpl(
                        context, allowlistReader, metadataReader, new PackageUtilsImpl(context));
        if (android.permission.flags.Flags.appInteractionAccessControlEnabled()) {
            mAppInteractionManagerInternal =
                    LocalServices.getService(AppInteractionManagerInternal.class);
        }
        mServiceImpl =
                new AppFunctionManagerServiceImpl(
                        context,
                        LocalServices.getService(PackageManagerInternal.class),
                        UriGrantsManager.getService(),
                        LocalServices.getService(UriGrantsManagerInternal.class),
                        new AppFunctionsLoggerWrapper(context),
                        MultiUserDynamicAppFunctionRegistry.getInstance(),
                        mAppInteractionService,
                        metadataReader,
                        LocalServices.getService(ActivityTaskManagerInternal.class),
                        allowlistReader,
                        mAppInteractionManagerInternal);
    }

    @Override
    public void onStart() {
        if (AppFunctionManagerConfiguration.isSupported(getContext())) {
            publishBinderService(Context.APP_FUNCTION_SERVICE, mServiceImpl);
            if (android.permission.flags.Flags.appInteractionAccessControlEnabled()) {
                publishLocalService(AppFunctionManagerInternal.class, mLocalService);
            }
        }
        if (Flags.enableAppInteractionApi()) {
            publishLocalService(
                    AppInteractionService.class, Objects.requireNonNull(mAppInteractionService));
        }
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
            mServiceImpl.onSystemServicesReady();
        }
    }

    @Override
    public void onUserUnlocked(@NonNull TargetUser user) {
        mServiceImpl.onUserUnlocked(user);
    }

    @Override
    public void onUserStopping(@NonNull TargetUser user) {
        mServiceImpl.onUserStopping(user);
    }

    @Override
    public void onUserStopped(@NonNull TargetUser user) {
        mServiceImpl.onUserStopped(user);
    }


}
