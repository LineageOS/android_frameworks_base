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

package com.android.server.theming;

import static android.content.res.Flags.keepThemeSettingsNullOnBoot;

import android.Manifest;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.UserIdInt;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.theming.IThemeChangedCallback;
import android.content.theming.IThemeSettingsCallback;
import android.content.theming.ThemeInfo;
import android.content.theming.ThemeSettings;
import android.content.theming.ThemeStyle;
import android.graphics.Color;
import android.os.FabricatedOverlayInternal;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.UiModeManagerInternal;
import com.android.systemui.monet.ColorScheme;

import com.google.ux.material.libmonet.dynamiccolor.ColorSpec.SpecVersion;
import com.google.ux.material.libmonet.dynamiccolor.DynamicScheme.Platform;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Core logic implementation for the theming system.
 *
 * <p>This class handles the calculation of color schemes and notification management,
 * providing the functional base for the {@link ThemeManagerInternal} interface.
 */
@Hide
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public class ThemeManagerImpl implements ThemeManagerInternal, ThemeEventDispatcher {
    private static final String TAG = "ThemeManagerImpl";
    private static final String KEY_COLOR_PALETTE_VERSION = "global_color_palette_version";

    private final Context mContext;
    private final ThemeStateManager mStateManager;
    private final ThemeSettingsManager mThemeSettingsManager;
    private final ThemeOverlayHelper mOverlayHelper;
    private final ThemeEnvironment mEnvironment;
    private final ThemeWallpaperManager mWallpaperManager;
    private final SystemPropertiesReader mPropertyReader;

    private final ThemeUserLifecycle mUserLifecycle;
    private final ThemeEventObserver mEventObserver;

    private final AtomicBoolean mIsThemeReady = new AtomicBoolean(false);

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<RemoteCallbackList<IThemeSettingsCallback>> mSettingsListeners =
            new SparseArray<>();

    @GuardedBy("mLock")
    private final SparseArray<RemoteCallbackList<IThemeChangedCallback>> mThemeChangedListeners =
            new SparseArray<>();

    ThemeManagerImpl(Context context, ThemeSettingsManager themeSettingsManager,
            ThemeStateManager stateManager, ThemeOverlayHelper overlayHelper,
            ThemeEnvironment environment, ThemeWallpaperManager wallpaperManager,
            SystemPropertiesReader propertyReader, ThemeUserLifecycle userLifecycle,
            ThemeEventObserver eventObserver) {
        mContext = context;
        mStateManager = stateManager;
        mThemeSettingsManager = themeSettingsManager;
        mOverlayHelper = overlayHelper;
        mEnvironment = environment;
        mWallpaperManager = wallpaperManager;
        mPropertyReader = propertyReader;

        mUserLifecycle = userLifecycle;
        mEventObserver = eventObserver;
        mUserLifecycle.setDispatcher(this);
        mEventObserver.setDispatcher(this);
    }

    // API METHODS

    /**
     * {@inheritDoc}
     */
    @Override
    public FabricatedOverlayInternal generateDynamicColorOverlay(@UserIdInt int userId,
            @NonNull ThemeInfo options) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER,
                "ThemeManager: generateDynamicColorOverlay");
        try {
            ThemeInfo baseline = getUserThemeInfo(userId);
            if (baseline == null) return null;

            List<Color> newSeeds = Optional.ofNullable(options.seedColors).orElse(
                    baseline.seedColors);
            List<Integer> newSeedArbg = newSeeds.stream().map(Color::toArgb).toList();

            @ThemeStyle.Type int newStyle = Optional.ofNullable(options.style).orElse(
                    baseline.style);
            float newContrast = Optional.ofNullable(options.contrast).orElse(baseline.contrast);

            Platform platform;
            SpecVersion specVersion;

            try {
                platform = Platform.valueOf(baseline.platform);
                if (options.platform != null) {
                    try {
                        platform = Platform.valueOf(options.platform);
                    } catch (IllegalArgumentException e) {
                        Slog.w(TAG, "Invalid platform: " + options.platform, e);
                    }
                }

                specVersion = SpecVersion.valueOf(baseline.specVersion);
                if (options.specVersion != null) {
                    try {
                        specVersion = SpecVersion.valueOf(options.specVersion);
                    } catch (IllegalArgumentException e) {
                        Slog.w(TAG, "Invalid specVersion: " + options.specVersion, e);
                    }
                }
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid Baseline Object", e);
            }

            Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: Monet Calculation");
            ColorScheme newDarkScheme = new ColorScheme(newSeedArbg, true, newStyle, newContrast,
                    specVersion, platform);
            ColorScheme newLightScheme = new ColorScheme(newSeedArbg, false, newStyle, newContrast,
                    specVersion, platform);
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);

            if (mEnvironment.getConfig().platform() == Platform.WATCH) {
                newLightScheme = newDarkScheme;
            }

            return mOverlayHelper.createDynamicOverlay(newLightScheme, newDarkScheme, userId)
                    .getInternal();
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ThemeInfo getUserThemeInfo(int userId) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: getUserThemeInfo");
        try {
            if (mEnvironment.shouldIgnoreEventForUser(userId, "getUserThemeInfo")) return null;

            ThemeState state = mStateManager.getState(userId).getCurrentState();
            List<Color> colors = state.seedColors().stream().map(Color::valueOf).toList();
            return new ThemeInfo(colors, state.style(), state.contrast(),
                    mEnvironment.getConfig().specVersion().name(),
                    mEnvironment.getConfig().platform().name());
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean registerThemeSettingsCallback(@UserIdInt int userId,
            @androidx.annotation.NonNull IThemeSettingsCallback cb) {
        if (!mEnvironment.isManagedUser(userId)) {
            return false;
        }

        synchronized (mLock) {
            if (cb == null) return false;

            RemoteCallbackList<IThemeSettingsCallback> userListeners = mSettingsListeners.get(
                    userId);
            if (userListeners == null) {
                userListeners = new RemoteCallbackList<>();
                mSettingsListeners.put(userId, userListeners);
            }

            // Ensure settings are loaded into cache so there is a baseline for oldSettings
            getThemeSettings(userId);

            return userListeners.register(cb);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean unregisterThemeSettingsCallback(@UserIdInt int userId,
            @NonNull IThemeSettingsCallback cb) {
        if (!mEnvironment.isManagedUser(userId)) {
            return false;
        }

        synchronized (mLock) {
            RemoteCallbackList<IThemeSettingsCallback> userListeners = mSettingsListeners.get(
                    userId);

            if (userListeners == null) return false;

            boolean didRemove = userListeners.unregister(cb);

            if (userListeners.getRegisteredCallbackCount() == 0) {
                mSettingsListeners.remove(userId);
                // Deliberately keeping cache for future `oldSettings` baseline
            }

            return didRemove;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean registerThemeChangedCallback(@UserIdInt int userId,
            @NonNull IThemeChangedCallback callback) {
        if (!mEnvironment.isManagedUser(userId)) {
            return false;
        }

        synchronized (mLock) {
            RemoteCallbackList<IThemeChangedCallback> userListeners = mThemeChangedListeners.get(
                    userId);
            if (userListeners == null) {
                userListeners = new RemoteCallbackList<>();
                mThemeChangedListeners.put(userId, userListeners);
            }
            return userListeners.register(callback);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean unregisterThemeChangedCallback(@UserIdInt int userId,
            @NonNull IThemeChangedCallback cb) {
        if (!mEnvironment.isManagedUser(userId)) {
            return false;
        }


        synchronized (mLock) {
            RemoteCallbackList<IThemeChangedCallback> userListeners = mThemeChangedListeners.get(
                    userId);

            if (userListeners == null) return false;

            boolean didRemove = userListeners.unregister(cb);

            if (userListeners.getRegisteredCallbackCount() == 0) {
                mThemeChangedListeners.remove(userId);
            }
            return didRemove;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean updateThemeSettings(@UserIdInt int userId, ThemeSettings newSettings) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: updateThemeSettings");
        try {
            if (mEnvironment.shouldIgnoreEventForUser(userId, "updateThemeSettings")) return false;

            if (!mEnvironment.getConfig().systemWideStyles().contains(newSettings.themeStyle())) {
                Slog.w(TAG, "Requested ThemeStyle " + newSettings.themeStyle()
                        + " is not in the allow-list.");
                return false;
            }

            // If the client requested Auto, we must resolve the wallpaper seeds before saving.
            if (newSettings.isWallpaperSeed()) {
                int requiredSeeds = newSettings.themeStyle() == ThemeStyle.CMF ? 2 : 1;

                List<Color> wallpaperSeeds;
                if (newSettings.seedColors().isEmpty()) {
                    // Client wants system to extract seeds (True Auto).
                    wallpaperSeeds = mWallpaperManager.getSeedColors(userId, requiredSeeds);
                    if (wallpaperSeeds.isEmpty()) {
                        Slog.w(TAG,
                                "Wallpaper colors not suitable, falling back to device defaults.");
                        wallpaperSeeds = mThemeSettingsManager.createDefaultThemeSettings(userId)
                                .seedColors();
                    }
                } else {
                    // Client provided specific seeds from current wallpaper (Seed Hint).
                    // Builder already enforced requiredSeeds bounds.
                    wallpaperSeeds = newSettings.seedColors();
                }

                newSettings = ThemeSettings.createSettingsForService(
                        java.time.Instant.now(),
                        newSettings.themeStyle(),
                        true,
                        wallpaperSeeds);
            }

            ContentResolver resolver = mContext.createContextAsUser(UserHandle.of(userId),
                    Context.CONTEXT_IGNORE_SECURITY).getContentResolver();
            ThemeSettings oldSettings = mThemeSettingsManager.getSettings(userId, resolver);
            boolean success = mThemeSettingsManager.setSettings(userId, resolver, newSettings);
            if (success) {
                List<Integer> newSeedsArbg = newSettings.seedColors().stream()
                        .map(Color::toArgb).toList();
                mStateManager.onSeedColorChange(userId, newSeedsArbg, true);
                mStateManager.onStyleChange(userId, newSettings.themeStyle());
                notifySettingsChange(userId, oldSettings, newSettings);
            }
            return success;
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ThemeSettings getThemeSettings(@UserIdInt int userId) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: getThemeSettings");
        try {
            if (mEnvironment.shouldIgnoreEventForUser(userId, "getThemeSettings")) return null;

            return mThemeSettingsManager.getSettings(userId,
                    mContext.createContextAsUser(UserHandle.of(userId),
                            Context.CONTEXT_IGNORE_SECURITY).getContentResolver());
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ThemeSettings getThemeSettingsOrDefault(int userId) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: getThemeSettingsOrDefault");
        try {
            if (mEnvironment.shouldIgnoreEventForUser(userId, "getThemeSettingsOrDefault")) {
                return null;
            }

            return mThemeSettingsManager.getSettingsOrDefault(userId,
                    mContext.getContentResolver());
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * Checks if the user's theme relies on the home wallpaper and needs to wait for it.
     *
     * @param userId The ID of the user.
     * @return true if the current theme requires wallpaper colors for initialization.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public boolean requiresWallpaperForInitialization(int userId) {
        mThemeSettingsManager.initializeDefaults();

        ThemeSettings savedSettings = mThemeSettingsManager.getSettings(userId,
                mContext.getContentResolver());
        if (savedSettings != null) {
            return savedSettings.isWallpaperSeed();
        }

        ThemeSettings settings = mThemeSettingsManager.createDefaultThemeSettings(userId);
        return settings.isWallpaperSeed();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void resetThemeSettings(int userId) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "ThemeManager: resetThemeSettings");
        try {
            if (mEnvironment.shouldIgnoreEventForUser(userId, "resetThemeSettings")) return;

            ContentResolver resolver = mContext.createContextAsUser(UserHandle.of(userId),
                    Context.CONTEXT_IGNORE_SECURITY).getContentResolver();

            if (mThemeSettingsManager.resetSettings(userId, resolver)) {
                onThemeSettingsChanged(userId);
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getCurrentUserId() {
        return mEnvironment.getCurrentUserId();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dump(PrintWriter pw) {
        pw.println("--- " + TAG + " ---");
        mStateManager.dump(pw);
        pw.println("--- " + TAG + " ---");
    }

    // Internal Logic Methods

    /**
     * Initializes the theming system.
     * Can be called opportunistically (e.g. on wallpaper change) or when boot animation dismisses.
     *
     * @return {@code true} if a theme update was triggered; {@code false} otherwise.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @RequiresPermission(Manifest.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE)
    public boolean initializeThemingSystem() {
        if (!mEnvironment.isBooting()) return false;
        Slog.i(TAG, "Starting theming system initialization.");

        // 1. Resolve and store device-wide default settings
        mThemeSettingsManager.initializeDefaults();

        // 2. Cleanup legacy overlays
        mOverlayHelper.cleanupLegacyOverlays(
                Arrays.asList(mEnvironment.getConfig().legacyOverlays()));

        // 3. Load the current user theme data into memory (persistence/migration done internally)
        // Check Detailed info in Javadoc.
        mUserLifecycle.loadCurrentUserData();

        // 4. Resynchronize the active user ID cache. (Critical for HSUM)
        // Check Detailed info in Javadoc.
        mStateManager.resyncCurrentUserId();

        // 5. Force color evaluation for everyone (handles OTAs and initial boot).
        // If an update is needed, it will trigger it synchronously.
        boolean updateRequested = mStateManager.evaluateAllUsers(hasPaletteOutdated());

        // 6. Register steady-state listeners now that initial state is resolved.
        // We post this to ensure we don't hold any locks if these registrations
        // call back into other system services.
        BackgroundThread.getHandler().post(() -> {
            mUserLifecycle.registerListeners();
            mEventObserver.registerListeners();

            // 7. Mark environment as ready (Transitions isBooting from true -> false)
            mEnvironment.setBootingComplete(mUserLifecycle);
        });

        return updateRequested;
    }

    /**
     * Checks if the theme is correctly applied for the given user and signals ready if so.
     * Used by initialization helper.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public boolean checkAndSignalReady(int userId) {
        // Check if the overlay is correctly enabled in OMS
        boolean overlayEnabled = mOverlayHelper.isOverlayEnabled(userId);

        Slog.d(TAG,
                "checkAndSignalReady for user " + userId + ": overlayEnabled=" + overlayEnabled);

        // We trust the overlay manager's state. If the overlay is enabled, we are "ready"
        // even if the resources haven't finished invalidating across all processes.
        if (overlayEnabled) {
            onThemingSystemReady();
            return true;
        }
        return false;
    }

    /**
     * Marks the theming system as ready and notifies the Window Manager to proceed with
     * the boot sequence if it was waiting for themes to be applied.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onThemingSystemReady() {
        if (!mIsThemeReady.compareAndSet(false, true)) return;
        Slog.i(TAG, "Theming system initialization complete.");
    }

    /**
     * Notifies all registered listeners that the theme has changed for a specific user.
     *
     * @param userId The ID of a Full User for which the theme was changed.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void notifyThemeChanged(int userId) {
        final RemoteCallbackList<IThemeChangedCallback> userListeners;
        synchronized (mLock) {
            userListeners = mThemeChangedListeners.get(userId);
        }

        if (userListeners == null) {
            return;
        }

        synchronized (userListeners) {
            final int count = userListeners.beginBroadcast();
            ThemeInfo themeInfo = getUserThemeInfo(userId);
            try {
                for (int i = 0; i < count; i++) {
                    try {
                        userListeners.getBroadcastItem(i).onThemeChanged(themeInfo);
                    } catch (RemoteException e) {
                        // The RemoteCallbackList will take care of removing the dead listener.
                    }
                }
            } finally {
                userListeners.finishBroadcast();
            }
        }
    }

    /**
     * Notifies all registered listeners that the theme settings have changed for a specific user.
     *
     * @param userId      The ID of a Full User for which the theme settings were changed.
     * @param oldSettings The previous {@link ThemeSettings} before the change.
     * @param newSettings The new {@link ThemeSettings} after the change.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void notifySettingsChange(@UserIdInt int userId, ThemeSettings oldSettings,
            ThemeSettings newSettings) {
        final RemoteCallbackList<IThemeSettingsCallback> userListeners;
        synchronized (mLock) {
            userListeners = mSettingsListeners.get(userId);
        }

        if (userListeners == null) {
            return;
        }

        synchronized (userListeners) {
            final int count = userListeners.beginBroadcast();
            try {
                for (int i = 0; i < count; i++) {
                    try {
                        userListeners.getBroadcastItem(i).onSettingsChanged(
                                oldSettings, newSettings);
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Error while broadcasting settings changes", e);
                    }
                }
            } finally {
                userListeners.finishBroadcast();
            }
        }
    }

    /**
     * Called when a user is starting.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onUserStart(int userId) {
        if (mEnvironment.shouldIgnoreEventForUser(userId, "onUserStart", true)) {
            return;
        }

        ContentResolver resolver = mContext.createContextAsUser(UserHandle.of(userId),
                Context.CONTEXT_IGNORE_SECURITY).getContentResolver();

        ThemeSettings userSettings = mThemeSettingsManager.getSettings(userId, resolver);
        Slog.d(TAG,
                "onUserStart: initially loaded settings for user " + userId + " = " + userSettings);

        boolean isSetup = android.provider.Settings.Secure.getIntForUser(resolver,
                android.provider.Settings.Secure.USER_SETUP_COMPLETE, 0, userId) == 1;

        if (userSettings == null) {
            userSettings = mThemeSettingsManager.createDefaultThemeSettings(userId);
            Slog.d(TAG, "onUserStart: user " + userId
                    + " has no settings, using default settings = " + userSettings);
            if (!keepThemeSettingsNullOnBoot()) {
                mThemeSettingsManager.setSettings(userId, resolver, userSettings);
                Slog.d(TAG, "onUserStart: persisted default settings for user " + userId);
            }
        } else {
            userSettings = validateAndSyncWallpaperSeeds(userId, resolver, userSettings, null);
        }

        List<Integer> seedColors = userSettings.seedColors().stream().map(Color::toArgb).toList();

        UiModeManagerInternal uiModeManager = LocalServices.getService(UiModeManagerInternal.class);
        float contrast = uiModeManager != null ? uiModeManager.getContrast(userId) : 0f;

        mStateManager.onUserStart(UserHandle.of(userId), isSetup, seedColors, contrast,
                userSettings.themeStyle());
    }

    /**
     * Called when the device is locked.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onDeviceLocked() {
        mStateManager.onLockStateChange(true);
    }

    /**
     * Called when theme settings change.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onThemeSettingsChanged(int userId) {
        ContentResolver resolver = mContext.createContextAsUser(UserHandle.of(userId),
                Context.CONTEXT_IGNORE_SECURITY).getContentResolver();
        ThemeSettings oldSettings = mThemeSettingsManager.getSettings(userId, resolver);

        mThemeSettingsManager.invalidateCache(userId);
        ThemeSettings userSettings = mThemeSettingsManager.getSettingsOrDefault(userId, resolver);

        List<Integer> newSeeds = userSettings.seedColors().stream().map(Color::toArgb).toList();
        mStateManager.onSeedColorChange(userId, newSeeds, true);
        mStateManager.onStyleChange(userId, userSettings.themeStyle());
        notifySettingsChange(userId, oldSettings, userSettings);
    }

    /**
     * Called when wallpaper colors change.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onWallpaperColorsChanged(int userId, WallpaperColors colors,
            boolean fromForegroundApp) {
        ContentResolver resolver = mContext.createContextAsUser(UserHandle.of(userId),
                Context.CONTEXT_IGNORE_SECURITY).getContentResolver();
        ThemeSettings settings = mThemeSettingsManager.getSettingsOrDefault(userId, resolver);
        if (settings.isWallpaperSeed()) {
            if (mWallpaperManager.containsSeeds(colors, settings.seedColors())) {
                return;
            }
            ThemeSettings effectiveSettings = validateAndSyncWallpaperSeeds(userId, resolver,
                    settings, colors);
            List<Integer> truncatedSeeds = effectiveSettings.seedColors().stream().map(
                    Color::toArgb).toList();
            mStateManager.onSeedColorChange(userId, truncatedSeeds, fromForegroundApp);
        }
    }

    /**
     * Called when contrast changes.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onContrastChanged(int userId, float contrast) {
        mStateManager.onContrastChange(userId, contrast);
    }

    /**
     * Called when a profile is added.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onProfileAdded(int parentId, int profileId) {
        if (mEnvironment.shouldIgnoreEventForUser(parentId, "onProfileAdded")) {
            return;
        }
        mStateManager.onProfileAdd(parentId, profileId);
    }

    /**
     * Called when users switch.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onUserSwitching(int fromUserId, int toUserId) {
        if (mEnvironment.shouldIgnoreEventForUser(toUserId, "onUserSwitching")) {
            return;
        }
        mStateManager.onUserSwitching(fromUserId, toUserId);
    }

    /**
     * Called when a user stops.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public void onUserStopped(int userId) {
        synchronized (mLock) {
            mSettingsListeners.remove(userId);
            mThemeChangedListeners.remove(userId);
        }
        mThemeSettingsManager.onUserStopped(userId);
        mStateManager.onUserStopped(userId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public boolean isUserLoaded(int userId) {
        return mStateManager.hasState(userId);
    }

    /**
     * Validates that wallpaper-sourced settings contain seeds present in the current wallpaper.
     * If the seeds are missing or no longer exist in the wallpaper, extracts fresh fallback seeds
     * and persists the updated settings to disk.
     */
    private ThemeSettings validateAndSyncWallpaperSeeds(int userId, ContentResolver resolver,
            ThemeSettings settings, @Nullable WallpaperColors colors) {
        // 1. Gather facts & assumptions
        boolean isPreset = !settings.isWallpaperSeed();
        List<Color> savedSeeds = settings.seedColors();
        boolean hasSavedSeeds = !savedSeeds.isEmpty();

        WallpaperColors wallpaperColors = colors != null ? colors
                : mWallpaperManager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM, userId);
        boolean hasWallpaperColors = wallpaperColors != null;

        boolean savedSeedsMatchWallpaper = hasSavedSeeds && hasWallpaperColors
                && mWallpaperManager.containsSeeds(wallpaperColors, savedSeeds);

        int requiredSeeds = ThemeStyle.getRequiredSeedCount(settings.themeStyle());
        List<Color> extractedSeeds = hasWallpaperColors
                ? mWallpaperManager.resolveSeedColors(wallpaperColors, requiredSeeds)
                : List.of();
        boolean hasExtractedSeeds = !extractedSeeds.isEmpty();

        // 2. Single fallback chain
        ThemeSettings effectiveSettings;
        if (isPreset) {
            logEffectiveSeeds(savedSeeds, "User " + userId + " is using preset seed colors");
            effectiveSettings = settings;
        } else if (savedSeedsMatchWallpaper) {
            logEffectiveSeeds(savedSeeds, "User " + userId + " is using saved wallpaper seeds");
            effectiveSettings = settings;
        } else if (hasExtractedSeeds) {
            logEffectiveSeeds(extractedSeeds, "User " + userId + " is using wallpaper seeds");
            effectiveSettings = ThemeSettings.createSettingsForService(
                    java.time.Instant.now(), settings.themeStyle(), true, extractedSeeds);
        } else if (hasSavedSeeds) {
            logEffectiveSeeds(savedSeeds,
                    "User " + userId + "'s wallpaper colors unavailable, using saved seed colors");
            effectiveSettings = settings;
        } else {
            effectiveSettings = mThemeSettingsManager.createDefaultThemeSettings(userId);
            logEffectiveSeeds(effectiveSettings.seedColors(),
                    "User " + userId + " is using device default settings");
        }

        // 3. Persist and notify if settings changed
        if (!settings.equals(effectiveSettings)) {
            if (mThemeSettingsManager.setSettings(userId, resolver, effectiveSettings)) {
                notifySettingsChange(userId, settings, effectiveSettings);
            }
            mThemeSettingsManager.invalidateDefaults();
        }

        return effectiveSettings;
    }

    private void logEffectiveSeeds(List<Color> seedColors, String reason) {
        List<String> hexColors = seedColors.stream().map(
                c -> String.format("#%08X", c.toArgb())).toList();
        Slog.d(TAG, "getEffectiveSeedColors: " + reason + " " + hexColors);
    }

    private boolean hasPaletteOutdated() {
        String storedVersion = Settings.Global.getString(mContext.getContentResolver(),
                KEY_COLOR_PALETTE_VERSION);
        String currentVersion = mPropertyReader.get("ro.build.date.utc", null);

        if (TextUtils.isEmpty(currentVersion)) {
            Slog.i(TAG, "Palette version missing. Refreshing overlays");
            return true;
        }

        if (storedVersion != null && Objects.equals(storedVersion, currentVersion)) {
            return false;
        }

        Slog.i(TAG, "Palette version bumped from " + storedVersion + " to " + currentVersion);
        Settings.Global.putString(mContext.getContentResolver(), KEY_COLOR_PALETTE_VERSION,
                currentVersion);
        return true;
    }
}
