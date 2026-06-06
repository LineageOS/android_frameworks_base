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

import android.media.quality.AmbientBacklightSettings;
import android.media.quality.DolbyAudioProcessingCapabilities;
import android.media.quality.DolbyAudioProcessingSettings;
import android.media.quality.DtsVirtualXCapabilities;
import android.media.quality.DtsVirtualXSettings;
import android.media.quality.EqualizerCapabilities;
import android.media.quality.EqualizerSettings;
import android.media.quality.IActiveProcessingPictureListener;
import android.media.quality.IAmbientBacklightCallback;
import android.media.quality.IPictureProfileCallback;
import android.media.quality.ISoundProfileCallback;
import android.media.quality.ParameterCapability;
import android.media.quality.PictureProfileHandle;
import android.media.quality.PictureProfile;
import android.media.quality.SoundProfileHandle;
import android.media.quality.SoundProfile;
import android.os.PersistableBundle;

/**
 * Interface for Media Quality Manager
 * @hide
 */
interface IMediaQualityManager {
    // TODO: use UserHandle
    void createPictureProfile(in PictureProfile pp, int userId);
    void updatePictureProfile(in String id, in PictureProfile pp, int userId);
    void updatePictureProfileVariant(in String profileId, in String streamStatus, in PersistableBundle params, int userId);
    void removePictureProfile(in String id, int userId);
    PictureProfile getDefaultPictureProfile();
    SoundProfile getDefaultSoundProfile();
    boolean setDefaultPictureProfile(in String id, int userId);
    void setMutedColor(int color, int userId);
    void setColorMuteEnabled(boolean enable, int userId);
    // TODO: use Bundle for includeParams
    PictureProfile getPictureProfile(
            in int type, in String name, in boolean includeParams, int userId);
    List<PictureProfile> getPictureProfilesByPackage(
            in String packageName, in boolean includeParams, int userId);
    List<PictureProfile> getAvailablePictureProfiles(in boolean includeParams, int userId);
    List<String> getPictureProfilePackageNames(int userId);
    List<String> getPictureProfileAllowList(int userId);
    void setPictureProfileAllowList(in List<String> packages, int userId);
    List<PictureProfileHandle> getPictureProfileHandle(in String[] id, int userId);
    List<PictureProfileHandle> getPictureProfileHandles(in String[] ids, int userId);

    void changeStreamStatus(in String profileId, in String newStatus, int userId);

    long getPictureProfileHandleValue(in String id, int userId);
    long getDefaultPictureProfileHandleValue(int userId);
    void notifyPictureProfileHandleSelection(in long handle, int userId);

    long getPictureProfileForTvInput(in String inputId, int userId);
    PictureProfileHandle getCurrentPictureProfileHandleForTvInput(in String inputId, int userId);
    PictureProfile getCurrentPictureProfileForTvInput(in String inputId, int userId);
    List<PictureProfile> getAllPictureProfilesForTvInput(in String inputId, int userId);

    void createSoundProfile(in SoundProfile pp, int userId);
    void updateSoundProfile(in String id, in SoundProfile pp, int userId);
    void removeSoundProfile(in String id, int userId);
    boolean setDefaultSoundProfile(in String id, int userId);
    SoundProfile getSoundProfile(
            in int type, in String name, in boolean includeParams, int userId);
    List<SoundProfile> getSoundProfilesByPackage(
            in String packageName, in boolean includeParams, int userId);
    List<SoundProfile> getAvailableSoundProfiles(in boolean includeParams, int userId);
    List<String> getSoundProfilePackageNames(int userId);
    List<String> getSoundProfileAllowList(int userId);
    void setSoundProfileAllowList(in List<String> packages, int userId);
    List<SoundProfileHandle> getSoundProfileHandle(in String[] id, int userId);
    List<SoundProfileHandle> getSoundProfileHandles(in String[] ids, int userId);

    void registerPictureProfileCallback(in IPictureProfileCallback cb);
    void registerSoundProfileCallback(in ISoundProfileCallback cb);
    void registerAmbientBacklightCallback(in IAmbientBacklightCallback cb);
    void registerActiveProcessingPictureListener(in IActiveProcessingPictureListener l);

    List<ParameterCapability> getParameterCapabilities(in List<String> names, int userId);

    boolean isSupported(int userId);
    void setAutoPictureQualityEnabled(in boolean enabled, int userId);
    boolean isAutoPictureQualityEnabled(int userId);
    void setSuperResolutionEnabled(in boolean enabled, int userId);
    boolean isSuperResolutionEnabled(int userId);
    void setAutoSoundQualityEnabled(in boolean enabled, int userId);
    boolean isAutoSoundQualityEnabled(int userId);
    boolean usesDisplayTechnology(in int panelTechnology, int userId);

    void setAmbientBacklightSettings(in AmbientBacklightSettings settings, int userId);
    void setAmbientBacklightEnabled(in boolean enabled, int userId);
    boolean isAmbientBacklightEnabled(int userId);

    EqualizerCapabilities getEqualizerCapabilities(int userId);
    EqualizerSettings getEqualizerSettings(int userId);
    void setEqualizerSettings(in EqualizerSettings Settings, int userId);

    DolbyAudioProcessingCapabilities getDolbyAudioProcessingCapabilities(int userId);
    DolbyAudioProcessingSettings getDolbyAudioProcessingSettings(int userId);
    void setDolbyAudioProcessingSettings(in DolbyAudioProcessingSettings settings, int userId);

    boolean setPanelMute(boolean enabled, int userId);
    boolean isPanelMuted(int userId);

    DtsVirtualXCapabilities getDtsVirtualXCapabilities(int userId);
    DtsVirtualXSettings getDtsVirtualXSettings(int userId);
    void setDtsVirtualXSettings(in DtsVirtualXSettings settings, int userId);
}
