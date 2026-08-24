/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.pm.pkg;

import android.annotation.CurrentTimeMillisLong;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.pm.PackageManager;
import android.content.pm.overlay.OverlayPaths;
import android.os.UserHandle;
import android.processor.immutability.Immutable;
import android.util.ArraySet;

import java.util.Map;


/**
 * State for an app for a specific user, such as installed/enabled.
 *
 * Querying for a non-existent user does not throw an exception, so it is the responsibility of
 * the caller to check for valid users if necessary. A default value assuming the app is installed
 * for the non-existent user will be returned.
 *
 * The parent of this class is {@link PackageState}, which handles non-user state and holds one or
 * many different {@link PackageUserState PackageUserStates}. This class is
 * accessed through {@link PackageState#getStateForUser(UserHandle)}.
 */
@SystemApi(client = SystemApi.Client.SYSTEM_SERVER)
@Immutable
public interface PackageUserState {

    /**
     * @return whether the package is marked as installed
     */
    boolean isInstalled();

    /**
     * In epoch milliseconds. The timestamp of the first install of the app of the particular user
     * on the device, surviving past app updates. Different users might have a different first
     * install time.
     * <p/>
     * This does not survive full removal of the app (i.e., uninstalls for all users).
     */
    @CurrentTimeMillisLong
    long getFirstInstallTimeMillis();

    // Methods below this comment are not yet exposed as API

    @Hide
    @NonNull
    PackageUserState DEFAULT = PackageUserStateInternal.DEFAULT;

    /**
     * Combination of {@link #getOverlayPaths()} and {@link #getSharedLibraryOverlayPaths()}
     */
    @Hide
    @Immutable.Ignore
    @Nullable
    OverlayPaths getAllOverlayPaths();

    /**
     * Credential encrypted /data partition inode.
     */
    @Hide
    long getCeDataInode();

    /**
     * Device encrypted /data partition inode.
     */
    @Hide
    long getDeDataInode();

    /**
     * Credential encrypted /data partition PCC directory inode.
     */
    @Hide
    long getPccCeDataInode();

    /**
     * Device encrypted /data partition PCC directory inode.
     */
    @Hide
    long getPccDeDataInode();

    /**
     * Fully qualified class names of components explicitly disabled.
     */
    @Hide
    @NonNull
    ArraySet<String> getDisabledComponents();

    @Hide
    @PackageManager.DistractionRestriction
    int getDistractionFlags();

    /**
     * Fully qualified class names of components explicitly enabled.
     */
    @Hide
    @NonNull
    ArraySet<String> getEnabledComponents();

    /**
     * Retrieve the effective enabled state of the package itself.
     */
    @Hide
    @PackageManager.EnabledState
    int getEnabledState();

    /**
     * @see PackageManager#setHarmfulAppWarning(String, CharSequence)
     */
    @Hide
    @Nullable
    String getHarmfulAppWarning();

    @Hide
    @PackageManager.InstallReason
    int getInstallReason();

    /**
     * Tracks the last calling package to set a specific enabled state for the package.
     */
    @Hide
    @Nullable
    String getLastDisableAppCaller();

    @Hide
    @Immutable.Ignore
    @Nullable
    OverlayPaths getOverlayPaths();

    @Hide
    @Immutable.Ignore
    @NonNull
    Map<String, OverlayPaths> getSharedLibraryOverlayPaths();

    @Hide
    @PackageManager.UninstallReason
    int getUninstallReason();

    /**
     * @return whether the given fully qualified class name is explicitly enabled
     */
    @Hide
    boolean isComponentEnabled(@NonNull String componentName);

    /**
     * @return {@link #isComponentEnabled(String)} but for explicitly disabled
     */
    @Hide
    boolean isComponentDisabled(@NonNull String componentName);

    /**
     * @see PackageManager#setApplicationHiddenSettingAsUser(String, boolean, UserHandle)
     */
    @Hide
    boolean isHidden();

    /**
     * @return whether the package is marked as an ephemeral app, which restricts permissions,
     * features, visibility
     */
    @Hide
    boolean isInstantApp();

    /**
     * @return whether the package has not been launched since being explicitly stopped
     */
    @Hide
    boolean isNotLaunched();

    /**
     * @return whether the package has been stopped, which can occur if it's force-stopped, data
     * cleared, or just been installed
     */
    @Hide
    boolean isStopped();

    /**
     * @return whether the package has been suspended, maybe by the device admin, disallowing its
     * launch
     */
    @Hide
    boolean isSuspended();

    /**
     * Query whether App Lock has been enabled.
     */
    @Hide
    boolean isAppLockEnabled();

    /**
     * @return whether the package was installed as a virtual preload, which may be done as part
     * of device infrastructure auto installation outside of the initial device image
     */
    @Hide
    boolean isVirtualPreload();

    /**
     * @return whether the package is quarantined in order to minimize ad-spam and pop ups
     * when-not-in-use.
     */
    @Hide
    boolean isQuarantined();

    /**
     * The "package:type/entry" form of the theme resource ID previously set as the splash screen.
     * @see android.window.SplashScreen#setSplashScreenTheme(int)
     * @see android.content.res.Resources#getResourceName(int)
     */
    @Hide
    @Nullable
    String getSplashScreenTheme();

    /**
     * @return the min aspect ratio setting of the package which by default is unset
     * unless it has been set by the user
     */
    @Hide
    @PackageManager.UserMinAspectRatio
    int getMinAspectRatio();

    /**
     * @return the user option for the virtual gamepad feature.
     */
    @Hide
    @PackageManager.VirtualGamepadUserOption
    int getVirtualGamepadUserOption();

    /**
     * @return the user option for personal context data collection.
     */
    @Hide
    @PackageManager.PersonalContextMode
    int getPersonalContextMode();

    /**
     * Information about the archived state of an app. Set only if an app is archived.
     */
    @Hide
    @Immutable.Ignore
    @Nullable
    ArchiveState getArchiveState();

    /**
     * @return whether the data dir exists. True when the app is installed for the user, or when the
     * app is uninstalled for the user with {@link PackageManager#DELETE_KEEP_DATA}.
     */
    @Hide
    boolean dataExists();

    /**
     * The transition state of the registered app store for this user.
     * @see PackageManager.RegisteredAppStoreTransitionStatus
     */
    @Hide
    @PackageManager.RegisteredAppStoreTransitionStatus
    int getRegisteredAppStoreTransitionState();
}
