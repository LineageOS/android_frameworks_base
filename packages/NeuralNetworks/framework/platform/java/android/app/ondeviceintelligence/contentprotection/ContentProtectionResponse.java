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
import android.annotation.LongDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Represents the response returned from a content protection scan.
 *
 * <p>This response indicates whether the scanned content was identified as sensitive
 * (via {@link #isSensitive()}). If the content is sensitive, it also contains the
 * detected sensitivity categories, represented by {@link SensitivityCategory} constants
 * defined in this class (e.g., {@link #FLAG_CATEGORY_HEALTH}) combined as a bitmask.
 *
 * @see ContentProtectionModel#scanContent
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
public final class ContentProtectionResponse implements Parcelable {

    /**
     * Sensitivity categories that the model can support and detect.
     * These categories are used to identify sensitive content during scanning.
     */
    @Hide
    @LongDef(flag = true, value = {
            FLAG_CATEGORY_UNKNOWN,
            FLAG_CATEGORY_HEALTH,
            FLAG_CATEGORY_POLITICS,
            FLAG_CATEGORY_RELIGION,
            FLAG_CATEGORY_FINANCE,
            FLAG_CATEGORY_RACE,
            FLAG_CATEGORY_SEXUAL_ORIENTATION,
            FLAG_CATEGORY_BIOMETRICS,
            FLAG_CATEGORY_TRADE_UNIONS
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface SensitivityCategory {}

    /**
     * Unknown sensitivity category.
     */
    public static final long FLAG_CATEGORY_UNKNOWN = 0L;

    /**
     * Health related content.
     */
    public static final long FLAG_CATEGORY_HEALTH = 1L << 0;

    /**
     * Politics related content.
     */
    public static final long FLAG_CATEGORY_POLITICS = 1L << 1;

    /**
     * Religion related content.
     */
    public static final long FLAG_CATEGORY_RELIGION = 1L << 2;

    /**
     * Finance related content.
     */
    public static final long FLAG_CATEGORY_FINANCE = 1L << 3;

    /**
     * Race related content.
     */
    public static final long FLAG_CATEGORY_RACE = 1L << 4;

    /**
     * Sexual orientation related content.
     */
    public static final long FLAG_CATEGORY_SEXUAL_ORIENTATION = 1L << 5;

    /**
     * Biometrics related content.
     */
    public static final long FLAG_CATEGORY_BIOMETRICS = 1L << 6;

    /**
     * Trade unions related content.
     */
    public static final long FLAG_CATEGORY_TRADE_UNIONS = 1L << 7;

    static final long VALID_CATEGORIES_MASK =
            FLAG_CATEGORY_HEALTH
            | FLAG_CATEGORY_POLITICS
            | FLAG_CATEGORY_RELIGION
            | FLAG_CATEGORY_FINANCE
            | FLAG_CATEGORY_RACE
            | FLAG_CATEGORY_SEXUAL_ORIENTATION
            | FLAG_CATEGORY_BIOMETRICS
            | FLAG_CATEGORY_TRADE_UNIONS;

    private final boolean mIsSensitive;
    private final long mDetectedCategories;

    private ContentProtectionResponse(boolean isSensitive, long detectedCategories) {
        mIsSensitive = isSensitive;
        mDetectedCategories = detectedCategories;
        if (!mIsSensitive && mDetectedCategories != 0L) {
            throw new IllegalArgumentException(
                    "Detected categories must be empty if content is not sensitive");
        }
        if ((mDetectedCategories & ~VALID_CATEGORIES_MASK) != 0L) {
            throw new IllegalArgumentException(
                    "Invalid sensitivity category mask: " + detectedCategories);
        }
    }

    /**
     * Creates a {@link ContentProtectionResponse} indicating that the content is not sensitive.
     */
    @NonNull
    public static ContentProtectionResponse createInsensitive() {
        return new ContentProtectionResponse(false, 0L);
    }

    /**
     * Creates a {@link ContentProtectionResponse} indicating that the content is sensitive
     * with the specified detected categories.
     *
     * @param detectedCategories bitmask of detected sensitivity categories.
     * @throws IllegalArgumentException if detectedCategories is 0 or contains invalid categories.
     */
    @NonNull
    public static ContentProtectionResponse createSensitive(
            @SensitivityCategory long detectedCategories) {
        if (detectedCategories == 0L) {
            throw new IllegalArgumentException(
                    "Detected categories must not be empty if content is sensitive");
        }
        return new ContentProtectionResponse(true, detectedCategories);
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
     * Returns the detected sensitivity categories as a bitmask.
     *
     * @return a bitmask of sensitivity category constants defined in this class
     *         (e.g. {@link #FLAG_CATEGORY_HEALTH}) that were identified in the content.
     *         Returns 0 if the content was not identified as sensitive.
     */
    @SensitivityCategory
    public long getDetectedCategories() {
        return mDetectedCategories;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mIsSensitive);
        dest.writeLong(mDetectedCategories);
    }

    public static final @NonNull Creator<ContentProtectionResponse> CREATOR =
            new Creator<ContentProtectionResponse>() {
                @Override
                public ContentProtectionResponse createFromParcel(Parcel in) {
                    return new ContentProtectionResponse(in);
                }

                @Override
                public ContentProtectionResponse[] newArray(int size) {
                    return new ContentProtectionResponse[size];
                }
            };

    private ContentProtectionResponse(Parcel in) {
        mIsSensitive = in.readBoolean();
        mDetectedCategories = in.readLong();
    }
}
