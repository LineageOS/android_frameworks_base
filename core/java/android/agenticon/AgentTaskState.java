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

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Information about the agent's current state. This information is shown as an icon in the status
 * bar.
 *
 * <p>This icon can be clicked to open the agent application.
 */
@FlaggedApi(Flags.FLAG_STATUS_BAR_AGENT_ICON)
public final class AgentTaskState implements Parcelable, IconUriPermissionCheckable {
    @NonNull
    private final Icon mIcon;
    @NonNull
    private final CharSequence mContentDescription;
    private final boolean mShouldLoopAnimation;
    private final boolean mShouldInterruptPreviousAnimation;
    @Nullable
    private final PendingIntent mClickAction;

    /**
     * Performs validation and scaling of icon
     *
     * @throws IllegalStateException if the click action is non {@code null} and does not target
     * an activity.
     */private AgentTaskState(
             @NonNull Icon icon,
             @NonNull CharSequence contentDescription,
             boolean shouldLoopAnimation,
             boolean shouldInterruptPreviousAnimation,
             @Nullable PendingIntent clickAction
    ) {
        mIcon = Objects.requireNonNull(icon);
        mContentDescription = Objects.requireNonNull(contentDescription);
        mShouldLoopAnimation = shouldLoopAnimation;
        mShouldInterruptPreviousAnimation = shouldInterruptPreviousAnimation;
        mClickAction = clickAction;

        if (mClickAction != null && !mClickAction.isActivity()) {
            throw new IllegalStateException("PendingIntent must target an Activity");
        }

        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        mIcon.scaleDownIfNecessary(maxSize, maxSize);
    }

    private AgentTaskState(Parcel in) {
        this(
            /* icon= */ in.readTypedObject(Icon.CREATOR),
            /* contentDescription= */ TextUtils.CHAR_SEQUENCE_CREATOR.createFromParcel(in),
            /* shouldLoopAnimation= */ in.readBoolean(),
            /* shouldInterruptPreviousAnimation= */ in.readBoolean(),
            /* clickAction= */ in.readTypedObject(PendingIntent.CREATOR)
        );
    }

    /**
     * Icon to display in the status bar.
     *
     * <p>This icon will be used until the next {@link AgentTaskState} is sent.
     *
     * <p>The icon should be a monochrome icon that will be tinted for contrast purposes.
     *
     * <p>The icon can be an animation. Icon animations are recommended to be finite and less than
     * 3 seconds in length. Longer animations may be cut short depending on system constraints.
     *
     * <p>If the provided animation should loop on repeat, {@link #shouldLoopAnimtion()} should be
     * set to true.
     *
     * <p>The icon animation will be played to completion before switching to the next
     * {@link AgentTaskState}. This behavior can be interrupted by sending a new
     * {@link AgentTaskState} with {@link #shouldInterruptPreviousAnimation()} set to {@code true}.
     *
     * @return the icon representing the current state of the agent.
     */
    @NonNull
    @UnsupportedAppUsage
    public Icon getIcon() {
        return mIcon;
    }

    /**
     * Content description associated with {@link #getIcon}.
     *
     * <p>This content description will be concatenated with the application name, and may be hidden
     * in sensitive contexts.
     *
     * @return a description of the icon.
     */
    @NonNull
    @UnsupportedAppUsage
    public CharSequence getContentDescription() {
        return mContentDescription;
    }

    /**
     * Indicates that this state's icon animation should be looped on repeat.
     *
     * <p>If this value is true:
     *
     * <ul>
     *     <li>If the icon provided in {@link #getIcon} has a finite animation, then the finite
     *     animation will be re-played. The amount of repetitions will be determined by the system
     *     depending on system health, battery life, and other factors. The icon animation will be
     *     played to completion before switching to the next {@link AgentTaskState}. This behavior
     *     can be interrupted by sending a new {@link AgentTaskState} with
     *     {@link #shouldInterruptPreviousAnimation()} set to {@code true}.
     *
     *     <li>If the icon provided in {@link #getIcon} has a infinite animation, then the infinite
     *     animation will be played. The total animation time will be determined by the system
     *     depending on system health, battery life, and other factors. When the animation is
     *     stopped by the system or when a new {@link AgentTaskState} is sent, the infinite
     *     animation can be stopped at any frame.
     *
     *      <li>If the icon provided in {@link #getIcon} is not animated, this value is ignored.
     * </ul>
     *
     * <p>If this value is false:
     *
     * <ul>
     *     <li>If the icon provided in {@link #getIcon} has a finite animation, then the finite
     *     animation will be played once and will be played to the end of the animation, though
     *     longer animations may be cut short depending on system constraints.
     *
     *     <li>If the icon provided in {@link #getIcon} has a infinite animation, then the infinite
     *     animation will be played for a short period of time, around 3 seconds. When the animation
     *     is stopped by the system or when a new {@link AgentTaskState} is sent, the infinite
     *     animation can be stopped at any frame.
     *
     *      <li>If the icon provided in {@link #getIcon} is not animated, this value is ignored.
     * </ul>
     *
     * @return {@code true} if this state's icon should continue looping as long as is allowed by
     * the system.
     */
    @UnsupportedAppUsage
    public boolean shouldLoopAnimation() {
        return mShouldLoopAnimation;
    }

    /**
     * Indicates that this new state's icon should interrupt the animation of the previous state's
     * icon.
     *
     * <p>If the previous state's icon is an animation, when this is {@code true}, this new
     * {@link AgentTaskState} will interrupt that animation, immediately moving to the new state
     * (and icon), without waiting for the previous animation to complete.
     *
     * <p>If the previous icon is not animated, this value is ignored.
     *
     * @return {@code true} if this state's icon should interrupt the previous state's animation,
     *         instead of playing it until completion.
     */
    @UnsupportedAppUsage
    public boolean shouldInterruptPreviousAnimation() {
        return mShouldInterruptPreviousAnimation;
    }

    /**
     * {@link PendingIntent} to send when the state icon in the status bar is clicked.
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
     *         will be used as is if {@code non-null}. If the value is {@code null}, then the state
     *         icon will not be clickable.
     *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code false}, this value
     *         will be ignored by the implementation, regardless of whether it's {@code null} or
     *         not.
     * </ul>
     * @return the action to execute when the element is clicked.
     * @see android.content.Intent#getSourceBounds
     */
    @Nullable
    @UnsupportedAppUsage
    public PendingIntent getClickAction() {
        return mClickAction;
    }

    @Override
    @Hide
    public void checkPermissionForIcons(Consumer<Icon> iconCheck) {
        iconCheck.accept(getIcon());
    }

    @Override
    @UnsupportedAppUsage
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mIcon, flags);
        TextUtils.writeToParcel(mContentDescription, dest, flags);
        dest.writeBoolean(mShouldLoopAnimation);
        dest.writeBoolean(mShouldInterruptPreviousAnimation);
        dest.writeTypedObject(mClickAction, flags);
    }

    @Override
    @UnsupportedAppUsage
    public int describeContents() {
        return 0;
    }

    @NonNull
    @UnsupportedAppUsage
    public static final Parcelable.Creator<AgentTaskState> CREATOR =
            new Parcelable.Creator<AgentTaskState>() {
                @Override
                public AgentTaskState createFromParcel(Parcel in) {
                    return new AgentTaskState(in);
                }

                @Override
                public AgentTaskState[] newArray(int size) {
                    return new AgentTaskState[size];
                }
            };

    /**
     * Builder for {@link AgentTaskState}.
     */
    @FlaggedApi(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public static final class Builder {
        private Icon mIcon;
        private CharSequence mContentDescription;
        private boolean mShouldLoopAnimation;
        private boolean mShouldInterruptPreviousAnimation;
        private PendingIntent mClickAction = null;

        /**
         * Creates a new Builder.
         *
         * @param icon               the icon to display.
         * @param contentDescription the content description for accessibility.
         * @param action             the action to perform on click.
         * @throws IllegalArgumentException if {@code action} does not target an
         * {@link android.app.Activity}.
         *
         *
         * @deprecated  use {@link Builder(Icon, CharSequence)} and {@link #setClickAction} as the
         *             action is optional
         */
        // STOPSHIP: Remove once all usages have been removed (b/531687675)
        @RemovedFromApi
        @Deprecated(forRemoval = true)
        public Builder(
                @NonNull Icon icon,
                @NonNull CharSequence contentDescription,
                @NonNull PendingIntent action
        ) {
            mIcon = Objects.requireNonNull(icon);
            mContentDescription = Objects.requireNonNull(contentDescription);
            mClickAction = Objects.requireNonNull(action);
            if (!mClickAction.isActivity()) {
                throw new IllegalArgumentException("PendingIntent must target an Activity");
            }
        }



        /**
         * Creates a new Builder.
         *
         * @param icon               the icon to display.
         * @param contentDescription the content description for accessibility.
         */
        @UnsupportedAppUsage
        public Builder(
                @NonNull Icon icon,
                @NonNull CharSequence contentDescription
        ) {
            mIcon = Objects.requireNonNull(icon);
            mContentDescription = Objects.requireNonNull(contentDescription);
        }

        /**
         * Creates a new Builder from another Builder.
         *
         * @param other a {@link Builder} to copy
         */
        @UnsupportedAppUsage
        public Builder(@NonNull Builder other) {
            mIcon = other.mIcon;
            mContentDescription = other.mContentDescription;
            mShouldLoopAnimation = other.mShouldLoopAnimation;
            mShouldInterruptPreviousAnimation = other.mShouldInterruptPreviousAnimation;
            mClickAction = other.mClickAction;
        }

        /**
         * Sets the icon and content description.
         *
         * <p>The icon should be a monochrome icon that will be tinted for contrast purposes.
         *
         * <p>The icon can be an animation. In that case, the animation must be finite in duration.
         * This animation will be played to completion before switching to the next
         * {@link AgentTaskState}. This behavior can be interrupted by sending a new
         * {@link AgentTaskState} with {@link #shouldInterruptPreviousAnimation()} set to
         * {@code true}.
         *
         * <p> Infinite animation behavior is unspecified.
         * @param icon representing the next state to show.
         * @param contentDescription associated with the icon
         * @return this {@link Builder}
         */
        @NonNull
        @SuppressWarnings("MissingGetterMatchingBuilder")
        @UnsupportedAppUsage
        public Builder setIconAndContentDescription(
                @NonNull Icon icon,
                @NonNull CharSequence contentDescription
        ) {
            mIcon = Objects.requireNonNull(icon);
            mContentDescription = Objects.requireNonNull(contentDescription);
            return this;
        }

        /**
         * Indicates that this state's icon animation should be looped on repeat.
         *
         * <p>If this value is true:
         *
         * <ul>
         *     <li>If the icon provided in {@link #getIcon} has a finite animation, then the finite
         *     animation will be re-played. The amount of repetitions will be determined by the
         *     system depending on system health, battery life, and other factors. The icon
         *     animation will be played to completion before switching to the next
         *     {@link AgentTaskState}. This behavior can be interrupted by sending a new
         *     {@link AgentTaskState} with {@link #shouldInterruptPreviousAnimation()} set to
         *     {@code true}.
         *
         *     <li>If the icon provided in {@link #getIcon} has a infinite animation, then the
         *     infinite animation will be played. The total animation time will be determined by the
         *     system depending on system health, battery life, and other factors. When the
         *     animation is stopped by the system or when a new {@link AgentTaskState} is sent, the
         *     infinite animation can be stopped at any frame.
         *
         *      <li>If the icon provided in {@link #getIcon} is not animated, this value is ignored.
         * </ul>
         *
         * <p>If this value is false:
         *
         * <ul>
         *     <li>If the icon provided in {@link #getIcon} has a finite animation, then the finite
         *     animation will be played once and will be played to the end of the animation, though
         *     longer animations may be cut short depending on system constraints.
         *
         *     <li>If the icon provided in {@link #getIcon} has a infinite animation, then the
         *     infinite animation will be played for a short period of time, around 3 seconds. When
         *     the animation is stopped by the system or when a new {@link AgentTaskState} is sent,
         *     the infinite animation can be stopped at any frame.
         *
         *      <li>If the icon provided in {@link #getIcon} is not animated, this value is ignored.
         * </ul>
         *
         * @return this {@link Builder}
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setShouldLoopAnimation(boolean shouldLoopAnimation) {
            mShouldLoopAnimation = shouldLoopAnimation;
            return this;
        }

        /**
         * Sets whether this new state should interrupt the animation from the previous state.
         *
         * <p>If the previous state's icon is an animation, when this is {@code true}, this new
         * {@link AgentTaskState} will interrupt that animation, immediately moving to the new state
         * (and icon), without waiting for the previous animation to complete.
         *
         * <p>If the previous icon is not animated, this value is ignored.
         * @param shouldInterruptPreviousAnimation {@code true} if this new state's icon should
         *                                         interrupt the animation from the previous state's
         *                                         icon
         * @return this {@link Builder}
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setShouldInterruptPreviousAnimation(
                boolean shouldInterruptPreviousAnimation
        ) {
            mShouldInterruptPreviousAnimation = shouldInterruptPreviousAnimation;
            return this;
        }

        /**
         * Sets the click action.
         *
         * <p>The {@link PendingIntent} should target an {@link android.app.Activity}.
         *
         * <p>If the {@link PendingIntent} was created with {@link PendingIntent#FLAG_MUTABLE}, as
         * well as {@link android.content.Intent#FILL_IN_SOURCE_BOUNDS}, then the source bounds will
         * be filled in with the coordinates on screen of the UI element that triggered this intent.
         *
         * <p>Based on the value of {@link StatusBarManager#isAgentTaskLaunchSupported()}, this
         * value will be used differently by the implementation:
         * <ul>
         *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code true}, the
         *         value will be used as is if {@code non-null}. If the value is {@code null}, then
         *         the state icon will not be clickable.
         *     <li>If {@link StatusBarManager#isAgentTaskLaunchSupported()} is {@code false}, this
         *         value will be ignored by the implementation, regardless of whether it's
         *         {@code null} or not.
         * </ul>
         * @param action a {@link PendingIntent} targeting an {@link android.app.Activity}
         * @return this {@link Builder}
         * @throws IllegalArgumentException if {@code action} does not target an
         * {@link android.app.Activity}.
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
         * Creates the {@link AgentTaskState} instance.
         */
        @NonNull
        @UnsupportedAppUsage
        public AgentTaskState build() {
            // Icon scaling done on build
            return new AgentTaskState(
                    mIcon,
                    mContentDescription,
                    mShouldLoopAnimation,
                    mShouldInterruptPreviousAnimation,
                    mClickAction);
        }
    }
}
