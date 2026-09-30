/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package android.os;

/** @hide */
final class VibrationEffectExt {
    private VibrationEffectExt() {}

    static VibrationEffect createFromParcel(Parcel in, int token) {
        if (!RichTapVibrationEffect.isExtendedEffect(token)) {
            return null;
        }
        in.setDataPosition(in.dataPosition() - Integer.BYTES);
        return RichTapVibrationEffect.CREATOR.createFromParcel(in);
    }
}
