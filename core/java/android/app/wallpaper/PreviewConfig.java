/*
 * Copyright (C) 2024 The Android Open Source Project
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
package android.app.wallpaper;

import android.annotation.DrawableRes;
import android.annotation.Hide;
import android.annotation.StringRes;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Represents all configurable options for a given wallpaper in the wallpaper preview flow.
 */
@Hide
public final class PreviewConfig implements Parcelable {
    private static final String TAG = "PreviewConfig";
    @Nullable public final Option effectsButton;
    @Nullable public final Option optionsButton;
    @NonNull public final List<OptionGroup> optionGroups = new ArrayList<>();

    private PreviewConfig(
            @Nullable Option effectsButton,
            @Nullable Option optionsButton,
            @NonNull List<OptionGroup> optionGroups) {
        this.effectsButton = effectsButton;
        this.optionsButton = optionsButton;
        this.optionGroups.addAll(optionGroups);
    }

    private PreviewConfig(@NonNull Parcel in) {
        effectsButton = in.readTypedObject(Option.CREATOR);
        optionsButton = in.readTypedObject(Option.CREATOR);
        in.readTypedList(optionGroups, OptionGroup.CREATOR);
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(effectsButton, flags);
        dest.writeTypedObject(optionsButton, flags);
        dest.writeTypedList(optionGroups);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @NonNull
    public static final Creator<PreviewConfig> CREATOR =
            new Creator<>() {
                @Override
                public PreviewConfig createFromParcel(Parcel source) {
                    return new PreviewConfig(source);
                }

                @Override
                public PreviewConfig[] newArray(int size) {
                    return new PreviewConfig[size];
                }
            };

    /** @return the effects button option, or {@code null} if not provided */
    @Nullable
    public Option getEffectsButton() {
        return effectsButton;
    }

    /** @return the options button option, or {@code null} if not provided */
    @Nullable
    public Option getOptionsButton() {
        return optionsButton;
    }

    /** @return the option groups list */
    @NonNull
    public List<OptionGroup> getOptionGroups() {
        return optionGroups;
    }

    /**
     * Convert the current config to a {@link Builder}.
     *
     * @return the Builder representing this config
     */
    @NonNull
    public Builder toBuilder() {
        return new Builder()
                .setEffectsButton(effectsButton)
                .setOptionsButton(optionsButton)
                .setOptionGroups(optionGroups);
    }

    /**
     * Represents a single option in the wallpaper preview flow. May be a single button or an item
     * within a related group of options.
     */
    public static class Option implements Parcelable {
        @Nullable public final String value;
        public final @DrawableRes int iconId;
        public final @StringRes int labelId;
        @Nullable public final PersistableBundle content;

        public Option(@Nullable String value, @DrawableRes int iconId, @StringRes int labelId,
                @Nullable PersistableBundle content) {
            this.value = value;
            this.iconId = iconId;
            this.labelId = labelId;
            this.content = content;
        }

        Option(@NonNull Parcel in) {
            value = in.readString8();
            iconId = in.readInt();
            labelId = in.readInt();
            content = in.readPersistableBundle(PreviewConfig.class.getClassLoader());
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeString8(value);
            dest.writeInt(iconId);
            dest.writeInt(labelId);
            dest.writePersistableBundle(content);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @NonNull
        public static final Creator<Option> CREATOR =
                new Creator<>() {
                    @Override
                    public Option createFromParcel(Parcel source) {
                        return new Option(source);
                    }

                    @Override
                    public Option[] newArray(int size) {
                        return new Option[size];
                    }
                };
    }

    /**
     * Represents a group of mutually exclusive {@link Option}s in the wallpaper preview flow.
     */
    public static class OptionGroup implements Parcelable {
        public final Option groupOption;
        public final List<Option> options = new ArrayList<>();
        private int selectedIndex = -1;

        public OptionGroup(@NonNull Option groupOption, @NonNull List<Option> options) {
            this.groupOption = groupOption;
            this.options.addAll(options);
        }

        OptionGroup(@NonNull Parcel in) {
            groupOption = in.readTypedObject(Option.CREATOR);
            in.readTypedList(options, Option.CREATOR);
            selectedIndex = in.readInt();
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeTypedObject(groupOption, flags);
            dest.writeTypedList(options);
            dest.writeInt(selectedIndex);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @NonNull
        public static final Creator<OptionGroup> CREATOR =
                new Creator<>() {
                    @Override
                    public OptionGroup createFromParcel(Parcel source) {
                        return new OptionGroup(source);
                    }

                    @Override
                    public OptionGroup[] newArray(int size) {
                        return new OptionGroup[size];
                    }
                };

        public int getSelectedIndex() {
            if (selectedIndex < 0 || selectedIndex >= options.size()) return -1;
            return selectedIndex;
        }

        public void setSelectedIndex(int selectedIndex) {
            this.selectedIndex = selectedIndex;
        }

        @NonNull
        public Option getGroupOption() {
            return groupOption;
        }

        @NonNull
        public List<Option> getOptions() {
            return options;
        }
    }

    /** Builder for the immutable {@link PreviewConfig} class */
    public static final class Builder {
        @Nullable private Option mEffectsButton;
        @Nullable private Option mOptionsButton;
        @NonNull private List<OptionGroup> mOptionGroups = new ArrayList<>();

        /** Creates a new, empty {@link Builder}. */
        public Builder() {}

        /**
         * Set the effects button option.
         */
        @NonNull
        public Builder setEffectsButton(@Nullable Option effectsButton) {
            mEffectsButton = effectsButton;
            return this;
        }

        /**
         * Set the options button option.
         */
        @NonNull
        public Builder setOptionsButton(@Nullable Option optionsButton) {
            mOptionsButton = optionsButton;
            return this;
        }

        /**
         * Set the option groups.
         */
        @NonNull
        public Builder setOptionGroups(@NonNull List<OptionGroup> optionGroups) {
            mOptionGroups = new ArrayList<>(optionGroups);
            return this;
        }

        /**
         * Add an option group.
         */
        @NonNull
        public Builder addOptionGroup(@NonNull OptionGroup optionGroup) {
            mOptionGroups.add(optionGroup);
            return this;
        }

        /** Creates and returns the {@link PreviewConfig} represented by this builder. */
        @NonNull
        public PreviewConfig build() {
            return new PreviewConfig(mEffectsButton, mOptionsButton, mOptionGroups);
        }
    }
}
