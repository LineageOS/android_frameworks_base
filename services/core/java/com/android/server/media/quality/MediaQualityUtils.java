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

package com.android.server.media.quality;

import android.annotation.Hide;
import android.content.ContentValues;
import android.database.Cursor;
import android.hardware.audio.effect.DefaultExtension;
import android.hardware.tv.mediaquality.ColorRange;
import android.hardware.tv.mediaquality.ColorSpace;
import android.hardware.tv.mediaquality.ColorTemperature;
import android.hardware.tv.mediaquality.DigitalOutput;
import android.hardware.tv.mediaquality.DolbyAudioProcessing;
import android.hardware.tv.mediaquality.DownmixMode;
import android.hardware.tv.mediaquality.DtsVirtualX;
import android.hardware.tv.mediaquality.Gamma;
import android.hardware.tv.mediaquality.MemcEffect;
import android.hardware.tv.mediaquality.PanelTechnologyType;
import android.hardware.tv.mediaquality.ParameterDefaultValue;
import android.hardware.tv.mediaquality.ParameterName;
import android.hardware.tv.mediaquality.ParameterRange;
import android.hardware.tv.mediaquality.PictureParameter;
import android.hardware.tv.mediaquality.PictureParameters;
import android.hardware.tv.mediaquality.PictureQualityEventType;
import android.hardware.tv.mediaquality.QualityLevel;
import android.hardware.tv.mediaquality.SoundParameter;
import android.hardware.tv.mediaquality.SoundStyle;
import android.hardware.tv.mediaquality.StreamStatus;
import android.hardware.tv.mediaquality.ThreeDMode;
import android.hardware.tv.mediaquality.VendorParamCapability;
import android.media.quality.DolbyAudioProcessingCapabilities;
import android.media.quality.DolbyAudioProcessingSettings;
import android.media.quality.DtsVirtualXCapabilities;
import android.media.quality.DtsVirtualXSettings;
import android.media.quality.EqualizerBand;
import android.media.quality.EqualizerCapabilities;
import android.media.quality.EqualizerSettings;
import android.media.quality.MediaQualityContract;
import android.media.quality.MediaQualityContract.BaseParameters;
import android.media.quality.MediaQualityContract.PictureQuality;
import android.media.quality.MediaQualityContract.SoundQuality;
import android.media.quality.ParameterCapability;
import android.media.quality.PictureProfile;
import android.media.quality.PictureProfileHandle;
import android.media.quality.SoundProfile;
import android.media.quality.SoundProfileHandle;
import android.os.Bundle;
import android.os.Parcel;
import android.os.PersistableBundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Utility class for media quality framework.
 */
@Hide
public final class MediaQualityUtils {

    private static final int MAX_UUID_GENERATION_ATTEMPTS = 10;
    private static final String TAG = "MediaQualityUtils";
    public static final String SETTINGS = "settings";

    public static final SoundProfileHandle SOUND_PROFILE_HANDLE_NONE = SoundProfileHandle.NONE;

    private static final Set<String> PREDEFINED_NAMES = new HashSet<>(Arrays.asList(
            PictureQuality.PARAMETER_BRIGHTNESS,
            PictureQuality.PARAMETER_CONTRAST,
            PictureQuality.PARAMETER_STREAM_STATUS,
            PictureQuality.PARAMETER_SHARPNESS,
            PictureQuality.PARAMETER_SATURATION,
            PictureQuality.PARAMETER_HUE,
            PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE,
            PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET,
            PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET,
            PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET,
            PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN,
            PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN,
            PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN,
            PictureQuality.PARAMETER_NOISE_REDUCTION,
            PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION,
            PictureQuality.PARAMETER_FLESH_TONE,
            PictureQuality.PARAMETER_DECONTOUR,
            PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL,
            PictureQuality.PARAMETER_FILM_MODE,
            PictureQuality.PARAMETER_BLACK_STRETCH,
            PictureQuality.PARAMETER_BLUE_STRETCH,
            PictureQuality.PARAMETER_COLOR_TUNE,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE,
            PictureQuality.PARAMETER_GLOBAL_DIMMING,
            PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED,
            PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED,
            PictureQuality.PARAMETER_LEVEL_RANGE,
            PictureQuality.PARAMETER_GAMUT_MAPPING,
            PictureQuality.PARAMETER_PC_MODE,
            PictureQuality.PARAMETER_LOW_LATENCY,
            PictureQuality.PARAMETER_VRR,
            PictureQuality.PARAMETER_CVRR,
            PictureQuality.PARAMETER_HDMI_RGB_RANGE,
            PictureQuality.PARAMETER_COLOR_SPACE,
            PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID,
            PictureQuality.PARAMETER_GAMMA,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET,
            PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET,
            PictureQuality.PARAMETER_ELEVEN_POINT_RED,
            PictureQuality.PARAMETER_ELEVEN_POINT_GREEN,
            PictureQuality.PARAMETER_ELEVEN_POINT_BLUE,
            PictureQuality.PARAMETER_LOW_BLUE_LIGHT,
            PictureQuality.PARAMETER_LD_MODE,
            PictureQuality.PARAMETER_OSD_RED_GAIN,
            PictureQuality.PARAMETER_OSD_GREEN_GAIN,
            PictureQuality.PARAMETER_OSD_BLUE_GAIN,
            PictureQuality.PARAMETER_OSD_RED_OFFSET,
            PictureQuality.PARAMETER_OSD_GREEN_OFFSET,
            PictureQuality.PARAMETER_OSD_BLUE_OFFSET,
            PictureQuality.PARAMETER_OSD_HUE,
            PictureQuality.PARAMETER_OSD_SATURATION,
            PictureQuality.PARAMETER_OSD_CONTRAST,
            PictureQuality.PARAMETER_COLOR_TUNER_SWITCH,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW,
            PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW,
            PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW,
            PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH,
            PictureQuality.PARAMETER_MEMC_EFFECT,
            PictureQuality.PARAMETER_MEMC_DEBLUR,
            PictureQuality.PARAMETER_MEMC_DEJUDDER,
            PictureQuality.PARAMETER_ORIGINAL_FRAMERATE,
            PictureQuality.PARAMETER_3D_MODE,
            PictureQuality.PARAMETER_3D_TO_2D,
            SoundQuality.PARAMETER_BALANCE,
            SoundQuality.PARAMETER_BASS,
            SoundQuality.PARAMETER_TREBLE,
            SoundQuality.PARAMETER_SURROUND_SOUND,
            SoundQuality.PARAMETER_EQUALIZER_SETTINGS,
            SoundQuality.PARAMETER_SPEAKERS,
            SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS,
            SoundQuality.PARAMETER_EARC,
            SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL,
            SoundQuality.PARAMETER_DOWN_MIX_MODE,
            SoundQuality.PARAMETER_DTS_DRC,
            SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING,
            SoundQuality.PARAMETER_DIALOGUE_ENHANCER,
            SoundQuality.PARAMETER_DTS_VIRTUAL_X,
            SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS,
            SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE,
            SoundQuality.PARAMETER_SOUND_STYLE,
            SoundQuality.PARAMETER_BALANCE_SPEAKER,
            SoundQuality.PARAMETER_BALANCE_BLUETOOTH,
            SoundQuality.PARAMETER_BALANCE_HEADPHONES,
            SoundQuality.PARAMETER_HI_RES_AUDIO,
            SoundQuality.PARAMETER_BT_LATENCY_US,
            SoundQuality.PARAMETER_AD_SPEAKER_ENABLE,
            SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE,
            SoundQuality.PARAMETER_AD_VOLUME,
            SoundQuality.PARAMETER_PAN_FADE_ENABLE
    ));

    private static final Set<String> VALID_STREAM_STATUS = new HashSet<>(Arrays.asList(
            PictureProfile.STATUS_UNKNOWN,
            PictureProfile.STATUS_SDR,
            PictureProfile.STATUS_HDR10,
            PictureProfile.STATUS_TCH,
            PictureProfile.STATUS_DOLBY_VISION,
            PictureProfile.STATUS_HLG,
            PictureProfile.STATUS_HDR10_PLUS,
            PictureProfile.STATUS_HDR_VIVID,
            PictureProfile.STATUS_IMAX_SDR,
            PictureProfile.STATUS_IMAX_HDR10,
            PictureProfile.STATUS_IMAX_HDR10_PLUS,
            PictureProfile.STATUS_FMM_SDR,
            PictureProfile.STATUS_FMM_HDR10,
            PictureProfile.STATUS_FMM_HDR10_PLUS,
            PictureProfile.STATUS_FMM_HLG,
            PictureProfile.STATUS_FMM_DOLBY,
            PictureProfile.STATUS_FMM_TCH,
            PictureProfile.STATUS_FMM_HDR_VIVID
    ));

    /**
     * Convert PictureParameter List to PersistableBundle.
     */
    public static PersistableBundle convertPictureParameterListToPersistableBundle(
            PictureParameter[] parameters) {
        PersistableBundle bundle = new PersistableBundle();
        for (PictureParameter pp : parameters) {
            int tag = pp.getTag();
            switch (tag) {
                case PictureParameter.brightness:
                    if (pp.getBrightness() > -1) {
                        bundle.putDouble(PictureQuality.PARAMETER_BRIGHTNESS,
                                (double) pp.getBrightness());
                    }
                    break;
                case PictureParameter.contrast:
                    if (pp.getContrast() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_CONTRAST, pp.getContrast());
                    }
                    break;
                case PictureParameter.sharpness:
                    if (pp.getSharpness() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_SHARPNESS, pp.getSharpness());
                    }
                    break;
                case PictureParameter.saturation:
                    if (pp.getSaturation() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_SATURATION,
                                pp.getSaturation());
                    }
                    break;
                case PictureParameter.hue:
                    if (pp.getHue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_HUE, pp.getHue());
                    }
                    break;
                case PictureParameter.colorTunerBrightness:
                    if (pp.getColorTunerBrightness() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS,
                                pp.getColorTunerBrightness());
                    }
                    break;
                case PictureParameter.colorTunerSaturation:
                    if (pp.getColorTunerSaturation() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION,
                                pp.getColorTunerSaturation());
                    }
                    break;
                case PictureParameter.colorTunerHue:
                    if (pp.getColorTunerHue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE,
                                pp.getColorTunerHue());
                    }
                    break;
                case PictureParameter.colorTunerRedOffset:
                    if (pp.getColorTunerRedOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET,
                                pp.getColorTunerRedOffset());
                    }
                    break;
                case PictureParameter.colorTunerGreenOffset:
                    if (pp.getColorTunerGreenOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET,
                                pp.getColorTunerGreenOffset());
                    }
                    break;
                case PictureParameter.colorTunerBlueOffset:
                    if (pp.getColorTunerBlueOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET,
                                pp.getColorTunerBlueOffset());
                    }
                    break;
                case PictureParameter.colorTunerRedGain:
                    if (pp.getColorTunerRedGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN,
                                pp.getColorTunerRedGain());
                    }
                    break;
                case PictureParameter.colorTunerGreenGain:
                    if (pp.getColorTunerGreenGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN,
                                pp.getColorTunerGreenGain());
                    }
                    break;
                case PictureParameter.colorTunerBlueGain:
                    if (pp.getColorTunerBlueGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN,
                                pp.getColorTunerBlueGain());
                    }
                    break;
                case PictureParameter.noiseReduction:
                    if (pp.getNoiseReduction() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_NOISE_REDUCTION,
                                mapQualityLevelToString(pp.getNoiseReduction()));
                    }
                    break;
                case PictureParameter.mpegNoiseReduction:
                    if (pp.getMpegNoiseReduction() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION,
                                mapQualityLevelToString(pp.getMpegNoiseReduction()));
                    }
                    break;
                case PictureParameter.fleshTone:
                    if (pp.getFleshTone() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_FLESH_TONE,
                                mapQualityLevelToString(pp.getFleshTone()));
                    }
                    break;
                case PictureParameter.deContour:
                    if (pp.getDeContour() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_DECONTOUR,
                                mapQualityLevelToString(pp.getDeContour()));
                    }
                    break;
                case PictureParameter.dynamicLumaControl:
                    if (pp.getDynamicLumaControl() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL,
                                mapQualityLevelToString(pp.getDynamicLumaControl()));
                    }
                    break;
                case PictureParameter.filmMode:
                    if (pp.getFilmMode()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_FILM_MODE, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_FILM_MODE, false);
                    }
                    break;
                case PictureParameter.blueStretch:
                    if (pp.getBlueStretch()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_BLUE_STRETCH, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_BLUE_STRETCH, false);
                    }
                    break;
                case PictureParameter.colorTune:
                    bundle.putBoolean(PictureQuality.PARAMETER_COLOR_TUNE, pp.getColorTune());
                    break;
                case PictureParameter.colorTemperature:
                    if (pp.getColorTemperature() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_COLOR_TEMPERATURE,
                                mapColorTemperatureToString(pp.getColorTemperature()));
                    }
                    break;
                case PictureParameter.globeDimming:
                    if (pp.getGlobeDimming()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_GLOBAL_DIMMING, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_GLOBAL_DIMMING, false);
                    }
                    break;
                case PictureParameter.autoPictureQualityEnabled:
                    if (pp.getAutoPictureQualityEnabled()) {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED, true);
                    } else {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED, false);
                    }
                    break;
                case PictureParameter.autoSuperResolutionEnabled:
                    if (pp.getAutoSuperResolutionEnabled()) {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED, true);
                    } else {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED, false);
                    }
                    break;
                case PictureParameter.levelRange:
                    if (pp.getLevelRange() > -1) {
                        bundle.putString(
                                PictureQuality.PARAMETER_LEVEL_RANGE,
                                mapLevelRangeToString(pp.getLevelRange()));
                    }
                    break;
                case PictureParameter.gamutMapping:
                    if (pp.getGamutMapping()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_GAMUT_MAPPING, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_GAMUT_MAPPING, false);
                    }
                    break;
                case PictureParameter.pcMode:
                    if (pp.getPcMode()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_PC_MODE, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_PC_MODE, false);
                    }
                    break;
                case PictureParameter.lowLatency:
                    if (pp.getLowLatency()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_LOW_LATENCY, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_LOW_LATENCY, false);
                    }
                    break;
                case PictureParameter.vrr:
                    if (pp.getVrr()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_VRR, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_VRR, false);
                    }
                    break;
                case PictureParameter.cvrr:
                    if (pp.getCvrr()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_CVRR, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_CVRR, false);
                    }
                    break;
                case PictureParameter.hdmiRgbRange:
                    if (pp.getHdmiRgbRange() > -1) {
                        bundle.putString(
                                PictureQuality.PARAMETER_HDMI_RGB_RANGE,
                                mapHdmiRgbRangeToString(pp.getHdmiRgbRange()));
                    }
                    break;
                case PictureParameter.colorSpace:
                    if (pp.getColorSpace() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_COLOR_SPACE,
                                mapColorSpaceToString(pp.getColorSpace()));
                    }
                    break;
                case PictureParameter.panelInitMaxLuminceNits:
                    if (pp.getPanelInitMaxLuminceNits() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_NITS,
                                pp.getPanelInitMaxLuminceNits());
                    }
                    break;
                case PictureParameter.panelInitMaxLuminceValid:
                    if (pp.getPanelInitMaxLuminceValid()) {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID, true);
                    } else {
                        bundle.putBoolean(
                                PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID, false);
                    }
                    break;
                case PictureParameter.gamma:
                    if (pp.getGamma() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_GAMMA,
                                mapGammaToString(pp.getGamma()));
                    }
                    break;
                case PictureParameter.colorTemperatureRedGain:
                    if (pp.getColorTemperatureRedGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN,
                                pp.getColorTemperatureRedGain());
                    }
                    break;
                case PictureParameter.colorTemperatureGreenGain:
                    if (pp.getColorTemperatureGreenGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN,
                                pp.getColorTemperatureGreenGain());
                    }
                    break;
                case PictureParameter.colorTemperatureBlueGain:
                    if (pp.getColorTemperatureBlueGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN,
                                pp.getColorTemperatureBlueGain());
                    }
                    break;
                case PictureParameter.colorTemperatureRedOffset:
                    if (pp.getColorTemperatureRedOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET,
                                pp.getColorTemperatureRedOffset());
                    }
                    break;
                case PictureParameter.colorTemperatureGreenOffset:
                    if (pp.getColorTemperatureGreenOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET,
                                pp.getColorTemperatureGreenOffset());
                    }
                    break;
                case PictureParameter.colorTemperatureBlueOffset:
                    if (pp.getColorTemperatureBlueOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET,
                                pp.getColorTemperatureBlueOffset());
                    }
                    break;
                case PictureParameter.elevenPointRed:
                    if (pp.getElevenPointRed() != null) {
                        bundle.putIntArray(PictureQuality.PARAMETER_ELEVEN_POINT_RED,
                                pp.getElevenPointRed());
                    }
                    break;
                case PictureParameter.elevenPointGreen:
                    if (pp.getElevenPointGreen() != null) {
                        bundle.putIntArray(PictureQuality.PARAMETER_ELEVEN_POINT_GREEN,
                                pp.getElevenPointGreen());
                    }
                    break;
                case PictureParameter.elevenPointBlue:
                    if (pp.getElevenPointBlue() != null) {
                        bundle.putIntArray(PictureQuality.PARAMETER_ELEVEN_POINT_BLUE,
                                pp.getElevenPointBlue());
                    }
                    break;
                case PictureParameter.lowBlueLight:
                    if (pp.getLowBlueLight() > -1) {
                        bundle.putString(
                                PictureQuality.PARAMETER_LOW_BLUE_LIGHT,
                                mapQualityLevelToString(pp.getLowBlueLight()));
                    }
                    break;
                case PictureParameter.LdMode:
                    if (pp.getLdMode() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_LD_MODE,
                                mapQualityLevelToString(pp.getLdMode()));
                    }
                    break;
                case PictureParameter.osdRedGain:
                    if (pp.getOsdRedGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_RED_GAIN, pp.getOsdRedGain());
                    }
                    break;
                case PictureParameter.osdGreenGain:
                    if (pp.getOsdGreenGain() > -1) {
                        bundle.putInt(
                                PictureQuality.PARAMETER_OSD_GREEN_GAIN, pp.getOsdGreenGain());
                    }
                    break;
                case PictureParameter.osdBlueGain:
                    if (pp.getOsdBlueGain() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_BLUE_GAIN, pp.getOsdBlueGain());
                    }
                    break;
                case PictureParameter.colorTunerSwitch:
                    if (pp.getColorTunerSwitch()) {
                        bundle.putBoolean(PictureQuality.PARAMETER_COLOR_TUNER_SWITCH, true);
                    } else {
                        bundle.putBoolean(PictureQuality.PARAMETER_COLOR_TUNER_SWITCH, false);
                    }
                    break;
                case PictureParameter.colorTunerHueRed:
                    if (pp.getColorTunerHueRed() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED,
                                pp.getColorTunerHueRed());
                    }
                    break;
                case PictureParameter.colorTunerHueGreen:
                    if (pp.getColorTunerHueGreen() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN,
                                pp.getColorTunerHueGreen());
                    }
                    break;
                case PictureParameter.colorTunerHueBlue:
                    if (pp.getColorTunerHueBlue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE,
                                pp.getColorTunerHueBlue());
                    }
                    break;
                case PictureParameter.colorTunerHueCyan:
                    if (pp.getColorTunerHueCyan() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN,
                                pp.getColorTunerHueCyan());
                    }
                    break;
                case PictureParameter.colorTunerHueMagenta:
                    if (pp.getColorTunerHueMagenta() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA,
                                pp.getColorTunerHueMagenta());
                    }
                    break;
                case PictureParameter.colorTunerHueYellow:
                    if (pp.getColorTunerHueYellow() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW,
                                pp.getColorTunerHueYellow());
                    }
                    break;
                case PictureParameter.colorTunerHueFlesh:
                    if (pp.getColorTunerHueFlesh() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH,
                                pp.getColorTunerHueFlesh());
                    }
                    break;
                case PictureParameter.colorTunerSaturationRed:
                    if (pp.getColorTunerSaturationRed() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED,
                                pp.getColorTunerSaturationRed());
                    }
                    break;
                case PictureParameter.colorTunerSaturationGreen:
                    if (pp.getColorTunerSaturationGreen() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN,
                                pp.getColorTunerSaturationGreen());
                    }
                    break;
                case PictureParameter.colorTunerSaturationBlue:
                    if (pp.getColorTunerSaturationBlue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE,
                                pp.getColorTunerSaturationBlue());
                    }
                    break;
                case PictureParameter.colorTunerSaturationCyan:
                    if (pp.getColorTunerSaturationCyan() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN,
                                pp.getColorTunerSaturationCyan());
                    }
                    break;
                case PictureParameter.colorTunerSaturationMagenta:
                    if (pp.getColorTunerSaturationMagenta() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA,
                                pp.getColorTunerSaturationMagenta());
                    }
                    break;
                case PictureParameter.colorTunerSaturationYellow:
                    if (pp.getColorTunerSaturationYellow() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW,
                                pp.getColorTunerSaturationYellow());
                    }
                    break;
                case PictureParameter.colorTunerSaturationFlesh:
                    if (pp.getColorTunerSaturationFlesh() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH,
                                pp.getColorTunerSaturationFlesh());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceRed:
                    if (pp.getColorTunerLuminanceRed() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED,
                                pp.getColorTunerLuminanceRed());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceGreen:
                    if (pp.getColorTunerLuminanceGreen() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN,
                                pp.getColorTunerLuminanceGreen());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceBlue:
                    if (pp.getColorTunerLuminanceBlue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE,
                                pp.getColorTunerLuminanceBlue());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceCyan:
                    if (pp.getColorTunerLuminanceCyan() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN,
                                pp.getColorTunerLuminanceCyan());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceMagenta:
                    if (pp.getColorTunerLuminanceMagenta() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA,
                                pp.getColorTunerLuminanceMagenta());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceYellow:
                    if (pp.getColorTunerLuminanceYellow() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW,
                                pp.getColorTunerLuminanceYellow());
                    }
                    break;
                case PictureParameter.colorTunerLuminanceFlesh:
                    if (pp.getColorTunerLuminanceFlesh() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH,
                                pp.getColorTunerLuminanceFlesh());
                    }
                    break;
                case PictureParameter.osdRedOffset:
                    if (pp.getOsdRedOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_RED_OFFSET,
                                pp.getOsdRedOffset());
                    }
                    break;
                case PictureParameter.osdGreenOffset:
                    if (pp.getOsdGreenOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_GREEN_OFFSET,
                                pp.getOsdGreenOffset());
                    }
                    break;
                case PictureParameter.osdBlueOffset:
                    if (pp.getOsdBlueOffset() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_BLUE_OFFSET,
                                pp.getOsdBlueOffset());
                    }
                    break;
                case PictureParameter.osdHue:
                    if (pp.getOsdHue() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_HUE, pp.getOsdHue());
                    }
                    break;
                case PictureParameter.osdSaturation:
                    if (pp.getOsdSaturation() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_SATURATION,
                                pp.getOsdSaturation());
                    }
                    break;
                case PictureParameter.osdContrast:
                    if (pp.getOsdContrast() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_OSD_CONTRAST, pp.getOsdContrast());
                    }
                    break;
                case PictureParameter.pictureQualityEventType:
                    if (pp.getPictureQualityEventType() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_PICTURE_QUALITY_EVENT_TYPE,
                                pp.getPictureQualityEventType());
                    }
                    break;
                case PictureParameter.streamStatus:
                    if (pp.getStreamStatus() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_STREAM_STATUS,
                                pp.getStreamStatus());
                    }
                    break;
                case PictureParameter.memcEffect:
                    if (pp.getMemcEffect() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_MEMC_EFFECT,
                                mapMemcEffectToString(pp.getMemcEffect()));
                    }
                    break;
                case PictureParameter.memcDeblur:
                    if (pp.getMemcDeblur() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_MEMC_DEBLUR,
                                pp.getMemcDeblur());
                    }
                    break;
                case PictureParameter.memcDejudder:
                    if (pp.getMemcDejudder() > -1) {
                        bundle.putInt(PictureQuality.PARAMETER_MEMC_DEJUDDER,
                                pp.getMemcDejudder());
                    }
                    break;
                case PictureParameter.realCinema:
                    bundle.putBoolean(PictureQuality.PARAMETER_ORIGINAL_FRAMERATE, pp.getRealCinema());
                    break;
                case PictureParameter.threeDMode:
                    if (pp.getThreeDMode() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_3D_MODE,
                                map3dModeToString(pp.getThreeDMode()));
                    }
                    break;
                case PictureParameter.threeDToTwoD:
                    if (pp.getThreeDToTwoD() > -1) {
                        bundle.putString(PictureQuality.PARAMETER_3D_TO_2D,
                                map3dModeToString(pp.getThreeDToTwoD()));
                    }
                    break;
                default:
                    Log.e(TAG, "Invalid picture parameter tag: " + tag);
                    break;

            }
        }
        return bundle;
    }

    /**
     * Convert PersistableBundle to PictureParameter List.
     */
    public static PictureParameter[] convertPersistableBundleToPictureParameterList(
            PersistableBundle params, int halVersion) {
        if (params == null) {
            return null;
        }
        List<PictureParameter> pictureParams = new ArrayList<>();
        if (params.containsKey(PictureQuality.PARAMETER_BRIGHTNESS)) {
            pictureParams.add(PictureParameter.brightness((float) params.getDouble(
                    PictureQuality.PARAMETER_BRIGHTNESS)));
            params.remove(PictureQuality.PARAMETER_BRIGHTNESS);
        }
        if (params.containsKey(PictureQuality.PARAMETER_CONTRAST)) {
            pictureParams.add(PictureParameter.contrast(params.getInt(
                    PictureQuality.PARAMETER_CONTRAST)));
            params.remove(PictureQuality.PARAMETER_CONTRAST);
        }
        if (params.containsKey(PictureQuality.PARAMETER_SHARPNESS)) {
            pictureParams.add(PictureParameter.sharpness(params.getInt(
                    PictureQuality.PARAMETER_SHARPNESS)));
            params.remove(PictureQuality.PARAMETER_SHARPNESS);
        }
        if (params.containsKey(PictureQuality.PARAMETER_SATURATION)) {
            pictureParams.add(PictureParameter.saturation(params.getInt(
                    PictureQuality.PARAMETER_SATURATION)));
            params.remove(PictureQuality.PARAMETER_SATURATION);
        }
        if (params.containsKey(PictureQuality.PARAMETER_HUE)) {
            pictureParams.add(PictureParameter.hue(params.getInt(
                    PictureQuality.PARAMETER_HUE)));
            params.remove(PictureQuality.PARAMETER_HUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS)) {
            pictureParams.add(PictureParameter.colorTunerBrightness(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION)) {
            pictureParams.add(PictureParameter.colorTunerSaturation(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE)) {
            pictureParams.add(PictureParameter.colorTunerHue(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET)) {
            pictureParams.add(PictureParameter.colorTunerRedOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET)) {
            pictureParams.add(PictureParameter.colorTunerGreenOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET)) {
            pictureParams.add(PictureParameter.colorTunerBlueOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN)) {
            pictureParams.add(PictureParameter.colorTunerRedGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN)) {
            pictureParams.add(PictureParameter.colorTunerGreenGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN)) {
            pictureParams.add(PictureParameter.colorTunerBlueGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_NOISE_REDUCTION)) {
            String noiseReductionString = params.getString(
                    PictureQuality.PARAMETER_NOISE_REDUCTION);
            if (noiseReductionString != null) {
                byte noiseReductionByte = mapQualityLevel(noiseReductionString);
                pictureParams.add(PictureParameter.noiseReduction(noiseReductionByte));
            }
            params.remove(PictureQuality.PARAMETER_NOISE_REDUCTION);
        }
        if (params.containsKey(PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION)) {
            String mpegNoiseReductionString = params.getString(
                    PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION);
            if (mpegNoiseReductionString != null) {
                byte mpegNoiseReductionByte = mapQualityLevel(mpegNoiseReductionString);
                pictureParams.add(PictureParameter.mpegNoiseReduction(mpegNoiseReductionByte));
            }
            params.remove(PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION);
        }
        if (params.containsKey(PictureQuality.PARAMETER_FLESH_TONE)) {
            String fleshToneString = params.getString(PictureQuality.PARAMETER_FLESH_TONE);
            if (fleshToneString != null) {
                byte fleshToneByte = mapQualityLevel(fleshToneString);
                pictureParams.add(PictureParameter.fleshTone(fleshToneByte));
            }
            params.remove(PictureQuality.PARAMETER_FLESH_TONE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_DECONTOUR)) {
            String decontourString = params.getString(PictureQuality.PARAMETER_DECONTOUR);
            if (decontourString != null) {
                byte decontourByte = mapQualityLevel(decontourString);
                pictureParams.add(PictureParameter.deContour(decontourByte));
            }
            params.remove(PictureQuality.PARAMETER_DECONTOUR);
        }
        if (params.containsKey(PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL)) {
            String dynamicLunaControlString = params.getString(
                    PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL);
            if (dynamicLunaControlString != null) {
                byte dynamicLunaControlByte = mapQualityLevel(dynamicLunaControlString);
                pictureParams.add(PictureParameter.dynamicLumaControl(dynamicLunaControlByte));
            }
            params.remove(PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL);
        }
        if (params.containsKey(PictureQuality.PARAMETER_FILM_MODE)) {
            pictureParams.add(PictureParameter.filmMode(params.getBoolean(
                    PictureQuality.PARAMETER_FILM_MODE)));
            params.remove(PictureQuality.PARAMETER_FILM_MODE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_BLUE_STRETCH)) {
            pictureParams.add(PictureParameter.blueStretch(params.getBoolean(
                    PictureQuality.PARAMETER_BLUE_STRETCH)));
            params.remove(PictureQuality.PARAMETER_BLUE_STRETCH);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNE)) {
            pictureParams.add(PictureParameter.colorTune(params.getBoolean(
                    PictureQuality.PARAMETER_COLOR_TUNE)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE)) {
            String colorTemperatureString = params.getString(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE);
            if (colorTemperatureString != null) {
                byte colorTemperatureByte;
                switch (colorTemperatureString) {
                    case MediaQualityContract.COLOR_TEMP_USER:
                        colorTemperatureByte = ColorTemperature.USER;
                        break;
                    case MediaQualityContract.COLOR_TEMP_COOL:
                        colorTemperatureByte = ColorTemperature.COOL;
                        break;
                    case MediaQualityContract.COLOR_TEMP_STANDARD:
                        colorTemperatureByte = ColorTemperature.STANDARD;
                        break;
                    case MediaQualityContract.COLOR_TEMP_WARM:
                        colorTemperatureByte = ColorTemperature.WARM;
                        break;
                    case MediaQualityContract.COLOR_TEMP_USER_HDR10PLUS:
                        colorTemperatureByte = ColorTemperature.USER_HDR10PLUS;
                        break;
                    case MediaQualityContract.COLOR_TEMP_COOL_HDR10PLUS:
                        colorTemperatureByte = ColorTemperature.COOL_HDR10PLUS;
                        break;
                    case MediaQualityContract.COLOR_TEMP_STANDARD_HDR10PLUS:
                        colorTemperatureByte = ColorTemperature.STANDARD_HDR10PLUS;
                        break;
                    case MediaQualityContract.COLOR_TEMP_WARM_HDR10PLUS:
                        colorTemperatureByte = ColorTemperature.WARM_HDR10PLUS;
                        break;
                    case MediaQualityContract.COLOR_TEMP_FMMSDR:
                        colorTemperatureByte = ColorTemperature.FMMSDR;
                        break;
                    case MediaQualityContract.COLOR_TEMP_FMMHDR:
                        colorTemperatureByte = ColorTemperature.FMMHDR;
                        break;
                    case MediaQualityContract.COLOR_TEMP_UNKNOWN:
                        colorTemperatureByte = ColorTemperature.STANDARD;
                        break;
                    default:
                        colorTemperatureByte = ColorTemperature.STANDARD;
                        Log.e("PictureParams", "Invalid color_temp string: "
                                + colorTemperatureString);
                }
                pictureParams.add(PictureParameter.colorTemperature(colorTemperatureByte));
            }
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_GLOBAL_DIMMING)) {
            pictureParams.add(PictureParameter.globeDimming(params.getBoolean(
                    PictureQuality.PARAMETER_GLOBAL_DIMMING)));
            params.remove(PictureQuality.PARAMETER_GLOBAL_DIMMING);
        }
        if (params.containsKey(PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED)) {
            pictureParams.add(PictureParameter.autoPictureQualityEnabled(params.getBoolean(
                    PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED)));
            params.remove(PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED)) {
            pictureParams.add(PictureParameter.autoSuperResolutionEnabled(params.getBoolean(
                    PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED)));
            params.remove(PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN)) {
            pictureParams.add(PictureParameter.colorTemperatureRedGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN)) {
            pictureParams.add(PictureParameter.colorTemperatureGreenGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN)) {
            pictureParams.add(PictureParameter.colorTemperatureBlueGain(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_LEVEL_RANGE)) {
            String levelRangeString = params.getString(PictureQuality.PARAMETER_LEVEL_RANGE);
            if (levelRangeString != null) {
                byte levelRangeByte;
                switch (levelRangeString) {
                    case MediaQualityContract.LEVEL_RANGE_AUTO:
                        levelRangeByte = ColorRange.AUTO;
                        break;
                    case MediaQualityContract.LEVEL_RANGE_LIMITED:
                        levelRangeByte = ColorRange.LIMITED;
                        break;
                    case MediaQualityContract.LEVEL_RANGE_FULL:
                        levelRangeByte = ColorRange.FULL;
                        break;
                    case MediaQualityContract.LEVEL_RANGE_UNKNOWN:
                        levelRangeByte = ColorRange.AUTO;
                        break;
                    default:
                        levelRangeByte = ColorRange.AUTO;
                        Log.e("PictureParams", "Invalid color_range string: "
                                + levelRangeString);
                }
                pictureParams.add(PictureParameter.levelRange(levelRangeByte));
            }
            params.remove(PictureQuality.PARAMETER_LEVEL_RANGE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_GAMUT_MAPPING)) {
            pictureParams.add(PictureParameter.gamutMapping(params.getBoolean(
                    PictureQuality.PARAMETER_GAMUT_MAPPING)));
            params.remove(PictureQuality.PARAMETER_GAMUT_MAPPING);
        }
        if (params.containsKey(PictureQuality.PARAMETER_PC_MODE)) {
            pictureParams.add(PictureParameter.pcMode(params.getBoolean(
                    PictureQuality.PARAMETER_PC_MODE)));
            params.remove(PictureQuality.PARAMETER_PC_MODE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_LOW_LATENCY)) {
            pictureParams.add(PictureParameter.lowLatency(params.getBoolean(
                    PictureQuality.PARAMETER_LOW_LATENCY)));
            params.remove(PictureQuality.PARAMETER_LOW_LATENCY);
        }
        if (params.containsKey(PictureQuality.PARAMETER_VRR)) {
            pictureParams.add(PictureParameter.vrr(params.getBoolean(
                    PictureQuality.PARAMETER_VRR)));
            params.remove(PictureQuality.PARAMETER_VRR);
        }
        if (params.containsKey(PictureQuality.PARAMETER_CVRR)) {
            pictureParams.add(PictureParameter.cvrr(params.getBoolean(
                    PictureQuality.PARAMETER_CVRR)));
            params.remove(PictureQuality.PARAMETER_CVRR);
        }
        if (params.containsKey(PictureQuality.PARAMETER_HDMI_RGB_RANGE)) {
            String hdmiRgbRangeString = params.getString(PictureQuality.PARAMETER_HDMI_RGB_RANGE);
            if (hdmiRgbRangeString != null) {
                byte hdmiRgbRangeByte;
                switch (hdmiRgbRangeString) {
                    case MediaQualityContract.HDMIRGB_RANGE_AUTO:
                        hdmiRgbRangeByte = ColorRange.AUTO;
                        break;
                    case MediaQualityContract.HDMIRGB_RANGE_LIMITED:
                        hdmiRgbRangeByte = ColorRange.LIMITED;
                        break;
                    case MediaQualityContract.HDMIRGB_RANGE_FULL:
                        hdmiRgbRangeByte = ColorRange.FULL;
                        break;
                    case MediaQualityContract.HDMIRGB_RANGE_UNKNOWN:
                        hdmiRgbRangeByte = ColorRange.AUTO;
                        break;
                    default:
                        hdmiRgbRangeByte = ColorRange.AUTO;
                        Log.e("PictureParams", "Invalid hdmi_rgb_range string: "
                                + hdmiRgbRangeByte);
                }
                pictureParams.add(PictureParameter.hdmiRgbRange(hdmiRgbRangeByte));
            }
            params.remove(PictureQuality.PARAMETER_HDMI_RGB_RANGE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_SPACE)) {
            String colorSpaceString = params.getString(PictureQuality.PARAMETER_COLOR_SPACE);
            if (colorSpaceString != null) {
                byte colorSpaceByte;
                switch (colorSpaceString) {
                    case MediaQualityContract.COLOR_SPACE_AUTO:
                        colorSpaceByte = ColorSpace.AUTO;
                        break;
                    case MediaQualityContract.COLOR_SPACE_S_RGB_BT_709:
                        colorSpaceByte = ColorSpace.S_RGB_BT_709;
                        break;
                    case MediaQualityContract.COLOR_SPACE_DCI:
                        colorSpaceByte = ColorSpace.DCI;
                        break;
                    case MediaQualityContract.COLOR_SPACE_ADOBE_RGB:
                        colorSpaceByte = ColorSpace.ADOBE_RGB;
                        break;
                    case MediaQualityContract.COLOR_SPACE_BT2020:
                        colorSpaceByte = ColorSpace.BT2020;
                        break;
                    case MediaQualityContract.COLOR_SPACE_ON:
                        colorSpaceByte = ColorSpace.ON;
                        break;
                    case MediaQualityContract.COLOR_SPACE_OFF:
                        colorSpaceByte = ColorSpace.OFF;
                        break;
                    case MediaQualityContract.COLOR_SPACE_UNKNOWN:
                        colorSpaceByte = ColorSpace.OFF;
                        break;
                    default:
                        colorSpaceByte = ColorSpace.OFF;
                        Log.e("PictureParams", "Invalid color_space string: "
                                + colorSpaceString);
                }
                pictureParams.add(PictureParameter.colorSpace(colorSpaceByte));
            }
            params.remove(PictureQuality.PARAMETER_COLOR_SPACE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_NITS)) {
            pictureParams.add(PictureParameter.panelInitMaxLuminceNits(
                    params.getInt(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_NITS)));
            params.remove(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_NITS);
        }
        if (params.containsKey(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID)) {
            pictureParams.add(PictureParameter.panelInitMaxLuminceValid(
                    params.getBoolean(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID)));
            params.remove(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID);
        }
        if (params.containsKey(PictureQuality.PARAMETER_GAMMA)) {
            String gammaString = params.getString(PictureQuality.PARAMETER_GAMMA);
            if (gammaString != null) {
                byte gammaByte;
                switch (gammaString) {
                    case MediaQualityContract.GAMMA_DARK:
                        gammaByte = Gamma.DARK;
                        break;
                    case MediaQualityContract.GAMMA_MIDDLE:
                        gammaByte = Gamma.MIDDLE;
                        break;
                    case MediaQualityContract.GAMMA_BRIGHT:
                        gammaByte = Gamma.BRIGHT;
                        break;
                    case MediaQualityContract.GAMMA_UNKNOWN:
                        gammaByte = Gamma.DARK;
                        break;
                    default:
                        gammaByte = Gamma.DARK;
                        Log.e("PictureParams", "Invalid gamma string: " + gammaString);
                }
                pictureParams.add(PictureParameter.gamma(gammaByte));
            }
            params.remove(PictureQuality.PARAMETER_GAMMA);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET)) {
            pictureParams.add(PictureParameter.colorTemperatureRedOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET)) {
            pictureParams.add(PictureParameter.colorTemperatureGreenOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET)) {
            pictureParams.add(PictureParameter.colorTemperatureBlueOffset(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET)));
            params.remove(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_ELEVEN_POINT_RED)) {
            pictureParams.add(PictureParameter.elevenPointRed(params.getIntArray(
                    PictureQuality.PARAMETER_ELEVEN_POINT_RED)));
            params.remove(PictureQuality.PARAMETER_ELEVEN_POINT_RED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_ELEVEN_POINT_GREEN)) {
            pictureParams.add(PictureParameter.elevenPointGreen(params.getIntArray(
                    PictureQuality.PARAMETER_ELEVEN_POINT_GREEN)));
            params.remove(PictureQuality.PARAMETER_ELEVEN_POINT_GREEN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_ELEVEN_POINT_BLUE)) {
            pictureParams.add(PictureParameter.elevenPointBlue(params.getIntArray(
                    PictureQuality.PARAMETER_ELEVEN_POINT_BLUE)));
            params.remove(PictureQuality.PARAMETER_ELEVEN_POINT_BLUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_LOW_BLUE_LIGHT)) {
            String lowBlueLightString = params.getString(PictureQuality.PARAMETER_LOW_BLUE_LIGHT);
            if (lowBlueLightString != null) {
                byte lowBlueLightByte = mapQualityLevel(lowBlueLightString);
                pictureParams.add(PictureParameter.lowBlueLight(lowBlueLightByte));
            }
            params.remove(PictureQuality.PARAMETER_LOW_BLUE_LIGHT);
        }
        if (params.containsKey(PictureQuality.PARAMETER_LD_MODE)) {
            String ldModeString = params.getString(PictureQuality.PARAMETER_LD_MODE);
            if (ldModeString != null) {
                byte ldModeByte = mapQualityLevel(ldModeString);
                pictureParams.add(PictureParameter.LdMode(ldModeByte));
            }
            params.remove(PictureQuality.PARAMETER_LD_MODE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_RED_GAIN)) {
            pictureParams.add(PictureParameter.osdRedGain(params.getInt(
                    PictureQuality.PARAMETER_OSD_RED_GAIN)));
            params.remove(PictureQuality.PARAMETER_OSD_RED_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_GREEN_GAIN)) {
            pictureParams.add(PictureParameter.osdGreenGain(params.getInt(
                    PictureQuality.PARAMETER_OSD_GREEN_GAIN)));
            params.remove(PictureQuality.PARAMETER_OSD_GREEN_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_BLUE_GAIN)) {
            pictureParams.add(PictureParameter.osdBlueGain(params.getInt(
                    PictureQuality.PARAMETER_OSD_BLUE_GAIN)));
            params.remove(PictureQuality.PARAMETER_OSD_BLUE_GAIN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_RED_OFFSET)) {
            pictureParams.add(PictureParameter.osdRedOffset(params.getInt(
                    PictureQuality.PARAMETER_OSD_RED_OFFSET)));
            params.remove(PictureQuality.PARAMETER_OSD_RED_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_GREEN_OFFSET)) {
            pictureParams.add(PictureParameter.osdGreenOffset(params.getInt(
                    PictureQuality.PARAMETER_OSD_GREEN_OFFSET)));
            params.remove(PictureQuality.PARAMETER_OSD_GREEN_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_BLUE_OFFSET)) {
            pictureParams.add(PictureParameter.osdBlueOffset(params.getInt(
                    PictureQuality.PARAMETER_OSD_BLUE_OFFSET)));
            params.remove(PictureQuality.PARAMETER_OSD_BLUE_OFFSET);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_HUE)) {
            pictureParams.add(PictureParameter.osdHue(params.getInt(
                    PictureQuality.PARAMETER_OSD_HUE)));
            params.remove(PictureQuality.PARAMETER_OSD_HUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_SATURATION)) {
            pictureParams.add(PictureParameter.osdSaturation(params.getInt(
                    PictureQuality.PARAMETER_OSD_SATURATION)));
            params.remove(PictureQuality.PARAMETER_OSD_SATURATION);
        }
        if (params.containsKey(PictureQuality.PARAMETER_OSD_CONTRAST)) {
            pictureParams.add(PictureParameter.osdContrast(params.getInt(
                    PictureQuality.PARAMETER_OSD_CONTRAST)));
            params.remove(PictureQuality.PARAMETER_OSD_CONTRAST);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SWITCH)) {
            pictureParams.add(PictureParameter.colorTunerSwitch(params.getBoolean(
                    PictureQuality.PARAMETER_COLOR_TUNER_SWITCH)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SWITCH);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED)) {
            pictureParams.add(PictureParameter.colorTunerHueRed(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN)) {
            pictureParams.add(PictureParameter.colorTunerHueGreen(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE)) {
            pictureParams.add(PictureParameter.colorTunerHueBlue(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN)) {
            pictureParams.add(PictureParameter.colorTunerHueCyan(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA)) {
            pictureParams.add(PictureParameter.colorTunerHueMagenta(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW)) {
            pictureParams.add(PictureParameter.colorTunerHueYellow(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH)) {
            pictureParams.add(PictureParameter.colorTunerHueFlesh(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED)) {
            pictureParams.add(PictureParameter.colorTunerSaturationRed(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN)) {
            pictureParams.add(PictureParameter.colorTunerSaturationGreen(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE)) {
            pictureParams.add(PictureParameter.colorTunerSaturationBlue(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN)) {
            pictureParams.add(PictureParameter.colorTunerSaturationCyan(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA)) {
            pictureParams.add(PictureParameter.colorTunerSaturationMagenta(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW)) {
            pictureParams.add(PictureParameter.colorTunerSaturationYellow(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH)) {
            pictureParams.add(PictureParameter.colorTunerSaturationFlesh(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceRed(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceGreen(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceBlue(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceCyan(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceMagenta(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceYellow(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW);
        }
        if (params.containsKey(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH)) {
            pictureParams.add(PictureParameter.colorTunerLuminanceFlesh(params.getInt(
                    PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH)));
            params.remove(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH);
        }
        if (params.containsKey(PictureQuality.PARAMETER_PICTURE_QUALITY_EVENT_TYPE)) {
            String pictureQualityEventTypeString = params.getString(
                    PictureQuality.PARAMETER_PICTURE_QUALITY_EVENT_TYPE);
            if (pictureQualityEventTypeString != null) {
                byte pictureQualityEventTypeByte;
                switch (pictureQualityEventTypeString) {
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_NONE:
                        pictureQualityEventTypeByte = PictureQualityEventType.NONE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_BBD_RESULT:
                        pictureQualityEventTypeByte = PictureQualityEventType.BBD_RESULT;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_VIDEO_DELAY_CHANGE:
                        pictureQualityEventTypeByte = PictureQualityEventType.VIDEO_DELAY_CHANGE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_CAPTUREPOINT_INFO_CHANGE:
                        pictureQualityEventTypeByte =
                                PictureQualityEventType.CAPTUREPOINT_INFO_CHANGE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_VIDEOPATH_CHANGE:
                        pictureQualityEventTypeByte = PictureQualityEventType.VIDEOPATH_CHANGE;
                        break;
                    case MediaQualityContract.EXTRA_PICTURE_QUALITY_EVENT_TYPE_FRAME_CHANGE:
                        pictureQualityEventTypeByte = PictureQualityEventType.EXTRA_FRAME_CHANGE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_DOLBY_IQ_CHANGE:
                        pictureQualityEventTypeByte = PictureQualityEventType.DOLBY_IQ_CHANGE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_DOLBY_APO_CHANGE:
                        pictureQualityEventTypeByte = PictureQualityEventType.DOLBY_APO_CHANGE;
                        break;
                    case MediaQualityContract.PICTURE_QUALITY_EVENT_TYPE_UNKNOWN:
                        pictureQualityEventTypeByte = PictureQualityEventType.NONE;
                        break;
                    default:
                        pictureQualityEventTypeByte = PictureQualityEventType.NONE;
                        Log.e("PictureParams", "Invalid event type string: "
                                + pictureQualityEventTypeString);
                }
                pictureParams.add(
                        PictureParameter.pictureQualityEventType(pictureQualityEventTypeByte));
            }
            params.remove(PictureQuality.PARAMETER_PICTURE_QUALITY_EVENT_TYPE);
        }
        if (params.containsKey(PictureQuality.PARAMETER_STREAM_STATUS)) {
            String streamStatusString = params.getString(PictureQuality.PARAMETER_STREAM_STATUS);
            if (streamStatusString != null) {
                byte streamStatusByte;
                switch (streamStatusString) {
                    case MediaQualityContract.STREAM_STATUS_SDR:
                        streamStatusByte = StreamStatus.SDR;
                        break;
                    case MediaQualityContract.STREAM_STATUS_DOLBY_VISION:
                        streamStatusByte = StreamStatus.DOLBYVISION;
                        break;
                    case MediaQualityContract.STREAM_STATUS_HDR10:
                        streamStatusByte = StreamStatus.HDR10;
                        break;
                    case MediaQualityContract.STREAM_STATUS_TCH:
                        streamStatusByte = StreamStatus.TCH;
                        break;
                    case MediaQualityContract.STREAM_STATUS_HLG:
                        streamStatusByte = StreamStatus.HLG;
                        break;
                    case MediaQualityContract.STREAM_STATUS_HDR10_PLUS:
                        streamStatusByte = StreamStatus.HDR10PLUS;
                        break;
                    case MediaQualityContract.STREAM_STATUS_HDR_VIVID:
                        streamStatusByte = StreamStatus.HDRVIVID;
                        break;
                    case MediaQualityContract.STREAM_STATUS_IMAX_SDR:
                        streamStatusByte = StreamStatus.IMAXSDR;
                        break;
                    case MediaQualityContract.STREAM_STATUS_IMAX_HDR10:
                        streamStatusByte = StreamStatus.IMAXHDR10;
                        break;
                    case MediaQualityContract.STREAM_STATUS_IMAX_HDR10_PLUS:
                        streamStatusByte = StreamStatus.IMAXHDR10PLUS;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_SDR:
                        streamStatusByte = StreamStatus.FMMSDR;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_HDR10:
                        streamStatusByte = StreamStatus.FMMHDR10;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_HDR10_PLUS:
                        streamStatusByte = StreamStatus.FMMHDR10PLUS;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_HLG:
                        streamStatusByte = StreamStatus.FMMHLG;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_DOLBY:
                        streamStatusByte = StreamStatus.FMMDOLBY;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_TCH:
                        streamStatusByte = StreamStatus.FMMTCH;
                        break;
                    case MediaQualityContract.STREAM_STATUS_FMM_HDR_VIVID:
                        streamStatusByte = StreamStatus.FMMHDRVIVID;
                        break;
                    case MediaQualityContract.STREAM_STATUS_UNKNOWN:
                        streamStatusByte = StreamStatus.SDR;
                        break;
                    default:
                        streamStatusByte = StreamStatus.SDR;
                        Log.w("PictureParams", "Unknown stream status string: "
                                + streamStatusString);
                        break;
                }
                pictureParams.add(PictureParameter.streamStatus(streamStatusByte));
            }
            params.remove(PictureQuality.PARAMETER_STREAM_STATUS);
        }
        if (halVersion > 1) {
            if (params.containsKey(PictureQuality.PARAMETER_MEMC_EFFECT)) {
                String memcEffectString = params.getString(PictureQuality.PARAMETER_MEMC_EFFECT);
                if (memcEffectString != null) {
                    byte memcEffectByte = mapLevelStringToHalByte(memcEffectString);
                    pictureParams.add(PictureParameter.memcEffect(memcEffectByte));
                }
                params.remove(PictureQuality.PARAMETER_MEMC_EFFECT);
            }
            if (params.containsKey(PictureQuality.PARAMETER_3D_MODE)) {
                String threeDModeString = params.getString(PictureQuality.PARAMETER_3D_MODE);
                if (threeDModeString != null) {
                    byte threeDModeByte = map3dModeToHalByte(threeDModeString);
                    pictureParams.add(PictureParameter.threeDMode(threeDModeByte));
                }
                params.remove(PictureQuality.PARAMETER_3D_MODE);
            }
            if (params.containsKey(PictureQuality.PARAMETER_3D_TO_2D)) {
                String threeDToTwoDString = params.getString(PictureQuality.PARAMETER_3D_TO_2D);
                if (threeDToTwoDString != null) {
                    byte threeDToTwoDByte = map3dModeToHalByte(threeDToTwoDString);
                    pictureParams.add(PictureParameter.threeDToTwoD(threeDToTwoDByte));
                }
                params.remove(PictureQuality.PARAMETER_3D_TO_2D);
            }
            if (params.containsKey(PictureQuality.PARAMETER_MEMC_DEBLUR)) {
                pictureParams.add(PictureParameter.memcDeblur(params.getInt(
                        PictureQuality.PARAMETER_MEMC_DEBLUR)));
                params.remove(PictureQuality.PARAMETER_MEMC_DEBLUR);
            }
            if (params.containsKey(PictureQuality.PARAMETER_MEMC_DEJUDDER)) {
                pictureParams.add(PictureParameter.memcDejudder(params.getInt(
                        PictureQuality.PARAMETER_MEMC_DEJUDDER)));
                params.remove(PictureQuality.PARAMETER_MEMC_DEJUDDER);
            }
            if (params.containsKey(PictureQuality.PARAMETER_ORIGINAL_FRAMERATE)) {
                pictureParams.add(PictureParameter.realCinema(params.getBoolean(
                        PictureQuality.PARAMETER_ORIGINAL_FRAMERATE)));
                params.remove(PictureQuality.PARAMETER_ORIGINAL_FRAMERATE);
            }
        }
        return pictureParams.toArray(new PictureParameter[0]);
    }

    /**
     * Convert SoundParameter List to PersistableBundle.
     */
    public static PersistableBundle convertSoundParameterListToPersistableBundle(
            SoundParameter[] parameters) {
        if (parameters == null) {
            return null;
        }

        PersistableBundle bundle = new PersistableBundle();
        for (SoundParameter sp: parameters) {
            int tag = sp.getTag();
            switch (tag) {
                case SoundParameter.surroundSoundEnabled:
                    if (sp.getSurroundSoundEnabled()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_SURROUND_SOUND, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_SURROUND_SOUND, false);
                    }
                    break;
                case SoundParameter.speakersEnabled:
                    if (sp.getSpeakersEnabled()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_SPEAKERS, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_SPEAKERS, false);
                    }
                    break;
                case SoundParameter.autoVolumeControl:
                    if (sp.getAutoVolumeControl()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL, false);
                    }
                    break;
                case SoundParameter.dtsDrc:
                    if (sp.getDtsDrc()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_DRC, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_DRC, false);
                    }
                    break;
                case SoundParameter.digitalOutputDelayMs:
                    bundle.putInt(SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS,
                            sp.getDigitalOutputDelayMs());
                    break;
                case SoundParameter.enhancedAudioReturnChannelEnabled:
                    if (sp.getEnhancedAudioReturnChannelEnabled()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_EARC, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_EARC, false);
                    }
                    break;
                case SoundParameter.balance:
                    bundle.putInt(SoundQuality.PARAMETER_BALANCE, sp.getBalance());
                    break;
                case SoundParameter.bass:
                    bundle.putInt(SoundQuality.PARAMETER_BASS, sp.getBass());
                    break;
                case SoundParameter.treble:
                    bundle.putInt(SoundQuality.PARAMETER_TREBLE, sp.getTreble());
                    break;
                case SoundParameter.speakersDelayMs:
                    bundle.putInt(SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS,
                            sp.getSpeakersDelayMs());
                    break;
                case SoundParameter.downmixMode:
                    bundle.putString(SoundQuality.PARAMETER_DOWN_MIX_MODE,
                            mapDownmixModeToString(sp.getDownmixMode()));
                    break;
                case SoundParameter.soundStyle:
                    bundle.putString(SoundQuality.PARAMETER_SOUND_STYLE,
                            mapSoundStyleToString(sp.getSoundStyle()));
                    break;
                case SoundParameter.digitalOutput:
                    bundle.putString(SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE,
                            mapDigitalOutputModeToString(sp.getDigitalOutput()));
                    break;
                case SoundParameter.dolbyDialogueEnhancer:
                    bundle.putString(SoundQuality.PARAMETER_DIALOGUE_ENHANCER,
                            mapQualityLevelToString(sp.getDolbyDialogueEnhancer()));
                    break;
                case SoundParameter.dtsVirtualX:
                    if (sp.getDtsVirtualX().tbHdx) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TBHDX, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TBHDX, false);
                    }
                    if (sp.getDtsVirtualX().limiter) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_LIMITER, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_LIMITER, false);
                    }
                    if (sp.getDtsVirtualX().truSurroundX) {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_SURROUND_X, true);
                    } else {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_SURROUND_X, false);
                    }
                    if (sp.getDtsVirtualX().truVolumeHd) {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_VOLUME_HD, true);
                    } else {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_VOLUME_HD, false);
                    }
                    if (sp.getDtsVirtualX().dialogClarity) {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_DIALOG_CLARITY, true);
                    } else {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DTS_VIRTUAL_X_DIALOG_CLARITY, false);
                    }
                    if (sp.getDtsVirtualX().definition) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DEFINITION, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DEFINITION, false);
                    }
                    if (sp.getDtsVirtualX().height) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_HEIGHT, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_HEIGHT, false);
                    }
                    break;
                case SoundParameter.dolbyAudioProcessing:
                    if (sp.getDolbyAudioProcessing().soundMode > -1) {
                        bundle.putString(
                                SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SOUND_MODE,
                                mapDolbySoundModeToString(sp.getDolbyAudioProcessing().soundMode));
                    }
                    if (sp.getDolbyAudioProcessing().volumeLeveler) {
                        bundle.putBoolean(SoundQuality
                                .PARAMETER_DOLBY_AUDIO_PROCESSING_VOLUME_LEVELER, true);
                    } else {
                        bundle.putBoolean(SoundQuality
                                .PARAMETER_DOLBY_AUDIO_PROCESSING_VOLUME_LEVELER, false);
                    }
                    if (sp.getDolbyAudioProcessing().surroundVirtualizer) {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SURROUND_VIRTUALIZER,
                                true);
                    } else {
                        bundle.putBoolean(
                                SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SURROUND_VIRTUALIZER,
                                false);
                    }
                    if (sp.getDolbyAudioProcessing().dolbyAtmos) {
                        bundle.putBoolean(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_DOLBY_ATMOS,
                                true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_DOLBY_ATMOS,
                                false);
                    }
                    break;
                case SoundParameter.balanceSpeaker:
                    bundle.putInt(SoundQuality.PARAMETER_BALANCE_SPEAKER, sp.getBalanceSpeaker());
                    break;
                case SoundParameter.balanceBluetooth:
                    bundle.putInt(SoundQuality.PARAMETER_BALANCE_BLUETOOTH,
                            sp.getBalanceBluetooth());
                    break;
                case SoundParameter.balanceHeadphone:
                    bundle.putInt(SoundQuality.PARAMETER_BALANCE_HEADPHONES,
                            sp.getBalanceHeadphone());
                    break;
                case SoundParameter.hiResAudio:
                    if (sp.getHiResAudio()) {
                        bundle.putBoolean(SoundQuality.PARAMETER_HI_RES_AUDIO, true);
                    } else {
                        bundle.putBoolean(SoundQuality.PARAMETER_HI_RES_AUDIO, false);
                    }
                    break;
                case SoundParameter.btLatencyUs:
                    bundle.putInt(SoundQuality.PARAMETER_BT_LATENCY_US, sp.getBtLatencyUs());
                    break;
                case SoundParameter.adSpeakerEnable:
                    bundle.putBoolean(SoundQuality.PARAMETER_AD_SPEAKER_ENABLE,
                            sp.getAdSpeakerEnable());
                    break;
                case SoundParameter.adHeadphoneEnable:
                    bundle.putBoolean(SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE,
                            sp.getAdHeadphoneEnable());
                    break;
                case SoundParameter.adVolume:
                    bundle.putInt(SoundQuality.PARAMETER_AD_VOLUME, sp.getAdVolume());
                    break;
                case SoundParameter.panFadeEnable:
                    bundle.putBoolean(SoundQuality.PARAMETER_PAN_FADE_ENABLE,
                            sp.getPanFadeEnable());
                    break;
                default:
                    Log.e(TAG, "Invalid sound parameter tag: " + tag);
                    break;
            }
        }
        return bundle;
    }
    /**
     * Convert PersistableBundle to SoundParameter List.
     */
    public static SoundParameter[] convertPersistableBundleToSoundParameterList(
            PersistableBundle params, int halVersion) {
        if (params == null) {
            return null;
        }
        //TODO: set EqualizerDetail
        List<SoundParameter> soundParams = new ArrayList<>();
        if (params.containsKey(SoundQuality.PARAMETER_BALANCE)) {
            soundParams.add(SoundParameter.balance(params.getInt(
                    SoundQuality.PARAMETER_BALANCE)));
            params.remove(SoundQuality.PARAMETER_BALANCE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_BASS)) {
            soundParams.add(SoundParameter.bass(params.getInt(SoundQuality.PARAMETER_BASS)));
            params.remove(SoundQuality.PARAMETER_BASS);
        }
        if (params.containsKey(SoundQuality.PARAMETER_TREBLE)) {
            soundParams.add(SoundParameter.treble(params.getInt(
                    SoundQuality.PARAMETER_TREBLE)));
            params.remove(SoundQuality.PARAMETER_TREBLE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_SURROUND_SOUND)) {
            soundParams.add(SoundParameter.surroundSoundEnabled(params.getBoolean(
                    SoundQuality.PARAMETER_SURROUND_SOUND)));
            params.remove(SoundQuality.PARAMETER_SURROUND_SOUND);
        }
        if (params.containsKey(SoundQuality.PARAMETER_SPEAKERS)) {
            soundParams.add(SoundParameter.speakersEnabled(params.getBoolean(
                    SoundQuality.PARAMETER_SPEAKERS)));
            params.remove(SoundQuality.PARAMETER_SPEAKERS);
        }
        if (params.containsKey(SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS)) {
            soundParams.add(SoundParameter.speakersDelayMs(params.getInt(
                    SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS)));
            params.remove(SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS);
        }
        if (params.containsKey(SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL)) {
            soundParams.add(SoundParameter.autoVolumeControl(params.getBoolean(
                    SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL)));
            params.remove(SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL);
        }
        if (params.containsKey(SoundQuality.PARAMETER_DTS_DRC)) {
            soundParams.add(SoundParameter.dtsDrc(params.getBoolean(
                    SoundQuality.PARAMETER_DTS_DRC)));
            params.remove(SoundQuality.PARAMETER_DTS_DRC);
        }
        if (params.containsKey(SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS)) {
            soundParams.add(SoundParameter.digitalOutputDelayMs(params.getInt(
                    SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS)));
            params.remove(SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS);
        }
        if (params.containsKey(SoundQuality.PARAMETER_EARC)) {
            soundParams.add(SoundParameter.enhancedAudioReturnChannelEnabled(params.getBoolean(
                    SoundQuality.PARAMETER_EARC)));
            params.remove(SoundQuality.PARAMETER_EARC);
        }
        if (params.containsKey(SoundQuality.PARAMETER_DOWN_MIX_MODE)) {
            String downMixModeString = params.getString(SoundQuality.PARAMETER_DOWN_MIX_MODE);
            if (downMixModeString != null) {
                byte downMixModeByte;
                switch (downMixModeString) {
                    case MediaQualityContract.DOWN_MIX_MODE_STEREO:
                        downMixModeByte = DownmixMode.STEREO;
                        break;
                    case MediaQualityContract.DOWN_MIX_MODE_SURROUND:
                        downMixModeByte = DownmixMode.SURROUND;
                        break;
                    case MediaQualityContract.DOWN_MIX_MODE_UNKNOWN:
                        downMixModeByte = DownmixMode.STEREO;
                        break;
                    default:
                        downMixModeByte = DownmixMode.STEREO;
                        Log.e("SoundParams", "Invalid down mix mode: "
                                + downMixModeString);
                }
                soundParams.add(SoundParameter.downmixMode(downMixModeByte));
            }
            params.remove(SoundQuality.PARAMETER_DOWN_MIX_MODE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_SOUND_STYLE)) {
            String soundStyleString = params.getString(SoundQuality.PARAMETER_SOUND_STYLE);
            if (soundStyleString != null) {
                byte soundStyleByte;
                switch (soundStyleString) {
                    case MediaQualityContract.SOUND_STYLE_USER:
                        soundStyleByte = SoundStyle.USER;
                        break;
                    case MediaQualityContract.SOUND_STYLE_STANDARD:
                        soundStyleByte = SoundStyle.STANDARD;
                        break;
                    case MediaQualityContract.SOUND_STYLE_VIVID:
                        soundStyleByte = SoundStyle.VIVID;
                        break;
                    case MediaQualityContract.SOUND_STYLE_SPORTS:
                        soundStyleByte = SoundStyle.SPORTS;
                        break;
                    case MediaQualityContract.SOUND_STYLE_MOVIE:
                        soundStyleByte = SoundStyle.MOVIE;
                        break;
                    case MediaQualityContract.SOUND_STYLE_MUSIC:
                        soundStyleByte = SoundStyle.MUSIC;
                        break;
                    case MediaQualityContract.SOUND_STYLE_NEWS:
                        soundStyleByte = SoundStyle.NEWS;
                        break;
                    case MediaQualityContract.SOUND_STYLE_AUTO:
                        soundStyleByte = SoundStyle.AUTO;
                        break;
                    case MediaQualityContract.SOUND_STYLE_UNKNOWN:
                        soundStyleByte = SoundStyle.USER;
                        break;
                    default:
                        soundStyleByte = SoundStyle.USER;
                        Log.e("SoundParams", "Invalid sound style: "
                                + soundStyleString);
                }
                soundParams.add(SoundParameter.soundStyle(soundStyleByte));
            }
            params.remove(SoundQuality.PARAMETER_SOUND_STYLE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE)) {
            String digitalOutputModeString = params.getString(
                    SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE);
            if (digitalOutputModeString != null) {
                byte digitalOutputModeByte;
                switch (digitalOutputModeString) {
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_AUTO:
                        digitalOutputModeByte = DigitalOutput.AUTO;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_BYPASS:
                        digitalOutputModeByte = DigitalOutput.BYPASS;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_PCM:
                        digitalOutputModeByte = DigitalOutput.PCM;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_DIGITAL_PLUS:
                        digitalOutputModeByte = DigitalOutput.DolbyDigitalPlus;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_DIGITAL:
                        digitalOutputModeByte = DigitalOutput.DolbyDigital;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_MAT:
                        digitalOutputModeByte = DigitalOutput.DolbyMat;
                        break;
                    case MediaQualityContract.DIGITAL_OUTPUT_MODE_UNKNOWN:
                        digitalOutputModeByte = DigitalOutput.AUTO;
                        break;
                    default:
                        digitalOutputModeByte = DigitalOutput.AUTO;
                        Log.e("SoundParams", "Invalid digitalOutputMode: "
                                + digitalOutputModeString);
                }
                soundParams.add(SoundParameter.digitalOutput(digitalOutputModeByte));
            }
            params.remove(SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_DIALOGUE_ENHANCER)) {
            String dialogueEnhancerString = params.getString(
                    SoundQuality.PARAMETER_DIALOGUE_ENHANCER);
            if (dialogueEnhancerString != null) {
                byte dialogueEnhancerByte = mapQualityLevel(dialogueEnhancerString);
                soundParams.add(SoundParameter.dolbyDialogueEnhancer(dialogueEnhancerByte));
            }
            params.remove(SoundQuality.PARAMETER_DIALOGUE_ENHANCER);
        }
        if (params.getBoolean(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING)) {
            DolbyAudioProcessing dab = new DolbyAudioProcessing();
            if (params.containsKey(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SOUND_MODE)) {
                String dolbySoundModeString = params.getString(
                        SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SOUND_MODE);
                if (dolbySoundModeString != null) {
                    byte dolbySoundModeByte;
                    switch (dolbySoundModeString) {
                        case MediaQualityContract.DOLBY_SOUND_MODE_GAME:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.GAME;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_MOVIE:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.MOVIE;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_MUSIC:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.MUSIC;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_NEWS:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.NEWS;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_STANDARD:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.STANDARD;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_STADIUM:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.STADIUM;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_USER:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.USER;
                            break;
                        case MediaQualityContract.DOLBY_SOUND_MODE_UNKNOWN:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.USER;
                            break;
                        default:
                            dolbySoundModeByte = DolbyAudioProcessing.SoundMode.USER;
                            Log.e("SoundParams", "Invalid dolby sound mode: "
                                    + dolbySoundModeString);
                    }
                    dab.soundMode = dolbySoundModeByte;
                }
                params.remove(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SOUND_MODE);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_VOLUME_LEVELER)) {
                dab.volumeLeveler = params
                        .getBoolean(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_VOLUME_LEVELER);
                params.remove(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_VOLUME_LEVELER);
            }
            if (params.containsKey(
                    SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SURROUND_VIRTUALIZER)) {
                dab.surroundVirtualizer = params.getBoolean(
                        SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SURROUND_VIRTUALIZER);
                params.remove(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_SURROUND_VIRTUALIZER);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_DOLBY_ATMOS)) {
                dab.dolbyAtmos = params
                        .getBoolean(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_DOLBY_ATMOS);
                params.remove(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING_DOLBY_ATMOS);
            }
            soundParams.add(SoundParameter.dolbyAudioProcessing(dab));
        }

        if (params.getBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X)) {
            DtsVirtualX dts = new DtsVirtualX();
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TBHDX)) {
                dts.tbHdx = params.getBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TBHDX);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TBHDX);
            }

            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_LIMITER)) {
                dts.limiter = params.getBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_LIMITER);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_LIMITER);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_SURROUND_X)) {
                dts.truSurroundX = params.getBoolean(
                        SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_SURROUND_X);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_SURROUND_X);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_VOLUME_HD)) {
                dts.truVolumeHd = params.getBoolean(
                        SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_VOLUME_HD);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_TRU_VOLUME_HD);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DIALOG_CLARITY)) {
                dts.dialogClarity = params.getBoolean(
                        SoundQuality.PARAMETER_DTS_VIRTUAL_X_DIALOG_CLARITY);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DIALOG_CLARITY);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DEFINITION)) {
                dts.definition = params.getBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DEFINITION);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_DEFINITION);
            }
            if (params.containsKey(SoundQuality.PARAMETER_DTS_VIRTUAL_X_HEIGHT)) {
                dts.height = params.getBoolean(SoundQuality.PARAMETER_DTS_VIRTUAL_X_HEIGHT);
                params.remove(SoundQuality.PARAMETER_DTS_VIRTUAL_X_HEIGHT);
            }
            soundParams.add(SoundParameter.dtsVirtualX(dts));
        }
        if (params.containsKey(SoundQuality.PARAMETER_AD_SPEAKER_ENABLE)) {
            soundParams.add(SoundParameter.adSpeakerEnable(params.getBoolean(
                    SoundQuality.PARAMETER_AD_SPEAKER_ENABLE)));
            params.remove(SoundQuality.PARAMETER_AD_SPEAKER_ENABLE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE)) {
            soundParams.add(SoundParameter.adHeadphoneEnable(params.getBoolean(
                    SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE)));
            params.remove(SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE);
        }
        if (params.containsKey(SoundQuality.PARAMETER_AD_VOLUME)) {
            soundParams.add(SoundParameter.adVolume(params.getInt(
                    SoundQuality.PARAMETER_AD_VOLUME)));
            params.remove(SoundQuality.PARAMETER_AD_VOLUME);
        }
        if (params.containsKey(SoundQuality.PARAMETER_PAN_FADE_ENABLE)) {
            soundParams.add(SoundParameter.panFadeEnable(params.getBoolean(
                    SoundQuality.PARAMETER_PAN_FADE_ENABLE)));
            params.remove(SoundQuality.PARAMETER_PAN_FADE_ENABLE);
        }
        if (halVersion > 1) {
            if (params.containsKey(SoundQuality.PARAMETER_BALANCE_SPEAKER)) {
                soundParams.add(SoundParameter.balanceSpeaker(params.getInt(
                        SoundQuality.PARAMETER_BALANCE_SPEAKER)));
                params.remove(SoundQuality.PARAMETER_BALANCE_SPEAKER);
            }
            if (params.containsKey(SoundQuality.PARAMETER_BALANCE_BLUETOOTH)) {
                soundParams.add(SoundParameter.balanceBluetooth(params.getInt(
                        SoundQuality.PARAMETER_BALANCE_BLUETOOTH)));
                params.remove(SoundQuality.PARAMETER_BALANCE_BLUETOOTH);
            }
            if (params.containsKey(SoundQuality.PARAMETER_BALANCE_HEADPHONES)) {
                soundParams.add(SoundParameter.balanceHeadphone(params.getInt(
                        SoundQuality.PARAMETER_BALANCE_HEADPHONES)));
                params.remove(SoundQuality.PARAMETER_BALANCE_HEADPHONES);
            }
            if (params.containsKey(SoundQuality.PARAMETER_HI_RES_AUDIO)) {
                soundParams.add(SoundParameter.hiResAudio(params.getBoolean(
                        SoundQuality.PARAMETER_HI_RES_AUDIO)));
                params.remove(SoundQuality.PARAMETER_HI_RES_AUDIO);
            }
            if (params.containsKey(SoundQuality.PARAMETER_BT_LATENCY_US)) {
                soundParams.add(SoundParameter.btLatencyUs(params.getInt(
                        SoundQuality.PARAMETER_BT_LATENCY_US)));
                params.remove(SoundQuality.PARAMETER_BT_LATENCY_US);
            }
        }
        return soundParams.toArray(new SoundParameter[0]);
    }

    private static String persistableBundleToJson(PersistableBundle bundle) {
        JSONObject json = new JSONObject();
        for (String key : bundle.keySet()) {
            Object value = bundle.get(key);
            try {
                if (value instanceof String) {
                    json.put(key, bundle.getString(key));
                } else if (value instanceof Integer) {
                    json.put(key, bundle.getInt(key));
                } else if (value instanceof Long) {
                    json.put(key, bundle.getLong(key));
                } else if (value instanceof Boolean) {
                    json.put(key, bundle.getBoolean(key));
                } else if (value instanceof Double) {
                    json.put(key, Double.toString(bundle.getDouble(key)));
                } else if (value instanceof int[]) {
                    json.put(key, new JSONArray(bundle.getIntArray(key)));
                }
            } catch (JSONException e) {
                Log.e(TAG, "Unable to serialize ", e);
            }
        }
        return json.toString();
    }

    private static PersistableBundle jsonToPersistableBundle(String jsonString) {
        PersistableBundle bundle = new PersistableBundle();
        if (jsonString != null) {
            JSONObject jsonObject = null;
            try {
                jsonObject = new JSONObject(jsonString);

                Iterator<String> keys = jsonObject.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    Object value = jsonObject.get(key);

                    if (value instanceof String) {
                        if (key.equals(PictureQuality.PARAMETER_BRIGHTNESS)) {
                            try {
                                bundle.putDouble(key, Double.parseDouble((String) value));
                            } catch (NumberFormatException e) {
                                Log.e(TAG, "Error when parsing brightness value as double");
                            }
                        } else {
                            bundle.putString(key, (String) value);
                        }
                    } else if (value instanceof Integer) {
                        bundle.putInt(key, (Integer) value);
                    } else if (value instanceof Boolean) {
                        bundle.putBoolean(key, (Boolean) value);
                    } else if (value instanceof Double) {
                        bundle.putDouble(key, (Double) value);
                    } else if (value instanceof Long) {
                        bundle.putLong(key, (Long) value);
                    } else if (value instanceof JSONArray jsonArray) {
                        // Check the type of the element so we know it's int array. May expend more
                        // if any parameters require string, double, long array in the future.
                        if (jsonArray.length() > 0) {
                            Object firstElement = jsonArray.get(0);
                            if (firstElement instanceof Integer) {
                                int[] intArray = new int[jsonArray.length()];
                                for (int i = 0; i < jsonArray.length(); i++) {
                                    intArray[i] = jsonArray.getInt(i);
                                }
                                bundle.putIntArray(key, intArray);
                            }
                        }
                    }
                }
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        }
        return bundle;
    }

    /**
     * Converts the framework panel technology int to the HAL PanelTechnology enum.
     *
     * @param frameworkPanelTechnology The framework panel technology, as defined in
     *         {@link MediaQualityContract.PanelTechnology}.
     * @return The corresponding HAL {@link PanelTechnologyType} enum.
     * @throws IllegalArgumentException if the frameworkPanelTechnology is not a valid, known value.
     */
    public static int mapPanelTechnologyToHal(
            @MediaQualityContract.PanelTechnology int frameworkPanelTechnology) {
        return switch (frameworkPanelTechnology) {
            case MediaQualityContract.PANEL_TECHNOLOGY_OLED -> PanelTechnologyType.OLED;
            case MediaQualityContract.PANEL_TECHNOLOGY_UNKNOWN -> -1;
            default -> {
                Log.w(TAG, "Unknown panel technology received: " + frameworkPanelTechnology);
                yield -1;
            }
        };
    }

    /**
     * Populates the given map with the ID and generated UUID.
     */
    public static void populateTempIdMap(BiMap<Long, String> map, Long id) {
        if (id != null && map.getValue(id) == null) {
            String uuid;
            int attempts = 0;
            while (attempts < MAX_UUID_GENERATION_ATTEMPTS) {
                uuid = UUID.randomUUID().toString();
                if (map.getKey(uuid) == null) {
                    map.put(id, uuid);
                    return;
                }
                attempts++;
            }
        }
    }

    /**
     * Get Content Values.
     */
    public static ContentValues getContentValues(Long dbId, Integer profileType, String name,
            String packageName, String inputId, PersistableBundle params) {
        return getContentValues(dbId, profileType, name, packageName, inputId, params, null);
    }

    public static ContentValues getContentValues(Long dbId, Integer profileType, String name,
            String packageName, String inputId, PersistableBundle params,
            Map<String, PersistableBundle> streamStatusVariants) {
        ContentValues values = new ContentValues();
        if (dbId != null) {
            values.put(BaseParameters.PARAMETER_ID, dbId);
        }
        if (profileType != null) {
            values.put(BaseParameters.PARAMETER_TYPE, profileType);
        }
        if (name != null) {
            values.put(BaseParameters.PARAMETER_NAME, name);
        }
        if (packageName != null) {
            values.put(BaseParameters.PARAMETER_PACKAGE, packageName);
        }
        if (inputId != null) {
            values.put(BaseParameters.PARAMETER_INPUT_ID, inputId);
        }
        if (params != null) {
            values.put(SETTINGS, persistableBundleToJson(params));
        }
        if (streamStatusVariants != null && !streamStatusVariants.isEmpty()) {
            values.put(MediaQualityDbHelper.VARIANTS, variantsToJson(streamStatusVariants));
        }
        return values;
    }

    private static String variantsToJson(Map<String, PersistableBundle> variants) {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, PersistableBundle> entry : variants.entrySet()) {
            try {
                json.put(entry.getKey(), new JSONObject(persistableBundleToJson(entry.getValue())));
            } catch (JSONException e) {
                Log.e(TAG, "Unable to serialize variant " + entry.getKey(), e);
            }
        }
        return json.toString();
    }

    private static Map<String, PersistableBundle> jsonToVariantsMap(String jsonString) {
        Map<String, PersistableBundle> map = new HashMap<>();
        if (jsonString != null && !jsonString.isEmpty()) {
            try {
                JSONObject jsonObject = new JSONObject(jsonString);
                Iterator<String> keys = jsonObject.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    JSONObject variantJson = jsonObject.getJSONObject(key);
                    map.put(key, jsonToPersistableBundle(variantJson.toString()));
                }
            } catch (JSONException e) {
                Log.e(TAG, "Unable to deserialize variants", e);
            }
        }
        return map;
    }

    /**
     * Get Picture Profile Columns.
     */
    public static String[] getPictureProfileColumns(boolean includeParams) {
        ArrayList<String> columns = new ArrayList<>(Arrays.asList(
                BaseParameters.PARAMETER_ID,
                BaseParameters.PARAMETER_TYPE,
                BaseParameters.PARAMETER_NAME,
                BaseParameters.PARAMETER_INPUT_ID,
                BaseParameters.PARAMETER_PACKAGE)
        );
        if (includeParams) {
            columns.add(SETTINGS);
            columns.add(MediaQualityDbHelper.VARIANTS);
        }
        return columns.toArray(new String[0]);
    }

    /**
     * Get Sound Profile Columns.
     */
    public static String[] getSoundProfileColumns(boolean includeParams) {
        ArrayList<String> columns = new ArrayList<>(Arrays.asList(
                BaseParameters.PARAMETER_ID,
                BaseParameters.PARAMETER_TYPE,
                BaseParameters.PARAMETER_NAME,
                BaseParameters.PARAMETER_INPUT_ID,
                BaseParameters.PARAMETER_PACKAGE)
        );
        if (includeParams) {
            columns.add(SETTINGS);
        }
        return columns.toArray(new String[0]);
    }

    /**
     * Convert cursor to Picture Profile with temporary UUID.
     */
    public static PictureProfile convertCursorToPictureProfileWithTempId(Cursor cursor,
            BiMap<Long, String> map) {
        String tmpId = getTempId(map, cursor);
        Long dbId = map.getKey(tmpId);
        PictureProfileHandle handle = dbId == null
                ? PictureProfileHandle.NONE : new PictureProfileHandle(dbId);
        return new PictureProfile(
                tmpId,
                getType(cursor),
                getName(cursor),
                getInputId(cursor),
                getPackageName(cursor),
                jsonToPersistableBundle(getSettingsString(cursor)),
                handle,
                jsonToVariantsMap(getVariantsString(cursor))
        );
    }

    /**
     * Convert cursor to Sound Profile with temporary UUID.
     */
    public static SoundProfile convertCursorToSoundProfileWithTempId(Cursor cursor, BiMap<Long,
            String> map) {
        return new SoundProfile(
                getTempId(map, cursor),
                getType(cursor),
                getName(cursor),
                getInputId(cursor),
                getPackageName(cursor),
                jsonToPersistableBundle(getSettingsString(cursor)),
                SOUND_PROFILE_HANDLE_NONE
        );
    }

    /**
     * Convert parameter to byte array.
     */
    public static byte[] convertParameterToByteArray(List<String> names) {
        /**
         * TODO Add following to ParameterName & add conversion here.
         * - PICTURE_QUALITY_EVENT_TYPE
         * - PANEL_INIT_MAX_LUMINCE_NITS
         */
        if (names == null) return null;

        HashSet<String> nameMap = new HashSet<>(names);

        List<Byte> bytes = new ArrayList<>();
        // Picture Quality parameters
        if (nameMap.contains(PictureQuality.PARAMETER_BRIGHTNESS)) {
            bytes.add(ParameterName.BRIGHTNESS);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_CONTRAST)) {
            bytes.add(ParameterName.CONTRAST);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_STREAM_STATUS)) {
            bytes.add(ParameterName.STREAM_STATUS);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_SHARPNESS)) {
            bytes.add(ParameterName.SHARPNESS);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_SATURATION)) {
            bytes.add(ParameterName.SATURATION);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_HUE)) {
            bytes.add(ParameterName.HUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS)) {
            bytes.add(ParameterName.COLOR_TUNER_BRIGHTNESS);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET)) {
            bytes.add(ParameterName.COLOR_TUNER_RED_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET)) {
            bytes.add(ParameterName.COLOR_TUNER_GREEN_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET)) {
            bytes.add(ParameterName.COLOR_TUNER_BLUE_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN)) {
            bytes.add(ParameterName.COLOR_TUNER_RED_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN)) {
            bytes.add(ParameterName.COLOR_TUNER_GREEN_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN)) {
            bytes.add(ParameterName.COLOR_TUNER_BLUE_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_NOISE_REDUCTION)) {
            bytes.add(ParameterName.NOISE_REDUCTION);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION)) {
            bytes.add(ParameterName.MPEG_NOISE_REDUCTION);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_FLESH_TONE)) {
            bytes.add(ParameterName.FLASH_TONE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_DECONTOUR)) {
            bytes.add(ParameterName.DE_CONTOUR);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL)) {
            bytes.add(ParameterName.DYNAMIC_LUMA_CONTROL);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_FILM_MODE)) {
            bytes.add(ParameterName.FILM_MODE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_BLACK_STRETCH)) {
            bytes.add(ParameterName.BLACK_STRETCH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_BLUE_STRETCH)) {
            bytes.add(ParameterName.BLUE_STRETCH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNE)) {
            bytes.add(ParameterName.COLOR_TUNE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_GLOBAL_DIMMING)) {
            bytes.add(ParameterName.GLOBE_DIMMING);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED)) {
            bytes.add(ParameterName.AUTO_PICTUREQUALITY_ENABLED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED)) {
            bytes.add(ParameterName.AUTO_SUPER_RESOLUTION_ENABLED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_LEVEL_RANGE)) {
            bytes.add(ParameterName.LEVEL_RANGE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_GAMUT_MAPPING)) {
            bytes.add(ParameterName.GAMUT_MAPPING);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_PC_MODE)) {
            bytes.add(ParameterName.PC_MODE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_LOW_LATENCY)) {
            bytes.add(ParameterName.LOW_LATENCY);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_VRR)) {
            bytes.add(ParameterName.VRR);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_CVRR)) {
            bytes.add(ParameterName.CVRR);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_HDMI_RGB_RANGE)) {
            bytes.add(ParameterName.HDMI_RGB_RANGE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_SPACE)) {
            bytes.add(ParameterName.COLOR_SPACE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID)) {
            bytes.add(ParameterName.PANEL_INIT_MAX_LUMINCE_VALID);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_GAMMA)) {
            bytes.add(ParameterName.GAMMA);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_RED_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_GREEN_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_BLUE_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_RED_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_GREEN_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET)) {
            bytes.add(ParameterName.COLOR_TEMPERATURE_BLUE_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_ELEVEN_POINT_RED)) {
            bytes.add(ParameterName.ELEVEN_POINT_RED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_ELEVEN_POINT_GREEN)) {
            bytes.add(ParameterName.ELEVEN_POINT_GREEN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_ELEVEN_POINT_BLUE)) {
            bytes.add(ParameterName.ELEVEN_POINT_BLUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_LOW_BLUE_LIGHT)) {
            bytes.add(ParameterName.LOW_BLUE_LIGHT);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_LD_MODE)) {
            bytes.add(ParameterName.LD_MODE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_RED_GAIN)) {
            bytes.add(ParameterName.OSD_RED_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_GREEN_GAIN)) {
            bytes.add(ParameterName.OSD_GREEN_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_BLUE_GAIN)) {
            bytes.add(ParameterName.OSD_BLUE_GAIN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_RED_OFFSET)) {
            bytes.add(ParameterName.OSD_RED_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_GREEN_OFFSET)) {
            bytes.add(ParameterName.OSD_GREEN_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_BLUE_OFFSET)) {
            bytes.add(ParameterName.OSD_BLUE_OFFSET);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_HUE)) {
            bytes.add(ParameterName.OSD_HUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_SATURATION)) {
            bytes.add(ParameterName.OSD_SATURATION);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_OSD_CONTRAST)) {
            bytes.add(ParameterName.OSD_CONTRAST);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SWITCH)) {
            bytes.add(ParameterName.COLOR_TUNER_SWITCH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_RED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_GREEN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_BLUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_CYAN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_MAGENTA);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_YELLOW);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH)) {
            bytes.add(ParameterName.COLOR_TUNER_HUE_FLESH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_RED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_GREEN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_BLUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_CYAN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_MAGENTA);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_YELLOW);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH)) {
            bytes.add(ParameterName.COLOR_TUNER_SATURATION_FLESH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_RED);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_GREEN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_BLUE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_CYAN);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_MAGENTA);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_YELLOW);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH)) {
            bytes.add(ParameterName.COLOR_TUNER_LUMINANCE_FLESH);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_MEMC_EFFECT)) {
            bytes.add(ParameterName.MEMC_EFFECT);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_MEMC_DEBLUR)) {
            bytes.add(ParameterName.MEMC_DEBLUR);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_ORIGINAL_FRAMERATE)) {
            bytes.add(ParameterName.REAL_CINEMA);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_3D_MODE)) {
            bytes.add(ParameterName.THREE_D_MODE);
        }
        if (nameMap.contains(PictureQuality.PARAMETER_3D_TO_2D)) {
            bytes.add(ParameterName.THREE_D_TO_2D);
        }

        // Sound Quality parameters
        if (nameMap.contains(SoundQuality.PARAMETER_BALANCE)) {
            bytes.add(ParameterName.BALANCE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_BASS)) {
            bytes.add(ParameterName.BASS);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_TREBLE)) {
            bytes.add(ParameterName.TREBLE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_SURROUND_SOUND)) {
            bytes.add(ParameterName.SURROUND_SOUND_ENABLED);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_EQUALIZER_SETTINGS)) {
            bytes.add(ParameterName.EQUALIZER_DETAIL);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_SPEAKERS)) {
            bytes.add(ParameterName.SPEAKERS_ENABLED);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS)) {
            bytes.add(ParameterName.SPEAKERS_DELAY_MS);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_EARC)) {
            bytes.add(ParameterName.ENHANCED_AUDIO_RETURN_CHANNEL_ENABLED);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL)) {
            bytes.add(ParameterName.AUTO_VOLUME_CONTROL);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DOWN_MIX_MODE)) {
            bytes.add(ParameterName.DOWNMIX_MODE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DTS_DRC)) {
            bytes.add(ParameterName.DTS_DRC);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING)) {
            bytes.add(ParameterName.DOLBY_AUDIO_PROCESSING);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DIALOGUE_ENHANCER)) {
            bytes.add(ParameterName.DOLBY_DIALOGUE_ENHANCER);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DTS_VIRTUAL_X)) {
            bytes.add(ParameterName.DTS_VIRTUAL_X);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS)) {
            bytes.add(ParameterName.DIGITAL_OUTPUT_DELAY_MS);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE)) {
            bytes.add(ParameterName.DIGITAL_OUTPUT);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_SOUND_STYLE)) {
            bytes.add(ParameterName.SOUND_STYLE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_BALANCE_SPEAKER)) {
            bytes.add(ParameterName.BALANCE_SPEAKER);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_BALANCE_BLUETOOTH)) {
            bytes.add(ParameterName.BALANCE_BLUETOOTH);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_BALANCE_HEADPHONES)) {
            bytes.add(ParameterName.BALANCE_HEADPHONE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_HI_RES_AUDIO)) {
            bytes.add(ParameterName.HI_RES_AUDIO);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_BT_LATENCY_US)) {
            bytes.add(ParameterName.BT_LATENCY_US);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE)) {
            bytes.add(ParameterName.AD_HEADPHONE_ENABLE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_AD_SPEAKER_ENABLE)) {
            bytes.add(ParameterName.AD_SPEAKER_ENABLE);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_AD_VOLUME)) {
            bytes.add(ParameterName.AD_VOLUME);
        }
        if (nameMap.contains(SoundQuality.PARAMETER_PAN_FADE_ENABLE)) {
            bytes.add(ParameterName.PAN_FADE_ENABLE);
        }

        byte[] byteArray = new byte[bytes.size()];
        for (int i = 0; i < bytes.size(); i++) {
            byteArray[i] = bytes.get(i);
        }
        return byteArray;
    }

    /**
     * Remove the pre-defined parameters, the parameters that are left in the list are vendor
     * parameters.
     */
    public static void getVendorParamsByRemovePreDefineParams(List<String> names) {
        if (names == null) {
            return;
        }
        names.removeAll(PREDEFINED_NAMES);
    }

    /**
     * Get Parameter Name based on byte.
     */
    public static String getParameterName(byte pn) {
        Map<Byte, String> parameterNameMap = new HashMap<>();
        parameterNameMap.put(ParameterName.BRIGHTNESS, PictureQuality.PARAMETER_BRIGHTNESS);
        parameterNameMap.put(ParameterName.CONTRAST, PictureQuality.PARAMETER_CONTRAST);
        parameterNameMap.put(ParameterName.STREAM_STATUS, PictureQuality.PARAMETER_STREAM_STATUS);
        parameterNameMap.put(ParameterName.SHARPNESS, PictureQuality.PARAMETER_SHARPNESS);
        parameterNameMap.put(ParameterName.SATURATION, PictureQuality.PARAMETER_SATURATION);
        parameterNameMap.put(ParameterName.HUE, PictureQuality.PARAMETER_HUE);
        parameterNameMap.put(ParameterName.COLOR_TUNER_BRIGHTNESS,
                PictureQuality.PARAMETER_COLOR_TUNER_BRIGHTNESS);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE);
        parameterNameMap.put(ParameterName.COLOR_TUNER_RED_OFFSET,
                PictureQuality.PARAMETER_COLOR_TUNER_RED_OFFSET);
        parameterNameMap.put(ParameterName.COLOR_TUNER_GREEN_OFFSET,
                PictureQuality.PARAMETER_COLOR_TUNER_GREEN_OFFSET);
        parameterNameMap.put(ParameterName.COLOR_TUNER_BLUE_OFFSET,
                PictureQuality.PARAMETER_COLOR_TUNER_BLUE_OFFSET);
        parameterNameMap.put(ParameterName.COLOR_TUNER_RED_GAIN,
                PictureQuality.PARAMETER_COLOR_TUNER_RED_GAIN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_GREEN_GAIN,
                PictureQuality.PARAMETER_COLOR_TUNER_GREEN_GAIN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_BLUE_GAIN,
                PictureQuality.PARAMETER_COLOR_TUNER_BLUE_GAIN);
        parameterNameMap.put(ParameterName.NOISE_REDUCTION,
                PictureQuality.PARAMETER_NOISE_REDUCTION);
        parameterNameMap.put(ParameterName.MPEG_NOISE_REDUCTION,
                PictureQuality.PARAMETER_MPEG_NOISE_REDUCTION);
        parameterNameMap.put(ParameterName.FLASH_TONE, PictureQuality.PARAMETER_FLESH_TONE);
        parameterNameMap.put(ParameterName.DE_CONTOUR, PictureQuality.PARAMETER_DECONTOUR);
        parameterNameMap.put(ParameterName.DYNAMIC_LUMA_CONTROL,
                PictureQuality.PARAMETER_DYNAMIC_LUMA_CONTROL);
        parameterNameMap.put(ParameterName.FILM_MODE,
                PictureQuality.PARAMETER_FILM_MODE);
        parameterNameMap.put(ParameterName.BLACK_STRETCH,
                PictureQuality.PARAMETER_BLACK_STRETCH);
        parameterNameMap.put(ParameterName.BLUE_STRETCH,
                PictureQuality.PARAMETER_BLUE_STRETCH);
        parameterNameMap.put(ParameterName.COLOR_TUNE,
                PictureQuality.PARAMETER_COLOR_TUNE);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE);
        parameterNameMap.put(ParameterName.GLOBE_DIMMING,
                PictureQuality.PARAMETER_GLOBAL_DIMMING);
        parameterNameMap.put(ParameterName.AUTO_PICTUREQUALITY_ENABLED,
                PictureQuality.PARAMETER_AUTO_PICTURE_QUALITY_ENABLED);
        parameterNameMap.put(ParameterName.AUTO_SUPER_RESOLUTION_ENABLED,
                PictureQuality.PARAMETER_AUTO_SUPER_RESOLUTION_ENABLED);
        parameterNameMap.put(ParameterName.LEVEL_RANGE, PictureQuality.PARAMETER_LEVEL_RANGE);
        parameterNameMap.put(ParameterName.GAMUT_MAPPING,
                PictureQuality.PARAMETER_GAMUT_MAPPING);
        parameterNameMap.put(ParameterName.PC_MODE, PictureQuality.PARAMETER_PC_MODE);
        parameterNameMap.put(ParameterName.LOW_LATENCY, PictureQuality.PARAMETER_LOW_LATENCY);
        parameterNameMap.put(ParameterName.VRR, PictureQuality.PARAMETER_VRR);
        parameterNameMap.put(ParameterName.CVRR, PictureQuality.PARAMETER_CVRR);
        parameterNameMap.put(ParameterName.HDMI_RGB_RANGE,
                PictureQuality.PARAMETER_HDMI_RGB_RANGE);
        parameterNameMap.put(ParameterName.COLOR_SPACE, PictureQuality.PARAMETER_COLOR_SPACE);
        parameterNameMap.put(ParameterName.PANEL_INIT_MAX_LUMINCE_VALID,
                PictureQuality.PARAMETER_PANEL_INIT_MAX_LUMINCE_VALID);
        parameterNameMap.put(ParameterName.GAMMA, PictureQuality.PARAMETER_GAMMA);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_RED_GAIN,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_GAIN);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_GREEN_GAIN,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_GAIN);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_BLUE_GAIN,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_GAIN);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_RED_OFFSET,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_RED_OFFSET);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_GREEN_OFFSET,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_GREEN_OFFSET);
        parameterNameMap.put(ParameterName.COLOR_TEMPERATURE_BLUE_OFFSET,
                PictureQuality.PARAMETER_COLOR_TEMPERATURE_BLUE_OFFSET);
        parameterNameMap.put(ParameterName.ELEVEN_POINT_RED,
                PictureQuality.PARAMETER_ELEVEN_POINT_RED);
        parameterNameMap.put(ParameterName.ELEVEN_POINT_GREEN,
                PictureQuality.PARAMETER_ELEVEN_POINT_GREEN);
        parameterNameMap.put(ParameterName.ELEVEN_POINT_BLUE,
                PictureQuality.PARAMETER_ELEVEN_POINT_BLUE);
        parameterNameMap.put(ParameterName.LOW_BLUE_LIGHT,
                PictureQuality.PARAMETER_LOW_BLUE_LIGHT);
        parameterNameMap.put(ParameterName.LD_MODE, PictureQuality.PARAMETER_LD_MODE);
        parameterNameMap.put(ParameterName.OSD_RED_GAIN, PictureQuality.PARAMETER_OSD_RED_GAIN);
        parameterNameMap.put(ParameterName.OSD_GREEN_GAIN,
                PictureQuality.PARAMETER_OSD_GREEN_GAIN);
        parameterNameMap.put(ParameterName.OSD_BLUE_GAIN,
                PictureQuality.PARAMETER_OSD_BLUE_GAIN);
        parameterNameMap.put(ParameterName.OSD_RED_OFFSET,
                PictureQuality.PARAMETER_OSD_RED_OFFSET);
        parameterNameMap.put(ParameterName.OSD_GREEN_OFFSET,
                PictureQuality.PARAMETER_OSD_GREEN_OFFSET);
        parameterNameMap.put(ParameterName.OSD_BLUE_OFFSET,
                PictureQuality.PARAMETER_OSD_BLUE_OFFSET);
        parameterNameMap.put(ParameterName.OSD_HUE, PictureQuality.PARAMETER_OSD_HUE);
        parameterNameMap.put(ParameterName.OSD_SATURATION,
                PictureQuality.PARAMETER_OSD_SATURATION);
        parameterNameMap.put(ParameterName.OSD_CONTRAST,
                PictureQuality.PARAMETER_OSD_CONTRAST);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SWITCH,
                PictureQuality.PARAMETER_COLOR_TUNER_SWITCH);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_RED,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_RED);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_GREEN,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_GREEN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_BLUE,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_BLUE);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_CYAN,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_CYAN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_MAGENTA,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_MAGENTA);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_YELLOW,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_YELLOW);
        parameterNameMap.put(ParameterName.COLOR_TUNER_HUE_FLESH,
                PictureQuality.PARAMETER_COLOR_TUNER_HUE_FLESH);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_RED,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_RED);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_GREEN,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_GREEN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_BLUE,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_BLUE);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_CYAN,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_CYAN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_MAGENTA,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_MAGENTA);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_YELLOW,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_YELLOW);
        parameterNameMap.put(ParameterName.COLOR_TUNER_SATURATION_FLESH,
                PictureQuality.PARAMETER_COLOR_TUNER_SATURATION_FLESH);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_RED,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_RED);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_GREEN,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_GREEN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_BLUE,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_BLUE);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_CYAN,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_CYAN);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_MAGENTA,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_MAGENTA);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_YELLOW,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_YELLOW);
        parameterNameMap.put(ParameterName.COLOR_TUNER_LUMINANCE_FLESH,
                PictureQuality.PARAMETER_COLOR_TUNER_LUMINANCE_FLESH);
        parameterNameMap.put(ParameterName.MEMC_EFFECT,
                PictureQuality.PARAMETER_MEMC_EFFECT);
        parameterNameMap.put(ParameterName.MEMC_DEBLUR,
                PictureQuality.PARAMETER_MEMC_DEBLUR);
        parameterNameMap.put(ParameterName.REAL_CINEMA,
                PictureQuality.PARAMETER_ORIGINAL_FRAMERATE);
        parameterNameMap.put(ParameterName.THREE_D_MODE,
                PictureQuality.PARAMETER_3D_MODE);
        parameterNameMap.put(ParameterName.THREE_D_TO_2D,
                PictureQuality.PARAMETER_3D_TO_2D);
        parameterNameMap.put(ParameterName.BALANCE, SoundQuality.PARAMETER_BALANCE);
        parameterNameMap.put(ParameterName.BASS, SoundQuality.PARAMETER_BASS);
        parameterNameMap.put(ParameterName.TREBLE, SoundQuality.PARAMETER_TREBLE);
        parameterNameMap.put(ParameterName.SURROUND_SOUND_ENABLED,
                SoundQuality.PARAMETER_SURROUND_SOUND);
        parameterNameMap.put(ParameterName.EQUALIZER_DETAIL,
                SoundQuality.PARAMETER_EQUALIZER_SETTINGS);
        parameterNameMap.put(ParameterName.SPEAKERS_ENABLED, SoundQuality.PARAMETER_SPEAKERS);
        parameterNameMap.put(ParameterName.SPEAKERS_DELAY_MS,
                SoundQuality.PARAMETER_SPEAKERS_DELAY_MILLIS);
        parameterNameMap.put(ParameterName.ENHANCED_AUDIO_RETURN_CHANNEL_ENABLED,
                SoundQuality.PARAMETER_EARC);
        parameterNameMap.put(ParameterName.AUTO_VOLUME_CONTROL,
                SoundQuality.PARAMETER_AUTO_VOLUME_CONTROL);
        parameterNameMap.put(ParameterName.DOWNMIX_MODE, SoundQuality.PARAMETER_DOWN_MIX_MODE);
        parameterNameMap.put(ParameterName.DTS_DRC, SoundQuality.PARAMETER_DTS_DRC);
        parameterNameMap.put(ParameterName.DOLBY_AUDIO_PROCESSING,
                SoundQuality.PARAMETER_DOLBY_AUDIO_PROCESSING);
        parameterNameMap.put(ParameterName.DOLBY_DIALOGUE_ENHANCER,
                SoundQuality.PARAMETER_DIALOGUE_ENHANCER);
        parameterNameMap.put(ParameterName.DTS_VIRTUAL_X,
                SoundQuality.PARAMETER_DTS_VIRTUAL_X);
        parameterNameMap.put(ParameterName.DIGITAL_OUTPUT,
                SoundQuality.PARAMETER_DIGITAL_OUTPUT_MODE);
        parameterNameMap.put(ParameterName.DIGITAL_OUTPUT_DELAY_MS,
                SoundQuality.PARAMETER_DIGITAL_OUTPUT_DELAY_MILLIS);
        parameterNameMap.put(ParameterName.SOUND_STYLE, SoundQuality.PARAMETER_SOUND_STYLE);
        parameterNameMap.put(ParameterName.AD_HEADPHONE_ENABLE,
                SoundQuality.PARAMETER_AD_HEADPHONE_ENABLE);
        parameterNameMap.put(ParameterName.AD_SPEAKER_ENABLE,
                SoundQuality.PARAMETER_AD_SPEAKER_ENABLE);
        parameterNameMap.put(ParameterName.AD_VOLUME, SoundQuality.PARAMETER_AD_VOLUME);
        parameterNameMap.put(ParameterName.PAN_FADE_ENABLE, SoundQuality.PARAMETER_PAN_FADE_ENABLE);
        parameterNameMap.put(ParameterName.BALANCE_SPEAKER,
                SoundQuality.PARAMETER_BALANCE_SPEAKER);
        parameterNameMap.put(ParameterName.BALANCE_BLUETOOTH,
                SoundQuality.PARAMETER_BALANCE_BLUETOOTH);
        parameterNameMap.put(ParameterName.BALANCE_HEADPHONE,
                SoundQuality.PARAMETER_BALANCE_HEADPHONES);
        parameterNameMap.put(ParameterName.HI_RES_AUDIO,
                SoundQuality.PARAMETER_HI_RES_AUDIO);
        parameterNameMap.put(ParameterName.BT_LATENCY_US,
                SoundQuality.PARAMETER_BT_LATENCY_US);

        return parameterNameMap.get(pn);
    }

    /**
     * Get vendor parameter name.
     */
    public static String getVendorParameterName(VendorParamCapability vpcHal) {
        byte[] vendorParamCapByteArray = Objects.requireNonNull(
                vpcHal.identifier.identifier.getParcelable(DefaultExtension.class)).bytes;
        Parcel vendorParamNameParcel = Parcel.obtain();
        vendorParamNameParcel.unmarshall(
                vendorParamCapByteArray, 0, vendorParamCapByteArray.length);
        vendorParamNameParcel.setDataPosition(0);
        String name = vendorParamNameParcel.readString();
        vendorParamNameParcel.recycle();
        return name;
    }

    /**
     * Converts HAL EqualizerCapabilities to framework EqualizerCapabilities.
     */
    public static EqualizerCapabilities convertToFrameworkEqualizerCapabilities(
            android.hardware.tv.mediaquality.EqualizerCapabilities halCaps) {
        if (halCaps == null) {
            return null;
        }
        // convert int array to list
        List<Integer> freqList = new ArrayList<>();
        if (halCaps.supportedFrequenciesHz != null) {
            for (int freq : halCaps.supportedFrequenciesHz) {
                freqList.add(freq);
            }
        }
        return new EqualizerCapabilities(
                halCaps.minLevelDb,
                halCaps.maxLevelDb,
                freqList,
                halCaps.hasAdjustableQ);
    }

    /**
     * Converts HAL EqualizerDetail to framework EqualizerSettings.
     */
    public static EqualizerSettings convertToFrameworkEqualizerSettings(
            android.hardware.tv.mediaquality.EqualizerDetail halDetail) {
        if (halDetail == null) {
            return null;
        }

        List<EqualizerBand> frameworkBands = new ArrayList<>();
        if (halDetail.bands != null) {
            for (android.hardware.tv.mediaquality.EqualizerBand halBand : halDetail.bands) {
                if (halBand != null) {
                    if (halBand.frequencyHz < 1 || halBand.qFactor <= 0.0f) {
                        Log.e(TAG, "Invalid EqualizerBand from HAL: freq="
                                + halBand.frequencyHz + ", qFactor=" + halBand.qFactor
                                + ". Returning null for EqualizerSettings.");
                        return null;
                    }
                    frameworkBands.add(new EqualizerBand(
                            halBand.frequencyHz,
                            halBand.gainDb,
                            halBand.qFactor
                    ));
                }
            }
        }

        //TODO: add the pre-defined band
        return new EqualizerSettings.Builder()
                .addBands(frameworkBands)
                .build();
    }

    /**
     * Converts framework EqualizerSettings to HAL EqualizerDetail.
     */
    public static android.hardware.tv.mediaquality.EqualizerDetail convertToHalEqualizerDetail(
            EqualizerSettings frameworkSettings) {
        if (frameworkSettings == null) {
            return null;
        }

        android.hardware.tv.mediaquality.EqualizerDetail halDetail =
                new android.hardware.tv.mediaquality.EqualizerDetail();

        //TODO: map pre-defined bands
        List<EqualizerBand> frameworkBands = frameworkSettings.getBands();
        if (!frameworkBands.isEmpty()) {
            int size = frameworkBands.size();
            halDetail.bands = new android.hardware.tv.mediaquality.EqualizerBand[size];

            for (int i = 0; i < size; i++) {
                EqualizerBand fBand = frameworkBands.get(i);
                android.hardware.tv.mediaquality.EqualizerBand hBand =
                        new android.hardware.tv.mediaquality.EqualizerBand();

                if (fBand != null) {
                    hBand.frequencyHz = fBand.getFrequencyHz();
                    hBand.gainDb = fBand.getGainDb();
                    hBand.qFactor = fBand.getQFactor();
                }
                halDetail.bands[i] = hBand;
            }
        } else {
            halDetail.bands = new android.hardware.tv.mediaquality.EqualizerBand[0];
        }

        return halDetail;
    }

    /**
     * Converts HAL DtsVirtualXCapabilities to framework DtsVirtualXCapabilities.
     */
    public static DtsVirtualXCapabilities convertToFrameworkDtsVirtualXCapabilities(
            android.hardware.tv.mediaquality.DtsVirtualXCapabilities halCaps) {
        if (halCaps == null) return null;

        DtsVirtualXCapabilities frameworkCaps = new DtsVirtualXCapabilities();
        frameworkCaps.isTbHdxSupported = halCaps.isTbHdxSupported;
        frameworkCaps.isLimiterSupported = halCaps.isLimiterSupported;
        frameworkCaps.isTruSurroundXSupported = halCaps.isTruSurroundXSupported;
        frameworkCaps.isTruVolumeHdSupported = halCaps.isTruVolumeHdSupported;
        frameworkCaps.isDialogClaritySupported = halCaps.isDialogClaritySupported;
        frameworkCaps.isDefinitionSupported = halCaps.isDefinitionSupported;
        frameworkCaps.isHeightSupported = halCaps.isHeightSupported;
        return frameworkCaps;
    }

    /**
     * Converts HAL DtsVirtualX to framework DtsVirtualXSettings.
     */
    public static DtsVirtualXSettings convertToFrameworkDtsVirtualXSettings(
            android.hardware.tv.mediaquality.DtsVirtualX halSettings) {
        if (halSettings == null) return null;

        DtsVirtualXSettings settings = new DtsVirtualXSettings();
        settings.tbHdx = halSettings.tbHdx;
        settings.limiter = halSettings.limiter;
        settings.truSurroundX = halSettings.truSurroundX;
        settings.truVolumeHd = halSettings.truVolumeHd;
        settings.dialogClarity = halSettings.dialogClarity;
        settings.definition = halSettings.definition;
        settings.height = halSettings.height;
        return settings;
    }

    /**
     * Converts framework DtsVirtualXSettings to HAL DtsVirtualX.
     */
    public static android.hardware.tv.mediaquality.DtsVirtualX convertToHalDtsVirtualX(
            DtsVirtualXSettings frameworkSettings) {
        if (frameworkSettings == null) return null;

        android.hardware.tv.mediaquality.DtsVirtualX halSettings =
                new android.hardware.tv.mediaquality.DtsVirtualX();
        halSettings.tbHdx = frameworkSettings.tbHdx;
        halSettings.limiter = frameworkSettings.limiter;
        halSettings.truSurroundX = frameworkSettings.truSurroundX;
        halSettings.truVolumeHd = frameworkSettings.truVolumeHd;
        halSettings.dialogClarity = frameworkSettings.dialogClarity;
        halSettings.definition = frameworkSettings.definition;
        halSettings.height = frameworkSettings.height;
        return halSettings;
    }

    /**
     * Converts HAL DolbyAudioProcessingCapabilities to framework DolbyAudioProcessingCapabilities.
     */
    public static DolbyAudioProcessingCapabilities
            convertToFrameworkDolbyAudioProcessingCapabilities(
                android.hardware.tv.mediaquality.DolbyAudioProcessingCapabilities halCaps) {
        if (halCaps == null) {
            return null;
        }

        DolbyAudioProcessingCapabilities frameworkCaps = new DolbyAudioProcessingCapabilities();

        if (halCaps.supportedSoundModes != null) {
            frameworkCaps.supportedSoundModes = new int[halCaps.supportedSoundModes.length];
            for (int i = 0; i < halCaps.supportedSoundModes.length; i++) {
                frameworkCaps.supportedSoundModes[i] = (int) halCaps.supportedSoundModes[i];
            }
        } else {
            frameworkCaps.supportedSoundModes = new int[0];
        }

        frameworkCaps.isVolumeLevelerSupported = halCaps.isVolumeLevelerSupported;
        frameworkCaps.isSurroundVirtualizerSupported = halCaps.isSurroundVirtualizerSupported;
        frameworkCaps.isAtmosSupported = halCaps.isDolbyAtmosSupported;

        return frameworkCaps;
    }

    /**
     * Converts HAL DolbyAudioProcessing to framework DolbyAudioProcessingSettings.
     */
    public static DolbyAudioProcessingSettings convertToFrameworkDolbyAudioProcessingSettings(
            android.hardware.tv.mediaquality.DolbyAudioProcessing halSettings) {
        if (halSettings == null) {
            return null;
        }

        DolbyAudioProcessingSettings settings = new DolbyAudioProcessingSettings();
        settings.soundMode = halSettings.soundMode;
        settings.isVolumeLevelerEnabled = halSettings.volumeLeveler;
        settings.isSurroundVirtualizerEnabled = halSettings.surroundVirtualizer;
        settings.isAtmosEnabled = halSettings.dolbyAtmos;

        return settings;
    }

    /**
     * Converts framework DolbyAudioProcessingSettings to HAL DolbyAudioProcessing.
     */
    public static android.hardware.tv.mediaquality.DolbyAudioProcessing
            convertToHalDolbyAudioProcessing(
                DolbyAudioProcessingSettings frameworkSettings) {
        if (frameworkSettings == null) {
            return null;
        }

        android.hardware.tv.mediaquality.DolbyAudioProcessing halSettings =
                new android.hardware.tv.mediaquality.DolbyAudioProcessing();

        halSettings.soundMode = (byte) frameworkSettings.soundMode;

        halSettings.volumeLeveler = frameworkSettings.isVolumeLevelerEnabled;
        halSettings.surroundVirtualizer = frameworkSettings.isSurroundVirtualizerEnabled;
        halSettings.dolbyAtmos = frameworkSettings.isAtmosEnabled;

        return halSettings;
    }

    /**
     * Convert ParameterRange to a Bundle.
     */
    public static Bundle convertToCaps(int type, ParameterRange range) {
        Bundle bundle = new Bundle();
        if (range == null || range.numRange == null) {
            return bundle;
        }
        type -= 1;
        if (type == ParameterDefaultValue.intDefault) {
            bundle.putObject(ParameterCapability.CAPABILITY_MIN, range.numRange.getIntMinMax()[0]);
            bundle.putObject(ParameterCapability.CAPABILITY_MAX, range.numRange.getIntMinMax()[1]);
        } else if (type == ParameterDefaultValue.doubleDefault) {
            bundle.putObject(ParameterCapability.CAPABILITY_MIN,
                    range.numRange.getDoubleMinMax()[0]);
            bundle.putObject(ParameterCapability.CAPABILITY_MAX,
                    range.numRange.getDoubleMinMax()[1]);
        } else if (type == ParameterDefaultValue.longDefault) {
            bundle.putObject(ParameterCapability.CAPABILITY_MIN, range.numRange.getLongMinMax()[0]);
            bundle.putObject(ParameterCapability.CAPABILITY_MAX, range.numRange.getLongMinMax()[1]);
        } else if (type == ParameterDefaultValue.stringDefault) {
            byte[] stringParameterValuesByte = Objects.requireNonNull(
                    range.vendorDefinedValues.getParcelable(DefaultExtension.class)).bytes;
            Parcel paramCapRangeParcel = Parcel.obtain();
            paramCapRangeParcel.unmarshall(
                    stringParameterValuesByte, 0, stringParameterValuesByte.length
            );
            paramCapRangeParcel.setDataPosition(0);
            int paramValuesSize = paramCapRangeParcel.readInt();
            paramCapRangeParcel.setDataPosition(0);
            String[] stringParamValues = new String[paramValuesSize];
            paramCapRangeParcel.readStringArray(stringParamValues);
            bundle.putObject(ParameterCapability.CAPABILITY_ENUM, stringParamValues);
            paramCapRangeParcel.recycle();
        }
        return bundle;
    }

    /**
     * Retrieve the vendor parameter capability from the HAL and stores in the bundle.
     * @param vpcHal vendor param capability from the HAL. Contains information about the param
     *               Identifier, is supported, default value and range.
     * @param paramRangeBundle bundle that will contains vendor param defined values.
     */
    public static void convertToVendorCaps(VendorParamCapability vpcHal, Bundle paramRangeBundle) {
        if (vpcHal != null && vpcHal.range != null) {
            byte[] vendorParamCapRangeByteArray = Objects.requireNonNull(
                    vpcHal.range.vendorDefinedValues.getParcelable(
                            DefaultExtension.class)).bytes;
            Parcel vendorParamCapRangeParcel = Parcel.obtain();
            vendorParamCapRangeParcel.unmarshall(
                    vendorParamCapRangeByteArray, 0, vendorParamCapRangeByteArray.length);
            vendorParamCapRangeParcel.setDataPosition(0);
            int vendorDefinedValuesSize = vendorParamCapRangeParcel.readInt();
            vendorParamCapRangeParcel.setDataPosition(0);
            String[] vendorDefinedValues = new String[vendorDefinedValuesSize];
            vendorParamCapRangeParcel.readStringArray(vendorDefinedValues);
            //TODO: Handle int, long and double array
            paramRangeBundle.putStringArray(ParameterCapability.CAPABILITY_ENUM,
                    vendorDefinedValues);
            vendorParamCapRangeParcel.recycle();
        }
    }

    private static String getTempId(BiMap<Long, String> map, Cursor cursor) {
        int colIndex = cursor.getColumnIndex(BaseParameters.PARAMETER_ID);
        Long dbId = colIndex != -1 ? cursor.getLong(colIndex) : null;
        populateTempIdMap(map, dbId);
        return map.getValue(dbId);
    }

    private static int getType(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(BaseParameters.PARAMETER_TYPE);
        return colIndex != -1 ? cursor.getInt(colIndex) : 0;
    }

    private static String getName(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(BaseParameters.PARAMETER_NAME);
        return colIndex != -1 ? cursor.getString(colIndex) : null;
    }

    private static String getInputId(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(BaseParameters.PARAMETER_INPUT_ID);
        return colIndex != -1 ? cursor.getString(colIndex) : null;
    }

    private static String getPackageName(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(BaseParameters.PARAMETER_PACKAGE);
        return colIndex != -1 ? cursor.getString(colIndex) : null;
    }

    private static String getSettingsString(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(SETTINGS);
        return colIndex != -1 ? cursor.getString(colIndex) : null;
    }

    private static String getVariantsString(Cursor cursor) {
        int colIndex = cursor.getColumnIndex(MediaQualityDbHelper.VARIANTS);
        return colIndex != -1 ? cursor.getString(colIndex) : null;
    }

    private static byte mapQualityLevel(String qualityLevel) {
        return switch (qualityLevel) {
            case MediaQualityContract.LEVEL_OFF -> QualityLevel.OFF;
            case MediaQualityContract.LEVEL_LOW -> QualityLevel.LOW;
            case MediaQualityContract.LEVEL_MEDIUM -> QualityLevel.MEDIUM;
            case MediaQualityContract.LEVEL_HIGH -> QualityLevel.HIGH;
            case MediaQualityContract.LEVEL_UNKNOWN -> QualityLevel.OFF;
            default -> {
                Log.e("PictureParams", "Invalid noise_reduction string: " + qualityLevel);
                yield QualityLevel.OFF;
            }
        };
    }

    private static String mapQualityLevelToString(byte qualityLevel) {
        return switch (qualityLevel) {
            case QualityLevel.OFF -> MediaQualityContract.LEVEL_OFF;
            case QualityLevel.LOW -> MediaQualityContract.LEVEL_LOW;
            case QualityLevel.MEDIUM -> MediaQualityContract.LEVEL_MEDIUM;
            case QualityLevel.HIGH -> MediaQualityContract.LEVEL_HIGH;
            default -> {
                Log.e("PictureParams", "Invalid quality level: " + qualityLevel);
                yield MediaQualityContract.LEVEL_UNKNOWN;
            }
        };
    }

    private static String mapMemcEffectToString(byte memcEffect) {
        return switch (memcEffect) {
            case MemcEffect.LOW -> MediaQualityContract.LEVEL_LOW;
            case MemcEffect.MIDDLE -> MediaQualityContract.LEVEL_MEDIUM;
            case MemcEffect.HIGH -> MediaQualityContract.LEVEL_HIGH;
            case MemcEffect.USER -> MediaQualityContract.LEVEL_USER;
            case MemcEffect.OFF -> MediaQualityContract.LEVEL_OFF;
            default -> MediaQualityContract.LEVEL_UNKNOWN;
        };
    }

    private static String map3dModeToString(byte mode) {
        return switch (mode) {
            case ThreeDMode.SIDE_BY_SIDE -> MediaQualityContract.THREE_D_MODE_SIDE_BY_SIDE;
            case ThreeDMode.TOP_AND_BOTTOM -> MediaQualityContract.THREE_D_MODE_TOP_AND_BOTTOM;
            case ThreeDMode.FRAME_PACKING -> MediaQualityContract.THREE_D_MODE_FRAME_PACKING;
            case ThreeDMode.OFF -> MediaQualityContract.THREE_D_MODE_OFF;
            default -> MediaQualityContract.THREE_D_MODE_UNKNOWN;
        };
    }

    private static String mapLevelRangeToString(int range) {
        return switch (range) {
            case ColorRange.AUTO -> MediaQualityContract.LEVEL_RANGE_AUTO;
            case ColorRange.LIMITED -> MediaQualityContract.LEVEL_RANGE_LIMITED;
            case ColorRange.FULL -> MediaQualityContract.LEVEL_RANGE_FULL;
            default -> MediaQualityContract.LEVEL_RANGE_UNKNOWN;
        };
    }

    private static String mapHdmiRgbRangeToString(int range) {
        return switch (range) {
            case ColorRange.AUTO -> MediaQualityContract.HDMIRGB_RANGE_AUTO;
            case ColorRange.LIMITED -> MediaQualityContract.HDMIRGB_RANGE_LIMITED;
            case ColorRange.FULL -> MediaQualityContract.HDMIRGB_RANGE_FULL;
            default -> MediaQualityContract.HDMIRGB_RANGE_UNKNOWN;
        };
    }

    private static String mapColorSpaceToString(int colorSpace) {
        return switch (colorSpace) {
            case ColorSpace.AUTO -> MediaQualityContract.COLOR_SPACE_AUTO;
            case ColorSpace.S_RGB_BT_709 -> MediaQualityContract.COLOR_SPACE_S_RGB_BT_709;
            case ColorSpace.DCI -> MediaQualityContract.COLOR_SPACE_DCI;
            case ColorSpace.ADOBE_RGB -> MediaQualityContract.COLOR_SPACE_ADOBE_RGB;
            case ColorSpace.BT2020 -> MediaQualityContract.COLOR_SPACE_BT2020;
            case ColorSpace.ON -> MediaQualityContract.COLOR_SPACE_ON;
            case ColorSpace.OFF -> MediaQualityContract.COLOR_SPACE_OFF;
            default -> MediaQualityContract.COLOR_SPACE_UNKNOWN;
        };
    }

    private static String mapGammaToString(int gamma) {
        return switch (gamma) {
            case Gamma.DARK -> MediaQualityContract.GAMMA_DARK;
            case Gamma.MIDDLE -> MediaQualityContract.GAMMA_MIDDLE;
            case Gamma.BRIGHT -> MediaQualityContract.GAMMA_BRIGHT;
            default -> MediaQualityContract.GAMMA_UNKNOWN;
        };
    }

    private static String mapColorTemperatureToString(int temp) {
        return switch (temp) {
            case ColorTemperature.USER -> MediaQualityContract.COLOR_TEMP_USER;
            case ColorTemperature.COOL -> MediaQualityContract.COLOR_TEMP_COOL;
            case ColorTemperature.STANDARD -> MediaQualityContract.COLOR_TEMP_STANDARD;
            case ColorTemperature.WARM -> MediaQualityContract.COLOR_TEMP_WARM;
            case ColorTemperature.USER_HDR10PLUS -> MediaQualityContract.COLOR_TEMP_USER_HDR10PLUS;
            case ColorTemperature.COOL_HDR10PLUS -> MediaQualityContract.COLOR_TEMP_COOL_HDR10PLUS;
            case ColorTemperature.STANDARD_HDR10PLUS ->
                    MediaQualityContract.COLOR_TEMP_STANDARD_HDR10PLUS;
            case ColorTemperature.WARM_HDR10PLUS -> MediaQualityContract.COLOR_TEMP_WARM_HDR10PLUS;
            case ColorTemperature.FMMSDR -> MediaQualityContract.COLOR_TEMP_FMMSDR;
            case ColorTemperature.FMMHDR -> MediaQualityContract.COLOR_TEMP_FMMHDR;
            default -> MediaQualityContract.COLOR_TEMP_UNKNOWN;
        };
    }

    private static String mapDownmixModeToString(int mode) {
        return switch (mode) {
            case DownmixMode.STEREO -> MediaQualityContract.DOWN_MIX_MODE_STEREO;
            case DownmixMode.SURROUND -> MediaQualityContract.DOWN_MIX_MODE_SURROUND;
            default -> MediaQualityContract.DOWN_MIX_MODE_UNKNOWN;
        };
    }

    private static String mapSoundStyleToString(int style) {
        return switch (style) {
            case SoundStyle.USER -> MediaQualityContract.SOUND_STYLE_USER;
            case SoundStyle.STANDARD -> MediaQualityContract.SOUND_STYLE_STANDARD;
            case SoundStyle.VIVID -> MediaQualityContract.SOUND_STYLE_VIVID;
            case SoundStyle.SPORTS -> MediaQualityContract.SOUND_STYLE_SPORTS;
            case SoundStyle.MOVIE -> MediaQualityContract.SOUND_STYLE_MOVIE;
            case SoundStyle.MUSIC -> MediaQualityContract.SOUND_STYLE_MUSIC;
            case SoundStyle.NEWS -> MediaQualityContract.SOUND_STYLE_NEWS;
            case SoundStyle.AUTO -> MediaQualityContract.SOUND_STYLE_AUTO;
            default -> MediaQualityContract.SOUND_STYLE_UNKNOWN;
        };
    }

    private static String mapDigitalOutputModeToString(int mode) {
        return switch (mode) {
            case DigitalOutput.AUTO -> MediaQualityContract.DIGITAL_OUTPUT_MODE_AUTO;
            case DigitalOutput.BYPASS -> MediaQualityContract.DIGITAL_OUTPUT_MODE_BYPASS;
            case DigitalOutput.PCM -> MediaQualityContract.DIGITAL_OUTPUT_MODE_PCM;
            case DigitalOutput.DolbyDigitalPlus ->
                    MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_DIGITAL_PLUS;
            case DigitalOutput.DolbyDigital ->
                    MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_DIGITAL;
            case DigitalOutput.DolbyMat -> MediaQualityContract.DIGITAL_OUTPUT_MODE_DOLBY_MAT;
            default -> MediaQualityContract.DIGITAL_OUTPUT_MODE_UNKNOWN;
        };
    }

    private static String mapDolbySoundModeToString(int mode) {
        return switch (mode) {
            case DolbyAudioProcessing.SoundMode.GAME -> MediaQualityContract.DOLBY_SOUND_MODE_GAME;
            case DolbyAudioProcessing.SoundMode.MOVIE ->
                    MediaQualityContract.DOLBY_SOUND_MODE_MOVIE;
            case DolbyAudioProcessing.SoundMode.MUSIC ->
                    MediaQualityContract.DOLBY_SOUND_MODE_MUSIC;
            case DolbyAudioProcessing.SoundMode.NEWS -> MediaQualityContract.DOLBY_SOUND_MODE_NEWS;
            case DolbyAudioProcessing.SoundMode.STANDARD ->
                    MediaQualityContract.DOLBY_SOUND_MODE_STANDARD;
            case DolbyAudioProcessing.SoundMode.STADIUM ->
                    MediaQualityContract.DOLBY_SOUND_MODE_STADIUM;
            case DolbyAudioProcessing.SoundMode.USER -> MediaQualityContract.DOLBY_SOUND_MODE_USER;
            default -> MediaQualityContract.DOLBY_SOUND_MODE_UNKNOWN;
        };
    }

    private static byte mapLevelStringToHalByte(String level) {
        if (level == null) {
            return MemcEffect.OFF;
        }
        return switch (level) {
            case MediaQualityContract.LEVEL_LOW -> MemcEffect.LOW;
            case MediaQualityContract.LEVEL_MEDIUM -> MemcEffect.MIDDLE;
            case MediaQualityContract.LEVEL_HIGH -> MemcEffect.HIGH;
            case MediaQualityContract.LEVEL_USER -> MemcEffect.USER;
            case MediaQualityContract.LEVEL_UNKNOWN -> MemcEffect.OFF;
            default -> MemcEffect.OFF;
        };
    }

    private static byte map3dModeToHalByte(String mode) {
        if (mode == null) {
            return ThreeDMode.OFF;
        }
        return switch (mode) {
            case MediaQualityContract.THREE_D_MODE_SIDE_BY_SIDE -> ThreeDMode.SIDE_BY_SIDE;
            case MediaQualityContract.THREE_D_MODE_TOP_AND_BOTTOM -> ThreeDMode.TOP_AND_BOTTOM;
            case MediaQualityContract.THREE_D_MODE_FRAME_PACKING -> ThreeDMode.FRAME_PACKING;
            case MediaQualityContract.THREE_D_MODE_UNKNOWN -> ThreeDMode.OFF;
            default -> ThreeDMode.OFF;
        };
    }

    public static android.hardware.tv.mediaquality.StreamStatusConfiguration
            convertVariantsToStreamStatusConfiguration(
            Map<String, PersistableBundle> variants, int halVersion) {
        if (variants == null || variants.isEmpty()) {
            return null;
        }
        android.hardware.tv.mediaquality.StreamStatusConfiguration config =
                new android.hardware.tv.mediaquality.StreamStatusConfiguration();
        for (Map.Entry<String, PersistableBundle> entry : variants.entrySet()) {
            PictureParameters pp = new PictureParameters();
            pp.pictureParameters = convertPersistableBundleToPictureParameterList(entry.getValue(),
                    halVersion);

            switch (entry.getKey()) {
                case PictureProfile.STATUS_SDR:
                    config.sdrPictureParameters = pp;
                    break;
                case PictureProfile.STATUS_DOLBY_VISION:
                    config.dolbyVisionParameters = pp;
                    break;
                case PictureProfile.STATUS_HDR10:
                    config.hdr10PictureParameters = pp;
                    break;
                case PictureProfile.STATUS_TCH:
                    config.tchPictureParameters = pp;
                    break;
                case PictureProfile.STATUS_HLG:
                    config.hlgPictureParameters = pp;
                    break;
                case PictureProfile.STATUS_HDR10_PLUS:
                    config.hdr10PlusPictureParameters = pp;
                    break;
                case PictureProfile.STATUS_HDR_VIVID:
                    config.hdrVividPictureParameters = pp;
                    break;
                case PictureProfile.STATUS_IMAX_SDR:
                    config.imaxSdr = pp;
                    break;
                case PictureProfile.STATUS_IMAX_HDR10:
                    config.imaxHdr10 = pp;
                    break;
                case PictureProfile.STATUS_IMAX_HDR10_PLUS:
                    config.imaxHdr10Plus = pp;
                    break;
                case PictureProfile.STATUS_FMM_SDR:
                    config.fmmSdr = pp;
                    break;
                case PictureProfile.STATUS_FMM_HDR10:
                    config.fmmHdr10 = pp;
                    break;
                case PictureProfile.STATUS_FMM_HDR10_PLUS:
                    config.fmmHdr10Plus = pp;
                    break;
                case PictureProfile.STATUS_FMM_HLG:
                    config.fmmHlg = pp;
                    break;
                case PictureProfile.STATUS_FMM_DOLBY:
                    config.fmmDolby = pp;
                    break;
                case PictureProfile.STATUS_FMM_TCH:
                    config.fmmTch = pp;
                    break;
                case PictureProfile.STATUS_FMM_HDR_VIVID:
                    config.fmmHdrVivid = pp;
                    break;
            }
        }
        return config;
    }

    /**
     * Check if the provided stream status is valid.
     * @param streamStatus
     * @return true is valid and false otherwise.
     */
    public static boolean isValidStreamStatus(String streamStatus) {
        if (streamStatus == null) {
            return false;
        }
        return VALID_STREAM_STATUS.contains(streamStatus);
    }

    private MediaQualityUtils() {

    }
}
