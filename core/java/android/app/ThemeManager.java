/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.annotation.CallbackExecutor;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.annotation.WorkerThread;
import android.content.Context;
import android.content.om.FabricatedOverlay;
import android.content.theming.IThemeChangedCallback;
import android.content.theming.IThemeManager;
import android.content.theming.IThemeSettingsCallback;
import android.content.theming.ThemeInfo;
import android.content.theming.ThemeSettings;
import android.graphics.Color;
import android.os.Binder;
import android.os.FabricatedOverlayInternalEntry;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import android.util.TypedValue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;


/**
 * Provides access to the system Theme Service.
 *
 * <p>This class allows applications to interact with the system's Theme Service, enabling them to
 * register for theme settings change notifications, update theme settings, and retrieve the
 * current theme settings.
 *
 * <p>Theme Settings are managed on a per-user basis. This means that all operations performed
 * through this class are scoped to the user associated with the context from which this
 * {@link ThemeManager} instance was obtained.
 *
 * <p>To obtain an instance of this class, use {@link Context#getSystemService(Class)} with
 * {@link ThemeManager}.
 */
@Hide
@SystemService(Context.THEME_SERVICE)
@FlaggedApi(android.server.Flags.FLAG_ENABLE_THEME_SERVICE)
public class ThemeManager {
    private final IThemeManager mService;

    private final Map<OnThemeSettingsChangedListener, ThemeSettingsCallbackWrapper>
            mSettingsCallbacks = new HashMap<>();
    private final Map<OnThemeChangedListener, ThemeChangedCallbackWrapper>
            mThemeCallbacks = new HashMap<>();

    @Hide
    public ThemeManager(IThemeManager service) {
        mService = service;
    }

    /**
     * Listener for monitoring changes to the theme settings.
     */
    @Hide
    public interface OnThemeSettingsChangedListener {
        /**
         * Called when the theme settings have changed.
         *
         * @param oldSettings The previous theme settings.
         * @param newSettings The new theme settings.
         */
        void onThemeSettingsChanged(@Nullable ThemeSettings oldSettings,
                @Nullable ThemeSettings newSettings);
    }

    /**
     * Listener for monitoring changes to the active theme info.
     */
    @Hide
    public interface OnThemeChangedListener {
        /**
         * Called when the active theme has changed.
         *
         * @param themeInfo The new theme info.
         */
        void onThemeChanged(@NonNull ThemeInfo themeInfo);
    }

    private static class ThemeSettingsCallbackWrapper extends IThemeSettingsCallback.Stub {
        private final Executor mExecutor;
        private final OnThemeSettingsChangedListener mListener;

        ThemeSettingsCallbackWrapper(@NonNull Executor executor,
                @NonNull OnThemeSettingsChangedListener listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onSettingsChanged(ThemeSettings oldSettings, ThemeSettings newSettings) {
            final long identity = Binder.clearCallingIdentity();
            try {
                mExecutor.execute(() -> mListener.onThemeSettingsChanged(oldSettings, newSettings));
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    private static class ThemeChangedCallbackWrapper extends IThemeChangedCallback.Stub {
        private final Executor mExecutor;
        private final OnThemeChangedListener mListener;

        ThemeChangedCallbackWrapper(@NonNull Executor executor,
                @NonNull OnThemeChangedListener listener) {
            mExecutor = executor;
            mListener = listener;
        }

        @Override
        public void onThemeChanged(ThemeInfo themeInfo) {
            final long identity = Binder.clearCallingIdentity();
            try {
                mExecutor.execute(() -> mListener.onThemeChanged(
                        Objects.requireNonNull(themeInfo)));
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    /**
     * Generates a {@link FabricatedOverlay} of dynamic color resources based on the current
     * user's theme, with optional overrides.
     *
     * <p>This method uses the current user's theme settings as a baseline. Any non-null
     * properties in the provided {@code options} object will override the corresponding values
     * from the user's theme.
     *
     * <p>The returned overlay contains dynamic color pairs (e.g.,
     * {@code system_primary_dark} and {@code system_primary_light}) that enable the use of
     * dynamic colors like {@code ?attr/materialColorPrimary}.
     *
     * <p><strong>Note:</strong> This method performs binder IPC and heavy resource
     * generation. It can take several milliseconds to complete and must
     * <strong>never</strong> be called on the Main (UI) thread.
     *
     * @param options A {@link ThemeInfo} object containing properties to override the current
     *                user's theme. If a property is {@code null}, the value from the user's
     *                current theme settings is used.
     * @return A {@link FabricatedOverlay} object representing the generated color resources.
     */
    @Hide
    @WorkerThread
    public FabricatedOverlay generateDynamicColorOverlay(ThemeInfo options) {
        // TODO (b/531109563): Re-enable this check.
        // if (Looper.myLooper() == Looper.getMainLooper()) {
        //     Log.wtf("ThemeManager",
        //             "generateDynamicColorOverlay must not be called on the main thread");
        // }
        try {
            return new FabricatedOverlay(mService.generateDynamicColorOverlay(options));
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the current theme information for the calling user.
     *
     * @return A {@link ThemeInfo} object with the current theme settings, or {@code null} if the
     * theming service is not yet fully initialized (e.g., during early boot).
     */
    @Hide
    @Nullable
    public ThemeInfo getUserThemeInfo() {
        try {
            return mService.getUserThemeInfo();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Adds a listener to receive notifications of theme settings changes.
     *
     * @param executor The executor on which the listener will be called.
     * @param listener The listener to register.
     */
    @Hide
    public void addOnThemeSettingsChangedListener(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OnThemeSettingsChangedListener listener) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(listener);
        synchronized (mSettingsCallbacks) {
            if (mSettingsCallbacks.containsKey(listener)) {
                return;
            }
            ThemeSettingsCallbackWrapper wrapper =
                    new ThemeSettingsCallbackWrapper(executor, listener);
            try {
                if (mService.registerThemeSettingsCallback(wrapper)) {
                    mSettingsCallbacks.put(listener, wrapper);
                }
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Removes a previously added theme settings change listener.
     *
     * @param listener The listener to unregister.
     */
    @Hide
    public void removeOnThemeSettingsChangedListener(
            @NonNull OnThemeSettingsChangedListener listener) {
        Objects.requireNonNull(listener);
        synchronized (mSettingsCallbacks) {
            ThemeSettingsCallbackWrapper wrapper = mSettingsCallbacks.remove(listener);
            if (wrapper == null) {
                return;
            }
            try {
                mService.unregisterThemeSettingsCallback(wrapper);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Adds a listener for theme changed events.
     *
     * @param executor The executor on which the listener will be called.
     * @param listener The listener to add.
     */
    @Hide
    public void addOnThemeChangedListener(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull OnThemeChangedListener listener) {
        Objects.requireNonNull(executor);
        Objects.requireNonNull(listener);
        synchronized (mThemeCallbacks) {
            if (mThemeCallbacks.containsKey(listener)) {
                return;
            }
            ThemeChangedCallbackWrapper wrapper =
                    new ThemeChangedCallbackWrapper(executor, listener);
            try {
                mService.registerThemeChangedCallback(wrapper);
                mThemeCallbacks.put(listener, wrapper);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }

    /**
     * Removes a listener for theme changed events.
     *
     * @param listener The listener to remove.
     */
    @Hide
    public void removeOnThemeChangedListener(@NonNull OnThemeChangedListener listener) {
        Objects.requireNonNull(listener);
        synchronized (mThemeCallbacks) {
            ThemeChangedCallbackWrapper wrapper = mThemeCallbacks.remove(listener);
            if (wrapper == null) {
                return;
            }
            try {
                mService.unregisterThemeChangedCallback(wrapper);
            } catch (RemoteException e) {
                throw e.rethrowFromSystemServer();
            }
        }
    }



    /**
     * Updates the theme settings for the current user.
     *
     * <p>This method allows clients to update the theme settings for the current user.
     * The provided {@link ThemeSettings} object must contain the complete new theme settings.
     * Use the {@link ThemeSettings#builder()} step-builder to construct valid
     * {@link ThemeSettings} objects.
     *
     * <p><strong>Note:</strong> This method performs binder IPC and triggers heavy
     * resource rebuilding and process restarts. It can be very slow and must
     * <strong>never</strong> be called on the Main (UI) thread.
     *
     * @param newSettings The {@link ThemeSettings} object containing the new theme settings.
     * @return {@code true} if the settings were successfully updated, {@code false} otherwise.
     */
    @Hide
    @WorkerThread
    @RequiresPermission(android.Manifest.permission.UPDATE_THEME_SETTINGS)
    public boolean updateThemeSettings(@NonNull ThemeSettings newSettings) {
        // TODO (b/531109563): Re-enable this check.
        // if (Looper.myLooper() == Looper.getMainLooper()) {
        //     Log.wtf("ThemeManager", "updateThemeSettings must not be called on the main thread");
        // }
        try {
            return mService.updateThemeSettings(newSettings);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the theme settings for the current user.
     *
     * <p>This method allows clients to retrieve the current theme settings the calling user.
     *
     * @return The {@link ThemeSettings} object containing the current theme settings,
     * or {@code null} if an error occurs, no settings are found, or the service is not yet ready.
     */
    @Hide
    @Nullable
    public ThemeSettings getThemeSettings() {
        try {
            return mService.getThemeSettings();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the theme settings for the current user, or the system default if none is set.
     *
     * <p>This method allows clients to retrieve the current theme settings for the calling user.
     * If no theme has been explicitly set, it returns a system-generated default. This method
     * will never return {@code null}.
     *
     * @return The non-null {@link ThemeSettings} object containing the current or default theme
     * settings.
     */
    @Hide
    @NonNull
    public ThemeSettings getThemeSettingsOrDefault() {
        try {
            return mService.getThemeSettingsOrDefault();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Generates a map of color resources based on the provided FabricatedOverlay.
     *
     * @param fabricatedOverlay A {@link FabricatedOverlay} to extract color names and values from
     * @return A map where keys are color resource names (e.g., "android:color/system_accent1_100")
     * and values are the corresponding {@link Color} objects.
     */
    @Hide
    public static Map<String, Color> extractColorPairs(FabricatedOverlay fabricatedOverlay) {
        final List<FabricatedOverlayInternalEntry> colorEntries = fabricatedOverlay.getEntries(
                TypedValue.TYPE_INT_COLOR_ARGB8,
                TypedValue.TYPE_INT_COLOR_RGB8,
                TypedValue.TYPE_INT_COLOR_ARGB4,
                TypedValue.TYPE_INT_COLOR_RGB4);

        final Map<String, Color> colorMap = new HashMap<>();
        for (FabricatedOverlayInternalEntry entry : colorEntries) {
            colorMap.put(entry.resourceName, Color.valueOf(entry.data));
        }
        return colorMap;
    }
}