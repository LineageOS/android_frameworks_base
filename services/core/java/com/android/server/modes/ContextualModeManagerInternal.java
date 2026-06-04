/**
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

package com.android.server.modes;


import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.backup.BackupRestoreEventLogger;
import android.content.ComponentName;
import android.os.UserHandle;
import android.service.notification.DeviceEffectsApplier;
import android.util.StatsEvent;
import android.util.proto.ProtoOutputStream;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.notification.NotificationManagerService;
import com.android.server.notification.NotificationRecord;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.List;

/**
 * The private API only accessible to the system process.
 */
public interface ContextualModeManagerInternal {

    /**
     * Sets the {@link DeviceEffectsApplier} that will be used to apply the different
     * {@link android.service.notification.ZenDeviceEffects} that are relevant for the platform
     * when {@link android.service.notification.ZenModeConfig.ZenRule} instances are activated and
     * deactivated.
     *
     * <p>This method is optional and needs only be called if the platform supports non-standard
     * effects (i.e. any that are not <em>public APIs</em> in
     * {@link android.service.notification.ZenDeviceEffects}, or if they must be applied in a
     * non-standard fashion. If not used, a {@link DefaultDeviceEffectsApplier} will be invoked,
     * which should be sufficient for most devices.
     *
     * <p>If this method is called, it <em>must</em> be during system startup and <em>before</em>
     * the {@link com.android.server.SystemService#PHASE_THIRD_PARTY_APPS_CAN_START} boot phase.
     * Otherwise, an {@link IllegalStateException} will be thrown.
     */
    void setDeviceEffectsApplier(DeviceEffectsApplier applier);

    /**
     * Reloads the list of apps that have default modes access.
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void resetDefaultModesAccessIfNecessary();

    /**
     * Reads the list of apps that have modes access by default, preparing for later calls of
     * {@link #allowDefaultModesAccessPackages}.
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void stageDefaultModesAccessPackages();

    /**
     * Grants modes access to the set of default apps
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void allowDefaultModesAccessPackages(@UserIdInt int userId);

    /**
     * Write modes permission settings to xml (on disk or for backup).
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void writeModesAccessXml(TypedXmlSerializer out, boolean forBackup, int userId,
            @Nullable BackupRestoreEventLogger logger) throws IOException;

    /**
     * Reads modes permission settings from xml (on disk or from backup).
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void readModesAccessXml(TypedXmlPullParser parser, boolean forRestore, int userId,
            @Nullable BackupRestoreEventLogger logger) throws XmlPullParserException, IOException;

    /**
     * Write modes settings to xml (on disk or for backup).
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    void writeXml(TypedXmlSerializer out, boolean forBackup, int userId,
            @Nullable BackupRestoreEventLogger logger) throws IOException;

    /**
     * Reads modes settings from xml (on disk or from backup).
     */
    // TODO (b/433944399): migrate policy access data into a modes file
    boolean readXml(TypedXmlPullParser parser, boolean forRestore, int userId,
            @Nullable BackupRestoreEventLogger logger) throws XmlPullParserException, IOException;

    /**
     * Loads approved modes from Settings.
     */
    void migrateToXml();

    /**
     * Write mode access settings to proto.
     */
    void dumpModesAccessSettings(ProtoOutputStream proto,
            NotificationManagerService.DumpFilter filter);

    /**
     * Write modes settings to proto.
     */
    void dumpModeSettings(ProtoOutputStream proto);

    /**
     * Grants (or revokes) an app's ability to update modes as a result of its
     * NotificationListenerService state.
     */
    void grantSecondaryModesAccess(@UserIdInt int userId, ComponentName component, boolean granted,
            boolean userSet);

    /**
     * Gets and set notification listener suppressed effects.
     */
    long getSuppressedEffects();
    void setSuppressedEffects(List<ComponentName> oldSuppressors,
            List<ComponentName> newSuppressors, long effects);

    /**
     * Called when a notification is canceled, so caller information can be recorded if it was
     * call notification.
     */
    void onNotificationCanceled(NotificationRecord record);

    /**
     * True if this notification is not allowed to alert by the current consolidated notification
     * policy, false otherwise.
     */
    boolean shouldIntercept(NotificationRecord record);

    /**
     * Sets whether there are any {@link android.app.NotificationChannel}s that are allowed to
     * bypass modes.
     */
    void setHasPriorityChannels(UserHandle user, boolean hasPriorityChannels);

    /**
     * Clears stored data for the given package.
     */
    void clearData(String packageName, int uid);

    /**
     * Writes snapshots of mode configs to the provided collection.
     */
    void pullModesAtoms(List<StatsEvent> events);

    /**
     * Does the given package have permission to modify modes in the given user.
     */
    boolean isModesAccessAllowed(@UserIdInt int userId, String pkg);

    /**
     * Returns whether User CURRENT's policy state == STATE_HAS_PRIORITY_CHANNELS
     */
    boolean doesCurrentUserHavePriorityChannels();

    /**
     * Returns whether the current loaded consolidated policy allows channel breakthrough
     */
    boolean doesCurrentUserAllowPriorityChannelBreakthrough();
}
