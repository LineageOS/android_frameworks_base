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

package android.service.personalcontext;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.annotation.UserIdInt;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import android.service.personalcontext.understander.ContextUnderstanderService;
import android.text.TextUtils;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Helper class to manage the secure settings for enabled understander components.
 */
@SystemApi
@FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public class UnderstanderSettings {
    private static final String TAG = "UnderstanderSettings";

    private final Context mContext;

    /**
     * Creates a new UnderstanderSettings.
     *
     * @param context The context.
     */
    public UnderstanderSettings(@NonNull Context context) {
        mContext = context;
    }

    @Hide
    public static final class EnabledUnderstander {
        private final ComponentName mComponentName;
        private final @PersonalContextManager.UnderstanderType int mType;

        public EnabledUnderstander(ComponentName componentName,
                @PersonalContextManager.UnderstanderType int type) {
            mComponentName = componentName;
            mType = type;
        }

        public ComponentName getComponentName() {
            return mComponentName;
        }

        public @PersonalContextManager.UnderstanderType int getType() {
            return mType;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof EnabledUnderstander)) return false;
            EnabledUnderstander that = (EnabledUnderstander) o;
            return mType == that.mType && Objects.equals(mComponentName, that.mComponentName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mComponentName, mType);
        }
    }

    private List<EnabledUnderstander> getUnderstandersFromSettings(
            String settingsKey, @UserIdInt int userId) {
        final String setting = Settings.Secure.getStringForUser(
                mContext.getContentResolver(),
                settingsKey,
                userId);
        return getUnderstandersFromSetting(setting);
    }

    private static List<EnabledUnderstander> getUnderstandersFromSetting(String setting) {
        return deserializeUnderstanders(setting);
    }

    /**
     * Parses the raw settings string of enabled understanders into a list of component names.
     */
    @Hide
    @NonNull
    public static List<ComponentName> getComponentsFromSetting(@Nullable String setting) {
        final List<EnabledUnderstander> understanders = deserializeUnderstanders(setting);
        final List<ComponentName> components = new ArrayList<>(understanders.size());
        for (EnabledUnderstander eu : understanders) {
            components.add(eu.getComponentName());
        }
        return Collections.unmodifiableList(components);
    }

    private static List<EnabledUnderstander> deserializeUnderstanders(String setting) {
        if (setting == null) {
            return Collections.emptyList();
        }
        final List<EnabledUnderstander> components = new ArrayList<>();
        for (String component : setting.split(":")) {
            if (!TextUtils.isEmpty(component)) {
                final String[] parts = component.split("#");
                ComponentName componentName = ComponentName.unflattenFromString(parts[0]);
                if (componentName != null) {
                    int type = PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN;
                    if (parts.length > 1) {
                        try {
                            type = Integer.parseInt(parts[1]);
                        } catch (NumberFormatException e) {
                            Slog.w(TAG, "Failed to parse understander type from: " + component, e);
                        }
                    }
                    components.add(new EnabledUnderstander(componentName, type));
                }
            }
        }
        return Collections.unmodifiableList(components);
    }

    private static String serializeUnderstanders(List<EnabledUnderstander> understanders) {
        final List<String> entries = new ArrayList<>();
        for (EnabledUnderstander eu : understanders) {
            entries.add(eu.getComponentName().flattenToString() + "#" + eu.getType());
        }
        return String.join(":", entries);
    }

    /**
     * Returns the list of enabled understander components for the given user.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getEnabledUnderstanders(@UserIdInt int userId) {
        return getUnderstandersFromSettings(
                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS, userId);
    }

    /**
     * Returns whether the given understander component is enabled for the given user.
     *
     * @param componentName The component name of the understander.
     * @param userId The user ID.
     * @return {@code true} if the understander is enabled, {@code false} otherwise.
     */
    @SystemApi
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public boolean isUnderstanderEnabled(
            @NonNull ComponentName componentName, @UserIdInt int userId) {
        final List<EnabledUnderstander> enabled = getEnabledUnderstanders(userId);
        for (EnabledUnderstander eu : enabled) {
            if (eu.getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sets whether the given understander component is enabled for the given user.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean setUnderstanderEnabled(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            boolean enabled,
            @UserIdInt int userId) {
        final List<EnabledUnderstander> enabledUnderstanders = getEnabledUnderstanders(userId);

        final List<EnabledUnderstander> updatedList = new ArrayList<>(enabledUnderstanders);
        EnabledUnderstander existingEntry = null;
        for (EnabledUnderstander eu : updatedList) {
            if (eu.getComponentName().equals(componentName)) {
                existingEntry = eu;
                break;
            }
        }
        final boolean isAlreadyEnabled = existingEntry != null;

        if (enabled) {
            final EnabledUnderstander newEntry = new EnabledUnderstander(componentName, type);
            if (isAlreadyEnabled) {
                if (existingEntry.equals(newEntry)) {
                    return false;
                }
                updatedList.remove(existingEntry);
            }
            updatedList.add(newEntry);
            addToPreviouslyEnabledUnderstanders(componentName, type, userId);
        } else {
            if (!isAlreadyEnabled) {
                return false;
            }
            updatedList.remove(existingEntry);
        }

        final String newSetting = serializeUnderstanders(updatedList);
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS,
                newSetting,
                userId);

        Slog.i(TAG, "Updated enabled understanders: " + newSetting
                + " (user " + userId + ")");
        return true;
    }

    /**
     * Returns the list of previously enabled understander components for the given user.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getPreviouslyEnabledUnderstanders(@UserIdInt int userId) {
        return getUnderstandersFromSettings(
                Settings.Secure.PERSONAL_CONTEXT_PREVIOUSLY_ENABLED_UNDERSTANDER_COMPONENTS,
                userId);
    }

    /**
     * Returns whether the given understander component was previously enabled for the given user.
     */
    @Hide
    public boolean isUnderstanderPreviouslyEnabled(
            @NonNull ComponentName componentName, @UserIdInt int userId) {
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders(userId);
        for (EnabledUnderstander eu : previouslyEnabled) {
            if (eu.getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    private void addToPreviouslyEnabledUnderstanders(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            @UserIdInt int userId) {
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders(userId);

        final List<EnabledUnderstander> updatedList = new ArrayList<>(previouslyEnabled);
        EnabledUnderstander existingEntry = null;
        for (EnabledUnderstander eu : updatedList) {
            if (eu.getComponentName().equals(componentName)) {
                existingEntry = eu;
                break;
            }
        }

        final EnabledUnderstander newEntry = new EnabledUnderstander(componentName, type);
        if (existingEntry != null) {
            if (existingEntry.equals(newEntry)) {
                return;
            }
            updatedList.remove(existingEntry);
        }
        updatedList.add(newEntry);

        final String newSetting = serializeUnderstanders(updatedList);
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_PREVIOUSLY_ENABLED_UNDERSTANDER_COMPONENTS,
                newSetting,
                userId);

        Slog.i(TAG, "Updated previously enabled understanders: " + newSetting
                + " (user " + userId + ")");
    }

    /**
     * Finds the personal context understander component associated with an application and returns
     * its component name.
     *
     * @param pm A PackageManager from which the services can be queried.
     * @param applicationInfo The {@link ApplicationInfo} of the application.
     * @return the ComponentName of the understander service, or {@code null} if none is
     *         specified or query fails.
     */
    @SystemApi
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @Nullable
    public static ComponentName getUnderstanderFromApplicationInfo(
            @NonNull PackageManager pm, @NonNull ApplicationInfo applicationInfo) {
        Objects.requireNonNull(pm, "pm cannot be null");
        Objects.requireNonNull(applicationInfo, "applicationInfo cannot be null");
        if (!android.service.personalcontext.Flags.allowUnderstanderRegistration()) {
            return null;
        }
        Intent intent = new Intent(
                ContextUnderstanderService.SERVICE_INTERFACE);
        intent.setPackage(applicationInfo.packageName);
        List<ResolveInfo> services = pm.queryIntentServices(intent, 0);
        if (services == null || services.isEmpty()) {
            return null;
        }
        for (ResolveInfo resolveInfo : services) {
            ServiceInfo si = resolveInfo.serviceInfo;
            if (si != null) {
                return new ComponentName(si.packageName, si.name);
            }
        }
        return null;
    }

    /**
     * Clears the list of enabled understanders for the given user.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearEnabledUnderstanders(@UserIdInt int userId) {
        mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS,
                "clearEnabledUnderstanders requires MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS");
        final List<EnabledUnderstander> enabled = getEnabledUnderstanders(userId);
        if (enabled.isEmpty()) {
            return false;
        }
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS,
                "",
                userId);
        Slog.i(TAG, "Cleared enabled understanders (user " + userId + ")");
        return true;
    }

    /**
     * Clears the list of previously enabled understanders for the given user.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearPreviouslyEnabledUnderstanders(@UserIdInt int userId) {
        mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS,
                "clearPreviouslyEnabledUnderstanders requires "
                        + "MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS");
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders(userId);
        if (previouslyEnabled.isEmpty()) {
            return false;
        }
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_PREVIOUSLY_ENABLED_UNDERSTANDER_COMPONENTS,
                "",
                userId);
        Slog.i(TAG, "Cleared previously enabled understanders (user " + userId + ")");
        return true;
    }
}
