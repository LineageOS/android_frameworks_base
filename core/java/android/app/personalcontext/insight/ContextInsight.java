/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.app.personalcontext.insight;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.SystemApi;
import android.app.personalcontext.RenderToken;
import android.app.personalcontext.Token;
import android.app.personalcontext.hint.ContextHint;
import android.app.personalcontext.hint.PublishedContextHint;
import android.app.personalcontext.hint.PublishedContextHintWrapper;
import android.app.personalcontext.insight.interaction.AttributionDetails;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
 * A {@link ContextInsight} is the result of an understander examining one or more
 * {@link ContextHint}s. It represents something that can be shown to a user, and potentially
 * acted upon. Insights are forwarded on to renderers, which are responsible for showing them to
 * the user.
 *
 * <p>This is an abstract base class for all insights. Only built-in insight classes are supported.
 * Users of this class can use instanceof to determine the type of the insight.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 * context service and the role that insights play in it.
 *
 * @see BundleInsight for a general-purpose insight container.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public abstract class ContextInsight {
    private static final String TAG = "ContextInsight";

    private static final String KEY_INSIGHT_ID = "key_insight_id";
    private static final String KEY_INSIGHT_TYPE = "key_insight_type";
    private static final String KEY_ORIGIN_HINTS = "key_origin_hints";
    private static final String KEY_TOKENS = "key_tokens";
    private static final String KEY_INSIGHT_DATA = "key_insight_data";
    private static final String KEY_ATTRIBUTION = "key_attribution";
    private static final String KEY_CREATION_TIME = "key_creation_time";
    private static final String KEY_PUBLISHING_COMPONENT_ID = "key_publishing_component_id";
    private static final String KEY_PUBLISHED_TIMESTAMP = "key_published_timestamp";
    private static final String KEY_BRANDING = "key_branding";

    /**
     * Enumeration of insight types.
     */
    @Hide
    @IntDef(
            prefix = {"INSIGHT_TYPE_"},
            value = {
                INSIGHT_TYPE_ERROR,
                INSIGHT_TYPE_BUNDLE,
                INSIGHT_TYPE_ACTIONABLE,
                INSIGHT_TYPE_DISPLAY,
                INSIGHT_TYPE_COLLECTION,
                INSIGHT_TYPE_HINT_INVALIDATION,
                INSIGHT_TYPE_LIST,
                INSIGHT_TYPE_MAP,
                INSIGHT_TYPE_NO_RESULT,
                INSIGHT_TYPE_PROMPT,
                INSIGHT_TYPE_SCREEN_WHISPER,
                INSIGHT_TYPE_SCREEN_WHISPER_AUTOFILL,
                INSIGHT_TYPE_NOTIFICATION,
                INSIGHT_TYPE_TEXT_CLASSIFICATION,
                INSIGHT_TYPE_AUGMENTED_AUTOFILL,
                INSIGHT_TYPE_AUGMENTED_AUTOFILL_OPTION,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface InsightType {}

    /** Type identifier for an error insight (to return when there is an unparceling error). */
    static final int INSIGHT_TYPE_ERROR = -1;

    /**
     * Type identifier for {@link BundleInsight}.
     */
    @Hide
    @VisibleForTesting
    public static final int INSIGHT_TYPE_BUNDLE = 1;

    /** Type identifier for {@link ActionableInsight}. */
    static final int INSIGHT_TYPE_ACTIONABLE = 2;

    /** Type identifier for {@link DisplayInsight}. */
    static final int INSIGHT_TYPE_DISPLAY = 3;

    /** Type identifier for {@link InsightCollection}. */
    static final int INSIGHT_TYPE_COLLECTION = 4;

    /** Type identifier for {@link InsightCollection}. */
    static final int INSIGHT_TYPE_HINT_INVALIDATION = 5;

    /** Type identifier for {@link ListInsight}. */
    static final int INSIGHT_TYPE_LIST = 6;

    /** Type identifier for {@link MapInsight}. */
    static final int INSIGHT_TYPE_MAP = 7;

    /** Type identifier for {@link NoResultInsight}. */
    static final int INSIGHT_TYPE_NO_RESULT = 8;

    /** Type identifier for {@link PromptInsight}. */
    static final int INSIGHT_TYPE_PROMPT = 9;

    /** Type identifier for {@link ScreenWhisperInsight}. */
    static final int INSIGHT_TYPE_SCREEN_WHISPER = 10;

    /** Type identifier for {@link ScreenWhisperAutofillInsight}. */
    static final int INSIGHT_TYPE_SCREEN_WHISPER_AUTOFILL = 11;

    /** Type identifier for {@link NotificationInsight}. */
    static final int INSIGHT_TYPE_NOTIFICATION = 12;

    /** Type identifier for {@link TextClassificationInsight}. */
    static final int INSIGHT_TYPE_TEXT_CLASSIFICATION = 14;
    /** Type identifier for {@link AugmentedAutofillInsight}. */
    static final int INSIGHT_TYPE_AUGMENTED_AUTOFILL = 15;

    /** Type identifier for {@link AugmentedAutofillOptionInsight}. */
    static final int INSIGHT_TYPE_AUGMENTED_AUTOFILL_OPTION = 16;
    /**
     * Object returned when there is an unparcelling error.
     */
    @Hide
    @NonNull
    protected static final ContextInsight ERROR_INSIGHT = new ContextInsight(
            new ConstructorParams(
                    /* originHints= */ Collections.emptySet(),
                    /* tokens= */ Collections.emptySet(),
                    /* branding= */ null,
                    /* attributionDetails= */ null)) {
        @Override
        @InsightType public int getInsightType() {
            return INSIGHT_TYPE_ERROR;
        }

        @NonNull
        @Override
        Bundle toBundleImpl(boolean includeHints) {
            return new Bundle();
        }

        @Override
        void writeImplementationDataToParcel(
                @NonNull Parcel dest, int flags, boolean includeHints) { }

        @Override
        public void accept(@NonNull InsightVisitor visitor, int index) {
            visitor.visitUnknown(this, index);
        }
    };

    private final UUID mId;
    private final Set<PublishedContextHint> mOriginHints;
    private final Set<Token> mTokens;
    private final Instant mCreationTime;
    private final InsightBranding mBranding;
    private final AttributionDetails mAttributionDetails;
    private final UUID mPublisherComponentId;
    private final Instant mPublishedTimestamp;

    /**
     * Internal constructor for insights. This should be called by subclasses in their public
     * constructors.
     */
    @Hide
    ContextInsight(@NonNull ConstructorParams params) {
        mId = params.mId;
        mOriginHints = Collections.unmodifiableSet(new HashSet<>(params.mOriginHints));
        mTokens = Collections.unmodifiableSet(new HashSet<>(params.mTokens));
        mCreationTime = params.mCreationTime;
        mBranding = params.mBranding;
        mAttributionDetails = params.mAttributionDetails;
        mPublisherComponentId = params.mPublisherComponentId;
        mPublishedTimestamp = params.mPublishedTimestamp;
    }

    /**
     * Helper method to create a new instance of {@link ConstructorParams}.
     *
     * @param id The unique identifier for the insight.
     * @param originHints The collection of hints that triggered this insight.
     * @param tokens The collection of tokens associated with this insight.
     * @param creationTime The timestamp of when the insight was created.
     * @param branding The branding details to display for the insight.
     * @param attributionDetails The details showing where the insight information came from.
     * @param publisherComponentId The ID of the component that published this insight.
     * @param publishedTimestamp The timestamp of when the insight was published.
     * @return A new instance of {@link ConstructorParams} initialized with the provided values.
     */
    @Hide
    @NonNull
    public static ConstructorParams createConstructorParams(
            @NonNull java.util.UUID id,
            @NonNull java.util.Collection<PublishedContextHint> originHints,
            @NonNull java.util.Collection<Token> tokens,
            @NonNull java.time.Instant creationTime,
            @Nullable InsightBranding branding,
            @Nullable AttributionDetails attributionDetails,
            @Nullable java.util.UUID publisherComponentId,
            @Nullable java.time.Instant publishedTimestamp) {
        return new ConstructorParams(
                id,
                originHints,
                tokens,
                creationTime,
                branding,
                attributionDetails,
                publisherComponentId,
                publishedTimestamp);
    }

    /**
     * Returns the {@link InsightType} of this hint.
     */
    @InsightType
    abstract int getInsightType();

    /**
     * Gets the type name of the insight. For {@link BundleInsight} this is the type name that was
     * provided in the builder. For all other insights it is the canonical class name.
     */
    @Hide
    @NonNull
    public String getInsightTypeName() {
        return getClass().getCanonicalName();
    }

    /**
     * Gets the package name of the package that published this insight. This is null for insights
     * that have not been published yet.
     */
    @Hide
    @Nullable
    public UUID getPublisherComponentId() {
        return mPublisherComponentId;
    }

    /**
     * Gets the time when the insight was published. This is null for insights that have not been
     * published yet.
     */
    // TODO(b/516534291): Make this public.
    @Hide
    @Nullable
    public Instant getPublishedTime() {
        if (mPublishedTimestamp == null || mPublishedTimestamp.toEpochMilli() == 0) return null;
        return mPublishedTimestamp;
    }

    /**
     * Gets the raw published timestamp.
     */
    @Hide
    @Nullable
    public Instant getPublishedTimestampInternal() {
        return mPublishedTimestamp;
    }

    /**
     * Accepts a visitor.
     *
     * @param visitor The visitor to accept.
     */
    @Hide
    public void accept(@NonNull InsightVisitor visitor, int index) {
        visitor.visitUnknown(this, index);
    }

    /**
     * Returns the children of this insight.
     *
     * @return A collection of child {@link ContextInsight} objects. If there are no children, this
     *     method should return an empty collection, not null.
     */
    @Hide
    @NonNull
    public Collection<ContextInsight> getChildren() {
        return Collections.emptyList();
    }

    /**
     * Returns the unique identifier for this insight.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public final UUID getInsightId() {
        return mId;
    }

    /** Returns the set of {@link ContextHint}s that were used to generate this insight. */
    @Hide
    @NonNull
    public Set<PublishedContextHint> getOriginHints() {
        return mOriginHints;
    }

    /**
     * Gets the {@link RenderToken} from the insight's {@link ContextHint}s. Throws an
     * {@link IllegalStateException} if hints have conflicting {@link RenderToken}s.
     */
    @Hide
    @Nullable
    public Set<RenderToken> getRenderTokens() {
        final Set<RenderToken> allRenderTokens = new HashSet<>();
        for (PublishedContextHint hint : getOriginHints()) {
            allRenderTokens.addAll(hint.getRenderTokens());
        }

        return allRenderTokens;
    }

    /** Returns the set of tokens that were added to this insight. */
    @Hide
    @NonNull
    public Set<Token> getTokens() {
        return mTokens;
    }

    /** Gets the time this hint was created. */
    @NonNull
    public final Instant getCreationTime() {
        return mCreationTime;
    }

    /** Gets branding information for this insight. */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @Nullable
    public final InsightBranding getBranding() {
        return mBranding;
    }

    @NonNull abstract Bundle toBundleImpl(boolean includeHints);

    /**
     * Make a deep copy of the insight without hints.
     */
    @Hide
    @NonNull
    public ContextInsight copyWithoutHints() {
        if (Flags.insightSerializationByParcel()) {
            Parcel p = Parcel.obtain();
            try {
                final int start = p.dataPosition();
                writeToParcel(p, 0, false);
                p.setDataPosition(start);
                return readFromParcel(p);
            } finally {
                p.recycle();
            }
        } else {
            return ContextInsight.createInsightFromBundle(this.toBundle(/* includeHints= */ false));
        }
    }

    /**
     * Return the {@link Bundle} representation of this insight's data.
     */
    @Hide
    @NonNull
    public Bundle toBundle() {
        return toBundle(/* includeHints= */ true);
    }

    /** Rebuilds the insight with publisher info. */
    @Hide
    @NonNull
    public ContextInsight attachPublisherInfo(@NonNull UUID publisherComponentId) {
        final Bundle bundle = toBundle();
        bundle.putString(KEY_PUBLISHING_COMPONENT_ID, publisherComponentId.toString());
        bundle.putSerializable(KEY_PUBLISHED_TIMESTAMP, Instant.now());

        return createInsightFromBundle(bundle);
    }

    final void writeToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        dest.writeInt(getInsightType());
        dest.writeString8(mId.toString());
        dest.writeParcelableArray(mTokens.toArray(new Token[mTokens.size()]), flags);
        dest.writeLong(mCreationTime.toEpochMilli());
        dest.writeParcelable(mBranding, flags);
        if (includeHints) {
            dest.writeParcelableArray(PublishedContextHintWrapper.wrapList(mOriginHints).toArray(
                    new PublishedContextHintWrapper[mOriginHints.size()]), flags);
        } else {
            dest.writeParcelableArray(new PublishedContextHintWrapper[0], flags);
        }

        if (mPublisherComponentId == null) {
            dest.writeBoolean(false);
        } else {
            dest.writeBoolean(true);
            dest.writeString8(mPublisherComponentId.toString());
            dest.writeLong(mPublishedTimestamp != null ? mPublishedTimestamp.toEpochMilli() : 0L);
        }

        writeImplementationDataToParcel(dest, flags, includeHints);
    }

    abstract void writeImplementationDataToParcel(
            @NonNull Parcel dest, int flags, boolean includeHints);

    static ContextInsight readFromParcel(@NonNull Parcel src) {
        final int type = src.readInt();
        final ConstructorParams constructorParams = new ConstructorParams(src);

        try {
            return switch (type) {
                case INSIGHT_TYPE_BUNDLE -> new BundleInsight(constructorParams, src);
                case INSIGHT_TYPE_ACTIONABLE -> new ActionableInsight(constructorParams, src);
                case INSIGHT_TYPE_DISPLAY -> new DisplayInsight(constructorParams, src);
                case INSIGHT_TYPE_COLLECTION -> new InsightCollection(constructorParams, src);
                case INSIGHT_TYPE_HINT_INVALIDATION ->
                        new HintInvalidationInsight(constructorParams, src);
                case INSIGHT_TYPE_LIST -> new ListInsight(constructorParams, src);
                case INSIGHT_TYPE_MAP -> new MapInsight(constructorParams, src);
                case INSIGHT_TYPE_NO_RESULT -> new NoResultInsight(constructorParams, src);
                case INSIGHT_TYPE_PROMPT -> new PromptInsight(constructorParams, src);
                case INSIGHT_TYPE_SCREEN_WHISPER ->
                        new ScreenWhisperInsight(constructorParams, src);
                case INSIGHT_TYPE_SCREEN_WHISPER_AUTOFILL ->
                        new ScreenWhisperAutofillInsight(constructorParams, src);
                case INSIGHT_TYPE_NOTIFICATION -> new NotificationInsight(constructorParams, src);
                case INSIGHT_TYPE_TEXT_CLASSIFICATION ->
                        new TextClassificationInsight(constructorParams, src);
                case INSIGHT_TYPE_AUGMENTED_AUTOFILL ->
                        new AugmentedAutofillInsight(constructorParams, src);
                case INSIGHT_TYPE_AUGMENTED_AUTOFILL_OPTION ->
                        new AugmentedAutofillOptionInsight(constructorParams, src);
                default -> ERROR_INSIGHT;
            };
        } catch (Exception e) {
            Log.e(TAG, "Error creating insight", e);
            return ERROR_INSIGHT;
        }
    }

    /**
     * Return the {@link Bundle} representation of this insight's data.
     *
     * @param includeHints whether to include hints in the bundle.
     */
    @Hide
    @NonNull
    public Bundle toBundle(boolean includeHints) {
        final Bundle b = new Bundle();
        b.putInt(KEY_INSIGHT_TYPE, getInsightType());
        b.putString(KEY_INSIGHT_ID, mId.toString());
        b.putParcelableArrayList(
                KEY_ORIGIN_HINTS,
                includeHints
                        ? new ArrayList<>(PublishedContextHintWrapper.wrapList(mOriginHints))
                        : new ArrayList<>());
        b.putParcelableArrayList(KEY_TOKENS, new ArrayList<>(mTokens));
        b.putBundle(KEY_INSIGHT_DATA, toBundleImpl(includeHints));
        b.putLong(KEY_CREATION_TIME, mCreationTime.toEpochMilli());
        b.putParcelable(KEY_BRANDING, mBranding);
        b.putString(KEY_PUBLISHING_COMPONENT_ID,
                mPublisherComponentId != null ? mPublisherComponentId.toString() : null);
        b.putSerializable(KEY_PUBLISHED_TIMESTAMP, mPublishedTimestamp);
        return b;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ContextInsight)) return false;

        final ContextInsight other = (ContextInsight) o;
        return Objects.equals(mId, other.mId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mId);
    }

    @Override
    public String toString() {
        return "ContextInsight{"
                + "mId="
                + mId
                + ", mOriginHints="
                + mOriginHints
                + '}';
    }

    /**
     * Unbundles an insight into the correct subclass of insight based on the insight type.
     */
    @Hide
    @NonNull
    public static ContextInsight createInsightFromBundle(@Nullable Bundle bundle) {
        if (bundle == null) {
            return ERROR_INSIGHT;
        }

        final int type = bundle.getInt(KEY_INSIGHT_TYPE, INSIGHT_TYPE_ERROR);
        final Bundle data = bundle.getBundle(KEY_INSIGHT_DATA);
        final ConstructorParams constructorParams = new ConstructorParams(
                UUID.fromString(bundle.getString(KEY_INSIGHT_ID)),
                PublishedContextHintWrapper.unwrapList(
                        bundle.getParcelableArrayList(
                                KEY_ORIGIN_HINTS, PublishedContextHintWrapper.class)),
                bundle.getParcelableArrayList(KEY_TOKENS, Token.class),
                Instant.ofEpochMilli(bundle.getLong(KEY_CREATION_TIME)),
                bundle.getParcelable(KEY_BRANDING, InsightBranding.class),
                bundle.getParcelable(KEY_ATTRIBUTION, AttributionDetails.class),
                bundle.getString(KEY_PUBLISHING_COMPONENT_ID) != null
                        ? UUID.fromString(bundle.getString(KEY_PUBLISHING_COMPONENT_ID)) : null,
                (Instant) bundle.getSerializable(KEY_PUBLISHED_TIMESTAMP, Instant.class));

        try {
            return switch (type) {
                case INSIGHT_TYPE_BUNDLE -> new BundleInsight(constructorParams, data);
                case INSIGHT_TYPE_ACTIONABLE -> new ActionableInsight(constructorParams, data);
                case INSIGHT_TYPE_DISPLAY -> new DisplayInsight(constructorParams, data);
                case INSIGHT_TYPE_COLLECTION -> new InsightCollection(constructorParams, data);
                case INSIGHT_TYPE_HINT_INVALIDATION -> new HintInvalidationInsight(
                        constructorParams, data);
                case INSIGHT_TYPE_LIST -> new ListInsight(constructorParams, data);
                case INSIGHT_TYPE_MAP -> new MapInsight(constructorParams, data);
                case INSIGHT_TYPE_NO_RESULT -> new NoResultInsight(constructorParams, data);
                case INSIGHT_TYPE_PROMPT -> new PromptInsight(constructorParams, data);
                case INSIGHT_TYPE_SCREEN_WHISPER ->
                        new ScreenWhisperInsight(constructorParams, data);
                case INSIGHT_TYPE_SCREEN_WHISPER_AUTOFILL ->
                        new ScreenWhisperAutofillInsight(constructorParams, data);
                case INSIGHT_TYPE_NOTIFICATION -> new NotificationInsight(constructorParams, data);
                case INSIGHT_TYPE_TEXT_CLASSIFICATION ->
                        new TextClassificationInsight(constructorParams, data);
                case INSIGHT_TYPE_AUGMENTED_AUTOFILL ->
                        new AugmentedAutofillInsight(constructorParams, data);
                case INSIGHT_TYPE_AUGMENTED_AUTOFILL_OPTION ->
                        new AugmentedAutofillOptionInsight(constructorParams, data);
                default -> ERROR_INSIGHT;
            };
        } catch (Exception e) {
            Log.e(TAG, "Error creating insight", e);
            return ERROR_INSIGHT;
        }
    }

    /**
     * Indicates whether the insight has attribution details that can be shown. This can be
     * checked before showing a UI to call
     * {@link android.service.personalcontext.PersonalContextManager#showAttribution} to see if
     * attribution is available.
     *
     * @see AttributionDetails
     */
    @Hide
    public boolean hasAttribution() {
        return mAttributionDetails != null;
    }

    @Hide
    public AttributionDetails getAttributionDetails() {
        return mAttributionDetails;
    }

    /** Reads a collection of insights (possibly subtypes of ContextInsight) from a parcel. */
    static List<ContextInsight> readInsightsFromParcel(Parcel src) {
        return readInsightsFromParcel(src, ContextInsight.class);
    }

    /** Reads a collection of insights (possibly subtypes of ContextInsight) from a parcel. */
    static <T extends ContextInsight> List<T> readInsightsFromParcel(Parcel src, Class<T> clazz) {
        final int count = src.readInt();
        final List<T> insights = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            final ContextInsight next = ContextInsight.readFromParcel(src);
            if (clazz.isInstance(next)) {
                insights.add((T) next);
            } else {
                throw new RuntimeException("Insight couldn't be deparceled");
            }
        }
        return insights;
    }

    /** Writes a collection of insights to a parcel. */
    static void writeInsightsToParcel(
            Collection<? extends ContextInsight> insights,
            Parcel dest,
            int flags,
            boolean includeHints) {
        dest.writeInt(insights.size());
        for (ContextInsight insight : insights) {
            insight.writeToParcel(dest, flags, includeHints);
        }
    }

    /** Parameters used to create a new {@link ContextInsight}. */
    @Hide
    public static class ConstructorParams {
        private final UUID mId;
        private final Collection<PublishedContextHint> mOriginHints;
        private final Collection<Token> mTokens;
        private final Instant mCreationTime;
        private final InsightBranding mBranding;
        private final AttributionDetails mAttributionDetails;
        private final UUID mPublisherComponentId;
        private final Instant mPublishedTimestamp;

        private ConstructorParams(
                Collection<PublishedContextHint> originHints,
                Collection<Token> tokens,
                InsightBranding branding,
                AttributionDetails attributionDetails) {
            this(
                    UUID.randomUUID(),
                    originHints,
                    tokens,
                    Instant.now(),
                    branding,
                    attributionDetails,
                    null,
                    Instant.ofEpochMilli(0));
        }

        private ConstructorParams(Parcel src) {
            mId = UUID.fromString(src.readString8());
            mTokens = Set.of(src.readParcelableArray(null, Token.class));
            mCreationTime = Instant.ofEpochMilli(src.readLong());
            mBranding = src.readParcelable(null, InsightBranding.class);

            mOriginHints = PublishedContextHintWrapper.unwrapList(
                    List.of(src.readParcelableArray(null, PublishedContextHintWrapper.class)));
            mAttributionDetails = null;
            if (src.readBoolean()) {
                mPublisherComponentId = UUID.fromString(src.readString8());
                mPublishedTimestamp = Instant.ofEpochMilli(src.readLong());
            } else {
                mPublisherComponentId = null;
                mPublishedTimestamp = Instant.ofEpochMilli(0);
            }
        }

        ConstructorParams(
                UUID id,
                Collection<PublishedContextHint> originHints,
                Collection<Token> tokens,
                Instant creationTime,
                InsightBranding branding,
                AttributionDetails attributionDetails,
                UUID publisherComponentId,
                @NonNull Instant publishedTimestamp) {
            mId = id;
            mOriginHints = originHints;
            mTokens = tokens;
            mCreationTime = creationTime;
            mBranding = branding;
            mAttributionDetails = attributionDetails;
            mPublisherComponentId = publisherComponentId;
            mPublishedTimestamp = publishedTimestamp;
        }

        static final class Builder {
            private final Set<PublishedContextHint> mOriginHints = new HashSet<>();
            private final Set<Token> mTokens = new HashSet<>();
            private AttributionDetails mAttributionDetails;
            private InsightBranding mBranding;

            /**
             * Adds an origin {@link ContextHint} to the resulting {@link ContextInsight}. This hint
             * will be used in determining how the insight should be delivered based on present
             * {@link android.service.personalcontext.RenderToken}. It can also be potentially used
             * to determine how the insight was formulated (attribution).
             *
             * @param hint the origin {@link ContextHint} to add
             */
            @NonNull
            Builder addOriginHint(@NonNull PublishedContextHint hint) {
                mOriginHints.add(requireNonNull(hint));
                return this;
            }

            /**
             * Adds a tag to the resulting {@link ContextInsight}.
             *
             * @param token the token to add
             */
            @NonNull
            Builder addToken(@NonNull Token token) {
                mTokens.add(requireNonNull(token));
                return this;
            }

            /**
             * Sets the attribution details that can be shown to the user.
             *
             * @param attributionDetails Details to show user when they ask for how this insight was
             *                           generated.
             */
            @NonNull
            @Hide
            Builder setAttributionDetails(@Nullable AttributionDetails attributionDetails) {
                mAttributionDetails = attributionDetails;
                return this;
            }

            @NonNull
            Builder setBranding(@NonNull InsightBranding branding) {
                mBranding = branding;
                return this;
            }

            ConstructorParams build() {
                return new ConstructorParams(
                        mOriginHints,
                        mTokens,
                        mBranding,
                        mAttributionDetails);
            }
        }
    }
}
