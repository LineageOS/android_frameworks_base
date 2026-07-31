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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.RectF;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;

/**
 * Represents a mapping from a view type to a set of rules for matching to that view type.
 *
 * <p>A {@link ViewRule} defines how the content capture service should identify specific types of
 * views (e.g., message text, timestamps, contact names) within a screen layout. It uses structural
 * rules (like resource IDs, class names) and spatial rules (bounding rectangles) to perform the
 * matching.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class ViewRule implements Parcelable {

    @IntDef(
            prefix = {"VIEW_TYPE_"},
            value = {
                ViewType.VIEW_TYPE_UNKNOWN,
                ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT,
                ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT,
                ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT,
                ViewType.VIEW_TYPE_CONTACT_NAME,
                ViewType.VIEW_TYPE_DATE,
                ViewType.VIEW_TYPE_TIME,
                ViewType.VIEW_TYPE_CHROME,
                ViewType.VIEW_TYPE_IMAGE,
                ViewType.VIEW_TYPE_TITLE,
                ViewType.VIEW_TYPE_CONVERSATION_STATUS,
                ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT,
                ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT,
                ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME,
                ViewType.VIEW_TYPE_EXITED_VIEW,
                ViewType.VIEW_TYPE_STATUS_TEXT,
                ViewType.VIEW_TYPE_PROFILE_IMAGE,
                ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT,
                ViewType.VIEW_TYPE_INPUT_BOX,
                ViewType.VIEW_TYPE_DELETION_REQUESTED,
                ViewType.VIEW_TYPE_DATE_TIME,
                ViewType.VIEW_TYPE_SUBTITLE
            })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface ViewType {
        int VIEW_TYPE_UNKNOWN = 0;
        int VIEW_TYPE_SENT_MESSAGE_TEXT = 1;
        int VIEW_TYPE_RECEIVED_MESSAGE_TEXT = 2;
        int VIEW_TYPE_GENERIC_MESSAGE_TEXT = 3;
        int VIEW_TYPE_CONTACT_NAME = 4;
        int VIEW_TYPE_DATE = 5;
        int VIEW_TYPE_TIME = 6;
        int VIEW_TYPE_CHROME = 7;
        int VIEW_TYPE_IMAGE = 8;
        int VIEW_TYPE_TITLE = 9;
        int VIEW_TYPE_CONVERSATION_STATUS = 10;
        int VIEW_TYPE_RECEIVER_QUOTED_TEXT = 11;
        int VIEW_TYPE_SENDER_QUOTED_TEXT = 12;
        int VIEW_TYPE_QUOTED_CONTACT_NAME = 13;
        int VIEW_TYPE_EXITED_VIEW = 14;
        int VIEW_TYPE_STATUS_TEXT = 15;
        int VIEW_TYPE_PROFILE_IMAGE = 16;
        int VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT = 17;
        int VIEW_TYPE_INPUT_BOX = 18;
        int VIEW_TYPE_DELETION_REQUESTED = 19;
        int VIEW_TYPE_DATE_TIME = 20;
        int VIEW_TYPE_SUBTITLE = 21;
    }

    /** Creator for {@link ViewRule}. */
    @NonNull
    public static final Parcelable.Creator<ViewRule> CREATOR =
            new Parcelable.Creator<ViewRule>() {
                @Override
                public ViewRule createFromParcel(Parcel in) {
                    return new ViewRule(in);
                }

                @Override
                public ViewRule[] newArray(int size) {
                    return new ViewRule[size];
                }
            };

    private final int mViewType;
    private final @NonNull List<RectangleRule> mRules;
    @Nullable private final ParentNodeRectangleOverrideRule mOverrideRule;
    private final @NonNull List<ContentDescriptionRule> mContentDescriptionRules;

    private ViewRule(Builder builder) {
        this.mViewType = builder.mViewType;
        this.mRules = requireNonNull(builder.mRules, "rules cannot be null");
        this.mOverrideRule = builder.mOverrideRule;
        this.mContentDescriptionRules =
                requireNonNull(builder.mContentDescriptionRules, "contentDescriptionRules null");
    }

    private ViewRule(Parcel in) {
        mViewType = in.readInt();
        List<RectangleRule> rules = in.createTypedArrayList(RectangleRule.CREATOR);
        mRules = rules != null ? List.copyOf(rules) : List.of();
        mOverrideRule = in.readTypedObject(ParentNodeRectangleOverrideRule.CREATOR);
        List<ContentDescriptionRule> contentDescriptionRules =
                in.createTypedArrayList(ContentDescriptionRule.CREATOR);
        mContentDescriptionRules =
                contentDescriptionRules != null ? List.copyOf(contentDescriptionRules) : List.of();
    }

    /**
     * Gets the target view type constant.
     *
     * @return The view type constant, as defined in {@link ViewType}.
     */
    @ViewType
    public int getViewType() {
        return mViewType;
    }

    /**
     * Returns the list of rectangle rules associated with this view rule.
     *
     * @return List of {@link RectangleRule}s.
     */
    @NonNull
    public List<RectangleRule> getRectangleRules() {
        return mRules;
    }

    /**
     * Returns the parent node rectangle override rule, if configured.
     *
     * @return The {@link ParentNodeRectangleOverrideRule}, or {@code null}.
     */
    @Nullable
    public ParentNodeRectangleOverrideRule getOverrideRule() {
        return mOverrideRule;
    }

    /**
     * Returns the list of content description rules associated with this view rule.
     *
     * @return List of {@link ContentDescriptionRule}s.
     */
    @NonNull
    public List<ContentDescriptionRule> getContentDescriptionRules() {
        return mContentDescriptionRules;
    }

    /**
     * Describe the kinds of special objects contained in this Parcelable's marshalled
     * representation.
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
        dest.writeInt(mViewType);
        dest.writeTypedList(mRules);
        dest.writeTypedObject(mOverrideRule, flags);
        dest.writeTypedList(mContentDescriptionRules);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ViewRule other)) return false;
        return mViewType == other.mViewType
                && mRules.equals(other.mRules)
                && Objects.equals(mOverrideRule, other.mOverrideRule)
                && mContentDescriptionRules.equals(other.mContentDescriptionRules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mViewType, mRules, mOverrideRule, mContentDescriptionRules);
    }

    /** Builder for {@link ViewRule}. */
    @Hide
    public static final class Builder {
        private int mViewType;
        @NonNull private List<RectangleRule> mRules = List.of();
        @Nullable private ParentNodeRectangleOverrideRule mOverrideRule;
        @NonNull private List<ContentDescriptionRule> mContentDescriptionRules = List.of();

        /** Constructs a new {@link Builder} with default values. */
        public Builder() {}

        /**
         * Constructs a new {@link Builder} with initial rectangle rules and view type.
         *
         * @param rules The list of rectangle rules.
         * @param viewType The view type constant.
         */
        public Builder(@NonNull List<RectangleRule> rules, int viewType) {
            this.mRules = List.copyOf(requireNonNull(rules, "rules cannot be null"));
            this.mViewType = viewType;
        }

        /**
         * Sets the view type constant.
         *
         * @param viewType The view type constant.
         * @return This builder instance.
         */
        @NonNull
        public Builder setViewType(int viewType) {
            this.mViewType = viewType;
            return this;
        }

        /**
         * Sets the list of rectangle rules.
         *
         * @param rules The list of rectangle rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setRectangleRules(@NonNull List<RectangleRule> rules) {
            this.mRules = List.copyOf(requireNonNull(rules, "rules cannot be null"));
            return this;
        }

        /**
         * Sets the parent node rectangle override rule.
         *
         * @param overrideRule The override rule.
         * @return This builder instance.
         */
        @NonNull
        public Builder setOverrideRule(@Nullable ParentNodeRectangleOverrideRule overrideRule) {
            this.mOverrideRule = overrideRule;
            return this;
        }

        /**
         * Sets the list of content description rules.
         *
         * @param rules The list of content description rules.
         * @return This builder instance.
         */
        @NonNull
        public Builder setContentDescriptionRules(@NonNull List<ContentDescriptionRule> rules) {
            this.mContentDescriptionRules =
                    List.copyOf(requireNonNull(rules, "rules cannot be null"));
            return this;
        }

        /**
         * Builds and returns a new {@link ViewRule}.
         *
         * @return A new {@link ViewRule}.
         */
        @NonNull
        public ViewRule build() {
            return new ViewRule(this);
        }
    }

    /**
     * Rule for matching view nodes by their resource ID.
     *
     * <p>Allows matching by exact resource ID, and optionally checking parent resource IDs and
     * skipping certain prefixes.
     */
    @Hide
    public static final class ResourceIdRule implements Parcelable {
        /** Creator for {@link ResourceIdRule}. */
        @NonNull
        public static final Parcelable.Creator<ResourceIdRule> CREATOR =
                new Parcelable.Creator<>() {
                    @Override
                    public ResourceIdRule createFromParcel(Parcel in) {
                        return new ResourceIdRule(in);
                    }

                    @Override
                    public ResourceIdRule[] newArray(int size) {
                        return new ResourceIdRule[size];
                    }
                };

        private final @NonNull String mId;
        private final @NonNull List<String> mParentResourceIds;
        private final @NonNull List<String> mSkipPrefixes;
        private final int mLookupDepth;

        /**
         * Constructs a new {@link ResourceIdRule} for a given resource ID string.
         *
         * @param id The resource ID string.
         */
        public ResourceIdRule(@NonNull String id) {
            this(id, List.of(), List.of(), 0);
        }

        /**
         * Constructs a new {@link ResourceIdRule} with parent IDs, skip prefixes, and depth.
         *
         * @param id The resource ID string.
         * @param parentResourceIds List of parent resource IDs.
         * @param skipPrefixes List of skip prefixes.
         * @param lookupDepth Ancestor lookup depth.
         */
        public ResourceIdRule(
                @NonNull String id,
                @NonNull List<String> parentResourceIds,
                @NonNull List<String> skipPrefixes,
                int lookupDepth) {
            this.mId = requireNonNull(id, "id cannot be null");
            this.mParentResourceIds = List.copyOf(requireNonNull(parentResourceIds));
            this.mSkipPrefixes = List.copyOf(requireNonNull(skipPrefixes));
            this.mLookupDepth = lookupDepth;
        }

        private ResourceIdRule(Parcel in) {
            this.mId = in.readString();
            List<String> pr = in.createStringArrayList();
            this.mParentResourceIds = pr != null ? List.copyOf(pr) : List.of();
            List<String> sp = in.createStringArrayList();
            this.mSkipPrefixes = sp != null ? List.copyOf(sp) : List.of();
            this.mLookupDepth = in.readInt();
        }

        /**
         * Gets the resource ID string to match.
         *
         * @return The resource ID string.
         */
        @NonNull
        public String getId() {
            return mId;
        }

        /**
         * Gets the list of parent resource IDs that must be matched in the ancestry.
         *
         * @return List of parent resource ID strings.
         */
        @NonNull
        public List<String> getParentResourceIds() {
            return mParentResourceIds;
        }

        /**
         * Gets the list of resource ID prefixes that should be skipped/ignored.
         *
         * @return List of skip prefix strings.
         */
        @NonNull
        public List<String> getSkipPrefixes() {
            return mSkipPrefixes;
        }

        /**
         * Gets the maximum depth in the view hierarchy to search for parent resource ID matches.
         *
         * @return The lookup depth.
         */
        public int getLookupDepth() {
            return mLookupDepth;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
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
            dest.writeString(mId);
            dest.writeStringList(mParentResourceIds);
            dest.writeStringList(mSkipPrefixes);
            dest.writeInt(mLookupDepth);
        }

        @Override
        public boolean equals(Object o) {
            return (o instanceof ResourceIdRule other)
                    && mId.equals(other.mId)
                    && mParentResourceIds.equals(other.mParentResourceIds)
                    && mSkipPrefixes.equals(other.mSkipPrefixes)
                    && mLookupDepth == other.mLookupDepth;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mId, mParentResourceIds, mSkipPrefixes, mLookupDepth);
        }

        /** Builder for {@link ResourceIdRule}. */
        @Hide
        public static final class Builder {
            private String mId = "";
            private List<String> mParentResourceIds = List.of();
            private List<String> mSkipPrefixes = List.of();
            private int mLookupDepth;

            /**
             * Sets the resource ID string to match.
             *
             * @param id The resource ID.
             * @return This builder instance.
             */
            @NonNull
            public Builder setId(@NonNull String id) {
                this.mId = id;
                return this;
            }

            /**
             * Sets the list of parent resource IDs that must be matched in the ancestry.
             *
             * @param parentResourceIds List of parent resource IDs.
             * @return This builder instance.
             */
            @NonNull
            public Builder setParentResourceIds(@NonNull List<String> parentResourceIds) {
                this.mParentResourceIds = parentResourceIds;
                return this;
            }

            /**
             * Sets the list of resource ID prefixes that should be skipped/ignored.
             *
             * @param skipPrefixes List of skip prefixes.
             * @return This builder instance.
             */
            @NonNull
            public Builder setSkipPrefixes(@NonNull List<String> skipPrefixes) {
                this.mSkipPrefixes = skipPrefixes;
                return this;
            }

            /**
             * Sets the lookup depth level.
             *
             * @param lookupDepth The depth level.
             * @return This builder instance.
             */
            @NonNull
            public Builder setLookupDepth(int lookupDepth) {
                this.mLookupDepth = lookupDepth;
                return this;
            }

            /**
             * Builds and returns a new {@link ResourceIdRule}.
             *
             * @return A new {@link ResourceIdRule}.
             */
            @NonNull
            public ResourceIdRule build() {
                return new ResourceIdRule(mId, mParentResourceIds, mSkipPrefixes, mLookupDepth);
            }
        }
    }

    /**
     * Rule for matching view nodes by their class name.
     *
     * <p>Allows matching by exact class name, and optionally checking parent class names.
     */
    @Hide
    public static final class ClassNameRule implements Parcelable {
        /** Creator for {@link ClassNameRule}. */
        @NonNull
        public static final Parcelable.Creator<ClassNameRule> CREATOR =
                new Parcelable.Creator<>() {
                    @Override
                    public ClassNameRule createFromParcel(Parcel in) {
                        return new ClassNameRule(in);
                    }

                    @Override
                    public ClassNameRule[] newArray(int size) {
                        return new ClassNameRule[size];
                    }
                };

        private final @NonNull String mClassName;
        private final @NonNull List<String> mParentClassNames;
        private final int mLookupDepth;

        /**
         * Constructs a new {@link ClassNameRule} for a given class name string.
         *
         * @param className The class name string.
         */
        public ClassNameRule(@NonNull String className) {
            this(className, List.of(), 0);
        }

        /**
         * Constructs a new {@link ClassNameRule} with parent class names and lookup depth.
         *
         * @param className The class name string.
         * @param parentClassNames List of parent class names.
         * @param lookupDepth Ancestor lookup depth.
         */
        public ClassNameRule(
                @NonNull String className,
                @NonNull List<String> parentClassNames,
                int lookupDepth) {
            this.mClassName = requireNonNull(className, "className cannot be null");
            this.mParentClassNames = List.copyOf(requireNonNull(parentClassNames));
            if (lookupDepth < 0) {
                throw new IllegalArgumentException(
                        "lookupDepth cannot be negative: " + lookupDepth);
            }
            this.mLookupDepth = lookupDepth;
        }

        private ClassNameRule(Parcel in) {
            this.mClassName = in.readString();
            List<String> pc = in.createStringArrayList();
            this.mParentClassNames = pc != null ? List.copyOf(pc) : List.of();
            this.mLookupDepth = in.readInt();
        }

        /**
         * Gets the class name string to match.
         *
         * @return The class name string.
         */
        @NonNull
        public String getClassName() {
            return mClassName;
        }

        /**
         * Gets the list of parent class names that must be matched in the ancestry.
         *
         * @return List of parent class name strings.
         */
        @NonNull
        public List<String> getParentClassNames() {
            return mParentClassNames;
        }

        /**
         * Gets the maximum depth in the view hierarchy to search for parent class name matches.
         *
         * @return The lookup depth.
         */
        public int getLookupDepth() {
            return mLookupDepth;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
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
            dest.writeString(mClassName);
            dest.writeStringList(mParentClassNames);
            dest.writeInt(mLookupDepth);
        }

        @Override
        public boolean equals(Object o) {
            return (o instanceof ClassNameRule other)
                    && mClassName.equals(other.mClassName)
                    && mParentClassNames.equals(other.mParentClassNames)
                    && mLookupDepth == other.mLookupDepth;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mClassName, mParentClassNames, mLookupDepth);
        }
    }

    /**
     * Rule for matching view nodes by their content description.
     *
     * <p>Allows matching by prefix, and optionally restricting to a specific language and
     * specifying a delimiter to extract content.
     */
    @Hide
    public static final class ContentDescriptionRule implements Parcelable {
        /** Creator for {@link ContentDescriptionRule}. */
        @NonNull
        public static final Parcelable.Creator<ContentDescriptionRule> CREATOR =
                new Parcelable.Creator<>() {
                    @Override
                    public ContentDescriptionRule createFromParcel(Parcel in) {
                        return new ContentDescriptionRule(in);
                    }

                    @Override
                    public ContentDescriptionRule[] newArray(int size) {
                        return new ContentDescriptionRule[size];
                    }
                };

        private final @NonNull List<String> mPrefixes;
        @Nullable private final String mLanguage;
        @Nullable private final String mExtractionDelimiter;

        /**
         * Constructs a new {@link ContentDescriptionRule} with prefixes.
         *
         * @param prefixes List of content description prefix strings to match.
         */
        public ContentDescriptionRule(@NonNull List<String> prefixes) {
            this(prefixes, null, null);
        }

        /**
         * Constructs a new {@link ContentDescriptionRule} with prefixes, language, and extraction
         * delimiter.
         *
         * @param prefixes List of content description prefix strings to match.
         * @param language Target ISO language code, or {@code null}.
         * @param extractionDelimiter Delimiter to extract content, or {@code null}.
         */
        public ContentDescriptionRule(
                @NonNull List<String> prefixes,
                @Nullable String language,
                @Nullable String extractionDelimiter) {
            this.mPrefixes = List.copyOf(requireNonNull(prefixes, "prefixes cannot be null"));
            this.mLanguage = language;
            this.mExtractionDelimiter = extractionDelimiter;
        }

        private ContentDescriptionRule(Parcel in) {
            List<String> p = in.createStringArrayList();
            this.mPrefixes = p != null ? List.copyOf(p) : List.of();
            this.mLanguage = in.readString();
            this.mExtractionDelimiter = in.readString();
        }

        /**
         * Returns an unmodifiable list of accessibility content description prefix strings.
         *
         * @return List of prefix strings.
         */
        @NonNull
        public List<String> getPrefixes() {
            return mPrefixes;
        }

        /**
         * Returns the target language code, formatted as ISO 639-1 two-letter lowercase language
         * codes (or ISO 639-2 three-letter codes), or {@code null}.
         *
         * <p>Examples: {@code "en"} for English, {@code "es"} for Spanish.
         *
         * @return Target ISO language code string (e.g. "en"), or {@code null} if not
         *     language-restricted.
         */
        @Nullable
        public String getLanguage() {
            return mLanguage;
        }

        /**
         * Returns the string delimiter used to extract target text elements from accessibility
         * content descriptions, or {@code null}.
         *
         * <p>When processing view nodes (such as {@link ViewRule.ViewType#VIEW_TYPE_CONTACT_NAME}),
         * the framework uses this delimiter string (e.g. {@code "said"} or {@code ":"}) as a
         * boundary keyword to slice out and isolate the target value (e.g. sender contact name)
         * from surrounding accessibility string boilerplate (such as {@code "Alice said: Hello"}).
         *
         * @return The boundary delimiter string (e.g. "said"), or {@code null} if no delimiter is
         *     configured.
         */
        @Nullable
        public String getExtractionDelimiter() {
            return mExtractionDelimiter;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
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
            dest.writeStringList(mPrefixes);
            dest.writeString(mLanguage);
            dest.writeString(mExtractionDelimiter);
        }

        @Override
        public boolean equals(Object o) {
            return (o instanceof ContentDescriptionRule other)
                    && mPrefixes.equals(other.mPrefixes)
                    && Objects.equals(mLanguage, other.mLanguage)
                    && Objects.equals(mExtractionDelimiter, other.mExtractionDelimiter);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mPrefixes, mLanguage, mExtractionDelimiter);
        }
    }

    /**
     * Rule for matching view nodes based on their spatial bounding rectangle and other properties.
     */
    @Hide
    public static final class RectangleRule implements Parcelable {
        /** Unknown rule, treated as CONTAINS. */
        public static final int RESOURCE_ID_MATCH_RULE_UNKNOWN = 0;

        /** Match any resource ID. */
        public static final int RESOURCE_ID_MATCH_RULE_ANY = 1;

        /** Match contains resource ID. */
        public static final int RESOURCE_ID_MATCH_RULE_CONTAINS = 2;

        /** Match exact resource ID. */
        public static final int RESOURCE_ID_MATCH_RULE_EQUALS = 3;

        /** Creator for {@link RectangleRule}. */
        @NonNull
        public static final Parcelable.Creator<RectangleRule> CREATOR =
                new Parcelable.Creator<>() {
                    @Override
                    public RectangleRule createFromParcel(Parcel in) {
                        return new RectangleRule(in);
                    }

                    @Override
                    public RectangleRule[] newArray(int size) {
                        return new RectangleRule[size];
                    }
                };

        @Nullable private final ResourceIdRule mResourceIdRule;
        @Nullable private final ClassNameRule mClassNameRule;
        private final int mResourceIdMatchRule;
        private final @NonNull List<String> mResourceIds;
        private final @NonNull List<String> mClassNames;
        @Nullable private final RectF mRectangle;
        @Nullable private final ResourceIdRule mParentRule;
        @Nullable private final ResourceIdRule mAncestorResourceIdRule;
        @Nullable private final ClassNameRule mAncestorClassNameRule;

        /**
         * Constructs a new {@link RectangleRule} from resource ID rule and class name rule.
         *
         * @param resourceIdRule The resource ID rule.
         * @param classNameRule The class name rule.
         */
        public RectangleRule(
                @Nullable ResourceIdRule resourceIdRule, @Nullable ClassNameRule classNameRule) {
            this(
                    resourceIdRule,
                    classNameRule,
                    RESOURCE_ID_MATCH_RULE_UNKNOWN,
                    List.of(),
                    List.of(),
                    null,
                    null,
                    null,
                    null);
        }

        /**
         * Constructs a new {@link RectangleRule}.
         *
         * @param resourceIdRule Resource ID rule, or {@code null}.
         * @param classNameRule Class name rule, or {@code null}.
         * @param resourceIdMatchRule Match rule for resource IDs.
         * @param resourceIds List of resource IDs.
         * @param classNames List of class names.
         * @param rectangle Bounding rectangle, or {@code null}.
         * @param parentRule Parent resource ID rule, or {@code null}.
         * @param ancestorResourceIdRule Ancestor resource ID rule, or {@code null}.
         * @param ancestorClassNameRule Ancestor class name rule, or {@code null}.
         */
        public RectangleRule(
                @Nullable ResourceIdRule resourceIdRule,
                @Nullable ClassNameRule classNameRule,
                int resourceIdMatchRule,
                @NonNull List<String> resourceIds,
                @NonNull List<String> classNames,
                @Nullable RectF rectangle,
                @Nullable ResourceIdRule parentRule,
                @Nullable ResourceIdRule ancestorResourceIdRule,
                @Nullable ClassNameRule ancestorClassNameRule) {
            this.mResourceIdRule = resourceIdRule;
            this.mClassNameRule = classNameRule;
            this.mResourceIdMatchRule = resourceIdMatchRule;
            this.mResourceIds = List.copyOf(requireNonNull(resourceIds));
            this.mClassNames = List.copyOf(requireNonNull(classNames));
            this.mRectangle = rectangle != null ? new RectF(rectangle) : null;
            this.mParentRule = parentRule;
            this.mAncestorResourceIdRule = ancestorResourceIdRule;
            this.mAncestorClassNameRule = ancestorClassNameRule;
        }

        private RectangleRule(Parcel in) {
            this.mResourceIdRule = in.readTypedObject(ResourceIdRule.CREATOR);
            this.mClassNameRule = in.readTypedObject(ClassNameRule.CREATOR);
            this.mResourceIdMatchRule = in.readInt();
            List<String> ri = in.createStringArrayList();
            this.mResourceIds = ri != null ? List.copyOf(ri) : List.of();
            List<String> cn = in.createStringArrayList();
            this.mClassNames = cn != null ? List.copyOf(cn) : List.of();
            this.mRectangle = in.readTypedObject(RectF.CREATOR);
            this.mParentRule = in.readTypedObject(ResourceIdRule.CREATOR);
            this.mAncestorResourceIdRule = in.readTypedObject(ResourceIdRule.CREATOR);
            this.mAncestorClassNameRule = in.readTypedObject(ClassNameRule.CREATOR);
        }

        /** Gets the resource ID rule. */
        @Nullable
        public ResourceIdRule getResourceIdRule() {
            return mResourceIdRule;
        }

        /** Gets the class name rule. */
        @Nullable
        public ClassNameRule getClassNameRule() {
            return mClassNameRule;
        }

        /** Gets the resource ID match rule constant. */
        public int getResourceIdMatchRule() {
            return mResourceIdMatchRule;
        }

        /**
         * Gets the list of resource IDs.
         *
         * @return List of resource ID strings.
         */
        @NonNull
        public List<String> getResourceIds() {
            return mResourceIds;
        }

        /**
         * Gets the list of class names.
         *
         * @return List of class name strings.
         */
        @NonNull
        public List<String> getClassNames() {
            return mClassNames;
        }

        /**
         * Returns a defensive copy of the spatial bounding rectangle, or {@code null}.
         *
         * <p>Coordinates represent normalized float values (range {@code [0.0..1.0]}) relative to
         * the root display window viewport.
         *
         * @return Defensive copy of the bounding {@link RectF}, or {@code null} if unconfigured.
         */
        @Nullable
        public RectF getBoundingRect() {
            return mRectangle != null ? new RectF(mRectangle) : null;
        }

        /**
         * Gets the parent resource ID rule.
         *
         * @return The parent rule, or {@code null}.
         */
        @Nullable
        public ResourceIdRule getParentRule() {
            return mParentRule;
        }

        /**
         * Gets the ancestor resource ID rule.
         *
         * @return The ancestor resource ID rule, or {@code null}.
         */
        @Nullable
        public ResourceIdRule getAncestorResourceIdRule() {
            return mAncestorResourceIdRule;
        }

        /**
         * Gets the ancestor class name rule.
         *
         * @return The ancestor class name rule, or {@code null}.
         */
        @Nullable
        public ClassNameRule getAncestorClassNameRule() {
            return mAncestorClassNameRule;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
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
            dest.writeTypedObject(mResourceIdRule, flags);
            dest.writeTypedObject(mClassNameRule, flags);
            dest.writeInt(mResourceIdMatchRule);
            dest.writeStringList(mResourceIds);
            dest.writeStringList(mClassNames);
            dest.writeTypedObject(mRectangle, flags);
            dest.writeTypedObject(mParentRule, flags);
            dest.writeTypedObject(mAncestorResourceIdRule, flags);
            dest.writeTypedObject(mAncestorClassNameRule, flags);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof RectangleRule other)) return false;
            return Objects.equals(mResourceIdRule, other.mResourceIdRule)
                    && Objects.equals(mClassNameRule, other.mClassNameRule)
                    && mResourceIdMatchRule == other.mResourceIdMatchRule
                    && mResourceIds.equals(other.mResourceIds)
                    && mClassNames.equals(other.mClassNames)
                    && Objects.equals(mRectangle, other.mRectangle)
                    && Objects.equals(mParentRule, other.mParentRule)
                    && Objects.equals(mAncestorResourceIdRule, other.mAncestorResourceIdRule)
                    && Objects.equals(mAncestorClassNameRule, other.mAncestorClassNameRule);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    mResourceIdRule,
                    mClassNameRule,
                    mResourceIdMatchRule,
                    mResourceIds,
                    mClassNames,
                    mRectangle,
                    mParentRule,
                    mAncestorResourceIdRule,
                    mAncestorClassNameRule);
        }

        /** Builder for {@link RectangleRule}. */
        @Hide
        public static final class Builder {
            private ResourceIdRule mResourceIdRule;
            private ClassNameRule mClassNameRule;
            private int mResourceIdMatchRule = RESOURCE_ID_MATCH_RULE_UNKNOWN;
            private List<String> mResourceIds = List.of();
            private List<String> mClassNames = List.of();
            private RectF mRectangle;
            private ResourceIdRule mParentRule;
            private ResourceIdRule mAncestorResourceIdRule;
            private ClassNameRule mAncestorClassNameRule;

            /**
             * Sets the resource ID rule.
             *
             * @param rule The resource ID rule.
             * @return This builder instance.
             */
            @NonNull
            public Builder setResourceIdRule(@Nullable ResourceIdRule rule) {
                this.mResourceIdRule = rule;
                return this;
            }

            /**
             * Sets the class name rule.
             *
             * @param rule The class name rule.
             * @return This builder instance.
             */
            @NonNull
            public Builder setClassNameRule(@Nullable ClassNameRule rule) {
                this.mClassNameRule = rule;
                return this;
            }

            /**
             * Sets the resource ID match rule.
             *
             * @param matchRule The match rule constant.
             * @return This builder instance.
             */
            @NonNull
            public Builder setResourceIdMatchRule(int matchRule) {
                this.mResourceIdMatchRule = matchRule;
                return this;
            }

            /**
             * Sets the list of resource IDs.
             *
             * @param resourceIds List of resource IDs.
             * @return This builder instance.
             */
            @NonNull
            public Builder setResourceIds(@NonNull List<String> resourceIds) {
                this.mResourceIds = resourceIds;
                return this;
            }

            /**
             * Sets the list of class names.
             *
             * @param classNames List of class names.
             * @return This builder instance.
             */
            @NonNull
            public Builder setClassNames(@NonNull List<String> classNames) {
                this.mClassNames = classNames;
                return this;
            }

            /**
             * Sets the bounding rectangle.
             *
             * @param rectangle The bounding rectangle.
             * @return This builder instance.
             */
            @NonNull
            public Builder setBoundingRect(@Nullable RectF rectangle) {
                this.mRectangle = rectangle;
                return this;
            }

            /**
             * Sets the parent rule.
             *
             * @param parentRule The parent rule.
             * @return This builder instance.
             */
            @NonNull
            public Builder setParentRule(@Nullable ResourceIdRule parentRule) {
                this.mParentRule = parentRule;
                return this;
            }

            /**
             * Sets the ancestor resource ID rule.
             *
             * @param ancestorResourceIdRule The ancestor resource ID rule.
             * @return This builder instance.
             */
            @NonNull
            public Builder setAncestorResourceIdRule(
                    @Nullable ResourceIdRule ancestorResourceIdRule) {
                this.mAncestorResourceIdRule = ancestorResourceIdRule;
                return this;
            }

            /**
             * Sets the ancestor class name rule.
             *
             * @param ancestorClassNameRule The ancestor class name rule.
             * @return This builder instance.
             */
            @NonNull
            public Builder setAncestorClassNameRule(@Nullable ClassNameRule ancestorClassNameRule) {
                this.mAncestorClassNameRule = ancestorClassNameRule;
                return this;
            }

            /**
             * Builds and returns a new {@link RectangleRule}.
             *
             * @return A new {@link RectangleRule}.
             */
            @NonNull
            public RectangleRule build() {
                return new RectangleRule(
                        mResourceIdRule,
                        mClassNameRule,
                        mResourceIdMatchRule,
                        mResourceIds,
                        mClassNames,
                        mRectangle,
                        mParentRule,
                        mAncestorResourceIdRule,
                        mAncestorClassNameRule);
            }
        }
    }

    /**
     * Rule to override the matching rectangle bounds with a parent node's bounds.
     *
     * <p>Allows inheriting boundaries from a parent or ancestor node in the view hierarchy.
     */
    @Hide
    public static final class ParentNodeRectangleOverrideRule implements Parcelable {
        /** Creator for {@link ParentNodeRectangleOverrideRule}. */
        @NonNull
        public static final Parcelable.Creator<ParentNodeRectangleOverrideRule> CREATOR =
                new Parcelable.Creator<>() {
                    @Override
                    public ParentNodeRectangleOverrideRule createFromParcel(Parcel in) {
                        return new ParentNodeRectangleOverrideRule(in);
                    }

                    @Override
                    public ParentNodeRectangleOverrideRule[] newArray(int size) {
                        return new ParentNodeRectangleOverrideRule[size];
                    }
                };

        private final int mParentAncestorLevel;
        private final int mMaxLookupDepth;
        private final @NonNull List<String> mResourceIds;
        private final boolean mInheritVerticalBoundaries;
        private final boolean mInheritHorizontalBoundaries;

        /**
         * Constructs a new {@link ParentNodeRectangleOverrideRule} with parent ancestor level.
         *
         * @param parentAncestorLevel The ancestor level to override with (e.g. 1 for parent, 2 for
         *     grandparent).
         */
        public ParentNodeRectangleOverrideRule(int parentAncestorLevel) {
            this(parentAncestorLevel, parentAncestorLevel, List.of(), true, true);
        }

        /**
         * Constructs a new {@link ParentNodeRectangleOverrideRule} with full configuration.
         *
         * @param parentAncestorLevel The ancestor level to override with.
         * @param maxLookupDepth The maximum lookup depth.
         * @param resourceIds The list of resource IDs.
         * @param inheritVerticalBoundaries Whether to inherit vertical boundaries.
         * @param inheritHorizontalBoundaries Whether to inherit horizontal boundaries.
         */
        public ParentNodeRectangleOverrideRule(
                int parentAncestorLevel,
                int maxLookupDepth,
                @NonNull List<String> resourceIds,
                boolean inheritVerticalBoundaries,
                boolean inheritHorizontalBoundaries) {
            this.mParentAncestorLevel = parentAncestorLevel;
            this.mMaxLookupDepth = maxLookupDepth;
            this.mResourceIds = List.copyOf(requireNonNull(resourceIds));
            this.mInheritVerticalBoundaries = inheritVerticalBoundaries;
            this.mInheritHorizontalBoundaries = inheritHorizontalBoundaries;
        }

        private ParentNodeRectangleOverrideRule(Parcel in) {
            this.mParentAncestorLevel = in.readInt();
            this.mMaxLookupDepth = in.readInt();
            List<String> ri = in.createStringArrayList();
            this.mResourceIds = ri != null ? List.copyOf(ri) : List.of();
            this.mInheritVerticalBoundaries = in.readBoolean();
            this.mInheritHorizontalBoundaries = in.readBoolean();
        }

        /**
         * Gets the parent ancestor level.
         *
         * @return The parent ancestor level.
         */
        public int getParentAncestorLevel() {
            return mParentAncestorLevel;
        }

        /**
         * Gets the maximum lookup depth level.
         *
         * @return The maximum lookup depth.
         */
        public int getMaxLookupDepth() {
            return mMaxLookupDepth > 0 ? mMaxLookupDepth : mParentAncestorLevel;
        }

        /**
         * Gets the list of resource IDs of the target parents to match.
         *
         * @return List of resource ID strings.
         */
        @NonNull
        public List<String> getResourceIds() {
            return mResourceIds;
        }

        /**
         * Returns whether vertical boundaries should be inherited.
         *
         * @return {@code true} if vertical boundaries should be inherited, {@code false} otherwise.
         */
        public boolean shouldInheritVerticalBoundaries() {
            return mInheritVerticalBoundaries;
        }

        /**
         * Returns whether horizontal boundaries should be inherited.
         *
         * @return {@code true} if horizontal boundaries should be inherited, {@code false}
         *     otherwise.
         */
        public boolean shouldInheritHorizontalBoundaries() {
            return mInheritHorizontalBoundaries;
        }

        /**
         * Describe the kinds of special objects contained in this Parcelable's marshalled
         * representation.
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
            dest.writeInt(mParentAncestorLevel);
            dest.writeInt(mMaxLookupDepth);
            dest.writeStringList(mResourceIds);
            dest.writeBoolean(mInheritVerticalBoundaries);
            dest.writeBoolean(mInheritHorizontalBoundaries);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ParentNodeRectangleOverrideRule other)) return false;
            return mParentAncestorLevel == other.mParentAncestorLevel
                    && mMaxLookupDepth == other.mMaxLookupDepth
                    && mResourceIds.equals(other.mResourceIds)
                    && mInheritVerticalBoundaries == other.mInheritVerticalBoundaries
                    && mInheritHorizontalBoundaries == other.mInheritHorizontalBoundaries;
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    mParentAncestorLevel,
                    mMaxLookupDepth,
                    mResourceIds,
                    mInheritVerticalBoundaries,
                    mInheritHorizontalBoundaries);
        }

        /** Builder for {@link ParentNodeRectangleOverrideRule}. */
        @Hide
        public static final class Builder {
            private int mParentAncestorLevel;
            private int mMaxLookupDepth;
            private List<String> mResourceIds = List.of();
            private boolean mInheritVerticalBoundaries = true;
            private boolean mInheritHorizontalBoundaries = true;

            /**
             * Sets parent ancestor level.
             *
             * @param parentAncestorLevel Ancestor level.
             * @return This builder instance.
             */
            @NonNull
            public Builder setParentAncestorLevel(int parentAncestorLevel) {
                this.mParentAncestorLevel = parentAncestorLevel;
                return this;
            }

            /**
             * Sets max lookup depth.
             *
             * @param maxLookupDepth Lookup depth.
             * @return This builder instance.
             */
            @NonNull
            public Builder setMaxLookupDepth(int maxLookupDepth) {
                this.mMaxLookupDepth = maxLookupDepth;
                return this;
            }

            /**
             * Sets the list of resource IDs of target parents.
             *
             * @param resourceIds List of resource IDs.
             * @return This builder instance.
             */
            @NonNull
            public Builder setResourceIds(@NonNull List<String> resourceIds) {
                this.mResourceIds = resourceIds;
                return this;
            }

            /**
             * Sets whether vertical boundaries should be inherited.
             *
             * @param inherit {@code true} if vertical boundaries should be inherited.
             * @return This builder instance.
             */
            @NonNull
            public Builder setInheritVerticalBoundaries(boolean inherit) {
                this.mInheritVerticalBoundaries = inherit;
                return this;
            }

            /**
             * Sets whether horizontal boundaries should be inherited.
             *
             * @param inherit {@code true} if horizontal boundaries should be inherited.
             * @return This builder instance.
             */
            @NonNull
            public Builder setInheritHorizontalBoundaries(boolean inherit) {
                this.mInheritHorizontalBoundaries = inherit;
                return this;
            }

            /**
             * Builds and returns a new {@link ParentNodeRectangleOverrideRule}.
             *
             * @return A new {@link ParentNodeRectangleOverrideRule}.
             */
            @NonNull
            public ParentNodeRectangleOverrideRule build() {
                return new ParentNodeRectangleOverrideRule(
                        mParentAncestorLevel,
                        mMaxLookupDepth,
                        mResourceIds,
                        mInheritVerticalBoundaries,
                        mInheritHorizontalBoundaries);
            }
        }
    }
}
