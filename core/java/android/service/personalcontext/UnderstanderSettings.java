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
import android.app.personalcontext.PersonalContextManager;
import android.content.ComponentName;
import android.content.Context;

import java.util.List;
import java.util.Objects;

/**
 * Helper class to manage the secure settings for enabled understander components.
 */
@SystemApi
@FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public class UnderstanderSettings {

    private final android.app.personalcontext.UnderstanderSettings mDelegate;

    /**
     * Creates a new UnderstanderSettings.
     *
     * @param context The context.
     */
    public UnderstanderSettings(@NonNull Context context) {
        mDelegate = new android.app.personalcontext.UnderstanderSettings(context);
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

    /**
     * Returns the list of enabled understander components.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getEnabledUnderstanders() {
        return mDelegate.getEnabledUnderstanders().stream()
                .map(eu -> new EnabledUnderstander(eu.getComponentName(), eu.getType()))
                .toList();
    }

    /**
     * Returns the list of enabled understander component names.
     */
    @Hide
    @NonNull
    public List<ComponentName> getEnabledUnderstanderComponentNames() {
        return mDelegate.getEnabledUnderstanderComponentNames();
    }

    /**
     * Returns whether the given understander component is enabled.
     *
     * @param componentName The component name of the understander.
     * @return {@code true} if the understander is enabled, {@code false} otherwise.
     */
    @SystemApi
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public boolean isUnderstanderEnabled(@NonNull ComponentName componentName) {
        return mDelegate.isUnderstanderEnabled(componentName);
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
        return mDelegate.setUnderstanderEnabled(componentName, type, enabled);
    }

    /**
     * Returns the list of previously enabled understander components.
     */
    @Hide
    @NonNull
    public List<EnabledUnderstander> getPreviouslyEnabledUnderstanders() {
        return mDelegate.getPreviouslyEnabledUnderstanders().stream()
                .map(eu -> new EnabledUnderstander(eu.getComponentName(), eu.getType()))
                .toList();
    }

    /**
     * Returns whether the given understander component was previously enabled.
     */
    @Hide
    public boolean isUnderstanderPreviouslyEnabled(@NonNull ComponentName componentName) {
        return mDelegate.isUnderstanderPreviouslyEnabled(componentName);
    }

    /**
     * Finds the personal context understander component associated with a package and returns
     * its component name. If multiple understander services are found in the package, the first
     * one is returned (the system enforces a guarantee that there is at most one understander
     * per package).
     *
     * @param packageName The package name of the application.
     * @return the ComponentName of the understander service, or {@code null} if none is
     *         specified or query fails.
     */
    @SystemApi
    @FlaggedApi(android.service.personalcontext.Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @Nullable
    public ComponentName getUnderstanderFromPackage(@NonNull String packageName) {
        return mDelegate.getUnderstanderFromPackage(packageName);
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
        return mDelegate.getUnderstanderFromPackage(packageName, type);
    }

    /**
     * Clears the list of enabled understanders.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearEnabledUnderstanders() {
        return mDelegate.clearEnabledUnderstanders();
    }

    /**
     * Clears the list of previously enabled understanders.
     *
     * @return {@code true} if the setting was actually changed, {@code false} otherwise.
     */
    @Hide
    public boolean clearPreviouslyEnabledUnderstanders() {
        return mDelegate.clearPreviouslyEnabledUnderstanders();
    }
}
