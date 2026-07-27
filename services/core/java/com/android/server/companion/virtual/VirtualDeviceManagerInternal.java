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

package com.android.server.companion.virtual;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.sensor.VirtualSensor;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.IVirtualDisplayCallback;
import android.os.LocaleList;
import android.util.ArraySet;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.window.DisplayWindowPolicyController;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Virtual device manager local service interface.
 * Only for use within system server.
 */
public abstract class VirtualDeviceManagerInternal {

    /** Interface to listen to the changes on the list of app UIDs running on virtual devices. */
    public interface AppsOnVirtualDeviceListener {
        /** Notifies that running apps on the virtual device with the given id has changed */
        void onAppsRunningOnVirtualDeviceChanged(
                int deviceId, @NonNull ArraySet<Integer> runningUids);
    }

    /** Register a listener for changes of running app UIDs on virtual devices. */
    public abstract void registerAppsOnVirtualDeviceListener(
            @NonNull AppsOnVirtualDeviceListener listener);

    /** Unregister a listener for changes of running app UIDs on virtual devices. */
    public abstract void unregisterAppsOnVirtualDeviceListener(
            @NonNull AppsOnVirtualDeviceListener listener);

    /** Register a listener for removal of persistent device IDs. */
    public abstract void registerPersistentDeviceIdRemovedListener(
            @NonNull Consumer<String> persistentDeviceIdRemovedListener);

    /** Unregister a listener for the removal of persistent device IDs. */
    public abstract void unregisterPersistentDeviceIdRemovedListener(
            @NonNull Consumer<String> persistentDeviceIdRemovedListener);

    /**
     * Notifies that an authentication prompt is about to be shown for an app with the given uid.
     */
    public abstract void onAuthenticationPrompt(int uid);

    /**
     * Notifies that biometric prompt is about to be shown for an app.
     *
     * @param displayId The display ID on which biometric authentication is requested.
     * @param packageName Package name of the calling application.
     */
    public abstract void onAuthenticationPrompt(int displayId, String packageName);

    /**
     * Gets the owner uid for a deviceId.
     *
     * @param deviceId which device we're asking about
     * @return the uid of the app which created and owns the VirtualDevice with the given deviceId,
     * or {@link android.os.Process#INVALID_UID} if no such device exists.
     */
    public abstract int getDeviceOwnerUid(int deviceId);

    /**
     * Returns the VirtualSensor for the given deviceId and sensor handle, if any.
     *
     * @param deviceId the virtual device that owns the sensor
     * @param handle the sensor handle
     * @return the VirtualSensor with the given handle, or {@code null} if no such sensor exists.
     */
    public abstract @Nullable VirtualSensor getVirtualSensor(int deviceId, int handle);

    /**
     * Finds VirtualDevices where an app is running.
     *
     * @param uid - the app's uid
     * @return a set of id's of VirtualDevices where the app with the given uid is running.
     * *Note* this only checks VirtualDevices, and does not include information about whether
     * the app is running on the default device or not.
     */
    public abstract @NonNull ArraySet<Integer> getDeviceIdsForUid(int uid);

    /**
     * Returns whether the given UID is associated with the virtual device with the given ID.
     *
     * <p>A device association is valid when either of the following is true:
     *
     * <ul>
     *   <li>The UID is in the foreground on one of the device's displays.
     *   <li>The UID is the owner of the virtual device.
     *   <li>There exists a service binding or provider use between the UID and the owner of the
     *       virtual device, with the virtual device owner being the client process.
     * </ul>
     */
    public abstract boolean isDeviceIdAssociationValid(int uid, int deviceId);

    /**
     * Notifies that a virtual display was created.
     *
     * @param virtualDevice The virtual device that owns the virtual display.
     * @param displayId     The display id of the created virtual display.
     * @param callback      The callback of the virtual display.
     * @param dwpc          The DisplayWindowPolicyController of the created virtual display.
     */
    public abstract void onVirtualDisplayCreated(IVirtualDevice virtualDevice, int displayId,
            IVirtualDisplayCallback callback, DisplayWindowPolicyController dwpc);

    /**
     * Notifies that a virtual display is removed.
     *
     * @param virtualDevice The virtual device where the virtual display located.
     * @param displayId     The display id of the removed virtual display.
     */
    public abstract void onVirtualDisplayRemoved(IVirtualDevice virtualDevice, int displayId);

    /**
     * Returns the flags that should be added to any virtual displays created on this virtual
     * device.
     */
    public abstract int getBaseVirtualDisplayFlags(IVirtualDevice virtualDevice);

    /**
     * Returns the preferred locale hints of the Virtual Device on which the given app is running,
     * or {@code null} if the hosting virtual device doesn't have a virtual keyboard or the app is
     * not on any virtual device.
     *
     * If an app is on multiple virtual devices, the locale of the virtual device created the
     * earliest will be returned.
     *
     * @see android.hardware.input.VirtualKeyboardConfig.Builder#setLanguageTag(String)
     */
    @Nullable
    public abstract LocaleList getPreferredLocaleListForUid(int uid);

    /**
     * Returns true if the given {@code uid} is currently running on any virtual devices. This is
     * determined by whether the app has any activities in the task stack on a virtual-device-owned
     * display.
     */
    public abstract boolean isAppRunningOnAnyVirtualDevice(int uid);

    /**
     * @return whether the input device with the given id was created by a virtual device.
     */
    public abstract boolean isInputDeviceOwnedByVirtualDevice(int inputDeviceId);

    /**
     * Gets the ids of VirtualDisplays owned by a VirtualDevice.
     *
     * @param deviceId which device we're asking about
     * @return the set of display ids for all VirtualDisplays owned by the device
     */
    public abstract @NonNull ArraySet<Integer> getDisplayIdsForDevice(int deviceId);

    /**
     * Checks whether the passed {@code deviceId} is a valid virtual device ID or not.
     *
     * <p>{@link Context#DEVICE_ID_DEFAULT} is not valid as it is the ID of the default
     * device which is not a virtual device.</p>
     */
    public abstract boolean isValidVirtualDeviceId(int deviceId);

    /**
     * Returns the ID of the device which owns the display with the given ID.
     *
     * <p>In case the virtual display ID is invalid or doesn't belong to a virtual device, then
     * {@link android.content.Context#DEVICE_ID_DEFAULT} is returned.</p>
     */
    public abstract int getDeviceIdForDisplayId(int displayId);

    /**
     * Returns the ID of the device which owns the given display for context association.
     *
     * <p>In case the virtual display ID is invalid or doesn't belong to a virtual device, or the
     * device ID should not be associated with a {@link Context}, then
     * {@link android.content.Context#DEVICE_ID_DEFAULT} is returned.</p>
     *
     * <p>The difference with {@link #getDeviceIdForDisplayId(int)} is that some virtual devices
     * are hidden and should not have their ids exposed in Context's associated with them.</p>
     */
    public abstract int getContextDeviceIdForDisplayId(int displayId);

    /** Returns the dim duration for the displays of the device with the given ID. */
    public abstract long getDimDurationMillisForDeviceId(int deviceId);

    /** Returns the screen off timeout of the displays of the device with the given ID. */
    public abstract long getScreenOffTimeoutMillisForDeviceId(int deviceId);

    /**
     * Gets the persistent ID for the VirtualDevice with the given device ID.
     *
     * @param deviceId which device we're asking about
     * @return the persistent ID for this device, or {@code null} if no such ID exists.
     *
     * @see VirtualDevice#getPersistentDeviceId()
     */
    public abstract @Nullable String getPersistentIdForDevice(int deviceId);

    /**
     * Returns all current persistent device IDs, including the ones for which no virtual device
     * exists, as long as one may have existed or can be created.
     */
    public abstract @NonNull Set<String> getAllPersistentDeviceIds();

    /**
     * Returns if the provided displayId is used for computer control session.
     */
    public abstract boolean isComputerControlDisplay(int displayId);

    /**
     * Returns the owner UID of the Computer Control session associated with the given display ID,
     * or Process.INVALID_UID if not found.
     */
    public abstract int getComputerControlSessionOwnerForDisplay(int displayId);

    /**
     * Check if the specified virtual display is currently being actively automated by an agent.
     *
     * <p>This is used to enforce security and privacy policies (such as Autofill
     * restrictions or camera blocking) that apply when an automated agent is in
     * control, but should be relaxed when a user is interacting with the session via
     * an interactive mirror.
     *
     * <p>Note that this should only be used in cases where the policy will be applied
     * *immediately*, and should NOT be precomputed or cached, as the "active" status of the
     * computer controlled display may change at any time.
     *
     * @param displayId The ID of the virtual display to check.
     * @return {@code true} if the display is associated with an active computer control
     *         automation session; {@code false} otherwise.
     */
    public abstract boolean isActiveComputerControlDisplay(int displayId);

    /**
     * Returns the intent to replace the original intent launching an application that is being
     * automated.
     *
     * <p>If the given package is not being automated for this user, or if no intent interception
     * is needed, returns {@code null}.</p>
     *
     * @param packageName the app being launched
     * @param userId the user associated with that app
     * @param callingPackageName the package of the app that initiated the launch
     * @param displayId the display id where the app is being launched
     */
    @Nullable
    public abstract Intent createAutomatedAppLaunchWarningIntent(
            @NonNull String packageName, @UserIdInt int userId, @Nullable String callingPackageName,
            int displayId);

    /**
     * Returns if the provided notification id and tag are used for a computer control session by
     * the given package.
     */
    // TODO(b/483645569): Remove when agents start passing a notification as part of the
    // ComputerControlSessionParams.
    public abstract boolean isComputerControlNotification(int notificationId,
            @Nullable String notificationTag, @NonNull String packageName);

    /**
     * Returns whether the given notification channel is associated with any active computer
     * control session.
     */
    public abstract boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
            @NonNull String packageName, @UserIdInt int userId, @NonNull String channelId);

    /**
     * Interface for providing interactor and target package information for computer control
     * automation.
     */
    public interface ComputerControlPackageManager {
        /**
         * Provides a list of installed packages that are approved to run automation. Returns
         * {@code null} if the user is an invalid user for computer control.
         *
         * <p>Super agents (if installed) are included in the list of packages returned.
         *
         * @param userId the user ID to check for
         */
        @Nullable
        @WorkerThread
        List<String> getInteractorPackageNames(@UserIdInt int userId);

        /**
         * Provides a list of packages that can be automated by the given interactor. Returns
         * {@code null} if the provided user id is an invalid user for computer control or the
         * provided interactor package is an invalid interactor package.
         *
         * <p>If the provided interactor package is a super agent, we return all installed
         * packages as valid targets, regardless of the target allowlist.
         *
         * @param interactorPackageName package name of the interactor
         * @param userId the user ID to check for
         */
        @Nullable
        @WorkerThread
        List<String> getTargetPackageNamesForInteractor(
                @NonNull String interactorPackageName, @UserIdInt int userId);

        /**
         * Provides a list of interactors that can automate the given target package. Returns
         * {@code null} if the provided user id is an invalid user for computer control or the
         * provided target package is an invalid target package.
         *
         * <p>If any super agent is installed, we consider all installed packages as valid
         * targets, to ensure consistency in consent related UI. So, we would return the
         * "super agent" in returned list of interactors, regardless of whether the provided
         * target package is present in the target allowlist.
         *
         * @param targetPackageName package name of the target
         * @param userId the user ID to check for
         */
        @Nullable
        @WorkerThread
        List<String> getInteractorPackageNamesForTarget(
                @NonNull String targetPackageName, @UserIdInt int userId);
    }

    /** Returns the {@link VirtualDeviceManagerInternal.ComputerControlPackageManager} instance. */
    @NonNull
    public abstract ComputerControlPackageManager getComputerControlPackageManager();

    /** Notifies that the top focused display ID has changed. */
    public abstract void onTopFocusedDisplayChanged(int displayId);

    /**
     * Checks if an app op is restricted for a UID running in the context of a virtual device.
     * The specific target resource owner {@code deviceId} may not always be a virtual device.
     *
     * @param uid The UID of the app.
     * @param deviceId The ID of the target device for the resource.
     * @param opCode The code of the app op to check.
     * @return {@code true} if the app op should be restricted in the given context,
     *      {@code false} otherwise.
     */
    public abstract boolean isAppOpRestricted(int uid, int deviceId, int opCode);

    /**
     * Sets whether the given app ops are restricted for the specified device.
     * @param deviceId The ID of the target device for the resource.
     * @param opCodes The codes of the app ops to restrict.
     * @param restricted {@code true} to restrict the ops, {@code false} to allow.
     */
    public abstract void setAppOpsRestricted(int deviceId, int[] opCodes, boolean restricted);

    /**
     * Provides a map of agent UID to target UIDs and their corresponding explicit consent states
     * across all users.
     *
     * <p>The consent state values are defined in
     * {@link android.companion.virtual.computercontrol.ComputerControlConsentManager}
     *
     * @see android.companion.virtual.computercontrol.ComputerControlConsentManager#ALLOWED
     * @see android.companion.virtual.computercontrol.ComputerControlConsentManager#DEFAULT
     * @see android.companion.virtual.computercontrol.ComputerControlConsentManager#NOT_ALLOWED
     */
    @NonNull
    public abstract SparseArray<SparseIntArray> getComputerControlConsentStates();
}
