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

package android.app.privatecompute;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.LongDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.privatecompute.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Exception thrown when an egress request fails inside the PCC sandbox. Contains the {@link
 * StatusCode} detailing the failure.
 */
@FlaggedApi(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
public final class PccEgressException extends Exception implements Parcelable {

    /**
     * Details about the detected sensitive content that caused an egress request to be rejected.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public static final class SensitiveCategoryInfo implements Parcelable {

        /** Sensitivity categories that can be detected during screening. */
        @Hide
        @LongDef(
                flag = true,
                prefix = {"FLAG_CATEGORY_"},
                value = {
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
        public @interface SensitiveCategory {}

        public static final long FLAG_CATEGORY_HEALTH = 1L << 0;
        public static final long FLAG_CATEGORY_POLITICS = 1L << 1;
        public static final long FLAG_CATEGORY_RELIGION = 1L << 2;
        public static final long FLAG_CATEGORY_FINANCE = 1L << 3;
        public static final long FLAG_CATEGORY_RACE = 1L << 4;
        public static final long FLAG_CATEGORY_SEXUAL_ORIENTATION = 1L << 5;
        public static final long FLAG_CATEGORY_BIOMETRICS = 1L << 6;
        public static final long FLAG_CATEGORY_TRADE_UNIONS = 1L << 7;
        public static final long FLAG_CATEGORY_UNKNOWN = 1L << 8;

        private final long mCategoriesBitmask;

        /**
         * Creates a new instance with the specified bitmask of applicable sensitive categories.
         *
         * @param categoriesBitmask The bitmask of detected sensitive categories.
         */
        public SensitiveCategoryInfo(@SensitiveCategory long categoriesBitmask) {
            mCategoriesBitmask = categoriesBitmask;
        }

        private SensitiveCategoryInfo(Parcel in) {
            mCategoriesBitmask = in.readLong();
        }

        /**
         * Returns the bitmask of all applicable sensitive categories identified in the content.
         *
         * @return A bitmask of {@link SensitiveCategory} constants.
         */
        @SensitiveCategory
        public long getApplicableCategories() {
            return mCategoriesBitmask;
        }

        /**
         * Checks whether the specified sensitive category flag is present in the detected
         * categories.
         *
         * @param category The category flag to check (e.g., {@link #FLAG_CATEGORY_HEALTH}).
         * @return {@code true} if the category is applicable, {@code false} otherwise.
         */
        public boolean isCategoryDetected(@SensitiveCategory long category) {
            return (mCategoriesBitmask & category) != 0;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeLong(mCategoriesBitmask);
        }

        @NonNull
        public static final Parcelable.Creator<SensitiveCategoryInfo> CREATOR =
                new Parcelable.Creator<SensitiveCategoryInfo>() {
                    @Override
                    public SensitiveCategoryInfo createFromParcel(Parcel in) {
                        return new SensitiveCategoryInfo(in);
                    }

                    @Override
                    public SensitiveCategoryInfo[] newArray(int size) {
                        return new SensitiveCategoryInfo[size];
                    }
                };
    }

    @Hide
    @IntDef(
            prefix = {"ERROR_"},
            value = {
                ERROR_UNABLE_TO_DELIVER_REQUEST,
                ERROR_NO_RESPONSE_FROM_EGRESS_SERVICE,
                ERROR_CONTENT_SENSITIVE,
                ERROR_UNKNOWN
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface StatusCode {}

    /** Indicates that the request failed because the system was unable to deliver the egress. */
    public static final int ERROR_UNABLE_TO_DELIVER_REQUEST = 1;

    /** Indicates that the request failed because the proxy service did not respond or timed out. */
    public static final int ERROR_NO_RESPONSE_FROM_EGRESS_SERVICE = 2;

    /** Indicates that the request failed because the content was classified as sensitive. */
    public static final int ERROR_CONTENT_SENSITIVE = 3;

    /** Indicates an unspecified or unexpected failure. */
    public static final int ERROR_UNKNOWN = -1;

    private final @StatusCode int mStatusCode;
    @Nullable private final SensitiveCategoryInfo mSensitiveCategoryInfo;

    /**
     * Creates a new PccEgressException with a given {@link StatusCode}.
     *
     * @param statusCode The {@link StatusCode} of the egress failure.
     */
    public PccEgressException(@StatusCode int statusCode) {
        super("Egress failed with status: " + statusCode);
        mStatusCode = statusCode;
        mSensitiveCategoryInfo = null;
    }

    /**
     * Creates a new PccEgressException with a given {@link StatusCode} and detailed error message.
     *
     * @param statusCode The {@link StatusCode} of the egress failure.
     * @param message The detailed error message description.
     */
    public PccEgressException(@StatusCode int statusCode, @NonNull String message) {
        super(message);
        Objects.requireNonNull(message);
        mStatusCode = statusCode;
        mSensitiveCategoryInfo = null;
    }

    /**
     * Creates a new PccEgressException with a given {@link StatusCode} and {@link
     * SensitiveCategoryInfo}.
     *
     * @param statusCode The {@link StatusCode} of the egress failure.
     * @param sensitiveCategoryInfo The {@link SensitiveCategoryInfo} detailing the sensitive
     *     content screening result.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public PccEgressException(
            @StatusCode int statusCode, @NonNull SensitiveCategoryInfo sensitiveCategoryInfo) {
        super("Egress failed with status: " + statusCode);
        Objects.requireNonNull(sensitiveCategoryInfo);

        mStatusCode = statusCode;
        mSensitiveCategoryInfo = sensitiveCategoryInfo;
    }

    /**
     * Creates a new PccEgressException with a given {@link StatusCode}, detailed error message, and
     * {@link SensitiveCategoryInfo}.
     *
     * @param statusCode The {@link StatusCode} of the egress failure.
     * @param message The detailed error message description.
     * @param sensitiveCategoryInfo The {@link SensitiveCategoryInfo} detailing the sensitive
     *     content screening result.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public PccEgressException(
            @StatusCode int statusCode,
            @NonNull String message,
            @NonNull SensitiveCategoryInfo sensitiveCategoryInfo) {
        super(message);
        Objects.requireNonNull(message);
        Objects.requireNonNull(sensitiveCategoryInfo);

        mStatusCode = statusCode;
        mSensitiveCategoryInfo = sensitiveCategoryInfo;
    }

    private PccEgressException(Parcel in) {
        super(in.readString());
        mStatusCode = in.readInt();
        mSensitiveCategoryInfo = in.readTypedObject(SensitiveCategoryInfo.CREATOR);
    }

    /**
     * Returns the status code detailing the egress failure.
     *
     * @return The {@link StatusCode} of the egress failure.
     */
    @StatusCode
    public int getStatusCode() {
        return mStatusCode;
    }

    /**
     * Returns the {@link SensitiveCategoryInfo} detailing the sensitive content detected during
     * egress screening.
     *
     * @return The {@link SensitiveCategoryInfo}, or {@code null} if not set or if the egress
     *     failure was not due to sensitive content.
     */
    @Nullable
    @FlaggedApi(Flags.FLAG_ENABLE_INTENT_CLASSIFICATION)
    public SensitiveCategoryInfo getSensitiveCategoryInfo() {
        return mSensitiveCategoryInfo;
    }

    /** {@inheritDoc} */
    @Override
    public int describeContents() {
        return 0;
    }

    /** {@inheritDoc} */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(getMessage());
        dest.writeInt(mStatusCode);
        dest.writeTypedObject(mSensitiveCategoryInfo, flags);
    }

    /** Standard parcelable creator for {@link PccEgressException}. */
    @NonNull
    public static final Parcelable.Creator<PccEgressException> CREATOR =
            new Parcelable.Creator<PccEgressException>() {
                @Override
                public PccEgressException createFromParcel(Parcel in) {
                    return new PccEgressException(in);
                }

                @Override
                public PccEgressException[] newArray(int size) {
                    return new PccEgressException[size];
                }
            };
}
