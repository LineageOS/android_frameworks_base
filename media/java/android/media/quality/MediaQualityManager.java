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

package android.media.quality;

import android.annotation.CallbackExecutor;
import android.annotation.ColorInt;
import android.annotation.FlaggedApi;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.content.Context;
import android.media.tv.flags.Flags;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.UserHandle;

import androidx.annotation.RequiresPermission;

import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Central system API to the overall media quality, which arbitrates interaction between
 * applications and media quality service.
 */
@FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW)
@SystemService(Context.MEDIA_QUALITY_SERVICE)
public final class MediaQualityManager {
    private static final String TAG = "MediaQualityManager";

    private final IMediaQualityManager mService;
    private final Context mContext;
    private final UserHandle mUserHandle;
    private final Object mPpLock = new Object();
    private final Object mSpLock = new Object();
    private final Object mAbLock = new Object();
    private final Object mApLock = new Object();
    // @GuardedBy("mPpLock")
    private final List<PictureProfileCallbackRecord> mPpCallbackRecords = new ArrayList<>();
    // @GuardedBy("mSpLock")
    private final List<SoundProfileCallbackRecord> mSpCallbackRecords = new ArrayList<>();
    // @GuardedBy("mAbLock")
    private final List<AmbientBacklightCallbackRecord> mAbCallbackRecords = new ArrayList<>();
    // @GuardedBy("mApLock")
    private final List<ActiveProcessingPictureListenerRecord> mApListenerRecords =
            new ArrayList<>();

    /**
     * A query option to include parameters in the profile. The default value is {@code false}.
     * @hide
     */
    public static final String OPTION_INCLUDE_PARAMETERS = "include_parameters";

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({AMBIENT_BACKLIGHT_EVENT_ENABLED, AMBIENT_BACKLIGHT_EVENT_DISABLED,
            AMBIENT_BACKLIGHT_EVENT_METADATA,
            AMBIENT_BACKLIGHT_EVENT_INTERRUPTED})
    public @interface AmbientBacklightEventTypes {}

    /**
     * Event type for ambient backlight events. The ambient backlight is enabled.
     * @hide
     */
    public static final int AMBIENT_BACKLIGHT_EVENT_ENABLED = 1;

    /**
     * Event type for ambient backlight events. The ambient backlight is disabled.
     * @hide
     */
    public static final int AMBIENT_BACKLIGHT_EVENT_DISABLED = 2;

    /**
     * Event type for ambient backlight events. The ambient backlight metadata is
     * available.
     * @hide
     */
    public static final int AMBIENT_BACKLIGHT_EVENT_METADATA = 3;

    /**
     * Event type for ambient backlight events. The ambient backlight event is
     * preempted by another application.
     * @hide
     */
    public static final int AMBIENT_BACKLIGHT_EVENT_INTERRUPTED = 4;


    /**
     * @hide
     */
    public MediaQualityManager(Context context, IMediaQualityManager service) {
        mContext = context;
        mUserHandle = context.getUser();
        mService = service;
        IPictureProfileCallback ppCallback = new IPictureProfileCallback.Stub() {
            @Override
            public void onPictureProfileAdded(String profileId, PictureProfile profile) {
                synchronized (mPpLock) {
                    for (PictureProfileCallbackRecord record : mPpCallbackRecords) {
                        record.postPictureProfileAdded(profileId, profile);
                    }
                }
            }
            @Override
            public void onPictureProfileUpdated(String profileId, PictureProfile profile) {
                synchronized (mPpLock) {
                    for (PictureProfileCallbackRecord record : mPpCallbackRecords) {
                        record.postPictureProfileUpdated(profileId, profile);
                    }
                }
            }
            @Override
            public void onPictureProfileRemoved(String profileId, PictureProfile profile) {
                synchronized (mPpLock) {
                    for (PictureProfileCallbackRecord record : mPpCallbackRecords) {
                        record.postPictureProfileRemoved(profileId, profile);
                    }
                }
            }
            @Override
            public void onParameterCapabilitiesChanged(
                    String profileId, List<ParameterCapability> caps) {
                synchronized (mPpLock) {
                    for (PictureProfileCallbackRecord record : mPpCallbackRecords) {
                        record.postParameterCapabilitiesChanged(profileId, caps);
                    }
                }
            }
            @Override
            public void onError(String profileId, int err) {
                synchronized (mPpLock) {
                    for (PictureProfileCallbackRecord record : mPpCallbackRecords) {
                        record.postError(profileId, err);
                    }
                }
            }
        };
        ISoundProfileCallback spCallback = new ISoundProfileCallback.Stub() {
            @Override
            public void onSoundProfileAdded(String profileId, SoundProfile profile) {
                synchronized (mSpLock) {
                    for (SoundProfileCallbackRecord record : mSpCallbackRecords) {
                        record.postSoundProfileAdded(profileId, profile);
                    }
                }
            }
            @Override
            public void onSoundProfileUpdated(String profileId, SoundProfile profile) {
                synchronized (mSpLock) {
                    for (SoundProfileCallbackRecord record : mSpCallbackRecords) {
                        record.postSoundProfileUpdated(profileId, profile);
                    }
                }
            }
            @Override
            public void onSoundProfileRemoved(String profileId, SoundProfile profile) {
                synchronized (mSpLock) {
                    for (SoundProfileCallbackRecord record : mSpCallbackRecords) {
                        record.postSoundProfileRemoved(profileId, profile);
                    }
                }
            }
            @Override
            public void onParameterCapabilitiesChanged(
                    String profileId, List<ParameterCapability> caps) {
                synchronized (mSpLock) {
                    for (SoundProfileCallbackRecord record : mSpCallbackRecords) {
                        record.postParameterCapabilitiesChanged(profileId, caps);
                    }
                }
            }
            @Override
            public void onError(String profileId, int err) {
                synchronized (mSpLock) {
                    for (SoundProfileCallbackRecord record : mSpCallbackRecords) {
                        record.postError(profileId, err);
                    }
                }
            }
        };
        IAmbientBacklightCallback abCallback = new IAmbientBacklightCallback.Stub() {
            @Override
            public void onAmbientBacklightEvent(AmbientBacklightEvent event) {
                synchronized (mAbLock) {
                    for (AmbientBacklightCallbackRecord record : mAbCallbackRecords) {
                        record.postAmbientBacklightEvent(event);
                    }
                }
            }
        };

        IActiveProcessingPictureListener apListener = new IActiveProcessingPictureListener.Stub() {
            @Override
            public void onActiveProcessingPicturesChanged(List<ActiveProcessingPicture> aps) {
                List<ActiveProcessingPicture> nonGlobal = new ArrayList<>();
                for (ActiveProcessingPicture ap : aps) {
                    if (!ap.isForGlobal()) {
                        nonGlobal.add(ap);
                    }
                }
                for (ActiveProcessingPictureListenerRecord record : mApListenerRecords) {
                    if (record.mIsGlobal) {
                        record.postActiveProcessingPicturesChanged(aps);
                    } else {
                        record.postActiveProcessingPicturesChanged(nonGlobal);
                    }
                }
            }
        };

        try {
            if (mService != null) {
                mService.registerPictureProfileCallback(ppCallback);
                mService.registerSoundProfileCallback(spCallback);
                mService.registerAmbientBacklightCallback(abCallback);
                mService.registerActiveProcessingPictureListener(apListener);
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a {@link PictureProfileCallback}.
     */
    public void registerPictureProfileCallback(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull PictureProfileCallback callback) {
        Preconditions.checkNotNull(callback);
        Preconditions.checkNotNull(executor);
        synchronized (mPpLock) {
            mPpCallbackRecords.add(new PictureProfileCallbackRecord(callback, executor));
        }
    }

    /**
     * Unregisters the existing {@link PictureProfileCallback}.
     */
    public void unregisterPictureProfileCallback(@NonNull final PictureProfileCallback callback) {
        Preconditions.checkNotNull(callback);
        synchronized (mPpLock) {
            for (Iterator<PictureProfileCallbackRecord> it = mPpCallbackRecords.iterator();
                    it.hasNext(); ) {
                PictureProfileCallbackRecord record = it.next();
                if (record.getCallback() == callback) {
                    it.remove();
                    break;
                }
            }
        }
    }

    /**
     * Gets picture profile by given profile type and name.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link PictureProfile#getParameters()} of the returned profile is an empty bundle.
     *
     * @param type the type of the profile.
     * @param name the name of the profile.
     * @param options the options of the query. {@code null} if default options are used.
     *
     * @return the corresponding picture profile if available; {@code null} if the name doesn't
     * exist.
     */
    @Nullable
    public PictureProfile getPictureProfile(
            @PictureProfile.ProfileType int type,
            @NonNull String name,
            @Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getPictureProfile(
                    type, name, includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Gets profiles that available to the given package.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link PictureProfile#getParameters()} of the returned profiles are empty bundles.
     *
     * @param packageName the package name of the profiles.
     * @param options the options of the query. {@code null} if default options are used.
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public List<PictureProfile> getPictureProfilesByPackage(
            @NonNull String packageName, @Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getPictureProfilesByPackage(
                    packageName, includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets profiles that available to the caller.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link PictureProfile#getParameters()} of the returned profiles are empty bundles.
     *
     * @param options the options of the query. {@code null} if default options are used.
     * @return the corresponding picture profile if available; {@code null} if the name doesn't
     * exist.
     */
    @NonNull
    public List<PictureProfile> getAvailablePictureProfiles(@Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getAvailablePictureProfiles(includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get the default profile of the application.
     *
     * @return PictureProfile the default profile of the application.
     *
     * @see PictureProfile
     *
     * @hide
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @Nullable
    public PictureProfile getDefaultPictureProfile() {
        try {
            return mService.getDefaultPictureProfile();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Sets preferred default picture profile.
     *
     * @param pictureProfileId the ID of the default profile. {@code null} to unset the default
     *                         profile.
     * @return {@code true} if it's set successfully; {@code false} otherwise.
     *
     * @see PictureProfile#getProfileId()
     *
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public boolean setDefaultPictureProfile(@Nullable String pictureProfileId) {
        try {
            return mService.setDefaultPictureProfile(pictureProfileId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Set the color for the "color mute" feature.
     * <p> The selected color will be displayed when the color mute feature is enabled,
     * and in the absence of a signal for the display.
     *
     * @param color The ARGB color to be set.
     *
     * @see #setColorMuteEnabled(boolean)
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void setMutedColor(@ColorInt int color) {
        try {
            mService.setMutedColor(color, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets whether color mute is enabled.
     *
     * <p>This feature enables the display of a colored screen in the absence of a signal to
     * display. The color can be configured by {@link #setMutedColor(int)}.
     *
     * @param enable Whether color mute is enabled.
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void setColorMuteEnabled(boolean enable) {
        try {
            mService.setColorMuteEnabled(enable, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the static equalizer capabilities of the device.
     *
     * <p>This includes information like the supported gain range (min/max levels) and the
     * center frequencies of all available equalizer bands. This information is static and
     * is not expected to change at runtime.
     *
     * @return An {@link EqualizerCapabilities} object describing the hardware's equalizer
     *         capabilities, or {@code null} if the information is not available.
     * @throws SecurityException if the caller does not have the required permission.
     *
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    @Nullable
    public EqualizerCapabilities getEqualizerCapabilities() {
        try {
            // The mService is the binder object pointing to the MediaQualityService.
            // The userId is typically retrieved from the context.
            return mService.getEqualizerCapabilities(mContext.getUserId());
        } catch (RemoteException e) {
            // Rethrow the exception as a standard system server exception.
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the current equalizer settings.
     *
     * <p>This returns a list of all available bands and their current gain levels.
     *
     * @return An {@link EqualizerSettings} object containing the current settings for all
     *         equalizer bands, or {@code null} if the settings are not available.
     * @throws SecurityException if the caller does not have the required permission.
     *
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    @Nullable
    public EqualizerSettings getEqualizerSettings() {
        try {
            return mService.getEqualizerSettings(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the desired equalizer settings.
     *
     * <p>The caller provides an {@link EqualizerSettings} object containing the new
     * settings. The framework must ensure the bands provided in the {@code settings} object
     * match the frequencies reported by {@link #getEqualizerCapabilities()}.
     *
     * <p>This method override the app equalizer settings.
     *
     * @param settings The {@link EqualizerSettings} object containing the new desired settings.
     *                 {@code null} means equalizer is not used.
     * @throws SecurityException if the caller does not have the required permission.
     *
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public void setEqualizerSettings(@Nullable EqualizerSettings settings) {
        try {
            mService.setEqualizerSettings(settings, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the static Dolby Audio Processing capabilities of the device.
     *
     * <p>This includes information like the supported sound modes and whether features
     * like Atmos, Volume Leveler, and Surround Virtualizer are supported by the hardware.
     * This information is static and is not expected to change at runtime.
     *
     * @return A {@link DolbyAudioProcessingCapabilities} object describing the hardware's
     * Dolby Audio Processing capabilities, or {@code null} if the information is not available.
     *
     * @hide
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @Nullable
    public DolbyAudioProcessingCapabilities getDolbyAudioProcessingCapabilities() {
        try {
            return mService.getDolbyAudioProcessingCapabilities(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the current Dolby Audio Processing settings.
     *
     * <p>This returns the current sound mode and the enabled state of features like
     * Atmos, Volume Leveler, and Surround Virtualizer.
     *
     * @return A {@link DolbyAudioProcessingSettings} object containing the current settings for
     * Dolby Audio Processing, or {@code null} if the settings are not available.
     *
     * @hide
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @Nullable
    public DolbyAudioProcessingSettings getDolbyAudioProcessingSettings() {
        try {
            return mService.getDolbyAudioProcessingSettings(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the current Dolby Audio Processing settings.
     *
     * <p>This updates the sound mode and the enabled state of features like
     * Atmos, Volume Leveler, and Surround Virtualizer for the device.
     *
     * @param settings A {@link DolbyAudioProcessingSettings} object containing the desired
     * configurations, or {@code null} to use default settings.
     *
     * @hide
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    public void setDolbyAudioProcessingSettings(@Nullable DolbyAudioProcessingSettings settings) {
        try {
            mService.setDolbyAudioProcessingSettings(settings, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the static DTS Virtual:X capabilities of the device.
     *
     * <p>This includes information about supported features like TbHdx, Limiter,
     * TruSurroundX, and others. This information is static and is not expected
     * to change at runtime.
     *
     * @return A {@link DtsVirtualXCapabilities} object describing the hardware's
     * DTS Virtual:X capabilities, or {@code null} if the information is not available.
     *
     * @hide
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @Nullable
    public DtsVirtualXCapabilities getDtsVirtualXCapabilities() {
        try {
            return mService.getDtsVirtualXCapabilities(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the current DTS Virtual:X settings.
     *
     * <p>This returns the current enabled state of features like TbHdx, Limiter,
     * TruSurroundX, etc.
     *
     * @return A {@link DtsVirtualXSettings} object containing the current settings for
     * DTS Virtual:X, or {@code null} if the settings are not available.
     *
     * @hide
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @Nullable
    public DtsVirtualXSettings getDtsVirtualXSettings() {
        try {
            return mService.getDtsVirtualXSettings(mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the current DTS Virtual:X settings.
     *
     * <p>This updates the enabled state of DTS Virtual:X features for the device.
     *
     * @param settings A {@link DtsVirtualXSettings} object containing the desired
     * configurations, or {@code null} to use default settings.
     *
     * @hide
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    public void setDtsVirtualXSettings(@Nullable DtsVirtualXSettings settings) {
        try {
            mService.setDtsVirtualXSettings(settings, mContext.getUserId());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks if a specific display panel technology is supported by the device.
     * <p>
     * This is a blocking call and should not be called on the main thread.
     *
     * @param panelTechnology The type of display panel technology to query. This must
     * be one of the constants from {@code MediaQualityContract.PanelTechnology}.
     * @return {@code true} if the specified panel technology is supported,
     * {@code false} otherwise.
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public boolean usesDisplayTechnology(
            @MediaQualityContract.PanelTechnology int panelTechnology) {
        try {
            return mService.usesDisplayTechnology(panelTechnology,
                    mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Gets all package names whose picture profiles are available.
     *
     * @see #getPictureProfilesByPackage(String, boolean)
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public List<String> getPictureProfilePackageNames() {
        try {
            return mService.getPictureProfilePackageNames(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets picture profile handle by profile ID.
     * @hide
     */
    public List<PictureProfileHandle> getPictureProfileHandle(String[] id) {
        try {
            return mService.getPictureProfileHandle(id, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns a list of PictureProfileHandle objects corresponding to the provided
     * profile identifiers.
     *
     * <p>The returned list contains handles that allow for the management or selection of
     * specific picture profiles. If a provided ID does not correspond to an existing profile, it
     * will be omitted from the result.
     *
     * @param ids An array of unique string identifiers for the desired picture profiles.
     * @return A {@link List} of PictureProfileHandle objects. Returns an empty list if the input
     *         IDs is empty. If no matching profile for an ID, the corresponding element in the
     *         returned list is {@code null}.
     *
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public List<PictureProfileHandle> getPictureProfileHandles(@NonNull String[] ids) {
        try {
            return mService.getPictureProfileHandles(ids, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets picture profile handle for TV input.
     * @hide
     */
    public long getPictureProfileForTvInput(String inputId) {
        try {
            return mService.getPictureProfileForTvInput(inputId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the PictureProfileHandle currently associated with a specific TV input.
     *
     * <p>This is used to retrieve the active picture profile for a given input source,
     * such as an HDMI port or a built-in tuner. This allows system apps to query
     * which profile is currently applied to the video content of that input.
     *
     * @param inputId The ID of the TV input (from {@link android.media.tv.TvInputInfo#getId()}).
     * @return The PictureProfileHandle associated with the input, or PictureProfileHandle.NONE
     * if the input ID is invalid or has no associated profile.
     * @see android.media.tv.TvInputManager
     *
     * @hide
     */
    @SystemApi
    @Nullable
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public PictureProfileHandle getCurrentPictureProfileHandleForTvInput(@NonNull String inputId) {
        try {
            return mService.getCurrentPictureProfileHandleForTvInput(
                    inputId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns the picture profile currently applied to the specified TV input.
     *
     * <p>This method retrieves the {@link PictureProfile} settings (such as brightness,
     * contrast, and color mode) that are currently active for the given Input ID.
     *
     * @param inputId The ID of the TV input (e.g., {@link android.media.tv.TvInputInfo#getId()}).
     * Cannot be {@code null}.
     * @return The {@link PictureProfile} associated with the input, or {@code null} if
     * no profile is currently set or if the input ID is invalid.
     *
     * @hide
     */
    @SystemApi
    @Nullable
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public PictureProfile getCurrentPictureProfileForTvInput(@NonNull String inputId) {
        try {
            return mService.getCurrentPictureProfileForTvInput(
                    inputId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns a list of all picture profiles supported by the specified TV input.
     *
     * <p>This method retrieves all available {@link PictureProfile} options that can be applied to
     * the given Input ID.
     *
     * @param inputId The ID of the TV input (e.g., {@link android.media.tv.TvInputInfo#getId()}).
     * Cannot be {@code null}.
     * @return A list of {@link PictureProfile} objects supported by the input, or an empty list
     * if no profiles are available.
     *
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public List<PictureProfile> getAllPictureProfilesForTvInput(@NonNull String inputId) {
        try {
            return mService.getAllPictureProfilesForTvInput(
                    inputId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets sound profile handle by profile ID.
     * @hide
     */
    public List<SoundProfileHandle> getSoundProfileHandle(String[] id) {
        try {
            return mService.getSoundProfileHandle(id, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns a list of SoundProfileHandle objects corresponding to the provided
     * profile identifiers.
     *
     * <p>The returned list contains handles that allow for the management or selection of
     * specific sound profiles. If a provided ID does not correspond to an existing profile, it
     * will be omitted from the result.
     *
     * @param ids An array of unique string identifiers for the desired sound profiles.
     * @return A {@link List} of SoundProfileHandle objects. Returns an empty list if the input
     *         IDs is empty. If no matching profile for an ID, the corresponding element in the
     *         returned list is {@code null}.
     *
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public List<SoundProfileHandle> getSoundProfileHandles(@NonNull String[] ids) {
        try {
            return mService.getSoundProfileHandles(ids, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Creates a picture profile and store it in the system.
     *
     * <p>If the profile is created successfully,
     * {@link PictureProfileCallback#onPictureProfileAdded(String, PictureProfile)} is invoked.
     *
     * @param pp the {@link PictureProfile} object to be created.
     */
    public void createPictureProfile(@NonNull PictureProfile pp) {
        try {
            mService.createPictureProfile(pp, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Updates an existing picture profile and store it in the system.
     *
     * @param profileId the id of the object to be updated.
     * @param pp the {@link PictureProfile} object to be updated.
     */
    public void updatePictureProfile(@NonNull String profileId, @NonNull PictureProfile pp) {
        try {
            mService.updatePictureProfile(profileId, pp, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Updates a specific stream status variant for an existing picture profile.
     *
     * @param profileId the id of the profile to be updated.
     * @param streamStatus the stream status (e.g. {@link PictureProfile#STATUS_HDR10}).
     * @param params the new parameters for the variant.
     * @hide
     */
    public void updatePictureProfileVariant(
            @NonNull String profileId,
            @NonNull @MediaQualityContract.StreamStatusValue String streamStatus,
            @NonNull PersistableBundle params) {
        try {
            mService.updatePictureProfileVariant(
                    profileId, streamStatus, params, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Removes a picture profile from the system.
     *
     * @param profileId the id of the object to be removed.
     */
    public void removePictureProfile(@NonNull String profileId) {
        try {
            mService.removePictureProfile(profileId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Trigger a status change of the given picture profile.
     * <p>For testing only. TODO: make it a @TestApi.
     * @hide
     */
    public void changeStreamStatus(@NonNull String profileId, @NonNull String newStatus) {
        try {
            mService.changeStreamStatus(profileId, newStatus, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a {@link SoundProfileCallback}.
     */
    public void registerSoundProfileCallback(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull SoundProfileCallback callback) {
        Preconditions.checkNotNull(callback);
        Preconditions.checkNotNull(executor);
        synchronized (mSpLock) {
            mSpCallbackRecords.add(new SoundProfileCallbackRecord(callback, executor));
        }
    }

    /**
     * Unregisters the existing {@link SoundProfileCallback}.
     */
    public void unregisterSoundProfileCallback(@NonNull final SoundProfileCallback callback) {
        Preconditions.checkNotNull(callback);
        synchronized (mSpLock) {
            for (Iterator<SoundProfileCallbackRecord> it = mSpCallbackRecords.iterator();
                    it.hasNext(); ) {
                SoundProfileCallbackRecord record = it.next();
                if (record.getCallback() == callback) {
                    it.remove();
                    break;
                }
            }
        }
    }

    /**
     * Gets sound profile by given profile type and name.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link SoundProfile#getParameters()} of the returned profile is an empty bundle.
     *
     * @param type the type of the profile.
     * @param name the name of the profile.
     * @param options the options of the query. {@code null} if default options are used.
     *
     * @return the corresponding sound profile if available; {@code null} if the name doesn't exist.
     */
    @Nullable
    public SoundProfile getSoundProfile(
            @SoundProfile.ProfileType int type,
            @NonNull String name,
            @Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getSoundProfile(type, name, includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Gets profiles that available to the given package.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link SoundProfile#getParameters()} of the returned profiles are empty bundles.
     *
     * @param packageName the package name of the profiles.
     * @param options the options of the query. {@code null} if default options are used.
     *
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    public List<SoundProfile> getSoundProfilesByPackage(
            @NonNull String packageName, @Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getSoundProfilesByPackage(
                    packageName, includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets profiles that available to the caller package.
     *
     * <p>If {@link ProfileQueryParams#areParametersIncluded()} is {@code false},
     * {@link SoundProfile#getParameters()} of the returned profiles are empty bundles.
     *
     * @param options the options of the query. {@code null} if default options are used.
     *
     * @return the corresponding sound profile if available; {@code null} if the none available.
     */
    @NonNull
    public List<SoundProfile> getAvailableSoundProfiles(@Nullable ProfileQueryParams options) {
        try {
            boolean includeParams = options == null || options.mParametersIncluded;
            return mService.getAvailableSoundProfiles(includeParams, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Get default sound profile
     *
     * @return SoundProfile the application default sound profile.
     *
     * @see SoundProfile
     *
     * @hide
     */
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @Nullable
    @SystemApi
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_C)
    public SoundProfile getDefaultSoundProfile() {
        try {
            return mService.getDefaultSoundProfile();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets preferred default sound profile.
     *
     * @param soundProfileId the ID of the default profile. {@code null} to unset the default
     *                       profile.
     * @return {@code true} if it's set successfully; {@code false} otherwise.
     *
     * @see SoundProfile#getProfileId()
     *
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    public boolean setDefaultSoundProfile(@Nullable String soundProfileId) {
        try {
            return mService.setDefaultSoundProfile(soundProfileId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets all package names whose sound profiles are available.
     *
     * @see #getSoundProfilesByPackage(String, boolean)
     *
     * @hide
     */
    @SystemApi
    @NonNull
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    public List<String> getSoundProfilePackageNames() {
        try {
            return mService.getSoundProfilePackageNames(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Creates a sound profile and store it in the system.
     *
     * <p>If the profile is created successfully,
     * {@link SoundProfileCallback#onSoundProfileAdded(String, SoundProfile)} is invoked.
     *
     * @param sp the {@link SoundProfile} object to be created.
     */
    public void createSoundProfile(@NonNull SoundProfile sp) {
        try {
            mService.createSoundProfile(sp, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Updates an existing sound profile and store it in the system.
     *
     * @param profileId the id of the object to be updated.
     * @param sp the {@link SoundProfile} object to be updated.
     */
    public void updateSoundProfile(@NonNull String profileId, @NonNull SoundProfile sp) {
        try {
            mService.updateSoundProfile(profileId, sp, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    /**
     * Removes a sound profile from the system.
     *
     * @param profileId the id of the object to be removed.
     */
    public void removeSoundProfile(@NonNull String profileId) {
        try {
            mService.removeSoundProfile(profileId, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets capability information of the given parameters.
     *
     * <p>If a name isn't found, a corresponding {@link ParameterCapability} instance is in the
     * return list, and {@link ParameterCapability#isSupported()} is {@code false}.
     *
     * @param names the parameter names. Commonly used names can be found in
     * {@link MediaQualityContract}. Vendor-defined names are also permitted.
     */
    @NonNull
    public List<ParameterCapability> getParameterCapabilities(@NonNull List<String> names) {
        try {
            return mService.getParameterCapabilities(names, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the allowlist of packages that can create and removed picture profiles
     *
     * @see #createPictureProfile(PictureProfile)
     * @see #removePictureProfile(String)
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    @NonNull
    public List<String> getPictureProfileAllowList() {
        try {
            return mService.getPictureProfileAllowList(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the allowlist of packages that can create and removed picture profiles
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void setPictureProfileAllowList(@NonNull List<String> packageNames) {
        try {
            mService.setPictureProfileAllowList(packageNames, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Gets the allowlist of packages that can create and removed sound profiles
     *
     * @see #createSoundProfile(SoundProfile)
     * @see #removeSoundProfile(String)
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    @NonNull
    public List<String> getSoundProfileAllowList() {
        try {
            return mService.getSoundProfileAllowList(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the allowlist of packages that can create and removed sound profiles
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    public void setSoundProfileAllowList(@NonNull List<String> packageNames) {
        try {
            mService.setSoundProfileAllowList(packageNames, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns {@code true} if media quality HAL is implemented; {@code false} otherwise.
     * @hide
     */
    public boolean isSupported() {
        try {
            return mService.isSupported(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Enables or disables auto picture quality.
     * <p>If enabled, picture quality parameters can be adjusted dynamically by hardware based on
     * different use cases.
     *
     * @param enabled {@code true} to enable, {@code false} to disable.
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void setAutoPictureQualityEnabled(boolean enabled) {
        try {
            mService.setAutoPictureQualityEnabled(enabled, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns {@code true} if auto picture quality is enabled; {@code false} otherwise.
     */
    public boolean isAutoPictureQualityEnabled() {
        try {
            return mService.isAutoPictureQualityEnabled(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Enables or disables super resolution.
     * <p>Super resolution is a feature to improve resolution.
     *
     * @param enabled {@code true} to enable, {@code false} to disable.
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void setSuperResolutionEnabled(boolean enabled) {
        try {
            mService.setSuperResolutionEnabled(enabled, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns {@code true} if super resolution is enabled; {@code false} otherwise.
     */
    public boolean isSuperResolutionEnabled() {
        try {
            return mService.isSuperResolutionEnabled(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Enables or disables auto sound quality.
     * <p>If enabled, sound quality parameters can be adjusted dynamically by hardware based on
     * different use cases.
     *
     * @param enabled {@code true} to enable, {@code false} to disable.
     * @hide
     */
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_SOUND_QUALITY_SERVICE)
    public void setAutoSoundQualityEnabled(boolean enabled) {
        try {
            mService.setAutoSoundQualityEnabled(enabled, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns {@code true} if auto sound quality is enabled; {@code false} otherwise.
     */
    public boolean isAutoSoundQualityEnabled() {
        try {
            return mService.isAutoSoundQualityEnabled(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Registers a {@link AmbientBacklightCallback}.
     */
    @RequiresPermission(android.Manifest.permission.READ_COLOR_ZONES)
    public void registerAmbientBacklightCallback(
            @NonNull @CallbackExecutor Executor executor,
            @NonNull AmbientBacklightCallback callback) {
        Preconditions.checkNotNull(callback);
        Preconditions.checkNotNull(executor);
        synchronized (mAbLock) {
            mAbCallbackRecords.add(new AmbientBacklightCallbackRecord(callback, executor));
        }
    }

    /**
     * Unregisters the existing {@link AmbientBacklightCallback}.
     */
    @RequiresPermission(android.Manifest.permission.READ_COLOR_ZONES)
    public void unregisterAmbientBacklightCallback(
            @NonNull final AmbientBacklightCallback callback) {
        Preconditions.checkNotNull(callback);
        synchronized (mAbLock) {
            for (Iterator<AmbientBacklightCallbackRecord> it = mAbCallbackRecords.iterator();
                    it.hasNext(); ) {
                AmbientBacklightCallbackRecord record = it.next();
                if (record.getCallback() == callback) {
                    it.remove();
                    break;
                }
            }
        }
    }

    /**
     * Set the ambient backlight settings.
     *
     * @param settings The settings to use for the backlight detector.
     */
    @RequiresPermission(android.Manifest.permission.READ_COLOR_ZONES)
    public void setAmbientBacklightSettings(
            @NonNull AmbientBacklightSettings settings) {
        Preconditions.checkNotNull(settings);
        try {
            mService.setAmbientBacklightSettings(settings, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Returns {@code true} if ambient backlight is enabled; {@code false} otherwise.
     */
    public boolean isAmbientBacklightEnabled() {
        try {
            return mService.isAmbientBacklightEnabled(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Enables or disables the ambient backlight detection.
     *
     * @param enabled {@code true} to enable, {@code false} to disable.
     */
    @RequiresPermission(android.Manifest.permission.READ_COLOR_ZONES)
    public void setAmbientBacklightEnabled(boolean enabled) {
        try {
            mService.setAmbientBacklightEnabled(enabled, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }


    private static final class PictureProfileCallbackRecord {
        private final PictureProfileCallback mCallback;
        private final Executor mExecutor;

        PictureProfileCallbackRecord(PictureProfileCallback callback, Executor executor) {
            mCallback = callback;
            mExecutor = executor;
        }

        public PictureProfileCallback getCallback() {
            return mCallback;
        }

        public void postPictureProfileAdded(final String id, PictureProfile profile) {

            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onPictureProfileAdded(id, profile);
                }
            });
        }

        public void postPictureProfileUpdated(final String id, PictureProfile profile) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onPictureProfileUpdated(id, profile);
                }
            });
        }

        public void postPictureProfileRemoved(final String id, PictureProfile profile) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onPictureProfileRemoved(id, profile);
                }
            });
        }

        public void postParameterCapabilitiesChanged(
                final String id, List<ParameterCapability> caps) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onParameterCapabilitiesChanged(id, caps);
                }
            });
        }

        public void postError(String profileId, int error) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onError(profileId, error);
                }
            });
        }
    }

    private static final class SoundProfileCallbackRecord {
        private final SoundProfileCallback mCallback;
        private final Executor mExecutor;

        SoundProfileCallbackRecord(SoundProfileCallback callback, Executor executor) {
            mCallback = callback;
            mExecutor = executor;
        }

        public SoundProfileCallback getCallback() {
            return mCallback;
        }

        public void postSoundProfileAdded(final String id, SoundProfile profile) {

            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onSoundProfileAdded(id, profile);
                }
            });
        }

        public void postSoundProfileUpdated(final String id, SoundProfile profile) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onSoundProfileUpdated(id, profile);
                }
            });
        }

        public void postSoundProfileRemoved(final String id, SoundProfile profile) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onSoundProfileRemoved(id, profile);
                }
            });
        }

        public void postParameterCapabilitiesChanged(
                final String id, List<ParameterCapability> caps) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onParameterCapabilitiesChanged(id, caps);
                }
            });
        }

        public void postError(String profileId, int error) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onError(profileId, error);
                }
            });
        }
    }

    private static final class AmbientBacklightCallbackRecord {
        private final AmbientBacklightCallback mCallback;
        private final Executor mExecutor;

        AmbientBacklightCallbackRecord(AmbientBacklightCallback callback, Executor executor) {
            mCallback = callback;
            mExecutor = executor;
        }

        public AmbientBacklightCallback getCallback() {
            return mCallback;
        }

        public void postAmbientBacklightEvent(AmbientBacklightEvent event) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mCallback.onAmbientBacklightEvent(event);
                }
            });
        }
    }

    /**
     * Callback used to monitor status of picture profiles
     */
    public abstract static class PictureProfileCallback {
        /**
         * This is invoked when a picture profile has been added.
         *
         * @param profileId the ID of the profile.
         * @param profile the newly added profile.
         */
        public void onPictureProfileAdded(
                @NonNull String profileId, @NonNull PictureProfile profile) {
        }

        /**
         * This is invoked when a picture profile has been updated.
         *
         * @param profileId the ID of the profile.
         * @param profile the profile with updated info.
         */
        public void onPictureProfileUpdated(
                @NonNull String profileId, @NonNull PictureProfile profile) {
        }

        /**
         * This is invoked when a picture profile has been removed.
         *
         * @param profileId the ID of the profile.
         * @param profile the removed profile.
         */
        public void onPictureProfileRemoved(
                @NonNull String profileId, @NonNull PictureProfile profile) {
        }

        /**
         * This is invoked when an issue has occurred.
         *
         * @param profileId the profile ID related to the error. {@code null} if there is no
         *                  associated profile.
         * @param errorCode the error code
         */
        public void onError(@Nullable String profileId, @PictureProfile.ErrorCode int errorCode) {
        }

        /**
         * This is invoked when parameter capabilities has been changed due to status changes of the
         * content.
         *
         * @param profileId the ID of the profile used by the media content. {@code null} if there
         *                  is no associated profile
         * @param updatedCaps the updated capabilities.
         */
        public void onParameterCapabilitiesChanged(
                @Nullable String profileId, @NonNull List<ParameterCapability> updatedCaps) {
        }
    }

    /**
     * Callback used to monitor status of sound profiles.
     */
    public abstract static class SoundProfileCallback {
        /**
         * This is invoked when a sound profile has been added.
         *
         * @param profileId the ID of the profile.
         * @param profile the newly added profile.
         */
        public void onSoundProfileAdded(
                @NonNull String profileId, @NonNull SoundProfile profile) {
        }

        /**
         * This is invoked when a sound profile has been updated.
         *
         * @param profileId the ID of the profile.
         * @param profile the profile with updated info.
         */
        public void onSoundProfileUpdated(
                @NonNull String profileId, @NonNull SoundProfile profile) {
        }

        /**
         * This is invoked when a sound profile has been removed.
         *
         * @param profileId the ID of the profile.
         * @param profile the removed profile.
         */
        public void onSoundProfileRemoved(
                @NonNull String profileId, @NonNull SoundProfile profile) {
        }

        /**
         * This is invoked when an issue has occurred.
         *
         * @param profileId the profile ID related to the error. {@code null} if there is no
         *                  associated profile.
         * @param errorCode the error code
         */
        public void onError(@Nullable String profileId, @SoundProfile.ErrorCode int errorCode) {
        }

        /**
         * This is invoked when parameter capabilities has been changed due to status changes of the
         * content.
         *
         * @param profileId the ID of the profile used by the media content. {@code null} if there
         *                  is no associated profile
         * @param updatedCaps the updated capabilities.
         */
        public void onParameterCapabilitiesChanged(
                @Nullable String profileId, @NonNull List<ParameterCapability> updatedCaps) {
        }
    }

    /**
     * Callback used to monitor status of ambient backlight.
     */
    public interface AmbientBacklightCallback {
        /**
         * Called when new ambient backlight event is emitted.
         */
        void onAmbientBacklightEvent(@NonNull AmbientBacklightEvent event);
    }

    /**
     * Adds an active picture listener for the contents owner by the caller.
     */
    public void addActiveProcessingPictureListener(
            @CallbackExecutor @NonNull Executor executor,
            @NonNull Consumer<List<ActiveProcessingPicture>> listener) {
        Preconditions.checkNotNull(listener);
        Preconditions.checkNotNull(executor);
        synchronized (mApLock) {
            mApListenerRecords.add(
                    new ActiveProcessingPictureListenerRecord(listener, executor, false));
        }
    }

    /**
     * Adds an active picture listener for all contents.
     *
     * @hide
     */
    @SuppressLint("PairedRegistration")
    @SystemApi
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public void addGlobalActiveProcessingPictureListener(
            @NonNull Executor executor,
            @NonNull Consumer<List<ActiveProcessingPicture>> listener) {
        Preconditions.checkNotNull(listener);
        Preconditions.checkNotNull(executor);
        synchronized (mApLock) {
            mApListenerRecords.add(
                    new ActiveProcessingPictureListenerRecord(listener, executor, true));
        }
    }


    /**
     * Removes an active picture listener for the contents.
     */
    public void removeActiveProcessingPictureListener(
            @NonNull Consumer<List<ActiveProcessingPicture>> listener) {
        Preconditions.checkNotNull(listener);
        synchronized (mApLock) {
            for (Iterator<ActiveProcessingPictureListenerRecord> it = mApListenerRecords.iterator();
                    it.hasNext(); ) {
                ActiveProcessingPictureListenerRecord record = it.next();
                if (record.getListener() == listener) {
                    it.remove();
                    break;
                }
            }
        }
    }

    /**
     * Controls the hardware-level mute state of the entire display panel.
     *
     * When panel mute is enabled, the display output is completely driven to black
     * at the hardware/SoC level, including OSD and System UI.
     *
     * @param enabled True to force the panel to black, false to restore output.
     * @return true if the operation was successful, false otherwise.
     * @hide
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public boolean setPanelMute(boolean enabled) {
        try {
            return mService.setPanelMute(enabled, mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Retrieves the current mute state of the display panel.
     *
     * @return True if the entire panel is currently blanked.
     * @hide
     */
    @FlaggedApi(Flags.FLAG_MEDIA_QUALITY_FW_D)
    @RequiresPermission(android.Manifest.permission.MANAGE_GLOBAL_PICTURE_QUALITY_SERVICE)
    public boolean isPanelMuted() {
        try {
            return mService.isPanelMuted(mUserHandle.getIdentifier());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    private static final class ActiveProcessingPictureListenerRecord {
        private final Consumer<List<ActiveProcessingPicture>> mListener;
        private final Executor mExecutor;
        private final boolean mIsGlobal;

        ActiveProcessingPictureListenerRecord(
                Consumer<List<ActiveProcessingPicture>> listener,
                Executor executor,
                boolean isGlobal) {
            mListener = listener;
            mExecutor = executor;
            mIsGlobal = isGlobal;
        }

        public Consumer<List<ActiveProcessingPicture>> getListener() {
            return mListener;
        }

        public void postActiveProcessingPicturesChanged(List<ActiveProcessingPicture> aps) {
            mExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    mListener.accept(aps);
                }
            });
        }
    }

    /**
     * Options for profile queries.
     */
    public static final class ProfileQueryParams implements Parcelable {

        private final boolean mParametersIncluded;
        private static final ProfileQueryParams DEFAULT = new Builder().build();

        private ProfileQueryParams(Parcel in) {
            mParametersIncluded = in.readBoolean();
        }

        /** @hide */
        public ProfileQueryParams(boolean parametersIncluded) {
            mParametersIncluded = parametersIncluded;
        }

        @NonNull
        public static final Creator<ProfileQueryParams> CREATOR =
                new Creator<ProfileQueryParams>() {
                    @Override
                    public ProfileQueryParams createFromParcel(Parcel in) {
                        return new ProfileQueryParams(in);
                    }

                    @Override
                    public ProfileQueryParams[] newArray(int size) {
                        return new ProfileQueryParams[size];
                    }
                };

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeBoolean(mParametersIncluded);
        }

        /**
         * Returns {@code true} if the parameters need to be included in query results.
         * {@code false} otherwise.
         */
        public boolean areParametersIncluded() {
            return mParametersIncluded;
        }

        private Bundle toBundle() {
            Bundle bundle = new Bundle();
            bundle.putBoolean(OPTION_INCLUDE_PARAMETERS, mParametersIncluded);
            return bundle;
        }

        /**
         * A builder for {@link ProfileQueryParams}.
         */
        public static final class Builder {
            private boolean mParametersIncluded;

            /**
             * Sets the query option to include parameters in the profile or not.
             *
             * <p>The default value is {@code false}.
             *
             * @see ProfileQueryParams#areParametersIncluded()
             */
            @SuppressLint("MissingGetterMatchingBuilder")
            @NonNull
            public Builder setParametersIncluded(boolean included) {
                mParametersIncluded = included;
                return this;
            }


            /**
             * Builds the instance.
             */
            @NonNull
            public ProfileQueryParams build() {
                return new ProfileQueryParams(mParametersIncluded);
            }
        }
    }
}
