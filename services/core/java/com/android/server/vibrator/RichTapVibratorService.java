/*
 * Copyright (C) 2021 The Android AAC vibration extension
 * Copyright (C) 2026 The LineageOS Project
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

package com.android.server.vibrator;

import android.os.CombinedVibration;
import android.os.HapticPlayer;
import android.os.RichTapVibrationEffect;
import android.os.VibrationEffect;
import android.util.Slog;

/**
 * Bridges the framework RichTap effects to the RichTap HAL extension attached to the standard
 * vibrator HAL service.
 *
 * <p>Soong selects this implementation and its NDK AIDL bridge only when
 * {@code lineage_vibrator.supports_custom_richtap} is enabled. Other devices use the no-op
 * implementation.
 */
public class RichTapVibratorService {
    private static final String TAG = "RichTapVibratorService";
    private static final boolean DEBUG = false;

    public static final String ACTION_CHANGE_MODE = "richtap_change_mode";

    public enum HapticParamType {
        HAPTIC_DRC(0x01);

        private final int type;

        HapticParamType(int type) {
            this.type = type;
        }

        public int getValue() {
            return type;
        }
    }

    private RichTapVibratorService() {
    }

    static RichTapVibratorService create() {
        return new RichTapVibratorService();
    }

    /**
     * Intercepts RichTap parameter effects that are not vibrations by themselves: HE play-time
     * parameter updates and raw haptic (DRC) parameters. Returns {@code true} when the effect was
     * consumed and must not be processed by the standard vibrator path.
     */
    public boolean disposeRichtapEffectParams(CombinedVibration combEffect) {
        if (!(combEffect instanceof CombinedVibration.Mono)) {
            return false;
        }
        final VibrationEffect effect = ((CombinedVibration.Mono) combEffect).getEffect();
        if (effect instanceof RichTapVibrationEffect.PatternHeParameter) {
            final RichTapVibrationEffect.PatternHeParameter param =
                    (RichTapVibrationEffect.PatternHeParameter) effect;
            if (DEBUG) {
                Slog.d(TAG, "performHeParam interval=" + param.getInterval()
                        + " amplitude=" + param.getAmplitude() + " freq=" + param.getFreq());
            }
            nativePerformHeParam(param.getInterval(), param.getAmplitude(), param.getFreq());
            return true;
        } else if (effect instanceof RichTapVibrationEffect.HapticParameter) {
            final RichTapVibrationEffect.HapticParameter parameter =
                    (RichTapVibrationEffect.HapticParameter) effect;
            setHapticParam(parameter.getParam(), parameter.getLength());
            return true;
        }
        return false;
    }

    /** Plays an HE (or HE2) pattern on the RichTap HAL. */
    public void richTapVibratorOnPatternHe(VibrationEffect effect) {
        final RichTapVibrationEffect.PatternHe patternHe = (RichTapVibrationEffect.PatternHe) effect;
        if (DEBUG) {
            Slog.d(TAG, "performHe looper=" + patternHe.getLooper()
                    + " interval=" + patternHe.getInterval()
                    + " amplitude=" + patternHe.getAmplitude()
                    + " freq=" + patternHe.getFreq());
        }
        nativePerformHe(patternHe.getLooper(), patternHe.getInterval(), patternHe.getAmplitude(),
                patternHe.getFreq(), patternHe.getPatternInfo());
    }

    /** Plays a RichTap envelope effect. */
    public void richTapVibratorOnEnvelope(int[] relativeTime, int[] scaleArr, int[] freqArr,
            boolean steepMode, int amplitude) {
        final int[] params = new int[relativeTime.length * 3];
        for (int i = 0; i < relativeTime.length; i++) {
            params[i * 3] = relativeTime[i];
            params[i * 3 + 1] = scaleArr[i];
            params[i * 3 + 2] = freqArr[i];
        }
        richTapVibratorSetAmplitude(amplitude);
        nativePerformEnvelope(params, steepMode);
    }

    /** Sets the DRC vibration mode (0..3) and stops any ongoing RichTap effect first. */
    public void richTapSetVibrationMode(int mode) {
        if (DEBUG) {
            Slog.i(TAG, "richTapSetVibrationMode mode=" + mode);
        }
        richTapVibratorStop();
        final int[] param = new int[] {
                HapticParamType.HAPTIC_DRC.getValue(),
                mode
        };
        setHapticParam(param, param.length);
    }

    public void richTapVibratorSetAmplitude(int amplitude) {
        nativeSetAmplitude(amplitude);
    }

    public int richTapVibratorPerform(int id, byte scale) {
        return nativePerform(id, scale);
    }

    public synchronized void richTapVibratorStop() {
        nativeStop();
    }

    private void setHapticParam(int[] data, int length) {
        nativeSetHapticParam(data, length);
    }

    /** Whether the given effect is a RichTap-extended effect that this service should handle. */
    public boolean checkIfRichTapEffect(VibrationEffect effect, String reason) {
        if (reason != null && reason.equals(HapticPlayer.VIBRATE_REASON)) {
            return false;
        }
        return effect instanceof RichTapVibrationEffect.PatternHeParameter
                || effect instanceof RichTapVibrationEffect.PatternHe
                || effect instanceof RichTapVibrationEffect.Envelope
                || effect instanceof RichTapVibrationEffect.HapticParameter
                || effect instanceof RichTapVibrationEffect.ExtPrebaked;
    }

    synchronized boolean playRichTapEffect(CombinedVibration effect, String reason) {
        if (!(effect instanceof CombinedVibration.Mono)) {
            return false;
        }
        final VibrationEffect vibration = ((CombinedVibration.Mono) effect).getEffect();
        if (checkIfRichTapEffect(vibration, reason)) {
            richTapVibratorStop();
        }
        if (vibration instanceof RichTapVibrationEffect.ExtPrebaked) {
            final RichTapVibrationEffect.ExtPrebaked prebaked =
                    (RichTapVibrationEffect.ExtPrebaked) vibration;
            richTapVibratorSetAmplitude(255);
            richTapVibratorPerform(prebaked.getId(), (byte) prebaked.getScale());
        } else if (vibration instanceof RichTapVibrationEffect.Envelope) {
            final RichTapVibrationEffect.Envelope envelope =
                    (RichTapVibrationEffect.Envelope) vibration;
            richTapVibratorOnEnvelope(envelope.getRelativeTimeArr(), envelope.getScaleArr(),
                    envelope.getFreqArr(), envelope.isSteepMode(), envelope.getAmplitude());
        } else if (vibration instanceof RichTapVibrationEffect.PatternHe) {
            richTapVibratorOnPatternHe(vibration);
        } else {
            return false;
        }
        return true;
    }

    private static native void nativePerformHe(int loop, int interval, int amplitude, int frequency,
            int[] pattern);
    private static native void nativePerformHeParam(int interval, int amplitude, int frequency);
    private static native void nativePerformEnvelope(int[] parameters, boolean steepMode);
    private static native void nativeSetAmplitude(int amplitude);
    private static native int nativePerform(int effectId, byte strength);
    private static native void nativeStop();
    private static native void nativeSetHapticParam(int[] data, int length);
}
