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

package android.app.personalcontext;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Helper class to manage the secure settings for enabled understander components. */
@SystemApi
@FlaggedApi(android.service.personalcontext.Flags.FLAG_PUBLIC_APIS)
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

    private List<EnabledUnderstander> getUnderstandersFromSettings(String settingsKey) {
        final String setting = Settings.Secure.getStringForUser(
                mContext.getContentResolver(),
                settingsKey,
                mContext.getUserId());
        return getUnderstandersFromSetting(setting);
    }

    private static List<EnabledUnderstander> getUnderstandersFromSetting(String setting) {
        return deserializeUnderstanders(setting);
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

    /**
     * Serializes a list of {@link EnabledUnderstander}s into the setting string format:
     * {@code <component_name>#<type>:<component_name>#<type>...}
     *
     * @param understanders The list of {@link EnabledUnderstander}s to serialize.
     * @return The formatted colon-separated string.
     */
    private static String serializeUnderstanders(List<EnabledUnderstander> understanders) {
        final List<String> entries = new ArrayList<>();
        for (EnabledUnderstander eu : understanders) {
            entries.add(eu.getComponentName().flattenToString() + "#" + eu.getType());
        }
        return String.join(":", entries);
    }

    /**
     * Returns the list of enabled understander components.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getEnabledUnderstanders() {
        return getUnderstandersFromSettings(
                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS);
    }

    /**
     * Returns the list of enabled understander component names.
     */
    @Hide
    @NonNull
    public List<ComponentName> getEnabledUnderstanderComponentNames() {
        final List<EnabledUnderstander> enabled = getEnabledUnderstanders();
        final List<ComponentName> components = new ArrayList<>(enabled.size());
        for (EnabledUnderstander eu : enabled) {
            components.add(eu.getComponentName());
        }
        return Collections.unmodifiableList(components);
    }

    /**
     * Returns whether the given understander component is enabled.
     *
     * @param componentName The component name of the understander.
     * @return {@code true} if the understander is enabled, {@code false} otherwise.
     */
    @SystemApi
    public boolean isUnderstanderEnabled(@NonNull ComponentName componentName) {
        final List<EnabledUnderstander> enabled = getEnabledUnderstanders();
        for (EnabledUnderstander eu : enabled) {
            if (eu.getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sets whether the given understander component is enabled.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean setUnderstanderEnabled(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            boolean enabled) {
        final List<EnabledUnderstander> enabledUnderstanders = getEnabledUnderstanders();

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
            addToPreviouslyEnabledUnderstanders(componentName, type);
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
                mContext.getUserId());

        Slog.i(TAG, "Updated enabled understanders: " + newSetting
                + " (user " + mContext.getUserId() + ")");
        return true;
    }

    /**
     * Returns the list of previously enabled understander components.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getPreviouslyEnabledUnderstanders() {
        return getUnderstandersFromSettings(
                Settings.Secure.PERSONAL_CONTEXT_PREVIOUSLY_ENABLED_UNDERSTANDER_COMPONENTS);
    }

    /**
     * Returns whether the given understander component was previously enabled.
     */
    @Hide
    public boolean isUnderstanderPreviouslyEnabled(@NonNull ComponentName componentName) {
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders();
        for (EnabledUnderstander eu : previouslyEnabled) {
            if (eu.getComponentName().equals(componentName)) {
                return true;
            }
        }
        return false;
    }

    private void addToPreviouslyEnabledUnderstanders(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type) {
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders();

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
                mContext.getUserId());

        Slog.i(TAG, "Updated previously enabled understanders: " + newSetting
                + " (user " + mContext.getUserId() + ")");
    }

    /**
     * Finds the personal context understander component associated with a package and returns its
     * component name. If multiple understander services are found in the package, the first one is
     * returned (the system enforces a guarantee that there is at most one understander per
     * package).
     *
     * @param packageName The package name of the application.
     * @return the ComponentName of the understander service, or {@code null} if none is specified
     *     or query fails.
     */
    @SystemApi
    @Nullable
    public ComponentName getUnderstanderFromPackage(@NonNull String packageName) {
        // TODO(b/565064477): Update usages to call the two parameter variant. currently all
        // usages target agent understanders.
        return getUnderstanderFromPackage(
                packageName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
    }

    /**
     * Finds the personal context understander component associated with a package and understander
     * type, and returns its component name. If multiple understander services are found in the
     * package, the first one is returned (the system enforces a guarantee that there is at most
     * one understander per package).
     *
     * @param packageName The package name of the application.
     * @param type The understander type (e.g.
     *             {@link PersonalContextManager#UNDERSTANDER_TYPE_AGENT} or
     *             {@link PersonalContextManager#UNDERSTANDER_TYPE_OEM}).
     * @return the ComponentName of the understander service, or {@code null} if none is
     *         specified or query fails.
     */
    @Hide
    public ComponentName getUnderstanderFromPackage(
            @NonNull String packageName,
            @PersonalContextManager.UnderstanderType int type) {
        if (!android.service.personalcontext.Flags.publicApis()) {
            return null;
        }
        if (TextUtils.isEmpty(packageName)) {
            return null;
        }
        PackageManager pm = mContext.getPackageManager();
        if (pm == null) {
            return null;
        }
        Intent intent = new Intent(
                PersonalContextManager.CONTEXT_UNDERSTANDER_SERVICE_INTERFACE);
        intent.setPackage(packageName);
        List<ResolveInfo> services = pm.queryIntentServices(intent, 0);
        if (services == null || services.isEmpty()) {
            return null;
        }
        final PersonalContextManager pcm =
                mContext.getSystemService(PersonalContextManager.class);
        if (pcm == null) {
            return null;
        }
        for (ResolveInfo resolveInfo : services) {
            ServiceInfo si = resolveInfo.serviceInfo;
            if (si != null) {
                final ComponentName componentName =
                        new ComponentName(si.packageName, si.name);
                try {
                    if (pcm.isUnderstanderComponentAllowed(componentName, type)) {
                        return componentName;
                    }
                } catch (Exception e) {
                    Slog.w(TAG, "Failed to check if understander component is allowed via"
                            + " PersonalContextManager", e);
                }
            }
        }
        return null;
    }

    /**
     * Clears the list of enabled understanders.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearEnabledUnderstanders() {
        mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS,
                "clearEnabledUnderstanders requires MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS");
        final List<EnabledUnderstander> enabled = getEnabledUnderstanders();
        if (enabled.isEmpty()) {
            return false;
        }
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS,
                "",
                mContext.getUserId());
        Slog.i(TAG, "Cleared enabled understanders (user " + mContext.getUserId() + ")");
        return true;
    }

    /**
     * Clears the list of previously enabled understanders.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearPreviouslyEnabledUnderstanders() {
        mContext.enforceCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS,
                "clearPreviouslyEnabledUnderstanders requires "
                        + "MANAGE_PERSONAL_CONTEXT_UNDERSTANDERS");
        final List<EnabledUnderstander> previouslyEnabled =
                getPreviouslyEnabledUnderstanders();
        if (previouslyEnabled.isEmpty()) {
            return false;
        }
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_PREVIOUSLY_ENABLED_UNDERSTANDER_COMPONENTS,
                "",
                mContext.getUserId());
        Slog.i(TAG, "Cleared previously enabled understanders (user " + mContext.getUserId() + ")");
        return true;
    }
}
