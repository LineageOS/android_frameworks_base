/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.ondeviceintelligence.imagedescription;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.ondeviceintelligence.Content;
import android.app.ondeviceintelligence.Part;
import android.app.ondeviceintelligence.flags.Flags;
import android.graphics.Bitmap;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Locale;

/**
 * Represents a request to generate a description for an image.
 *
 * <p>This class encapsulates the input image and an optional prompt to guide the description
 * generation.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q2)
public final class ImageDescriptionRequest implements Parcelable, AutoCloseable {
    private final Content mContent;
    @Nullable private final String mPrompt;
    @Nullable private final Locale mLocale;
    private final @Nullable PersistableBundle mRequestOptions;

    /**
     * Constructs a new {@link ImageDescriptionRequest}.
     *
     * @param image The image for which a description is requested.
     * @param prompt An optional prompt to guide the description generation.
     */
    public ImageDescriptionRequest(@NonNull Bitmap image, @Nullable String prompt) {
        this(image, prompt, null);
    }

    /**
     * Constructs a new {@link ImageDescriptionRequest}.
     *
     * @param image The input image for which a description is requested.
     * @param prompt An optional prompt to contextually guide the description generation.
     * @param locale An optional local with language tag for the description generation.
     */
    public ImageDescriptionRequest(
            @NonNull Bitmap image, @Nullable String prompt, @Nullable Locale locale) {
        this(image, prompt, locale, null);
    }

    private ImageDescriptionRequest(
            @NonNull Bitmap image,
            @Nullable String prompt,
            @Nullable Locale locale,
            @Nullable PersistableBundle requestOptions) {
        Objects.requireNonNull(image);
        mPrompt = prompt;
        List<Part> parts = new ArrayList<>();
        parts.add(Part.createImage(image.asShared()));
        if (prompt != null) {
            parts.add(Part.createText(prompt));
        }
        mContent = new Content(parts);
        mLocale = locale;
        mRequestOptions = requestOptions;
    }

    /** Returns the input content for which description is to be requested. */
    @NonNull
    public Content getContent() {
        return mContent;
    }

    /** Returns the optional prompt. */
    @Nullable
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public String getPrompt() {
        return mPrompt;
    }

    /** Returns the optional locale. */
    @Nullable
    public Locale getLocale() {
        return mLocale;
    }

    /** Returns the options configuring the request. */
    @NonNull
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public PersistableBundle getRequestOptions() {
        return mRequestOptions != null ? mRequestOptions : PersistableBundle.EMPTY;
    }

    @Override
    public void close() throws IOException {
        if (mContent != null) {
            mContent.close();
        }
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mContent, flags);
        dest.writeString8(mLocale != null ? mLocale.toLanguageTag() : null);
        dest.writeTypedObject(mRequestOptions, flags);
    }

    public static final @NonNull Creator<ImageDescriptionRequest> CREATOR =
            new Creator<ImageDescriptionRequest>() {
                @Override
                public ImageDescriptionRequest createFromParcel(Parcel in) {
                    return new ImageDescriptionRequest(in);
                }

                @Override
                public ImageDescriptionRequest[] newArray(int size) {
                    return new ImageDescriptionRequest[size];
                }
            };

    private ImageDescriptionRequest(Parcel in) {
        mContent = in.readTypedObject(Content.CREATOR);
        mPrompt =
                mContent.getParts().stream()
                        .filter(part -> part.getType() == Part.TYPE_TEXT)
                        .findFirst()
                        .map(Part::getText)
                        .orElse(null);
        String languageTag = in.readString8();
        mLocale = languageTag != null ? Locale.forLanguageTag(languageTag) : null;
        mRequestOptions = in.readTypedObject(PersistableBundle.CREATOR);
    }

    /** Builder for {@link ImageDescriptionRequest}. */
    @FlaggedApi(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public static final class Builder {
        private final Bitmap mImage;
        private String mPrompt;
        private Locale mLocale;
        private PersistableBundle mRequestOptions = PersistableBundle.EMPTY;

        /**
         * Creates a new builder with the given image.
         *
         * @param image The image to generate a description for.
         */
        public Builder(@NonNull Bitmap image) {
            mImage = Objects.requireNonNull(image);
        }

        /**
         * Sets the optional prompt to guide the description generation.
         *
         * @param prompt The prompt string.
         * @return This builder.
         */
        @NonNull
        public Builder setPrompt(@NonNull String prompt) {
            mPrompt = Objects.requireNonNull(prompt);
            return this;
        }

        /**
         * Sets the optional locale for the description generation.
         *
         * @param locale The locale.
         * @return This builder.
         */
        @NonNull
        public Builder setLocale(@NonNull Locale locale) {
            mLocale = Objects.requireNonNull(locale);
            return this;
        }

        /**
         * Sets the options to configure the model execution.
         *
         * @param requestOptions The options bundle.
         * @return This builder.
         */
        @NonNull
        public Builder setRequestOptions(@NonNull PersistableBundle requestOptions) {
            mRequestOptions = Objects.requireNonNull(requestOptions);
            return this;
        }

        /**
         * Builds the {@link ImageDescriptionRequest}.
         *
         * @return The built request.
         */
        @NonNull
        public ImageDescriptionRequest build() {
            return new ImageDescriptionRequest(mImage, mPrompt, mLocale, mRequestOptions);
        }
    }
}
