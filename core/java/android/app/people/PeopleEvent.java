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

package android.app.people;

import static com.android.internal.util.Preconditions.checkArgument;
import static com.android.internal.util.Preconditions.checkNotNull;

import android.annotation.CurrentTimeMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.ArrayMap;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Representation of a user event on a people inference result {@link Entity}. */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class PeopleEvent implements Parcelable {

    /** Supported types of events. */
    @Hide
    @IntDef(
            value = {
                TYPE_SHOW,
                TYPE_CLICK,
                TYPE_DISMISS,
                TYPE_DESELECT,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Type {}

    /** Represents an event where a people entity was shown to the user. */
    public static final int TYPE_SHOW = 1;

    /** Represents an event where a people entity was clicked by the user. */
    public static final int TYPE_CLICK = 2;

    /** Represents an event where a people entity was dismissed by the user. */
    public static final int TYPE_DISMISS = 3;

    /** Represents an event where a previously-selected people entity was deselected by the user. */
    public static final int TYPE_DESELECT = 4;

    /**
     * Supported types of position where a people inference {@link Entity} is shown in an ordered UI
     * layout, e.g. row, list, grid, etc.
     */
    @Hide
    @IntDef(
            value = {
                POSITION_ROW,
                POSITION_COLUMN,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Position {}

    /** Represents the 0-based row position of a people inference {@link Entity} on the UI. */
    public static final int POSITION_ROW = 1;

    /** Represents the 0-based column position of a people inference {@link Entity} on the UI. */
    public static final int POSITION_COLUMN = 2;

    /**
     * Representation of a people entity, with event metadata attached, on which the event occurred.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
    public static final class Subject implements Parcelable {
        @NonNull private final EntityId mId;
        @NonNull private final Map<Integer, Integer> mPosition;

        private Subject(@NonNull Builder builder) {
            mId = builder.mId;
            mPosition = Collections.unmodifiableMap(builder.mPosition);
        }

        private Subject(int depth, @NonNull Parcel in) {
            mId = checkNotNull(in.readTypedObject(EntityId.CREATOR));
            int posSize = ParcelUtils.checkCollectionSize(in.readInt());
            if (posSize > 0) {
                Map<Integer, Integer> pos = new ArrayMap<>(posSize);
                for (int i = 0; i < posSize; i++) {
                    int posKey = in.readInt();
                    int posValue = in.readInt();
                    pos.put(posKey, posValue);
                }
                mPosition = Collections.unmodifiableMap(pos);
            } else {
                mPosition = Collections.emptyMap();
            }
        }

        /** Returns the {@link EntityId} of this subject. */
        @NonNull
        public EntityId getId() {
            return mId;
        }

        /**
         * Returns the position of this subject when shown in an ordered UI layout. A position is
         * represented as a map of {@link Position} type to position value. This is to support
         * multi-dimensional positioning, e.g. a grid.
         */
        @NonNull
        public Map<Integer, Integer> getPosition() {
            return mPosition;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (o != null && o instanceof Subject other) {
                return Objects.equals(mId, other.mId) && Objects.equals(mPosition, other.mPosition);
            }
            return false;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mId, mPosition);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeTypedObject(mId, flags);
            dest.writeInt(mPosition.size());
            for (Map.Entry<Integer, Integer> entry : mPosition.entrySet()) {
                dest.writeInt(entry.getKey());
                dest.writeInt(entry.getValue());
            }
        }

        @NonNull
        public static final Parcelable.Creator<Subject> CREATOR =
                new Parcelable.Creator<Subject>() {
                    @Override
                    public Subject createFromParcel(@NonNull Parcel in) {
                        return new Subject(/* depth= */ 0, in);
                    }

                    @Override
                    public Subject[] newArray(int size) {
                        return new Subject[size];
                    }
                };

        /** Builder for {@link Subject}. */
        @SystemApi
        @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
        public static final class Builder {
            @NonNull private final EntityId mId;
            @NonNull private Map<Integer, Integer> mPosition = Collections.emptyMap();

            /**
             * Creates a new {@link Builder} for constructing a {@link Subject}.
             *
             * @param id The {@link EntityId} of this subject.
             */
            public Builder(@NonNull EntityId id) {
                mId = checkNotNull(id, "id cannot be null");
            }

            /**
             * Sets the position of this subject on a UI. See {@link Subject#getPosition()} for more
             * details.
             *
             * @param position The position as a map of {@link Position} type to position value.
             * @return The {@link Builder} for chaining.
             */
            @NonNull
            public Builder setPosition(@NonNull Map<Integer, Integer> position) {
                mPosition = checkNotNull(position, "position cannot be null");
                return this;
            }

            /**
             * Builds the {@link Subject}.
             *
             * @return The {@link Subject} built from this {@link Builder}.
             */
            @NonNull
            public Subject build() {
                return new Subject(this);
            }
        }
    }

    @Type private final int mType;
    @CurrentTimeMillisLong private final long mEventTimeMillis;
    @NonNull private final List<Subject> mSubjects;

    private PeopleEvent(@NonNull Builder builder) {
        mType = builder.mType;
        checkArgument(builder.mEventTimeMillis > 0, "eventTimeMillis must be positive");
        mEventTimeMillis = builder.mEventTimeMillis;
        mSubjects = Collections.unmodifiableList(builder.mSubjects);
    }

    private PeopleEvent(@NonNull Parcel in) {
        mType = in.readInt();
        mEventTimeMillis = in.readLong();
        checkArgument(mEventTimeMillis > 0, "eventTimeMillis must be positive");
        mSubjects = ParcelUtils.readTypedList(in, /* depth= */ 0, Subject::new);
    }

    /** Returns the type of this event. */
    @Type
    public int getType() {
        return mType;
    }

    /** Returns the time in milliseconds when the event occurred. */
    @CurrentTimeMillisLong
    public long getEventTimeMillis() {
        return mEventTimeMillis;
    }

    /** Returns the subjects of this event. */
    @NonNull
    public List<Subject> getSubjects() {
        return mSubjects;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof PeopleEvent other) {
            return mType == other.mType
                    && mEventTimeMillis == other.mEventTimeMillis
                    && Objects.equals(mSubjects, other.mSubjects);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mType, mEventTimeMillis, mSubjects);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mType);
        dest.writeLong(mEventTimeMillis);
        dest.writeTypedList(mSubjects, flags);
    }

    @NonNull
    public static final Parcelable.Creator<PeopleEvent> CREATOR =
            new Parcelable.Creator<PeopleEvent>() {
                @Override
                public PeopleEvent createFromParcel(@NonNull Parcel in) {
                    return new PeopleEvent(in);
                }

                @Override
                public PeopleEvent[] newArray(int size) {
                    return new PeopleEvent[size];
                }
            };

    /** Builder for {@link PeopleEvent}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
    public static final class Builder {
        @Type private final int mType;
        @CurrentTimeMillisLong private long mEventTimeMillis = 0;
        @NonNull private List<Subject> mSubjects = Collections.emptyList();

        /**
         * Creates a new {@link Builder} for constructing an {@link PeopleEvent}.
         *
         * @param type The type of the event.
         */
        public Builder(@Type int type) {
            mType = type;
        }

        /**
         * Sets the time in milliseconds when the event occurred.
         *
         * @param eventTimeMillis The time in milliseconds when the event occurred.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder setEventTimeMillis(@CurrentTimeMillisLong long eventTimeMillis) {
            mEventTimeMillis = eventTimeMillis;
            return this;
        }

        /**
         * Sets the subjects of this event.
         *
         * @param subjects The subjects of this event.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder setSubjects(@NonNull List<Subject> subjects) {
            mSubjects = checkNotNull(subjects, "subjects cannot be null");
            return this;
        }

        /** Builds the {@link PeopleEvent}. */
        @NonNull
        public PeopleEvent build() {
            return new PeopleEvent(this);
        }
    }
}
