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
import android.os.Parcel;
import android.os.Parcelable;
import android.view.contentcapture.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.List;
import java.util.Objects;

/**
 * Composite rule defining screen-level activity component scoping and screen role classification.
 *
 * <p>Encloses a set of {@link ActivityMappingStrategy} instances mapping Android activity
 * components (such as chat lists vs. individual conversation thread views) to view node rules.
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public final class ScreenRule implements Parcelable {

    /** Unknown activity type. */
    public static final int ACTIVITY_TYPE_UNKNOWN = 0;
    /** Activity represents an active conversation view. */
    public static final int ACTIVITY_TYPE_CONVERSATION_VIEW = 1;
    /** Activity represents a conversation list / thread view. */
    public static final int ACTIVITY_TYPE_CONVERSATION_LIST = 2;

    @IntDef(prefix = {"ACTIVITY_TYPE_"}, value = {
            ACTIVITY_TYPE_UNKNOWN,
            ACTIVITY_TYPE_CONVERSATION_VIEW,
            ACTIVITY_TYPE_CONVERSATION_LIST
    })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface ActivityType {}

    /**
     * Strategy mapping Android activity component names to view node rules and roles.
     *
     * <p>This strategy allows defining which view rules apply to which activities, and what type of
     * activity it is (e.g., conversation view or conversation list).
     */
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
    public static final class ActivityMappingStrategy implements Parcelable {

        /**
         * Creator for {@link ActivityMappingStrategy}.
         */
        @NonNull
        public static final Parcelable.Creator<ActivityMappingStrategy> CREATOR =
                new Parcelable.Creator<ActivityMappingStrategy>() {
                    @Override
                    public ActivityMappingStrategy createFromParcel(Parcel in) {
                        return new ActivityMappingStrategy(in);
                    }

                    @Override
                    public ActivityMappingStrategy[] newArray(int size) {
                        return new ActivityMappingStrategy[size];
                    }
                };

        private final @NonNull List<String> mActivityClassNames;
        private final @NonNull List<ViewRule> mViewRules;
        private final @ActivityType int mActivityType;

        /**
         * Constructs an ActivityMappingStrategy matching activities and view rules to a screen.
         *
         * @param activityClassNames Activity component class names.
         * @param viewRules Activity-specific view matching rules.
         * @param activityType Screen activity classification role type.
         */
        public ActivityMappingStrategy(
                @NonNull List<String> activityClassNames,
                @NonNull List<ViewRule> viewRules,
                @ActivityType int activityType) {
            this.mActivityClassNames = List.copyOf(
                    requireNonNull(activityClassNames, "activityClassNames cannot be null"));
            this.mViewRules =
                    List.copyOf(requireNonNull(viewRules, "viewRules cannot be null"));
            this.mActivityType = activityType;
        }

        /**
         * Constructs an ActivityMappingStrategy without custom view rules.
         *
         * @param activityClassNames Activity component class names.
         * @param activityType Screen activity classification role type.
         */
        public ActivityMappingStrategy(
                @NonNull List<String> activityClassNames,
                @ActivityType int activityType) {
            this(activityClassNames, List.of(), activityType);
        }

        /**
         * Constructs an ActivityMappingStrategy with unknown activity type.
         *
         * @param activityClassNames Activity component class names.
         * @param viewRules Activity-specific view matching rules.
         */
        public ActivityMappingStrategy(
                @NonNull List<String> activityClassNames,
                @NonNull List<ViewRule> viewRules) {
            this(activityClassNames, viewRules, ACTIVITY_TYPE_UNKNOWN);
        }

        private ActivityMappingStrategy(Parcel in) {
            List<String> activityClassNames = in.createStringArrayList();
            this.mActivityClassNames =
                    activityClassNames != null ? List.copyOf(activityClassNames) : List.of();
            List<ViewRule> viewRules = in.createTypedArrayList(ViewRule.CREATOR);
            this.mViewRules = viewRules != null ? List.copyOf(viewRules) : List.of();
            this.mActivityType = in.readInt();
        }

        /**
         * Returns the list of activity component class names.
         *
         * @return List of activity class name strings.
         */
        @NonNull
        public List<String> getActivityClassNames() {
            return mActivityClassNames;
        }

        /**
         * Returns the list of activity-specific view rules.
         *
         * @return List of {@link ViewRule}s.
         */
        @NonNull
        public List<ViewRule> getViewRules() {
            return mViewRules;
        }

        /**
         * Returns the screen activity classification role type applied to matching activities.
         *
         * <p>When an activity class name matches {@link #getActivityClassNames()}, the framework
         * assigns this activity role (e.g. {@link #ACTIVITY_TYPE_CONVERSATION_VIEW} for chat
         * threads or {@link #ACTIVITY_TYPE_CONVERSATION_LIST} for conversation lists) to determine
         * which processing pipeline is enabled for the screen.
         *
         * @return The screen activity classification role type.
         */
        @ActivityType
        public int getAppliedActivityType() {
            return mActivityType;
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
            dest.writeStringList(mActivityClassNames);
            dest.writeTypedList(mViewRules);
            dest.writeInt(mActivityType);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ActivityMappingStrategy other)) return false;
            return mActivityType == other.mActivityType
                    && mActivityClassNames.equals(other.mActivityClassNames)
                    && mViewRules.equals(other.mViewRules);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mActivityClassNames, mViewRules, mActivityType);
        }
    }

    /**
     * Creator for {@link ScreenRule}.
     */
    @NonNull
    public static final Parcelable.Creator<ScreenRule> CREATOR =
            new Parcelable.Creator<ScreenRule>() {
                @Override
                public ScreenRule createFromParcel(Parcel in) {
                    return new ScreenRule(in);
                }

                @Override
                public ScreenRule[] newArray(int size) {
                    return new ScreenRule[size];
                }
            };

    @NonNull private final List<ActivityMappingStrategy> mActivityMappingStrategies;

    /**
     * Constructs a ScreenRule containing the provided list of ActivityMappingStrategies.
     *
     * @param activityMappingStrategies List of activity mapping strategies.
     */
    public ScreenRule(@NonNull List<ActivityMappingStrategy> activityMappingStrategies) {
        this.mActivityMappingStrategies = List.copyOf(requireNonNull(
                activityMappingStrategies, "activityMappingStrategies cannot be null"));
    }

    /**
     * Convenience constructor creating a ScreenRule with a single default ActivityMappingStrategy.
     *
     * @param activityClassNames Activity component class names.
     * @param activityType Screen activity classification role type.
     */
    public ScreenRule(@NonNull List<String> activityClassNames, @ActivityType int activityType) {
        this(List.of(new ActivityMappingStrategy(activityClassNames, activityType)));
    }

    private ScreenRule(Parcel in) {
        List<ActivityMappingStrategy> strategies =
                in.createTypedArrayList(ActivityMappingStrategy.CREATOR);
        this.mActivityMappingStrategies = strategies != null ? List.copyOf(strategies) : List.of();
    }

    /**
     * Returns the list of ActivityMappingStrategies enclosed in this screen rule.
     *
     * @return Immutable list of ActivityMappingStrategies.
     */
    @NonNull
    public List<ActivityMappingStrategy> getActivityMappingStrategies() {
        return mActivityMappingStrategies;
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
        dest.writeTypedList(mActivityMappingStrategies);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ScreenRule other)) return false;
        return mActivityMappingStrategies.equals(other.mActivityMappingStrategies);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mActivityMappingStrategies);
    }

    /**
     * Builder for {@link ScreenRule}.
     */
    @Hide
    public static final class Builder {
        private @NonNull List<ActivityMappingStrategy> mActivityMappingStrategies = List.of();

        /**
         * Sets the list of activity mapping strategies.
         *
         * @param strategies The strategies.
         * @return This builder instance.
         */
        @NonNull
        public Builder setActivityMappingStrategies(
                @NonNull List<ActivityMappingStrategy> strategies) {
            this.mActivityMappingStrategies =
                    List.copyOf(requireNonNull(strategies, "strategies cannot be null"));
            return this;
        }

        /**
         * Builds the immutable {@link ScreenRule} instance.
         *
         * @return The built ScreenRule.
         */
        @NonNull
        public ScreenRule build() {
            return new ScreenRule(mActivityMappingStrategies);
        }
    }
}
