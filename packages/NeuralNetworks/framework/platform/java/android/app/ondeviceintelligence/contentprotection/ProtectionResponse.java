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

package android.app.ondeviceintelligence.contentprotection;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents the response returned from a content protection scan.
 *
 * <p>This response indicates whether the scanned content was identified as sensitive
 * (via {@link #isSensitive()}). If the content is sensitive, it also contains the
 * list of detected sensitivity categories, represented by {@link SensitivityCategory} constants
 * defined in this class (e.g., {@link #CATEGORY_HEALTH}).
 *
 * @see ContentProtectionModel#scanContent
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
public final class ProtectionResponse implements Parcelable {

    /**
     * Sensitivity categories that the model can support and detect.
     * These categories are used to identify sensitive content during scanning.
     */
    @Hide
    @IntDef(value = {
            CATEGORY_UNKNOWN,
            CATEGORY_HEALTH,
            CATEGORY_POLITICS,
            CATEGORY_RELIGION,
            CATEGORY_FINANCE,
            CATEGORY_RACE,
            CATEGORY_SEXUAL_ORIENTATION,
            CATEGORY_BIOMETRICS,
            CATEGORY_TRADE_UNIONS
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SensitivityCategory {}

    /**
     * Unknown sensitivity category.
     */
    public static final int CATEGORY_UNKNOWN = 0;

    /**
     * Health related content.
     */
    public static final int CATEGORY_HEALTH = 1;

    /**
     * Politics related content.
     */
    public static final int CATEGORY_POLITICS = 2;

    /**
     * Religion related content.
     */
    public static final int CATEGORY_RELIGION = 3;

    /**
     * Finance related content.
     */
    public static final int CATEGORY_FINANCE = 4;

    /**
     * Race related content.
     */
    public static final int CATEGORY_RACE = 5;

    /**
     * Sexual orientation related content.
     */
    public static final int CATEGORY_SEXUAL_ORIENTATION = 6;

    /**
     * Biometrics related content.
     */
    public static final int CATEGORY_BIOMETRICS = 7;

    /**
     * Trade unions related content.
     */
    public static final int CATEGORY_TRADE_UNIONS = 8;

    private final boolean mIsSensitive;
    private final int[] mDetectedCategories;

    /**
     * Constructs a new {@link ProtectionResponse}.
     *
     * @param isSensitive Whether the scanned content was identified as sensitive.
     * @param detectedCategories The list of detected sensitivity categories.
     * @throws IllegalArgumentException if isSensitive is false but detectedCategories is not empty,
     * or if detectedCategories contains invalid categories.
     */
    public ProtectionResponse(boolean isSensitive, @NonNull int[] detectedCategories) {
        mIsSensitive = isSensitive;
        mDetectedCategories = Objects.requireNonNull(detectedCategories);
        if (!mIsSensitive && mDetectedCategories.length > 0) {
            throw new IllegalArgumentException(
                    "Detected categories must be empty if content is not sensitive");
        }
        for (int category : mDetectedCategories) {
            if (!isValidCategory(category)) {
                throw new IllegalArgumentException("Invalid sensitivity category: " + category);
            }
        }
    }

    /**
     * Returns whether the scanned content was identified as sensitive.
     *
     * @return {@code true} if the content is sensitive, {@code false} otherwise.
     */
    public boolean isSensitive() {
        return mIsSensitive;
    }

    /**
     * Returns the detected sensitivity categories.
     *
     * @return an array of sensitivity category constants defined in this class
     *         (e.g. {@link #CATEGORY_HEALTH}) that were identified in the content.
     *         Returns an empty array if the content was not identified as sensitive.
     */
    @NonNull
    public int[] getDetectedCategories() {
        return mDetectedCategories;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mIsSensitive);
        dest.writeIntArray(mDetectedCategories);
    }

    public static final @NonNull Creator<ProtectionResponse> CREATOR =
            new Creator<ProtectionResponse>() {
                @Override
                public ProtectionResponse createFromParcel(Parcel in) {
                    return new ProtectionResponse(in);
                }

                @Override
                public ProtectionResponse[] newArray(int size) {
                    return new ProtectionResponse[size];
                }
            };

    private ProtectionResponse(Parcel in) {
        mIsSensitive = in.readBoolean();
        mDetectedCategories = in.createIntArray();
    }

    private static boolean isValidCategory(int category) {
        switch (category) {
            case CATEGORY_UNKNOWN:
            case CATEGORY_HEALTH:
            case CATEGORY_POLITICS:
            case CATEGORY_RELIGION:
            case CATEGORY_FINANCE:
            case CATEGORY_RACE:
            case CATEGORY_SEXUAL_ORIENTATION:
            case CATEGORY_BIOMETRICS:
            case CATEGORY_TRADE_UNIONS:
                return true;
            default:
                return false;
        }
    }
}
