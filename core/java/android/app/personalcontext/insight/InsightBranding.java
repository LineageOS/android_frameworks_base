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

package android.app.personalcontext.insight;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.ColorInt;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.graphics.drawable.Icon;
import android.os.BadParcelableException;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;
import android.util.SparseArray;
import android.util.SparseIntArray;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Branding assets for a {@link ContextInsight}.
 *
 * <p>When providing an insight, the understander can attach {@link InsightBranding} to indicate
 * to the user which understander was responsible for generating the insight, and what data sources
 * were used. Branding can be done by providing icons of different types (leading, trailing,
 * background) and positions.
 */

@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class InsightBranding implements Parcelable {
    @Hide
    @IntDef(prefix = { "ICON_TYPE_" }, value = {
            ICON_TYPE_LEADING,
            ICON_TYPE_TRAILING,
            ICON_TYPE_BACKGROUND
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface IconType {}

    /** Icon type representing leading icons. */
    public static final int ICON_TYPE_LEADING = 0;

    /** Icon type representing trailing icons. */
    public static final int ICON_TYPE_TRAILING = 1;

    /** Icon type representing the background. */
    public static final int ICON_TYPE_BACKGROUND = 2;

    @Hide
    @IntDef(prefix = { "COLOR_TYPE_" }, value = {
            COLOR_TYPE_PRIMARY,
            COLOR_TYPE_SECONDARY
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ColorType {}

    /** Color type representing the primary color. */
    public static final int COLOR_TYPE_PRIMARY = 0;

    /** Color type representing the secondary color. */
    public static final int COLOR_TYPE_SECONDARY = 1;

    /**
     * Details about an icon used in {@link InsightBranding}.
     */
    @Hide
    public static final class IconDetails implements Parcelable {
        private final Icon mIcon;
        private final int mPosition;
        @IconType private final int mType;

        public IconDetails(@NonNull Icon icon, int position, @IconType int type) {
            mIcon = requireNonNull(icon);
            mPosition = position;
            mType = type;
        }

        private IconDetails(@NonNull Parcel in) {
            mIcon = requireNonNull(in.readParcelable(null, Icon.class));
            mPosition = in.readInt();
            mType = in.readInt();
        }

        /** Gets the icon. */
        @NonNull
        public Icon getIcon() {
            return mIcon;
        }

        /** Gets the position. */
        public int getPosition() {
            return mPosition;
        }

        /** Gets the icon type. */
        @IconType
        public int getType() {
            return mType;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeParcelable(mIcon, flags);
            dest.writeInt(mPosition);
            dest.writeInt(mType);
        }

        @NonNull
        public static final Creator<IconDetails> CREATOR = new Creator<>() {
            @Override
            public IconDetails createFromParcel(@NonNull Parcel in) {
                return new IconDetails(in);
            }

            @Override
            public IconDetails[] newArray(int size) {
                return new IconDetails[size];
            }
        };

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof IconDetails)) return false;
            IconDetails that = (IconDetails) o;
            return mPosition == that.mPosition
                    && mType == that.mType
                    && Objects.equals(mIcon, that.mIcon);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mIcon, mPosition, mType);
        }
    }

    private final Set<IconDetails> mIconDetails;
    private final SparseIntArray mColors;

    /** Private constructor used by {@link Builder}. */
    private InsightBranding(
            @Nullable Set<IconDetails> iconDetails,
            @Nullable SparseIntArray colors) {
        mIconDetails = iconDetails != null ? Set.copyOf(iconDetails) : Set.of();
        mColors = colors != null ? colors.clone() : new SparseIntArray();
    }

    private InsightBranding(@NonNull Parcel in) {
        mIconDetails = new HashSet<>(requireNonNull(in.createTypedArrayList(IconDetails.CREATOR)));
        int colorsSize = in.readInt();
        if (colorsSize < 0 || colorsSize > 100) {
            throw new BadParcelableException("Invalid colors size: " + colorsSize);
        }
        mColors = new SparseIntArray();
        for (int i = 0; i < colorsSize; i++) {
            mColors.put(in.readInt(), in.readInt());
        }
    }

    /**
     * Gets a mapping of position to icon for the specified icon type, or an empty
     * {@link SparseArray} if no icons of the specified type are set.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public SparseArray<Icon> getIcons(@IconType int type) {
        SparseArray<Icon> icons = new SparseArray<>();
        for (IconDetails details : mIconDetails) {
            if (details.getType() == type) {
                icons.put(details.getPosition(), details.getIcon());
            }
        }
        return icons;
    }

    /**
     * Gets the color for the specified color type, or {@code 0} if not set.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @ColorInt
    public int getColor(@ColorType int type) {
        return mColors.get(type, 0);
    }

    /**
     * Gets the set of icon details.
     */
    @NonNull
    @Hide
    public Set<IconDetails> getIconDetails() {
        return mIconDetails;
    }

    /**
     * Gets the colors mapping.
     */
    @NonNull
    @Hide
    public SparseIntArray getColors() {
        return mColors;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedList(new ArrayList<>(mIconDetails));
        dest.writeInt(mColors.size());
        for (int i = 0; i < mColors.size(); i++) {
            dest.writeInt(mColors.keyAt(i));
            dest.writeInt(mColors.valueAt(i));
        }
    }

    @NonNull
    public static final Creator<InsightBranding> CREATOR = new Creator<>() {
        @Override
        public InsightBranding createFromParcel(@NonNull Parcel in) {
            return new InsightBranding(in);
        }

        @Override
        public InsightBranding[] newArray(int size) {
            return new InsightBranding[size];
        }
    };

    /** Builder for {@link InsightBranding}. */
    public static final class Builder {
        private final Set<IconDetails> mIconDetails = new HashSet<>();
        private final SparseIntArray mColors = new SparseIntArray();

        /**
         * Sets an icon with the specified type at the default position (0).
         *
         * @param type the {@link IconType} of the icon
         * @param icon the icon to set, or {@code null} to clear
         */
        @NonNull
        @SuppressLint("MissingGetterMatchingBuilder")
        public Builder setIcon(@IconType int type, @Nullable Icon icon) {
            return setIcon(type, 0, icon);
        }

        /**
         * Sets an icon with the specified type and position.
         *
         * @param type the {@link IconType} of the icon
         * @param position the position of the icon relative to other icons of the same type. Note
         *                 that if the same position is assigned to multiple icons of the same type,
         *                 then it is the rendering code's policy for how this is interpreted. The
         *                 ordering may also be localized, such as for RTL.
         * @param icon the icon to set, or {@code null} to clear
         */
        @NonNull
        @SuppressLint("MissingGetterMatchingBuilder")
        public Builder setIcon(@IconType int type, int position, @Nullable Icon icon) {
            mIconDetails.removeIf(d -> d.getType() == type && d.getPosition() == position);
            if (icon != null) {
                mIconDetails.add(new IconDetails(icon, position, type));
            }
            return this;
        }

        /**
         * Sets the color of a specific type.
         */
        @NonNull
        public Builder setColor(@ColorType int type, @ColorInt int color) {
            mColors.put(type, color);
            return this;
        }

        /** Builds the {@link InsightBranding}. */
        @NonNull
        public InsightBranding build() {
            return new InsightBranding(mIconDetails, mColors);
        }
    }
}
