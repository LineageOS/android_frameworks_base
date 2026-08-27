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
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.PersistableBundle;

import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

/** Represents all configurable options for a given wallpaper in the wallpaper preview flow. */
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

    /**
     * @return the effects button option, or {@code null} if not provided
     */
    @Nullable
    public Option getEffectsButton() {
        return effectsButton;
    }

    /**
     * @return the options button option, or {@code null} if not provided
     */
    @Nullable
    public Option getOptionsButton() {
        return optionsButton;
    }

    /**
     * @return the option groups list
     */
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

    @Hide
    public void saveToXml(@NonNull TypedXmlSerializer out)
            throws IOException, XmlPullParserException {
        if (effectsButton != null) {
            effectsButton.saveToXml(out, "effectsButton");
        }
        if (optionsButton != null) {
            optionsButton.saveToXml(out, "optionsButton");
        }
        for (OptionGroup optionGroup : optionGroups) {
            optionGroup.saveToXml(out);
        }
    }

    @Hide
    public static PreviewConfig restoreFromXml(@NonNull TypedXmlPullParser in)
            throws IOException, XmlPullParserException {
        final int outerDepth = in.getDepth();
        Builder builder = new Builder();
        int type;
        while ((type = in.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || in.getDepth() > outerDepth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String name = in.getName();
            if ("effectsButton".equals(name)) {
                Option effectsButton = Option.restoreFromXml(in);
                if (effectsButton != null) {
                    builder.setEffectsButton(effectsButton);
                }
            } else if ("optionsButton".equals(name)) {
                Option optionsButton = Option.restoreFromXml(in);
                if (optionsButton != null) {
                    builder.setOptionsButton(optionsButton);
                }
            } else if ("optionGroup".equals(name)) {
                OptionGroup optionGroup = OptionGroup.restoreFromXml(in);
                if (optionGroup != null) {
                    builder.addOptionGroup(optionGroup);
                }
            }
        }
        PreviewConfig result = builder.build();
        if (result.effectsButton != null
                || result.optionsButton != null
                || !result.optionGroups.isEmpty()) {
            return result;
        } else {
            return null;
        }
    }

    /**
     * Represents a single option in the wallpaper preview flow. May be a single button or an item
     * within a related group of options.
     */
    public static class Option implements Parcelable {
        @NonNull private final ComponentName componentName;
        @NonNull private final String iconResName;
        @NonNull private final String labelResName;
        @Nullable public final PersistableBundle content;

        public Option(
                @NonNull ComponentName componentName,
                @NonNull String iconResName,
                @NonNull String labelResName,
                @Nullable PersistableBundle content) {
            this.componentName = componentName;
            this.iconResName = iconResName;
            this.labelResName = labelResName;
            this.content = content;
        }

        @Nullable
        public Drawable getIcon(@NonNull Context context) {
            try {
                Resources resources =
                        context.getPackageManager()
                                .getResourcesForApplication(componentName.getPackageName());
                int id =
                        resources.getIdentifier(
                                iconResName, "drawable", componentName.getPackageName());
                if (id != 0) {
                    return resources.getDrawable(id);
                } else {
                    Log.e(
                            TAG,
                            "Cannot find drawable with name: "
                                    + iconResName
                                    + " in package: "
                                    + componentName.getPackageName());
                }
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(
                        TAG,
                        "Cannot find resources for package: " + componentName.getPackageName(),
                        e);
            }
            return null;
        }

        @Nullable
        public CharSequence getLabel(@NonNull Context context) {
            try {
                Resources resources =
                        context.getPackageManager()
                                .getResourcesForApplication(componentName.getPackageName());
                int id =
                        resources.getIdentifier(
                                labelResName, "string", componentName.getPackageName());
                if (id != 0) {
                    return resources.getString(id);
                } else {
                    Log.e(
                            TAG,
                            "Cannot find string with name: "
                                    + labelResName
                                    + " in package: "
                                    + componentName.getPackageName());
                }
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(
                        TAG,
                        "Cannot find resources for package: " + componentName.getPackageName(),
                        e);
            }
            return null;
        }

        Option(@NonNull Parcel in) {
            componentName = ComponentName.readFromParcel(in);
            iconResName = in.readString8();
            labelResName = in.readString8();
            content = in.readPersistableBundle(PreviewConfig.class.getClassLoader());
            if (componentName == null || iconResName == null || labelResName == null) {
                throw new IllegalArgumentException(
                        "Failed to create Option from Parcel: missing required fields");
            }
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            ComponentName.writeToParcel(componentName, dest);
            dest.writeString8(iconResName);
            dest.writeString8(labelResName);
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

        /** @hide */
        @Hide
        public void saveToXml(@NonNull TypedXmlSerializer out, @NonNull String tag)
                throws IOException, XmlPullParserException {
            out.startTag(null, tag);
            out.attribute(null, "componentName", componentName.flattenToShortString());
            out.attribute(null, "iconResName", iconResName);
            out.attribute(null, "labelResName", labelResName);
            if (content != null && !content.isEmpty()) {
                try {
                    out.startTag(null, "content");
                    content.saveToXml(out);
                } finally {
                    out.endTag(null, "content");
                }
            }
            out.endTag(null, tag);
        }

        /** @hide */
        @Hide
        @Nullable
        public static Option restoreFromXml(@NonNull TypedXmlPullParser in)
                throws IOException, XmlPullParserException {
            String componentNameString = in.getAttributeValue(null, "componentName");
            if (componentNameString == null) return null;
            ComponentName componentName = ComponentName.unflattenFromString(componentNameString);
            String iconResName = in.getAttributeValue(null, "iconResName");
            String labelResName = in.getAttributeValue(null, "labelResName");
            PersistableBundle content = null;
            final int outerDepth = in.getDepth();
            int type;
            while ((type = in.next()) != XmlPullParser.END_DOCUMENT
                    && (type != XmlPullParser.END_TAG || in.getDepth() > outerDepth)) {
                if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                    continue;
                }
                String name = in.getName();
                if ("content".equals(name)) {
                    content = PersistableBundle.restoreFromXml(in);
                }
            }
            return new Option(componentName, iconResName, labelResName, content);
        }

        public static final class Builder {
            @NonNull private ComponentName componentName;
            @NonNull private Context context;
            @NonNull private String iconResName;
            @NonNull private String labelResName;
            @Nullable private PersistableBundle content;

            public Builder(@NonNull ComponentName componentName, @NonNull Context context) {
                this.componentName = componentName;
                this.context = context;
            }

            public Builder setIconId(@DrawableRes int iconId) {
                this.iconResName = context.getResources().getResourceEntryName(iconId);
                return this;
            }

            public Builder setLabelId(@StringRes int labelId) {
                this.labelResName = context.getResources().getResourceEntryName(labelId);
                return this;
            }

            public Builder setContent(@Nullable PersistableBundle content) {
                this.content = content;
                return this;
            }

            @NonNull
            public Option build() {
                return new Option(componentName, iconResName, labelResName, content);
            }
        }
    }

    /** Represents a group of mutually exclusive {@link Option}s in the wallpaper preview flow. */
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

        /** @hide */
        @Hide
        public void saveToXml(@NonNull TypedXmlSerializer out)
                throws IOException, XmlPullParserException {
            out.startTag(null, "optionGroup");
            out.attributeInt(null, "selectedIndex", selectedIndex);
            groupOption.saveToXml(out, "groupOption");
            for (Option option : options) {
                option.saveToXml(out, "option");
            }
            out.endTag(null, "optionGroup");
        }

        /** @hide */
        @Hide
        @Nullable
        public static OptionGroup restoreFromXml(@NonNull TypedXmlPullParser in)
                throws IOException, XmlPullParserException {
            int selectedIndex = in.getAttributeInt(null, "selectedIndex", -1);
            Option groupOption = null;
            List<Option> options = new ArrayList<>();
            final int outerDepth = in.getDepth();
            int type;
            while ((type = in.next()) != XmlPullParser.END_DOCUMENT
                    && (type != XmlPullParser.END_TAG || in.getDepth() > outerDepth)) {
                if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                    continue;
                }
                String name = in.getName();
                if ("groupOption".equals(name)) {
                    groupOption = Option.restoreFromXml(in);
                } else if ("option".equals(name)) {
                    Option option = Option.restoreFromXml(in);
                    if (option != null) {
                        options.add(option);
                    }
                }
            }
            if (groupOption == null) return null;
            OptionGroup optionGroup = new OptionGroup(groupOption, options);
            optionGroup.setSelectedIndex(selectedIndex);
            return optionGroup;
        }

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

        /** Set the effects button option. */
        @NonNull
        public Builder setEffectsButton(@Nullable Option effectsButton) {
            mEffectsButton = effectsButton;
            return this;
        }

        /** Set the options button option. */
        @NonNull
        public Builder setOptionsButton(@Nullable Option optionsButton) {
            mOptionsButton = optionsButton;
            return this;
        }

        /** Set the option groups. */
        @NonNull
        public Builder setOptionGroups(@NonNull List<OptionGroup> optionGroups) {
            mOptionGroups = new ArrayList<>(optionGroups);
            return this;
        }

        /** Add an option group. */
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
