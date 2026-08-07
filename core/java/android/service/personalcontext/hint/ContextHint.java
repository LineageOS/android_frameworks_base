/*
 * Copyright 2025 The Android Open Source Project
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

package android.service.personalcontext.hint;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.Token;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A {@link ContextHint} holds information about the device or user that may be useful to an
 * understander. Hints are forwarded to refiners and understanders in the personal context service.
 * Refiners may emit new hints, based on existing hints. Understanders emit
 * {@link android.service.personalcontext.insight.ContextInsight}s.
 *
 * <p>This is an abstract base class for all hints. Only built-in hints classes are supported.
 * Users of this class can use instanceof to determine the type of the hint.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 * context service and the role that hints play in it.
 *
 * @see BundleHint for a general-purpose hint container.
 */

@SystemApi
public abstract class ContextHint {
    private static final String TAG = "ContextHint";

    /**
     * Enumeration of hint types.
     */
    @Hide
    @IntDef(
            prefix = {"HINT_TYPE_"},
            value = {
                HINT_TYPE_ERROR,
                HINT_TYPE_BUNDLE,
                HINT_TYPE_NOTIFICATION,
                HINT_TYPE_TEXT_CLASSIFICATION,
                HINT_TYPE_CONVERSATION,
                HINT_TYPE_RECENT_VIEW,
                HINT_TYPE_USER_INPUT,
                HINT_TYPE_AUTOFILL_INLINE_REQUEST,
                HINT_TYPE_CALL,
                HINT_TYPE_HINT_INVALIDATION,
                HINT_TYPE_INSIGHT_REFERENCE,
                HINT_TYPE_MESSAGE,
                HINT_TYPE_ATTRIBUTION,
                HINT_TYPE_CONTENT_CAPTURE_CONVERSATION
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface HintType {}

    /** Hint type indicating an error when unparceling. */
    static final int HINT_TYPE_ERROR = -1;

    /**
     * Hint type for {@link BundleHint}.
     */
    @Hide
    @VisibleForTesting public static final int HINT_TYPE_BUNDLE = 1;

    /** Hint type for {@link NotificationHint}. */
    static final int HINT_TYPE_NOTIFICATION = 2;

    /** Hint type for {@link TextClassificationHint}. */
    static final int HINT_TYPE_TEXT_CLASSIFICATION = 3;

    /** Hint type for {@link ConversationHint}. */
    static final int HINT_TYPE_CONVERSATION = 4;

    /** Hint type for {@link RecentViewHint}. */
    static final int HINT_TYPE_RECENT_VIEW = 5;

    /** Hint type for {@link UserInputHint}. */
    static final int HINT_TYPE_USER_INPUT = 6;

    /**
     * Hint type for {@link AutofillInlineRequestHint}.
     */
    static final int HINT_TYPE_AUTOFILL_INLINE_REQUEST = 7;

    /** Hint type for {@link CallHint}. */
    static final int HINT_TYPE_CALL = 8;

    /** Hint type for {@link HintInvalidationHint}. */
    static final int HINT_TYPE_HINT_INVALIDATION = 9;

    /** Hint type for {@link InsightReferenceHint}. */
    static final int HINT_TYPE_INSIGHT_REFERENCE = 10;

    /** Hint type for {@link MessagesHint}. */
    static final int HINT_TYPE_MESSAGE = 11;

    /** Hint type for {@link AttributionHint}. */
    static final int HINT_TYPE_ATTRIBUTION = 12;

    /** Hint type for {@link ContentCaptureConversationHint}. */
    static final int HINT_TYPE_CONTENT_CAPTURE_CONVERSATION = 13;

    /**
     * Object returned when there is an unparceling error.
     */
    @Hide
    private static final @NonNull ContextHint ERROR_HINT =
            new ContextHint(new ConstructorParams.Builder().build()) {
                @Override
                public int getHintType() {
                    return HINT_TYPE_ERROR;
                }

                @NonNull
                @Override
                Bundle toBundleImpl() {
                    return new Bundle();
                }

                @Override
                void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
                    // Do nothing.
                }
            };

    // Bundle keys for data stored in the base ContextHint.
    private static final String KEY_HINT_TYPE = "key_hint_type";
    private static final String KEY_HINT_ID = "key_hint_id";
    private static final String KEY_HINT_TOKENS = "key_hint_tokens";
    private static final String KEY_HINT_DATA = "key_hint_data";
    private static final String KEY_CREATION_TIME = "key_creation_time";
    private static final String KEY_HINT_TYPE_NAME = "key_hint_type_name";
    private static final String KEY_PUBLISHING_PACKAGE = "key_publishing_package";
    private static final String KEY_PUBLISHED_TIMESTAMP = "key_published_timestamp";
    private static final String KEY_ATTRIBUTION_HINTS = "key_attribution_hints";
    private static final String KEY_RENDER_TOKENS = "key_render_tokens";

    /** Unique identifier for this hint. */
    private final UUID mId;
    private final Set<Token> mTokens;
    private final Instant mCreationTime;
    private final String mPublishingPackage;
    private final Instant mPublishedTimestamp;
    private final Set<ContextHint> mAttributionHints;
    private final Set<RenderToken> mRenderTokens;

    /**
     * Internal constructor for generating a new hint. This should be called by subclasses in their
     * public constructors.
     */
    /**
     * Creates an instance of {@link ConstructorParams} containing construction arguments
     * for a {@link ContextHint} subclass.
     *
     * @param id the unique ID of the hint
     * @param tokens the list of associated tokens
     * @param creationTime the timestamp when the hint was created
     * @param publishingPackage the package that published the hint
     * @param publishedTimestamp the timestamp when the hint was published
     * @param attributionHints set of parent or source hints
     * @param renderTokens set of tokens used for rendering
     * @return a new {@link ConstructorParams} instance
     */
    @Hide
    @NonNull
    public static ConstructorParams createConstructorParams(
            @NonNull java.util.UUID id,
            @NonNull java.util.Collection<android.service.personalcontext.Token> tokens,
            @NonNull java.time.Instant creationTime,
            @Nullable String publishingPackage,
            @Nullable java.time.Instant publishedTimestamp,
            @NonNull java.util.Set<ContextHint> attributionHints,
            @NonNull java.util.Set<android.service.personalcontext.RenderToken> renderTokens) {
        return new ConstructorParams(
                id,
                tokens,
                creationTime,
                publishingPackage,
                publishedTimestamp,
                attributionHints,
                renderTokens);
    }

    @Hide
    ContextHint(ConstructorParams params) {
        mId = params.mId;
        mTokens = Collections.unmodifiableSet(new HashSet<>(params.mTokens));
        mCreationTime = params.mCreationTime;
        mPublishingPackage = params.mPublishingPackage;
        mPublishedTimestamp = params.mPublishedTimestamp;
        mAttributionHints = Collections.unmodifiableSet(params.mAttributionHints);
        mRenderTokens = params.mRenderTokens;
    }

    /** Returns the {@link HintType} of this hint. */
    @HintType
    abstract int getHintType();

    /**
     * Gets the type name of the hint. For {@link BundleHint} this is the type name that was
     * provided in the builder. For all other hints it is the canonical class name.
     */
    @NonNull
    public String getHintTypeName() {
        return getClass().getCanonicalName();
    }

    /**
     * Gets the package that the contents of this hint came from (if available).
     */
    @Hide
    @Nullable
    public String getSourcePackageName() {
        return null;
    }

    /** Returns the unique ID of this hint. */
    public final @NonNull UUID getHintId() {
        return mId;
    }

    /**
     * Returns the set of tokens that were added to this hint.
     *
     * @deprecated {@link Token} is no longer used
     */
    @Deprecated
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public final Set<Token> getTokens() {
        return mTokens;
    }

    /**
     * Gets the time this hint was created.
     *
     * @deprecated Use {@link #getCreationTimeMillis()} instead.
     */
    @Deprecated
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public final Instant getCreationTime() {
        return mCreationTime;
    }

    /**
     * Gets the time this hint was created in milliseconds since epoch.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public final long getCreationTimeMillis() {
        return mCreationTime.toEpochMilli();
    }

    /**
     * Gets the package name of the package that published this hint. This is null for hints that
     * have not been published yet.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @Nullable
    public String getPublishingPackage() {
        return mPublishingPackage;
    }

    /**
     * Gets the time when the hint was published. This is null for hints that have not been
     * published yet.
     *
     * @deprecated Use {@link #getPublishedTimeMillis()} instead.
     */
    @Deprecated
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @Nullable
    public Instant getPublishedTime() {
        if (mPublishedTimestamp == null || mPublishedTimestamp.toEpochMilli() == 0) return null;
        return mPublishedTimestamp;
    }

    /**
     * Gets the time when the hint was published in milliseconds since epoch. This is 0 for
     * hints that have not been published yet.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public long getPublishedTimeMillis() {
        return mPublishedTimestamp == null ? 0 : mPublishedTimestamp.toEpochMilli();
    }

    /**
     * Gets the attribution hints used to create this hint. This is empty for hints that have not
     * been published yet.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public Set<ContextHint> getAttributionHints() {
        return mAttributionHints;
    }

    @Hide
    public Set<RenderToken> getRenderTokens() {
        return mRenderTokens;
    }

    @NonNull
    abstract Bundle toBundleImpl();

    /**
     * Writes data should be used to verify the hint has not been tampered with to a {@link Parcel}.
     *
     * <p>If your hint stores binders or file descriptors, you must override this method
     */
    @Hide
    public void writeToSignatureParcel(@NonNull Parcel dest) {
        if (Flags.hintSerializationByParcel()) {
            writeToParcel(dest, 0);
        } else {
            dest.writeBundle(toBundle());
        }
    }

    /**
     * Return the {@link Bundle} representation of this hint's data for writing to a {@link
     * ContextHintWrapper}.
     */
    @Hide
    @NonNull
    public Bundle toBundle() {
        final Bundle b = new Bundle();
        b.putInt(KEY_HINT_TYPE, getHintType());
        b.putString(KEY_HINT_ID, mId.toString());
        b.putParcelableArrayList(KEY_HINT_TOKENS, new ArrayList<>(mTokens));
        b.putBundle(KEY_HINT_DATA, toBundleImpl());
        b.putLong(KEY_CREATION_TIME, mCreationTime.toEpochMilli());
        b.putString(KEY_HINT_TYPE_NAME, getHintTypeName());
        b.putString(KEY_PUBLISHING_PACKAGE, mPublishingPackage);
        b.putLong(KEY_PUBLISHED_TIMESTAMP, mPublishedTimestamp.toEpochMilli());
        b.putParcelableArrayList(
                KEY_ATTRIBUTION_HINTS,
                new ArrayList<>(ContextHintWrapper.wrapList(mAttributionHints)));
        b.putParcelableArrayList(KEY_RENDER_TOKENS, new ArrayList<>(mRenderTokens));
        return b;
    }

    final void writeToParcel(@NonNull Parcel dest, int flags) {
        writeCommonDataToParcel(dest, flags);
        writePublisherDataToParcel(dest, flags);
        writeImplementationDataToParcel(dest, flags);
    }

    private void writeCommonDataToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(getHintType());
        dest.writeString8(mId.toString());
        dest.writeParcelableArray(mTokens.toArray(new Token[mTokens.size()]), flags);
        dest.writeLong(mCreationTime.toEpochMilli());
    }

    private void writePublisherDataToParcel(@NonNull Parcel dest, int flags) {
        if (mPublishingPackage == null) {
            dest.writeBoolean(false);
        } else {
            dest.writeBoolean(true);
            dest.writeString8(mPublishingPackage);
            dest.writeLong(mPublishedTimestamp.toEpochMilli());
            dest.writeParcelableArray(ContextHintWrapper.wrapList(mAttributionHints)
                    .toArray(new ContextHintWrapper[mAttributionHints.size()]), flags);
            dest.writeParcelableArray(
                    mRenderTokens.toArray(new RenderToken[mRenderTokens.size()]), flags);
        }
    }

    abstract void writeImplementationDataToParcel(@NonNull Parcel dest, int flags);

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{" + mId + "}";
    }

    /** Rebuilds the hint with publisher info. */
    @Hide
    @NonNull
    public ContextHint attachPublisherInfo(
            @NonNull String publishingPackage,
            Collection<ContextHint> attributionHints,
            Collection<RenderToken> renderTokens) {
        if (Flags.hintSerializationByParcel()) {
            final Parcel p = Parcel.obtain();
            try {
                final int start = p.dataPosition();

                writeCommonDataToParcel(p, 0);

                // Hack in publisher info.
                p.writeBoolean(true);
                p.writeString8(publishingPackage);
                p.writeLong(Instant.now().toEpochMilli());
                p.writeParcelableArray(ContextHintWrapper.wrapList(attributionHints)
                        .toArray(new ContextHintWrapper[attributionHints.size()]), 0);
                p.writeParcelableArray(
                        renderTokens.toArray(new RenderToken[renderTokens.size()]), 0);

                writeImplementationDataToParcel(p, 0);

                p.setDataPosition(start);
                return readFromParcel(p);

            } finally {
                p.recycle();
            }
        } else {
            final Bundle bundle = toBundle();
            bundle.putString(KEY_PUBLISHING_PACKAGE, publishingPackage);
            bundle.putLong(KEY_PUBLISHED_TIMESTAMP, Instant.now().toEpochMilli());
            bundle.putParcelableArrayList(
                    KEY_ATTRIBUTION_HINTS,
                    new ArrayList<>(ContextHintWrapper.wrapList(attributionHints)));
            bundle.putParcelableArrayList(
                    KEY_RENDER_TOKENS,
                    new ArrayList<>(renderTokens));

            return createHintFromBundle(bundle);
        }
    }

    /** Reads a hint from a {@link Parcel} written by {@link #writeToParcel}. */
    static ContextHint readFromParcel(@NonNull Parcel src) {
        final int type = src.readInt();
        final ConstructorParams constructorParams = new ConstructorParams(src);

        try {
            return switch (type) {
                case HINT_TYPE_BUNDLE -> new BundleHint(constructorParams, src);
                case HINT_TYPE_NOTIFICATION -> new NotificationHint(constructorParams, src);
                case HINT_TYPE_TEXT_CLASSIFICATION ->
                        new TextClassificationHint(constructorParams, src);
                case HINT_TYPE_CONVERSATION ->
                        new ConversationHint(constructorParams, src);
                case HINT_TYPE_RECENT_VIEW -> new RecentViewHint(constructorParams, src);
                case HINT_TYPE_USER_INPUT -> new UserInputHint(constructorParams, src);
                case HINT_TYPE_AUTOFILL_INLINE_REQUEST ->
                        new AutofillInlineRequestHint(constructorParams, src);
                case HINT_TYPE_CALL ->  new CallHint(constructorParams, src);
                case HINT_TYPE_HINT_INVALIDATION ->
                        new HintInvalidationHint(constructorParams, src);
                case HINT_TYPE_INSIGHT_REFERENCE ->
                        new InsightReferenceHint(constructorParams, src);
                case HINT_TYPE_MESSAGE -> new MessagesHint(constructorParams, src);
                case HINT_TYPE_ATTRIBUTION -> new AttributionHint(constructorParams, src);
                case HINT_TYPE_CONTENT_CAPTURE_CONVERSATION ->
                        new ContentCaptureConversationHint(constructorParams, src);
                default -> ERROR_HINT;
            };
        } catch (Exception e) {
            Log.e(TAG, "Error creating hint", e);
            return ERROR_HINT;
        }
    }

    /**
     * Returns the {@link HintType} integer for the given {@link ContextHint} subclass.
     */
    @Hide
    public static int getHintTypeForClass(@NonNull Class<? extends ContextHint> cls) {
        if (cls.equals(BundleHint.class)) return HINT_TYPE_BUNDLE;
        if (cls.equals(NotificationHint.class)) return HINT_TYPE_NOTIFICATION;
        if (cls.equals(TextClassificationHint.class)) return HINT_TYPE_TEXT_CLASSIFICATION;
        if (cls.equals(ContentCaptureConversationHint.class)) return HINT_TYPE_CONVERSATION;
        if (cls.equals(RecentViewHint.class)) return HINT_TYPE_RECENT_VIEW;
        if (cls.equals(UserInputHint.class)) return HINT_TYPE_USER_INPUT;
        if (cls.equals(AutofillInlineRequestHint.class)) return HINT_TYPE_AUTOFILL_INLINE_REQUEST;
        if (cls.equals(CallHint.class)) return HINT_TYPE_CALL;
        if (cls.equals(HintInvalidationHint.class)) return HINT_TYPE_HINT_INVALIDATION;
        if (cls.equals(InsightReferenceHint.class)) return HINT_TYPE_INSIGHT_REFERENCE;
        if (cls.equals(MessagesHint.class)) return HINT_TYPE_MESSAGE;
        if (cls.equals(AttributionHint.class)) return HINT_TYPE_ATTRIBUTION;
        return HINT_TYPE_ERROR;
    }

    /**
     * Returns the {@link ContextHint} subclass for the given {@link HintType} integer.
     */
    @Hide
    @Nullable
    public static Class<? extends ContextHint> getClassForHintType(int type) {
        return switch (type) {
            case HINT_TYPE_BUNDLE -> BundleHint.class;
            case HINT_TYPE_NOTIFICATION -> NotificationHint.class;
            case HINT_TYPE_TEXT_CLASSIFICATION -> TextClassificationHint.class;
            case HINT_TYPE_CONVERSATION -> ContentCaptureConversationHint.class;
            case HINT_TYPE_RECENT_VIEW -> RecentViewHint.class;
            case HINT_TYPE_USER_INPUT -> UserInputHint.class;
            case HINT_TYPE_AUTOFILL_INLINE_REQUEST -> AutofillInlineRequestHint.class;
            case HINT_TYPE_CALL -> CallHint.class;
            case HINT_TYPE_HINT_INVALIDATION -> HintInvalidationHint.class;
            case HINT_TYPE_INSIGHT_REFERENCE -> InsightReferenceHint.class;
            case HINT_TYPE_MESSAGE -> MessagesHint.class;
            case HINT_TYPE_ATTRIBUTION -> AttributionHint.class;
            default -> null;
        };
    }

    /**
     * Unbundles a hint into the correct subclass of hint based on the hint type.
     */
    @Hide
    @NonNull
    public static ContextHint createHintFromBundle(@Nullable Bundle bundle) {
        if (bundle == null) {
            return ERROR_HINT;
        }

        final Bundle data = bundle.getBundle(KEY_HINT_DATA);
        final ConstructorParams constructorParams = new ConstructorParams(
                UUID.fromString(bundle.getString(KEY_HINT_ID)),
                bundle.getParcelableArrayList(KEY_HINT_TOKENS, Token.class),
                Instant.ofEpochMilli(bundle.getLong(KEY_CREATION_TIME)),
                bundle.getString(KEY_PUBLISHING_PACKAGE),
                Instant.ofEpochMilli(bundle.getLong(KEY_PUBLISHED_TIMESTAMP)),
                ContextHintWrapper.unwrapInto(
                        bundle.getParcelableArrayList(
                                KEY_ATTRIBUTION_HINTS, ContextHintWrapper.class),
                        new HashSet<>()),
                new HashSet<>(bundle.getParcelableArrayList(KEY_RENDER_TOKENS, RenderToken.class)));


        try {
            return switch (bundle.getInt(KEY_HINT_TYPE, HINT_TYPE_ERROR)) {
                case HINT_TYPE_BUNDLE -> new BundleHint(constructorParams, data);
                case HINT_TYPE_NOTIFICATION -> new NotificationHint(constructorParams, data);
                case HINT_TYPE_TEXT_CLASSIFICATION -> new TextClassificationHint(constructorParams,
                        data);
                case HINT_TYPE_CONVERSATION -> new ConversationHint(constructorParams, data);
                case HINT_TYPE_RECENT_VIEW -> new RecentViewHint(constructorParams, data);
                case HINT_TYPE_USER_INPUT -> new UserInputHint(constructorParams, data);
                case HINT_TYPE_AUTOFILL_INLINE_REQUEST -> new AutofillInlineRequestHint(
                        constructorParams, data);
                case HINT_TYPE_CALL ->  new CallHint(constructorParams, data);
                case HINT_TYPE_HINT_INVALIDATION -> new HintInvalidationHint(
                        constructorParams, data);
                case HINT_TYPE_INSIGHT_REFERENCE ->
                        new InsightReferenceHint(constructorParams, data);
                case HINT_TYPE_MESSAGE -> new MessagesHint(constructorParams, data);
                case HINT_TYPE_ATTRIBUTION -> new AttributionHint(constructorParams, data);
                case HINT_TYPE_CONTENT_CAPTURE_CONVERSATION -> new ContentCaptureConversationHint(
                        constructorParams, data);
                default -> ERROR_HINT;
            };
        } catch (Exception e) {
            Log.e(TAG, "Error creating hint", e);
            return ERROR_HINT;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ContextHint that)) return false;
        return Objects.deepEquals(mId, that.mId)
                && Objects.deepEquals(getHintType(), that.getHintType());
    }

    @Override
    public int hashCode() {
        return Objects.hash(mId, getHintType());
    }

    /**
     * Parameters used to create a new {@link ContextHint}.
     */
    @Hide
    static class ConstructorParams {
        private final UUID mId;
        private final Collection<Token> mTokens;
        private final Instant mCreationTime;
        private final String mPublishingPackage;
        private final Instant mPublishedTimestamp;
        private final Set<ContextHint> mAttributionHints;
        private final Set<RenderToken> mRenderTokens;

        private ConstructorParams(Collection<Token> tokens) {
            this(
                    UUID.randomUUID(),
                    tokens,
                    Instant.now(),
                    null,
                    Instant.ofEpochMilli(0),
                    Collections.emptySet(),
                    Collections.emptySet());
        }

        private ConstructorParams(
                UUID id,
                Collection<Token> tokens,
                Instant creationTime,
                String publishingPackage,
                Instant publishedTimestamp,
                Set<ContextHint> attributionHints,
                Set<RenderToken> renderTokens) {
            mId = id;
            mTokens = tokens;
            mCreationTime = creationTime;
            mPublishingPackage = publishingPackage;
            mPublishedTimestamp = publishedTimestamp;
            mAttributionHints = attributionHints;
            mRenderTokens = renderTokens;
        }

        ConstructorParams(ContextHint hint) {
            mId = hint.mId;
            mTokens = hint.mTokens;
            mCreationTime = hint.mCreationTime;
            mPublishingPackage = hint.mPublishingPackage;
            mPublishedTimestamp = hint.mPublishedTimestamp;
            mAttributionHints = hint.mAttributionHints;
            mRenderTokens = hint.mRenderTokens;
        }

        private ConstructorParams(Parcel src) {
            mId = UUID.fromString(src.readString8());
            mTokens = Set.of(src.readParcelableArray(null, Token.class));
            mCreationTime = Instant.ofEpochMilli(src.readLong());

            if (src.readBoolean()) {
                // Read publisher data.
                mPublishingPackage = src.readString8();
                mPublishedTimestamp = Instant.ofEpochMilli(src.readLong());
                mAttributionHints = ContextHintWrapper.unwrapInto(
                        List.of(src.readParcelableArray(null, ContextHintWrapper.class)),
                        new HashSet<>());
                mRenderTokens = Set.of(src.readParcelableArray(null, RenderToken.class));

            } else {
                // No publisher data to read.
                mPublishingPackage = null;
                mPublishedTimestamp = null;
                mAttributionHints = Set.of();
                mRenderTokens = Set.of();
            }
        }

        static final class Builder {
            private final Set<Token> mTokens = new HashSet<>();

            /**
             * Adds a token to the resulting {@link ContextHint}.
             *
             * @param token the token to add
             */
            @NonNull
            Builder addToken(@NonNull Token token) {
                mTokens.add(requireNonNull(token, "token must not be null"));
                return this;
            }

            ConstructorParams build() {
                return new ConstructorParams(mTokens);
            }
        }
    }
}
