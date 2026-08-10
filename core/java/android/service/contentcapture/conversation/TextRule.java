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

package android.service.contentcapture.conversation;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.util.List;
import java.util.Objects;

/**
 * Composite rule defining text normalization, entity extraction, deletion detection, header title
 * trimming, and sender identity inference.
 *
 * <p>A {@link TextRule} allows configuring various text-based processing rules for content capture.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class TextRule implements Parcelable {

    /**
     * Defines rules for modifying an extracted title, such as removing specific status suffixes.
     *
     * <p>For example, removing " - Active Now" from a conversation title.
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
    public static final class TitleModifier implements Parcelable {

        /**
         * Creator for {@link TitleModifier}.
         */
        @NonNull
        public static final Parcelable.Creator<TitleModifier> CREATOR =
                new Parcelable.Creator<TitleModifier>() {
                    @Override
                    public TitleModifier createFromParcel(Parcel in) {
                        return new TitleModifier(in);
                    }

                    @Override
                    public TitleModifier[] newArray(int size) {
                        return new TitleModifier[size];
                    }
                };

        private final @NonNull List<String> mDeleteTextSuffixes;

        /**
         * Constructs a new {@link TitleModifier} with a list of suffixes to delete.
         *
         * @param deleteTextSuffixes List of suffixes to delete.
         */
        public TitleModifier(@NonNull List<String> deleteTextSuffixes) {
            this.mDeleteTextSuffixes = List.copyOf(
                    requireNonNull(deleteTextSuffixes, "deleteTextSuffixes cannot be null"));
        }

        private TitleModifier(Parcel in) {
            List<String> deleteTextSuffixes = in.createStringArrayList();
            this.mDeleteTextSuffixes =
                    deleteTextSuffixes != null ? List.copyOf(deleteTextSuffixes) : List.of();
        }

        /**
         * Returns unmodifiable list of text suffix strings to strip from conversation titles.
         *
         * <p>For conversation headers containing dynamic trailing metadata (e.g. {@code "Thread
         * Title - Active Now"}), the framework removes any matching suffix string in this list to
         * produce a clean conversation thread title ({@code "Thread Title"}).
         *
         * @return Immutable list of title suffix strings to delete.
         */
        @NonNull
        public List<String> getDeleteTextSuffixes() {
            return mDeleteTextSuffixes;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's
         * marshalled representation.
         *
         * @return Describe the kinds of special objects.
         */
        @Override
        public int describeContents() {
            return 0;
        }

        /**
         * Flatten this object in to a Parcel.
         *
         * @param dest The Parcel in which the object should be written.
         * @param flags Additional flags about how the object should be written.
         */
        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeStringList(mDeleteTextSuffixes);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof TitleModifier other)) return false;
            return mDeleteTextSuffixes.equals(other.mDeleteTextSuffixes);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mDeleteTextSuffixes);
        }
    }

    /**
     * Creator for {@link TextRule}.
     */
    @NonNull
    public static final Parcelable.Creator<TextRule> CREATOR =
            new Parcelable.Creator<TextRule>() {
                @Override
                public TextRule createFromParcel(Parcel in) {
                    return new TextRule(in);
                }

                @Override
                public TextRule[] newArray(int size) {
                    return new TextRule[size];
                }
            };

    @Nullable private final String mContactNameDelimiter;
    @Nullable private final TitleModifier mTitleModifier;
    @NonNull private final List<String> mDeletionPrefixes;
    @Nullable private final String mSelfRepresentation;
    @Nullable private final String mQuotedSelfContactName;

    private TextRule(@NonNull Builder builder) {
        this.mContactNameDelimiter = builder.mContactNameDelimiter;
        this.mTitleModifier = builder.mTitleModifier;
        this.mDeletionPrefixes = List.copyOf(builder.mDeletionPrefixes);
        this.mSelfRepresentation = builder.mSelfRepresentation;
        this.mQuotedSelfContactName = builder.mQuotedSelfContactName;
    }

    private TextRule(Parcel in) {
        this.mContactNameDelimiter = in.readString();
        this.mTitleModifier = in.readTypedObject(TitleModifier.CREATOR);
        List<String> deletionPrefixes = in.createStringArrayList();
        this.mDeletionPrefixes =
                deletionPrefixes != null ? List.copyOf(deletionPrefixes) : List.of();
        this.mSelfRepresentation = in.readString();
        this.mQuotedSelfContactName = in.readString();
    }

    /**
     * Returns the string delimiter used to split concatenated contact names, or {@code null}.
     *
     * <p>When a message view node contains both the sender name and message body in a single
     * text string (e.g. {@code "Alice: Hello!"}), the framework splits the string by this
     * delimiter (e.g. {@code ":"}) to extract the contact name ({@code "Alice"}).
     *
     * @return The delimiter string (e.g. {@code ":"}), or {@code null} if unconfigured.
     */
    @Nullable
    public String getContactNameDelimiter() {
        return mContactNameDelimiter;
    }

    /**
     * Returns the configured title status modifier, or {@code null} if none is configured.
     *
     * @return The {@link TitleModifier}, or {@code null}.
     */
    @Nullable
    public TitleModifier getTitleModifier() {
        return mTitleModifier;
    }

    /**
     * Returns an unmodifiable list of deletion prefix strings.
     *
     * <p>These prefixes are used to detect if a message has been deleted (e.g.,
     * "This message was deleted").
     *
     * @return List of deletion prefix strings.
     */
    @NonNull
    public List<String> getDeletionPrefixes() {
        return mDeletionPrefixes;
    }

    /**
     * Returns self-user text representation string (e.g. {@code "You"}), or {@code null}.
     *
     * <p>Used by the framework during turn classification to match sender names representing the
     * current device user, marking matching turns as outgoing ({@code isSent = true}).
     *
     * @return The self-user text representation string (e.g. {@code "You"}), or {@code null}.
     */
    @Nullable
    public String getSelfRepresentation() {
        return mSelfRepresentation;
    }

    /**
     * Returns quoted reply self-user contact name (e.g. {@code "Me"}), or {@code null}.
     *
     * <p>Used by the framework when evaluating quoted reply blocks that quote the current user's
     * previous message in a thread.
     *
     * @return The quoted reply self-user contact name (e.g. {@code "Me"}), or {@code null}.
     */
    @Nullable
    public String getQuotedSelfContactName() {
        return mQuotedSelfContactName;
    }

    /**
     * Returns whether deletion detection is active.
     *
     * <p>Deletion detection is enabled if there are any non-empty deletion prefixes configured.
     *
     * @return {@code true} if deletion detection is enabled, {@code false} otherwise.
     */
    public boolean isDeletionDetectionEnabled() {
        return !mDeletionPrefixes.isEmpty();
    }

    /**
     * Returns whether contact name splitting is active.
     *
     * <p>Contact name splitting is enabled if a non-null, non-empty delimiter is configured.
     *
     * @return {@code true} if contact name splitting is enabled, {@code false} otherwise.
     */
    public boolean isContactNameSplittingEnabled() {
        return mContactNameDelimiter != null && !mContactNameDelimiter.isEmpty();
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's
     * marshalled representation.
     *
     * @return Describe the kinds of special objects.
     */
    @Override
    public int describeContents() {
        return 0;
    }

    /**
     * Flatten this object in to a Parcel.
     *
     * @param dest The Parcel in which the object should be written.
     * @param flags Additional flags about how the object should be written.
     */
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(mContactNameDelimiter);
        dest.writeTypedObject(mTitleModifier, flags);
        dest.writeStringList(mDeletionPrefixes);
        dest.writeString(mSelfRepresentation);
        dest.writeString(mQuotedSelfContactName);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TextRule other)) return false;
        return Objects.equals(mContactNameDelimiter, other.mContactNameDelimiter)
                && Objects.equals(mTitleModifier, other.mTitleModifier)
                && mDeletionPrefixes.equals(other.mDeletionPrefixes)
                && Objects.equals(mSelfRepresentation, other.mSelfRepresentation)
                && Objects.equals(mQuotedSelfContactName, other.mQuotedSelfContactName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mContactNameDelimiter,
                mTitleModifier,
                mDeletionPrefixes,
                mSelfRepresentation,
                mQuotedSelfContactName);
    }

    /**
     * Builder for {@link TextRule}.
     */
    @Hide
    public static final class Builder {
        @Nullable private String mContactNameDelimiter;
        @Nullable private TitleModifier mTitleModifier;
        @NonNull private List<String> mDeletionPrefixes = List.of();
        @Nullable private String mSelfRepresentation;
        @Nullable private String mQuotedSelfContactName;

        /**
         * Constructs a new {@link Builder} with default values.
         */
        public Builder() {}

        /**
         * Constructs a new {@link Builder} pre-populated from an existing {@link TextRule}.
         *
         * @param copy The rule to copy.
         */
        public Builder(@NonNull TextRule copy) {
            Objects.requireNonNull(copy);
            this.mContactNameDelimiter = copy.mContactNameDelimiter;
            this.mTitleModifier = copy.mTitleModifier;
            this.mDeletionPrefixes = copy.mDeletionPrefixes;
            this.mSelfRepresentation = copy.mSelfRepresentation;
            this.mQuotedSelfContactName = copy.mQuotedSelfContactName;
        }

        /**
         * Sets the contact name delimiter.
         *
         * @param delimiter The delimiter string.
         * @return This builder instance.
         */
        @NonNull public Builder setContactNameDelimiter(@Nullable String delimiter) {
            this.mContactNameDelimiter = delimiter;
            return this;
        }

        /**
         * Sets the title modifier.
         *
         * @param modifier The title modifier.
         * @return This builder instance.
         */
        @NonNull public Builder setTitleModifier(@Nullable TitleModifier modifier) {
            this.mTitleModifier = modifier;
            return this;
        }

        /**
         * Sets the list of deletion prefixes.
         *
         * @param prefixes The list of prefixes.
         * @return This builder instance.
         */
        @NonNull public Builder setDeletionPrefixes(@NonNull List<String> prefixes) {
            this.mDeletionPrefixes = List.copyOf(prefixes);
            return this;
        }

        /**
         * Sets the self representation string.
         *
         * @param selfRepresentation The self representation.
         * @return This builder instance.
         */
        @NonNull public Builder setSelfRepresentation(@Nullable String selfRepresentation) {
            this.mSelfRepresentation = selfRepresentation;
            return this;
        }

        /**
         * Sets the quoted self contact name.
         *
         * @param quotedSelfContactName The quoted self contact name.
         * @return This builder instance.
         */
        @NonNull public Builder setQuotedSelfContactName(@Nullable String quotedSelfContactName) {
            this.mQuotedSelfContactName = quotedSelfContactName;
            return this;
        }

        /**
         * Builds and returns a new {@link TextRule}.
         *
         * @return A new {@link TextRule}.
         */
        @NonNull public TextRule build() {
            return new TextRule(this);
        }
    }
}
