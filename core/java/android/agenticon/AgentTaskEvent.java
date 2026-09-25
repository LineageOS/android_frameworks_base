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

package android.agenticon;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RemovedFromApi;
import android.app.Flags;
import android.app.PendingIntent;
import android.app.StatusBarManager;
import android.compat.annotation.UnsupportedAppUsage;
import android.graphics.drawable.Icon;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Information about a one-time agent-related event to communicate to the user.
 *
 * <p>These will be shown to the user in the status bar for a short period of time, possibly hiding
 * the current {@link AgentTaskState}.
 *
 * <p>The event must contain text, icons, or both. The order of display from start to end is:
 * <ol>
 *     <li>Leading icons
 *     <li>Text
 *     <li>Trailing icons
 * </ol>
 * where not empty/{@code null}. Some of these may be ellipsized or omitted if there's not enough
 * space.
 *
 * <p>These events may not be shown in some cases, for example when many are sent in a short period
 * of time, or if the user's status bar is hidden, or if other critical information must be
 * displayed in the status bar instead.
 */
@FlaggedApi(Flags.FLAG_STATUS_BAR_AGENT_ICON)
public final class AgentTaskEvent implements Parcelable, IconUriPermissionCheckable {

    /**
     * Takes the first n elements of a list.
     *
     * <p>It will return the same list if the size is not greater than n.
     *
     * @throws IllegalArgumentException if n < 0.
     */
    @NonNull
    private static <T> ArrayList<T> constrainToSize(@NonNull ArrayList<T> list, int n) {
        if (n < 0) {
            throw new IllegalArgumentException("Cannot take " + n + " elements from list");
        }
        if (list.size() > n) {
            return new ArrayList<T>(list.subList(0, n));
        } else {
            return list;
        }
    }

    /**
     * Validates a list of icons and throws an exception if there are {@code null} elements.
     */
    private static void validateIconList(List<Icon> listToValidate) {
        for (int i = 0; i < listToValidate.size(); i++) {
            Icon icon = listToValidate.get(i);
            Objects.requireNonNull(icon);
        }
    }

    /**
     * Maximum allowed number of leading icons to appear before the text (if any).
     *
     * @return the maximum number of allowed leading icons
     */
    @IntRange(from = 1)
    @UnsupportedAppUsage
    public static int getMaxAllowedLeadingIcons() {
        return 1;
    }

    /**
     * Maximum allowed number of trailing icons to appear after the text (if any).
     *
     * @return the maximum number of allowed trailing icons
     */
    @IntRange(from = 1)
    @UnsupportedAppUsage
    public static int getMaxAllowedTrailingIcons() {
        return 3;
    }

    @Nullable
    private final CharSequence mText;
    @Nullable
    private final Icon mBackground;
    @NonNull
    private final ArrayList<Icon> mLeadingIcons;
    @NonNull
    private final ArrayList<Icon> mTrailingIcons;
    @Nullable
    private final PendingIntent mClickAction;
    @Nullable
    private final CharSequence mContentDescription;
    @Nullable
    private final ExtraContent mExtraContent;

    /**
     * Validates all the parameters and scales down icons.
     *
     * @throws IllegalStateException if the text and the icons lists are empty
     * @throws IllegalStateException if the click action is non {@code null} and does not target
     * an activity.
     * @throws NullPointerException if the lists contain {@code null} elements after truncation
     */
    private AgentTaskEvent(
            @Nullable CharSequence text,
            @Nullable Icon background,
            @NonNull ArrayList<Icon> leadingIcons,
            @NonNull ArrayList<Icon> trailingIcons,
            @Nullable PendingIntent clickAction,
            @Nullable CharSequence contentDescription,
            @Nullable ExtraContent extraContent
    ) {
        mText = text;
        mBackground = background;
        mLeadingIcons = constrainToSize(
                Objects.requireNonNull(leadingIcons),
                getMaxAllowedLeadingIcons()
        );
        mTrailingIcons = constrainToSize(
                Objects.requireNonNull(trailingIcons),
                getMaxAllowedTrailingIcons()
        );

        mClickAction = clickAction;
        mContentDescription = contentDescription;
        mExtraContent = extraContent;

        validateIconList(mLeadingIcons);
        validateIconList(mTrailingIcons);

        if (TextUtils.isEmpty(mText) && mLeadingIcons.isEmpty() && mTrailingIcons.isEmpty()) {
            throw new IllegalStateException(
                    "Event cannot have both empty text and no icons"
            );
        }

        if (mClickAction != null && !mClickAction.isActivity()) {
            throw new IllegalStateException("PendingIntent must target an Activity");
        }

        scaleDownIconsIfNecessary();
    }

    private AgentTaskEvent(Parcel in) {
        this(
                /* text= */ TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in),
                /* background= */ in.readTypedObject(Icon.CREATOR),
                /* leadingIcons= */ in.createTypedArrayList(Icon.CREATOR),
                /* trailingIcons= */ in.createTypedArrayList(Icon.CREATOR),
                /* clickAction= */ in.readTypedObject(PendingIntent.CREATOR),
                /* contentDescription= */ TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in),
                /* extension= */in.readTypedObject(ExtraContent.CREATOR)
        );
    }

    private void scaleDownIconsIfNecessary() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        if (mBackground != null) {
            mBackground.scaleDownIfNecessary(maxSize, maxSize);
        }
        for (int i = 0; i < mLeadingIcons.size(); i++) {
            mLeadingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
        }
        for (int i = 0; i < mTrailingIcons.size(); i++) {
            mTrailingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
        }
    }

    /**
     * Optional text to show to the user.
     *
     * <p> This can only be {@code null} or empty if one of {@link #getLeadingIcons} or
     * {@link #getTrailingIcons} is not empty.
     * <p> The text may be truncated if there's not enough space to show it.
     *
     * @return the text to show as part of the event.
     */
    @Nullable
    @UnsupportedAppUsage
    public CharSequence getText() {
        return mText;
    }

    /**
     * Background icon to use behind the text.
     *
     * <p>This icon will be masked to an appropriate shape and size, without changing the
     * underlying proportions of the icon. The mask will clip the scaled icon with center-start
     * alignment. It is recommended for the icon to be "wide", to ensure that top and bottom are not
     * cropped.
     *
     * <p>If {@code null}, the text background will be chosen by the implementation.
     *
     * @return the background to use for the text. If {@code null}, the implementation will decide.
     * @deprecated use {@link #getBackground()}
     */
    @Nullable
    @Deprecated(forRemoval = true)
    @RemovedFromApi
    public Icon getTextBackground() {
        return mBackground;
    }

    /**
     * Background icon to use for the event.
     *
     * <p>This icon will be masked to an appropriate shape and size, without changing the
     * underlying proportions of the icon. The mask will be centered on the scaled icon.
     * It is recommended for the icon to be "wide", to ensure that top and bottom are not
     * cropped.
     *
     * <p>If {@code null}, the background will be chosen by the implementation.
     *
     * @return the background to use for the event. If {@code null}, the implementation will decide.
     */
    @Nullable
    @UnsupportedAppUsage
    public Icon getBackground() {
        return mBackground;
    }

    /**
     * Optional icon to show alongside the text.
     *
     * <p>This icon will be shown over the {@link #getTextBackground()}.
     *
     * @return the icon to show alongside the text. If {@code null}, no icon will be shown.
     * @deprecated use {@link #getLeadingIcons}. Will return the first element of leading icons,
     * if any.
     */
    @Deprecated(forRemoval = true)
    @RemovedFromApi
    @Nullable
    public Icon getIcon() {
        if (mLeadingIcons.isEmpty()) {
            return null;
        } else {
            return mLeadingIcons.getFirst();
        }
    }

    /**
     * List of trailing icons to show at the end of the event content, after the text (if available)
     * or the leading icons.
     *
     * <p>This list could be empty. If so, {@link #getText()} or {@link #getLeadingIcons()} must not
     * be empty.
     * <p>Some of the icons may not be displayed, if there's not enough space.
     *
     * @return the list of trailing icons
     * @see #getMaxAllowedTrailingIcons()
     */
    @NonNull
    @UnsupportedAppUsage
    public List<Icon> getTrailingIcons() {
        return new ArrayList<>(mTrailingIcons);
    }

    /**
     * List of leading icons to show at the start of the event content, before any text (if
     * available) or the trailing icons.
     *
     * <p>This list could be empty. If so, {@link #getText()} or {@link #getTrailingIcons()} must
     * not be empty.
     * <p>Some of the icons may not be displayed, if there's not enough space.
     *
     * @return the list of leading icons
     * @see #getMaxAllowedLeadingIcons()
     */
    @NonNull
    @UnsupportedAppUsage
    public List<Icon> getLeadingIcons() {
        return new ArrayList<>(mLeadingIcons);
    }

    /**
     * {@link PendingIntent} to send when the event text in the status bar is clicked.
     *
     * <p>The {@link PendingIntent} should target an {@link android.app.Activity}.
     * <p>If the {@link PendingIntent} was created with {@link PendingIntent#FLAG_MUTABLE}, as well
     * as {@link android.content.Intent#FILL_IN_SOURCE_BOUNDS}, then the source bounds will be
     * filled in with the coordinates on screen of the UI element that triggered this intent
     *
     * <p>Based on the value of {@link StatusBarManager#isAgentTaskLaunchSupported()}, this value
     * will be used differently by the implementation:
     * <ul>
     *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code true}, the value
     *         will be used as is if {@code non-null}. If the value is {@code null}, the default
     *         set using {@link StatusBarManager#ACTION_AGENT_TASK_MAIN} will be used as the click
     *         action for this event.
     *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code false}, this value
     *         will be ignored by the implementation, regardless of whether it's {@code null} or
     *         not.
     * </ul>
     *
     * @return the action to execute when the element is clicked.
     * @see android.content.Intent#getSourceBounds
     */
    @Nullable
    @UnsupportedAppUsage
    public PendingIntent getClickAction() {
        return mClickAction;
    }

    /**
     * Returns the content description for this element.
     *
     * <p>This should describe the whole element (including any icons or text). If {@code null},
     * it will fall back to {@link #getText()} if possible or the implementation will use a suitable
     * description.
     * @return the content description associated with this whole element.
     */
    @Nullable
    @UnsupportedAppUsage
    public CharSequence getContentDescription() {
        return mContentDescription;
    }

    /**
     * Returns the extension content for this event, or {@code null} if there is no extension.
     * @return an {@link ExtraContent} for this event, or {@code null}.
     */
    @Nullable
    @Hide
    public ExtraContent getExtraContent() {
        return mExtraContent;
    }

    @Hide
    @Override
    public void checkPermissionForIcons(Consumer<Icon> iconCheck) {
        iconCheck.accept(getBackground());
        for (int i = 0; i < mLeadingIcons.size(); i++) {
            iconCheck.accept(mLeadingIcons.get(i));
        }
        for (int i = 0; i < mTrailingIcons.size(); i++) {
            iconCheck.accept(mTrailingIcons.get(i));
        }
        if (mExtraContent != null) {
            mExtraContent.checkPermissionForIcons(iconCheck);
        }
    }

    @Override
    @UnsupportedAppUsage
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        TextUtils.writeToParcel(mText, dest, flags);
        dest.writeTypedObject(mBackground, flags);
        dest.writeTypedList(mLeadingIcons, flags);
        dest.writeTypedList(mTrailingIcons, flags);
        dest.writeTypedObject(mClickAction, flags);
        TextUtils.writeToParcel(mContentDescription, dest, flags);
        dest.writeTypedObject(mExtraContent, flags);
    }

    @Override
    @UnsupportedAppUsage
    public int describeContents() {
        return 0;
    }

    @NonNull
    @UnsupportedAppUsage
    public static final Parcelable.Creator<AgentTaskEvent> CREATOR =
            new Parcelable.Creator<AgentTaskEvent>() {
                @Override
                public AgentTaskEvent createFromParcel(Parcel in) {
                    return new AgentTaskEvent(in);
                }

                @Override
                public AgentTaskEvent[] newArray(int size) {
                    return new AgentTaskEvent[size];
                }
            };

    /**
     * Builder for {@link AgentTaskEvent}.
     */
    @FlaggedApi(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public static final class Builder {
        private CharSequence mText;
        private Icon mBackground;
        private ArrayList<Icon> mLeadingIcons = new ArrayList<>();
        private ArrayList<Icon> mTrailingIcons = new ArrayList<>();
        private PendingIntent mClickAction = null;
        private CharSequence mContentDescription = null;
        private ExtraContent mExtraContent = null;

        /**
         * Creates a new Builder.
         *
         * @param text   the text to show.
         * @param action the action to perform on click.
         * @throws IllegalArgumentException if {@code action} does not target an
         * {@link android.app.Activity}.
         *
         * @deprecated  use {@link Builder(CharSequence)} and {@link #setClickAction} as the
         *             action is optional
         */
        @RemovedFromApi
        @Deprecated(forRemoval = true)
        public Builder(@NonNull CharSequence text, @NonNull PendingIntent action) {
            mText = Objects.requireNonNull(text);
            mClickAction = Objects.requireNonNull(action);
            if (!mClickAction.isActivity()) {
                throw new IllegalArgumentException("PendingIntent must target an Activity");
            }
        }



        /**
         * Creates a new Builder with a given non-empty text for the event.
         *
         * <p>In this case, the lists of icons are empty by default.
         *
         * @param text the text to show.
         * @throws IllegalArgumentException if the text is empty.
         */
        @UnsupportedAppUsage
        public Builder(@NonNull CharSequence text) {
            mText = Objects.requireNonNull(text);
            if (TextUtils.isEmpty(mText)) {
                throw new IllegalArgumentException("The text must not be empty.");
            }
        }

        /**
         * Creates a new Builder with given lists of leading and trailing icons.
         *
         * <p>In this case, the text to show is empty by default.
         * <p>At least one of the two lists must be non-empty.
         * <p>The icons will be shown as is, with no tinting (only scaling to size).
         * <p>If any of the list has more elements than the corresponding
         * {@link #getMaxAllowedLeadingIcons()} or {@link #getMaxAllowedTrailingIcons()}, that list
         * will be truncated to that size.
         *
         * @param leadingIcons a list of leading icons for the event.
         * @param trailingIcons a list of trailing icons for the event.
         * @throws IllegalArgumentException if both lists are empty
         * @throws NullPointerException     if any of the lists contain {@code null} elements.
         */
        @UnsupportedAppUsage
        public Builder(
                @NonNull List<Icon> leadingIcons,
                @NonNull List<Icon> trailingIcons
        ) {
            Objects.requireNonNull(leadingIcons);
            Objects.requireNonNull(trailingIcons);
            if (leadingIcons.isEmpty() && trailingIcons.isEmpty()) {
                throw new IllegalArgumentException(
                        "The lists of leading icons and trailing icons must not both be empty."
                );
            }
            validateIconList(leadingIcons);
            validateIconList(trailingIcons);
            mLeadingIcons = new ArrayList<>(leadingIcons);
            mTrailingIcons = new ArrayList<>(trailingIcons);
        }

        /**
         * Creates a new Builder from another Builder.
         *
         * @param other a {@link Builder} to copy
         */
        @UnsupportedAppUsage
        public Builder(@NonNull Builder other) {
            mText = other.mText;
            mBackground = other.mBackground;
            mLeadingIcons = new ArrayList<>(other.mLeadingIcons);
            mTrailingIcons = new ArrayList<>(other.mTrailingIcons);
            mClickAction = other.mClickAction;
            mContentDescription = other.mContentDescription;
            mExtraContent = other.mExtraContent;
        }

        /**
         * Sets the text to show.
         *
         * <p>If {@code null}, the event will show no text. Events must have either text, or icons,
         * or both.
         *
         * @param text the text to show as part of this event. It's recommended that it be short to
         *             fit in a reduced space.
         * @return this {@link Builder}
         */
        @UnsupportedAppUsage
        @NonNull
        public Builder setText(@Nullable CharSequence text) {
            mText = text;
            return this;
        }

        /**
         * Sets the text background.
         *
         * <p>This drawable will be masked to an appropriate shape and size, without changing the
         * underlying proportions of the drawable. The mask will be centered on the scaled drawable.
         * It is recommended for the drawable to be "wide", to ensure that top and bottom are not
         * cropped.
         *
         * <p>If {@code null}, the text background will be chosen by the implementation.
         *
         * @param background a drawable to use for the background of the text.
         * @return this {@link Builder}
         * @deprecated use {@link #setBackground}
         */
        @NonNull
        @Deprecated(forRemoval = true)
        @RemovedFromApi
        public Builder setTextBackground(@Nullable Icon background) {
            return setBackground(background);
        }

        /**
         * Sets the background for the event.
         *
         * <p>This drawable will be masked to an appropriate shape and size, without changing the
         * underlying proportions of the drawable. The mask will be centered on the scaled drawable.
         * It is recommended for the drawable to be "wide", to ensure that top and bottom are not
         * cropped.
         *
         * <p>If {@code null}, the background will be chosen by the implementation.
         *
         * @param background a drawable to use for the background of the event.
         * @return this {@link Builder}
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setBackground(@Nullable Icon background) {
            mBackground = background;
            return this;
        }

        /**
         * Sets the optional icon to show alongside the text.
         *
         * <p>The icon will be shown alongside the text, over the {@link #getTextBackground()}.
         *
         * @param icon the icon to show alongside the text. If {@code null}, no icon will be shown.
         * @return this {@link Builder}
         * @deprecated use {@link #setLeadingIcons}
         */
        @NonNull
        @Deprecated(forRemoval = true)
        @RemovedFromApi
        public Builder setIcon(@Nullable Icon icon) {
            if (icon == null) {
                return setLeadingIcons(List.of());
            } else {
                return setLeadingIcons(List.of(icon));
            }
        }

        /**
         * Set the leading icons to show in the event
         *
         * <p>The list can be empty. Events must have text, icons, or both.
         * <p>The icons will be shown as is, with no tinting (only scaling to size).
         * <p>If the list has more than {@link #getMaxAllowedLeadingIcons()} elements, it will be
         * truncated to that size.
         *
         * @param leadingIcons the icons to show at the start side of the event.
         * @return this {@link Builder}
         * @throws NullPointerException     if the list contains {@code null} elements.
         * @see AgentTaskEvent#getMaxAllowedLeadingIcons()
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setLeadingIcons(@NonNull List<Icon> leadingIcons) {
            Objects.requireNonNull(leadingIcons);
            validateIconList(leadingIcons);
            mLeadingIcons = new ArrayList<>(leadingIcons);
            return this;
        }

        /**
         * Set the trailing icons to show in the event
         *
         * <p>The list can be empty. Events must have text, icons, or both.
         * <p>The icons will be shown as is, with no tinting (only scaling to size).
         * <p>If the list has more than {@link #getMaxAllowedTrailingIcons()} elements, it will be
         * truncated to that size.
         *
         * @param trailingIcons the icons to show at the end side of the event.
         * @return this {@link Builder}
         * @throws NullPointerException     if the list contains {@code null} elements.
         * @see AgentTaskEvent#getMaxAllowedTrailingIcons()
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setTrailingIcons(@NonNull List<Icon> trailingIcons) {
            Objects.requireNonNull(trailingIcons);
            validateIconList(trailingIcons);
            mTrailingIcons = new ArrayList<>(trailingIcons);
            return this;
        }

        /**
         * Sets the click action.
         *
         * <p>If the {@link PendingIntent} was created with {@link PendingIntent#FLAG_MUTABLE}, as
         * well as {@link android.content.Intent#FILL_IN_SOURCE_BOUNDS}, then the source bounds will
         * be filled in with the coordinates on screen of the UI element that triggered this intent.
         *
         * <p>Based on the value of {@link StatusBarManager#isAgentTaskLaunchSupported()}, this
         * value will be used differently by the implementation:
         * <ul>
         *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code true}, the
         *         value will be used as is if {@code non-null}. If the value is {@code null}, the
         *         default set using {@link StatusBarManager#ACTION_AGENT_TASK_MAIN} will be used as
         *         the click action for this event.
         *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code false}, this
         *         value will be ignored by the implementation, regardless of whether it's
         *         {@code null} or not.
         * </ul>
         *
         * @param action a {@link PendingIntent} targeting an {@link android.app.Activity}
         * @return this {@link Builder}
         * @throws IllegalArgumentException if {@code action} does not target an
         *                                  {@link android.app.Activity}.
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setClickAction(@Nullable PendingIntent action) {
            mClickAction = action;
            if (mClickAction != null && !mClickAction.isActivity()) {
                throw new IllegalArgumentException("PendingIntent must target an Activity");
            }
            return this;
        }

        /**
         * Sets the content description to be used by the built {@link AgentTaskEvent}
         *
         * <p>This should describe the whole element (including any icons or text). If {@code null},
         * it will fall back to {@link #getText()} if possible or the implementation will use a
         * suitable description.
         *
         * @param contentDescription the content description to be set for this object
         * @return this {@link Builder}
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setContentDescription(@Nullable CharSequence contentDescription) {
            mContentDescription = contentDescription;
            return this;
        }

        /**
         * Sets an extension for the content of the event to be built.
         * @param extraContent an extension with extra content to show in this event
         * @return this {@link Builder}
         */
        @NonNull
        @Hide
        public Builder setExtraContent(@Nullable ExtraContent extraContent) {
            mExtraContent = extraContent;
            return this;
        }

        /**
         * Creates the {@link AgentTaskEvent} instance.
         *
         * <p>The lists of icons may be truncated if more than {@link #getMaxAllowedLeadingIcons()}
         * or {@link #getMaxAllowedTrailingIcons()} icons were set respectively.
         *
         * @throws IllegalStateException if the event text and the lists of icons are all empty
         */
        @NonNull
        @UnsupportedAppUsage
        public AgentTaskEvent build() {
            // All validation and error checking performed in constructor
            return new AgentTaskEvent(
                    mText,
                    mBackground,
                    mLeadingIcons,
                    mTrailingIcons,
                    mClickAction,
                    mContentDescription,
                    mExtraContent
            );
        }
    }

    /**
     * An extension with extra content for a {@link AgentTaskEvent}.
     *
     * <p>Normally, an {@link AgentTaskEvent} will not occupy the full width of the available space,
     * instead using a part of the width, or being even shorter if the content (text and icons)
     * don't take enough space.
     *
     * <p>By providing an {@link ExtraContent}, the {@link AgentTaskEvent} will be displayed taking
     * the full available width, with the content of the {@link AgentTaskEvent} on the start side of
     * the element and the content of the {@link ExtraContent} on the end side of the element.
     */
    @Hide
    public static final class ExtraContent implements Parcelable, IconUriPermissionCheckable {

        /**
         * Maximum allowed number of leading icons to appear before the text (if any).
         *
         * @return the maximum number of allowed leading icons
         */
        @IntRange(from = 1)
        public static int getMaxAllowedLeadingIcons() {
            return 3;
        }

        /**
         * Maximum allowed number of trailing icons to appear after the text (if any).
         *
         * @return the maximum number of allowed trailing icons
         */
        @IntRange(from = 1)
        public static int getMaxAllowedTrailingIcons() {
            return 1;
        }

        @Nullable
        private final CharSequence mText;
        @NonNull
        private final ArrayList<Icon> mLeadingIcons;
        @NonNull
        private final ArrayList<Icon> mTrailingIcons;
        private ExtraContent(
                @Nullable CharSequence text,
                @NonNull ArrayList<Icon> leadingIcons,
                @NonNull ArrayList<Icon> trailingIcons
        ) {
            mText = text;
            mLeadingIcons = constrainToSize(
                    Objects.requireNonNull(leadingIcons),
                    getMaxAllowedLeadingIcons()
            );
            mTrailingIcons = constrainToSize(
                    Objects.requireNonNull(trailingIcons),
                    getMaxAllowedTrailingIcons()
            );

            validateIconList(mLeadingIcons);
            validateIconList(mTrailingIcons);

            if (TextUtils.isEmpty(mText) && mLeadingIcons.isEmpty() && mTrailingIcons.isEmpty()) {
                throw new IllegalStateException(
                        "Event cannot have both empty text and no icons"
                );
            }

            scaleDownIconsIfNecessary();

        }

        private ExtraContent(Parcel in) {
            this(
                /* text= */ TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in),
                /* leadingIcons= */ in.createTypedArrayList(Icon.CREATOR),
                /* trailingIcons=*/ in.createTypedArrayList(Icon.CREATOR)
            );
        }

        private void scaleDownIconsIfNecessary() {
            int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
            for (int i = 0; i < mLeadingIcons.size(); i++) {
                mLeadingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
            }
            for (int i = 0; i < mTrailingIcons.size(); i++) {
                mTrailingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
            }
        }

        /**
         * Optional text to show to the user.
         *
         * <p> This can only be {@code null} or empty if one of {@link #getLeadingIcons} or
         * {@link #getTrailingIcons} is not empty.
         * <p> The text may be truncated if there's not enough space to show it.
         *
         * @return the text to show as part of the event extension.
         */
        @Nullable
        public CharSequence getText() {
            return mText;
        }

        /**
         * List of trailing icons to show at the end of the event extension, after the text (if
         * available) or the leading icons.
         *
         * <p>This list could be empty. If so, {@link #getText()} or {@link #getLeadingIcons()} must
         * not be empty.
         * <p>Some of the icons may not be displayed, if there's not enough space.
         *
         * @return the list of trailing icons
         * @see #getMaxAllowedTrailingIcons()
         */
        @NonNull
        public List<Icon> getTrailingIcons() {
            return new ArrayList<>(mTrailingIcons);
        }

        /**
         * List of leading icons to show at the start of the event content, before any text (if
         * available) or the trailing icons.
         *
         * <p>This list could be empty. If so, {@link #getText()} or {@link #getTrailingIcons()}
         * must not be empty.
         * <p>Some of the icons may not be displayed, if there's not enough space.
         *
         * @return the list of leading icons
         * @see #getMaxAllowedLeadingIcons()
         */
        @NonNull
        public List<Icon> getLeadingIcons() {
            return new ArrayList<>(mLeadingIcons);
        }

        @Hide
        @Override
        public void checkPermissionForIcons(Consumer<Icon> iconCheck) {
            for (int i = 0; i < mLeadingIcons.size(); i++) {
                iconCheck.accept(mLeadingIcons.get(i));
            }
            for (int i = 0; i < mTrailingIcons.size(); i++) {
                iconCheck.accept(mTrailingIcons.get(i));
            }
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            TextUtils.writeToParcel(mText, dest, flags);
            dest.writeTypedList(mLeadingIcons, flags);
            dest.writeTypedList(mTrailingIcons, flags);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @NonNull
        public static final Parcelable.Creator<ExtraContent> CREATOR =
                new Parcelable.Creator<ExtraContent>() {
                    @Override
                    public ExtraContent createFromParcel(Parcel in) {
                        return new ExtraContent(in);
                    }

                    @Override
                    public ExtraContent[] newArray(int size) {
                        return new ExtraContent[size];
                    }
                };

        /**
         * Builder for creating instances of {@link ExtraContent}.
         */
        @Hide
        public static final class Builder {
            private CharSequence mText;
            private ArrayList<Icon> mLeadingIcons = new ArrayList<>();
            private ArrayList<Icon> mTrailingIcons = new ArrayList<>();

            /**
             * Creates a new Builder with a given non-empty text for the event extension.
             *
             * <p>In this case, the lists of icons are empty by default.
             *
             * @param text the text to show.
             * @throws IllegalArgumentException if the text is empty.
             */
            public Builder(@NonNull CharSequence text) {
                mText = Objects.requireNonNull(text);
                if (TextUtils.isEmpty(mText)) {
                    throw new IllegalArgumentException("The text must not be empty.");
                }
            }

            /**
             * Creates a new Builder with given lists of leading and trailing icons.
             *
             * <p>In this case, the text to show is empty by default.
             * <p>At least one of the two lists must be non-empty.
             * <p>The icons will be shown as is, with no tinting (only scaling to size).
             * <p>If any of the list has more elements than the corresponding
             * {@link #getMaxAllowedLeadingIcons()} or {@link #getMaxAllowedTrailingIcons()},
             * that list will be truncated to that size.
             *
             * @param leadingIcons  a list of leading icons for the event extension.
             * @param trailingIcons a list of trailing icons for the event extension.
             * @throws IllegalArgumentException if both lists are empty
             * @throws NullPointerException     if any of the lists contain {@code null} elements.
             */
            public Builder(@NonNull List<Icon> leadingIcons, @NonNull List<Icon> trailingIcons) {
                Objects.requireNonNull(leadingIcons);
                Objects.requireNonNull(trailingIcons);
                if (leadingIcons.isEmpty() && trailingIcons.isEmpty()) {
                    throw new IllegalArgumentException(
                            "The lists of leading icons and trailing icons must not both be empty"
                                    + ".");
                }
                validateIconList(leadingIcons);
                validateIconList(trailingIcons);
                mLeadingIcons = new ArrayList<>(leadingIcons);
                mTrailingIcons = new ArrayList<>(trailingIcons);
            }

            /**
             * Creates a new Builder from another Builder.
             *
             * @param other a {@link Builder} to copy
             */
            public Builder(@NonNull Builder other) {
                mText = other.mText;
                mLeadingIcons = new ArrayList<>(other.mLeadingIcons);
                mTrailingIcons = new ArrayList<>(other.mTrailingIcons);
            }

            /**
             * Sets the text to show.
             *
             * <p>If {@code null}, the extension will have no text. Extensions must have either
             * text, or leading icons, or both.
             *
             * @param text the text to show as part of this event. It's recommended that it be short
             *             to fit in a reduced space.
             * @return this {@link Builder}
             */
            @NonNull
            public Builder setText(@Nullable CharSequence text) {
                mText = text;
                return this;
            }

            /**
             * Set the leading icons to show in the event
             *
             * <p>The list can be empty. Extensions must have text, icons, or both.
             * <p>The icons will be shown as is, with no tinting (only scaling to size).
             * <p>If the list has more than {@link #getMaxAllowedLeadingIcons()} elements, it will
             * be truncated to that size.
             *
             * @param leadingIcons the icons to show at the start side of the event.
             * @return this {@link Builder}
             * @throws NullPointerException     if the list contains {@code null} elements.
             * @see ExtraContent#getMaxAllowedLeadingIcons()
             */
            @NonNull
            public Builder setLeadingIcons(@NonNull List<Icon> leadingIcons) {
                Objects.requireNonNull(leadingIcons);
                validateIconList(leadingIcons);
                mLeadingIcons = new ArrayList<>(leadingIcons);
                return this;
            }

            /**
             * Set the trailing icons to show in the event
             *
             * <p>The list can be empty. Extensions must have text, icons, or both.
             * <p>The icons will be shown as is, with no tinting (only scaling to size).
             * <p>If the list has more than {@link #getMaxAllowedTrailingIcons()} elements, it will
             * be truncated to that size.
             *
             * @param trailingIcons the icons to show at the end side of the event.
             * @return this {@link Builder}
             * @throws NullPointerException     if the list contains {@code null} elements.
             * @see ExtraContent#getMaxAllowedTrailingIcons()
             */
            @NonNull
            public Builder setTrailingIcons(@NonNull List<Icon> trailingIcons) {
                Objects.requireNonNull(trailingIcons);
                validateIconList(trailingIcons);
                mTrailingIcons = new ArrayList<>(trailingIcons);
                return this;
            }

            /**
             * Creates the {@link ExtraContent} instance.
             *
             * <p>The lists of icons may be truncated if more than
             * {@link #getMaxAllowedLeadingIcons()} or {@link #getMaxAllowedTrailingIcons()} icons
             * were set respectively.
             *
             * @throws IllegalStateException if the extension text and the lists of icons are all
             *                               empty
             */
            @NonNull
            public ExtraContent build() {
                // All validation and error checking performed in constructor
                return new ExtraContent(mText, mLeadingIcons, mTrailingIcons);
            }
        }
    }
}
