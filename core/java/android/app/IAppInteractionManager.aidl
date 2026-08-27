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

package android.app;

import android.app.AppInteractionAccessInfo;
import android.app.IAppInteractionSession;
import android.app.IAppInteractionSessionCreateCallback;
import android.app.IOnAppInteractionAccessChangeListener;
import android.content.Intent;
import android.os.Bundle;

import java.util.List;

/**
 * Defines the interface for apps to interact with the app interaction access service
 * {@code AppInteractionManagerService} running in the system server process.
 * @hide
 */
interface IAppInteractionManager {
    int getAccessFlags(in String interactorPackageName, int interactorUserId,
            in String targetPackageName, int targetUserId);

    boolean updateAccessFlags(in String interactorPackageName, int interactorUserId,
            in String targetPackageName, int targetUserId, int flagMask, int flags);

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.MANAGE_APP_INTERACTION_ACCESS)")
    List<String> getInteractorPackageNames(int userId);

    @SuppressWarnings(value = {"untyped-collection"})
    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.MANAGE_APP_INTERACTION_ACCESS)")
    @nullable Map getInteractorAccessFlags(in String packageName, int userId);

    @SuppressWarnings(value = {"untyped-collection"})
    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.MANAGE_APP_INTERACTION_ACCESS)")
    @nullable Map getTargetAccessFlags(in String packageName, int userId);

    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(android.Manifest.permission.MANAGE_APP_INTERACTION_ACCESS)")
    @nullable AppInteractionAccessInfo getAccessInfo(
        in String interactorPackageName,
        in String targetPackageName,
        int userId
    );

    void addOnAccessChangedListener(IOnAppInteractionAccessChangeListener listener, int userId);

    void removeOnAccessChangedListener(IOnAppInteractionAccessChangeListener listener, int userId);

    @RequiresNoPermission
    void createSession(
            int displayId,
            in String callingPackageName,
            in String[] targetPackageNames,
            int targetUserId,
            in Bundle extras,
            in IAppInteractionSessionCreateCallback callback);
}
