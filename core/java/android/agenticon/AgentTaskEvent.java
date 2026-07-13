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
     * Maximum allowed number of leading icons to appear before the text (if any).
     *
     * @return the maximum number of allowed leading icons
     */
    @IntRange(from = 1)
    public static int getMaxAllowedLeadingIcons() {
        return 1;
    }

    /**
     * Maximum allowed number of trailing icons to appear after the text (if any).
     *
     * @return the maximum number of allowed trailing icons
     */
    @IntRange(from = 1)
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
    private AgentTaskEvent(
            @Nullable CharSequence text,
            @Nullable Icon background,
            @NonNull ArrayList<Icon> leadingIcons,
            @NonNull ArrayList<Icon> trailingIcons,
            @Nullable PendingIntent clickAction,
            @Nullable CharSequence contentDescription
    ) {
        mText = text;
        mBackground = background;
        mLeadingIcons = leadingIcons;
        mTrailingIcons = trailingIcons;
        mClickAction = clickAction;
        mContentDescription = contentDescription;
    }

    private AgentTaskEvent(Parcel in) {
        mText = TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in);
        mBackground = in.readTypedObject(Icon.CREATOR);
        mLeadingIcons = Objects.requireNonNull(in.createTypedArrayList(Icon.CREATOR));
        if (mLeadingIcons.size() > getMaxAllowedLeadingIcons()) {
            throw new IllegalArgumentException(
                    "There can be a maximum of " + getMaxAllowedLeadingIcons()
                            + " leading icons. The list size is " + mLeadingIcons.size() + ".");
        }
        mTrailingIcons = Objects.requireNonNull(in.createTypedArrayList(Icon.CREATOR));
        if (mTrailingIcons.size() > getMaxAllowedTrailingIcons()) {
            throw new IllegalArgumentException(
                    "There can be a maximum of " + getMaxAllowedTrailingIcons()
                            + " trailing icons. The list size is " + mTrailingIcons.size()
                            + ".");
        }
        mClickAction = in.readTypedObject(PendingIntent.CREATOR);
        mContentDescription = TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in);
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
    public CharSequence getText() {
        return mText;
    }

    /**
     * Background icon to use behind the text.
     *
     * <p>This icon will be masked to an appropriate shape and size, without changing the
     * underlying proportions of the icon. The mask will be centered on the scaled icon.
     * It is recommended for the icon to be "wide", to ensure that top and bottom are not
     * cropped.
     *
     * <p>If {@code null}, the text background will be chosen by the implementation.
     *
     * @return the background to use for the text. If {@code null}, the implementation will decide.
     * @deprecated use {@link #getBackground()}
     */
    // STOPSHIP: Remove once all usages have been removed (b/533488262)
    @Nullable
    @Deprecated(forRemoval = true)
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
    // STOPSHIP: Remove once all usages have been removed (b/533488262)
    @Deprecated(forRemoval = true)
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
    public CharSequence getContentDescription() {
        return mContentDescription;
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
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        TextUtils.writeToParcel(mText, dest, flags);
        dest.writeTypedObject(mBackground, flags);
        dest.writeTypedList(mLeadingIcons, flags);
        dest.writeTypedList(mTrailingIcons, flags);
        dest.writeTypedObject(mClickAction, flags);
        TextUtils.writeToParcel(mContentDescription, dest, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @NonNull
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
        // STOPSHIP: Remove once all usages have been removed (b/531687675)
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
         *
         * @param leadingIcons a list of leading icons for the event.
         * @param trailingIcons a list of trailing icons for the event.
         * @throws IllegalArgumentException if both lists are empty, or they contain more than
         *                                  {@link AgentTaskEvent#getMaxAllowedLeadingIcons()} or
         *                                  {@link AgentTaskEvent#getMaxAllowedTrailingIcons()}
         *                                  elements respectively.
         * @throws NullPointerException     if any of the lists contain {@code null} elements.
         */
        public Builder(
                @NonNull List<Icon> leadingIcons,
                @NonNull List<Icon> trailingIcons
        ) {
            Objects.requireNonNull(leadingIcons);
            Objects.requireNonNull(trailingIcons);
            if (leadingIcons.size() > getMaxAllowedLeadingIcons()) {
                throw new IllegalArgumentException(
                        "There can be a maximum of " + getMaxAllowedLeadingIcons()
                                + " leading icons. The list size is " + leadingIcons.size() + ".");
            }
            if (trailingIcons.size() > getMaxAllowedTrailingIcons()) {
                throw new IllegalArgumentException(
                        "There can be a maximum of " + getMaxAllowedTrailingIcons()
                                + " trailing icons. The list size is " + trailingIcons.size()
                                + ".");
            }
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
        public Builder(@NonNull Builder other) {
            mText = other.mText;
            mBackground = other.mBackground;
            mLeadingIcons = other.mLeadingIcons;
            mTrailingIcons = other.mTrailingIcons;
            mClickAction = other.mClickAction;
            mContentDescription = other.mContentDescription;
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
        // STOPSHIP: Remove once all usages have been removed (b/533488262)
        @NonNull
        @Deprecated(forRemoval = true)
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
        // STOPSHIP: Remove once all usages have been removed (b/533488262)
        @NonNull
        @Deprecated(forRemoval = true)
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
         *
         * @param leadingIcons the icons to show at the start side of the event.
         * @return this {@link Builder}
         * @throws IllegalArgumentException if the list contains more than
         *                                  {@link AgentTaskEvent#getMaxAllowedLeadingIcons()}
         *                                  elements.
         * @throws NullPointerException     if the list contains {@code null} elements.
         * @see AgentTaskEvent#getMaxAllowedLeadingIcons()
         */
        @NonNull
        public Builder setLeadingIcons(@NonNull List<Icon> leadingIcons) {
            Objects.requireNonNull(leadingIcons);
            if (leadingIcons.size() > getMaxAllowedLeadingIcons()) {
                throw new IllegalArgumentException(
                        "There can be a maximum of " + getMaxAllowedLeadingIcons()
                                + " leading icons. The list size is " + leadingIcons.size() + ".");
            }
            validateIconList(leadingIcons);
            mLeadingIcons = new ArrayList<>(leadingIcons);
            return this;
        }

        /**
         * Set the trailing icons to show in the event
         *
         * <p>The list can be empty. Events must have text, icons, or both.
         * <p>The icons will be shown as is, with no tinting (only scaling to size).
         *
         * @param trailingIcons the icons to show at the end side of the event.
         * @return this {@link Builder}
         * @throws IllegalArgumentException if the list contains more than
         *                                  {@link AgentTaskEvent#getMaxAllowedTrailingIcons()}
         *                                  elements.
         * @throws NullPointerException     if the list contains {@code null} elements.
         * @see AgentTaskEvent#getMaxAllowedTrailingIcons()
         */
        @NonNull
        public Builder setTrailingIcons(@NonNull List<Icon> trailingIcons) {
            Objects.requireNonNull(trailingIcons);
            if (trailingIcons.size() > getMaxAllowedTrailingIcons()) {
                throw new IllegalArgumentException(
                        "There can be a maximum of " + getMaxAllowedTrailingIcons()
                                + " trailing icons. The list size is " + trailingIcons.size()
                                + ".");
            }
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
        public Builder setContentDescription(@Nullable CharSequence contentDescription) {
            mContentDescription = contentDescription;
            return this;
        }

        /**
         * Creates the {@link AgentTaskEvent} instance.
         *
         * @throws IllegalStateException if the event text and the lists of icons are all empty
         */
        @NonNull
        public AgentTaskEvent build() {
            int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
            if (TextUtils.isEmpty(mText) && mLeadingIcons.isEmpty() && mTrailingIcons.isEmpty()) {
                throw new IllegalStateException(
                        "Event cannot have both empty text and no icons"
                );
            }
            if (mBackground != null) {
                mBackground.scaleDownIfNecessary(maxSize, maxSize);
            }
            for (int i = 0; i < mLeadingIcons.size(); i++) {
                mLeadingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
            }
            for (int i = 0; i < mTrailingIcons.size(); i++) {
                mTrailingIcons.get(i).scaleDownIfNecessary(maxSize, maxSize);
            }
            return new AgentTaskEvent(
                    mText,
                    mBackground,
                    mLeadingIcons,
                    mTrailingIcons,
                    mClickAction,
                    mContentDescription
            );
        }

        /**
         * Validates a list of icons and throws an exception if there are {@code null} elements.
         */
        private void validateIconList(List<Icon> listToValidate) {
            for (int i = 0; i < listToValidate.size(); i++) {
                Icon icon = listToValidate.get(i);
                Objects.requireNonNull(icon);
            }
        }
    }
}
