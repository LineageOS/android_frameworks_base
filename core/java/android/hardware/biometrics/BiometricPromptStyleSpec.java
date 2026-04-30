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

package android.hardware.biometrics;

import static android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API;

import android.annotation.ColorInt;
import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * A class that describes the visual styles of the embedded BiometricPrompt UI
 * to allow client applications to maintain visual consistency. This includes background
 * color, font family, dimensions, etc.
 *
 * <p>These style values are supplied by the system to the client application. The dimensional
 * values (width, height, corner radius) are in pixels (px) and are scaled for the density
 * of the display where the biometric prompt is displayed.
 */
@FlaggedApi(FLAG_EMBEDDED_BP_API)
public final class BiometricPromptStyleSpec implements Parcelable {
    private final int mBackgroundColor;
    private final int mCornerRadius;
    private final int mHeight;
    private final int mWidth;

     /**
     * @param backgroundColor The background color for BiometricPrompt.
     * @param width The total width of the prompt in pixels.
     * @param height The total height of the prompt in pixels.
     * @param cornerRadius The corner radius of the prompt in pixels.
     */
    public BiometricPromptStyleSpec(@ColorInt int backgroundColor, int width, int height,
            int cornerRadius) {
        this.mBackgroundColor = backgroundColor;
        this.mWidth = width;
        this.mHeight = height;
        this.mCornerRadius = cornerRadius;
    }

    private BiometricPromptStyleSpec(@NonNull Parcel in) {
        this.mBackgroundColor = in.readInt();
        this.mWidth = in.readInt();
        this.mHeight = in.readInt();
        this.mCornerRadius = in.readInt();
    }

    /** @return The background color for BiometricPrompt. */
    @ColorInt
    public int getBackgroundColor() {
        return mBackgroundColor;
    }

    /** @return The total width of the prompt in pixels. */
    public int getWidth() {
        return mWidth;
    }

    /** @return The total height of the prompt in pixels. */
    public int getHeight() {
        return mHeight;
    }

    /** @return The corner radius of the prompt in pixels. */
    public int getCornerRadius() {
        return mCornerRadius;
    }

    public static final @NonNull Parcelable.Creator<BiometricPromptStyleSpec> CREATOR =
            new Parcelable.Creator<BiometricPromptStyleSpec>() {
                @Override
                public BiometricPromptStyleSpec createFromParcel(Parcel in) {
                    return new BiometricPromptStyleSpec(in);
                }

                @Override
                public BiometricPromptStyleSpec[] newArray(int size) {
                    return new BiometricPromptStyleSpec[size];
                }
            };

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mBackgroundColor);
        dest.writeInt(mWidth);
        dest.writeInt(mHeight);
        dest.writeInt(mCornerRadius);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BiometricPromptStyleSpec that = (BiometricPromptStyleSpec) o;
        return mBackgroundColor == that.mBackgroundColor
                && mWidth == that.mWidth
                && mHeight == that.mHeight
                && mCornerRadius == that.mCornerRadius;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mBackgroundColor,
                mWidth,
                mHeight,
                mCornerRadius
        );
    }
}
