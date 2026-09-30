/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.vibrator;

import android.os.CombinedVibration;

/** Build-time fallback for devices that do not enable RichTap. */
final class RichTapVibratorService {
    static final String ACTION_CHANGE_MODE = "richtap_change_mode";

    private RichTapVibratorService() {}

    static RichTapVibratorService create() {
        return null;
    }

    boolean disposeRichtapEffectParams(CombinedVibration effect) {
        return false;
    }

    boolean playRichTapEffect(CombinedVibration effect, String reason) {
        return false;
    }

    void richTapSetVibrationMode(int mode) {}

    void richTapVibratorStop() {}
}
