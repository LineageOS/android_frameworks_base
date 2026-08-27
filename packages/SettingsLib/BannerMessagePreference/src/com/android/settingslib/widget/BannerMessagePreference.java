/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.settingslib.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.StringRes;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settingslib.widget.preference.banner.R;

import com.google.android.material.button.MaterialButton;

import java.util.Objects;

/**
 * Banner message is a banner displaying important information (permission request, page error etc),
 * and provide actions for user to address. It requires a user action to be dismissed.
 */
public class BannerMessagePreference
        extends Preference
        implements GroupSectionDividerMixin, ChainedMixin {

    public enum AttentionLevel {
        HIGH(0,
                R.color.banner_background_attention_high,
                R.color.banner_accent_attention_high,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_background_high,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_filled_content_high),
        MEDIUM(1,
                R.color.banner_background_attention_medium,
                R.color.banner_accent_attention_medium,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_background_medium,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_filled_content_medium),
        LOW(2,
                R.color.banner_background_attention_low,
                R.color.banner_accent_attention_low,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_background_low,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_filled_content_low),
        NORMAL(3,
                R.color.banner_background_attention_normal,
                R.color.banner_accent_attention_normal,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_background_normal,
                com.android.settingslib.widget.theme.R.color
                        .settingslib_expressive_button_filled_content_normal);

        // Corresponds to the enum value of R.attr.attentionLevel
        private final int mAttrValue;
        @ColorRes
        private final int mBackgroundColorResId;
        @ColorRes
        private final int mAccentColorResId;
        @ColorRes
        private final int mButtonBackgroundColorResId;
        @ColorRes
        private final int mButtonContentColorResId;

        AttentionLevel(
                int attrValue,
                @ColorRes int backgroundColorResId,
                @ColorRes int accentColorResId,
                @ColorRes int buttonBackgroundColorResId,
                @ColorRes int buttonContentColorResId) {
            mAttrValue = attrValue;
            mBackgroundColorResId = backgroundColorResId;
            mAccentColorResId = accentColorResId;
            mButtonBackgroundColorResId = buttonBackgroundColorResId;
            mButtonContentColorResId = buttonContentColorResId;
        }

        static AttentionLevel fromAttr(int attrValue) {
            for (AttentionLevel level : values()) {
                if (level.mAttrValue == attrValue) {
                    return level;
                }
            }
            throw new IllegalArgumentException();
        }

        public @ColorRes int getAccentColorResId() {
            return mAccentColorResId;
        }

        public @ColorRes int getBackgroundColorResId() {
            return mBackgroundColorResId;
        }

        public @ColorRes int getButtonBackgroundColorResId() {
            return mButtonBackgroundColorResId;
        }

        public @ColorRes int getButtonContentColorResId() {
            return mButtonContentColorResId;
        }
    }

    private static final String TAG = "BannerPreference";
    private static final boolean IS_AT_LEAST_S = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;

    private enum AnimationState {
        IDLE_VISIBLE,
        IDLE_HIDDEN,
        ANIMATING_IN,
        ANIMATING_OUT
    }

    private AnimationState mState = AnimationState.IDLE_VISIBLE;
    private BannerAnimationHelper mAnimationHelper;

    private final BannerMessagePreference.ButtonInfo mPositiveButtonInfo =
            new BannerMessagePreference.ButtonInfo();
    private final BannerMessagePreference.ButtonInfo mNegativeButtonInfo =
            new BannerMessagePreference.ButtonInfo();
    private final BannerMessagePreference.DismissButtonInfo mDismissButtonInfo =
            new BannerMessagePreference.DismissButtonInfo();

    // Default attention level is High.
    @NonNull
    private AttentionLevel mAttentionLevel = AttentionLevel.HIGH;
    @Nullable
    private CharSequence mSubtitle;
    @Nullable
    private CharSequence mHeader;
    private int mButtonOrientation;
    @Nullable
    private ResolutionAnimator.Data mResolutionData;

    public BannerMessagePreference(@NonNull Context context) {
        super(context);
        init(context, null /* attrs */);
    }

    public BannerMessagePreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs);
    }

    public BannerMessagePreference(
            @NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs);
    }

    public BannerMessagePreference(
            @NonNull Context context,
            @Nullable AttributeSet attrs,
            int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        init(context, attrs);
    }

    private void init(@NonNull Context context, @Nullable AttributeSet attrs) {
        setSelectable(false);
        int resId = SettingsThemeHelper.isExpressiveTheme(context)
                ? R.layout.settingslib_expressive_banner_message
                : R.layout.settingslib_banner_message;
        setLayoutResource(resId);

        if (IS_AT_LEAST_S && attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs,
                    R.styleable.BannerMessagePreference);
            int mAttentionLevelValue = a.getInt(
                    R.styleable.BannerMessagePreference_attentionLevel, 0);
            mAttentionLevel = AttentionLevel.fromAttr(mAttentionLevelValue);
            mSubtitle = a.getString(R.styleable.BannerMessagePreference_subtitle);
            mHeader = a.getString(R.styleable.BannerMessagePreference_bannerHeader);
            mButtonOrientation = a.getInt(R.styleable.BannerMessagePreference_buttonOrientation,
                    LinearLayout.HORIZONTAL);
            a.recycle();
        }
    }

    /**
     * Called by the Group (or internal logic) to request expansion.
     */
    public void signalExpand() {
        if (mState == AnimationState.ANIMATING_IN) {
            return;
        }

        if (mState == AnimationState.IDLE_VISIBLE && mAnimationHelper != null) {
            return;
        }

        mState = AnimationState.ANIMATING_IN;
        setVisible(true);
    }

    /**
     * Called by the Group to request collapse.
     */
    public void animateDismiss() {
        signalCollapse(true, null);
    }

    /**
     * Public API to manually trigger the collapse animation.
     * Replaces 'signalCollapse'.
     */
    public void animateDismiss(@Nullable Runnable onAnimationFinished) {
        signalCollapse(true, onAnimationFinished);
    }

    /**
     * Requests a collapse animation with optional data removal.
     *
     * @param removeData          If true, calls setVisible(false) on the preference when animation
     *                            ends.
     * @param onAnimationFinished Callback to run when the animation completes.
     */
    public void signalCollapse(boolean removeData, @Nullable Runnable onAnimationFinished) {
        if (mState == AnimationState.IDLE_HIDDEN || mState == AnimationState.ANIMATING_OUT) {
            if (onAnimationFinished != null) {
                onAnimationFinished.run();
            }
            return;
        }

        if (mAnimationHelper == null || !isVisible()) {
            finalizeCollapse(true, onAnimationFinished);
            return;
        }

        mState = AnimationState.ANIMATING_OUT;
        mAnimationHelper.animate(false, () -> {
            finalizeCollapse(removeData, onAnimationFinished);
            return null;
        });
    }

    /**
     * Consolidated state cleanup to prevent code duplication.
     */
    private void finalizeCollapse(boolean removeData, @Nullable Runnable callback) {
        mState = AnimationState.IDLE_HIDDEN;

        if (removeData) {
            setVisible(false);
        }

        if (callback != null) {
            callback.run();
        }
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        bindViews(holder);

        View bannerView = holder.findViewById(R.id.banner_background);
        View contentView = holder.findViewById(R.id.banner_content);

        if (bannerView == null || contentView == null) {
            return;
        }

        // Cancel any lingering animations on a recycled view
        Object oldTag = bannerView.getTag();
        if (oldTag instanceof BannerAnimationHelper zombieHelper) {
            zombieHelper.cancel();
        }

        // Ensure recycled views start from a clean transformation state
        bannerView.setScaleX(1f);
        bannerView.setScaleY(1f);

        // Initialize New Helper
        mAnimationHelper = new BannerAnimationHelper(getContext(), bannerView, contentView);
        // Tag the view to track the helper
        bannerView.setTag(mAnimationHelper);

        switch (mState) {
            case ANIMATING_IN:
                mAnimationHelper.animate(true, () -> {
                    mState = AnimationState.IDLE_VISIBLE;
                    return kotlin.Unit.INSTANCE;
                });
                break;
            case ANIMATING_OUT:
                bannerView.setVisibility(View.VISIBLE);
                mAnimationHelper.animate(false, () -> {
                    mState = AnimationState.IDLE_HIDDEN;
                    setVisible(false);
                    return kotlin.Unit.INSTANCE;
                });
                break;
            case IDLE_VISIBLE:
            default:
                resetViewToIdle(bannerView, contentView);
                break;
        }
    }

    /**
     * Helper to force the view back to a normal, visible state.
     * Useful when scrolling back to an item that should be fully expanded.
     */
    private void resetViewToIdle(View bannerView, View contentView) {
        bannerView.setVisibility(View.VISIBLE);
        contentView.setAlpha(1f);
        contentView.setTranslationY(0f);
        bannerView.setScaleX(1f);

        ViewGroup.LayoutParams params = bannerView.getLayoutParams();
        params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        params.width = ViewGroup.LayoutParams.MATCH_PARENT;

        if (params instanceof ViewGroup.MarginLayoutParams marginParams) {
            marginParams.leftMargin = 0;
            marginParams.rightMargin = 0;
        }
        bannerView.setLayoutParams(params);
    }

    @Override
    public void onDetached() {
        super.onDetached();
        if (mAnimationHelper != null) {
            mAnimationHelper.cancel();
            mAnimationHelper = null;
        }
    }

    private void bindViews(PreferenceViewHolder holder) {
        final Context context = getContext();
        final Resources resources = context.getResources();

        final TextView titleView = (TextView) holder.findViewById(R.id.banner_title);
        CharSequence title = getTitle();
        if (titleView != null) {
            titleView.setText(title);
            titleView.setVisibility(title == null ? View.GONE : View.VISIBLE);
        }

        final TextView summaryView = (TextView) holder.findViewById(R.id.banner_summary);
        if (summaryView != null) {
            summaryView.setText(getSummary());
            summaryView.setVisibility(TextUtils.isEmpty(getSummary()) ? View.GONE : View.VISIBLE);
        }

        mPositiveButtonInfo.mButton = (Button) holder.findViewById(R.id.banner_positive_btn);
        mNegativeButtonInfo.mButton = (Button) holder.findViewById(R.id.banner_negative_btn);

        final Resources.Theme theme = context.getTheme();
        @ColorInt final int accentColor =
                resources.getColor(mAttentionLevel.getAccentColorResId(), theme);

        final ImageView iconView = (ImageView) holder.findViewById(R.id.banner_icon);
        if (iconView != null) {
            Drawable icon = getIcon();

            if (icon == null && SettingsThemeHelper.isExpressiveTheme(context)) {
                iconView.setVisibility(View.GONE);
            } else {
                iconView.setVisibility(View.VISIBLE);
                iconView.setImageDrawable(
                        icon == null ? context.getDrawable(R.drawable.ic_warning) : icon);
                if (mAttentionLevel != AttentionLevel.NORMAL
                        && !SettingsThemeHelper.isExpressiveTheme(context)) {
                    iconView.setColorFilter(
                            new PorterDuffColorFilter(accentColor, PorterDuff.Mode.SRC_IN));
                }
            }
        }

        if (IS_AT_LEAST_S) {
            @ColorInt final int backgroundColor =
                    resources.getColor(mAttentionLevel.getBackgroundColorResId(), theme);

            ColorStateList btnBackgroundColor =
                    resources.getColorStateList(
                            mAttentionLevel.getButtonBackgroundColorResId(), theme);
            ColorStateList btnStrokeColor =
                    mAttentionLevel == AttentionLevel.NORMAL
                            ? resources.getColorStateList(
                            R.color.settingslib_banner_outline_button_stroke_normal, theme)
                            : btnBackgroundColor;
            ColorStateList filledBtnTextColor =
                    resources.getColorStateList(
                            mAttentionLevel.getButtonContentColorResId(), theme);
            ColorStateList outlineBtnTextColor =
                    mAttentionLevel == AttentionLevel.NORMAL
                            ? btnBackgroundColor
                            : resources.getColorStateList(
                                    R.color.settingslib_banner_outline_button_content, theme);

            holder.setDividerAllowedAbove(false);
            holder.setDividerAllowedBelow(false);
            View backgroundView = holder.findViewById(R.id.banner_background);
            if (backgroundView != null && !SettingsThemeHelper.isExpressiveTheme(context)) {
                backgroundView.getBackground().setTint(backgroundColor);
            }

            mPositiveButtonInfo.mColor = accentColor;
            mNegativeButtonInfo.mColor = accentColor;
            mPositiveButtonInfo.mBackgroundColor = btnBackgroundColor;
            mPositiveButtonInfo.mTextColor = filledBtnTextColor;
            mNegativeButtonInfo.mStrokeColor = btnStrokeColor;
            mNegativeButtonInfo.mTextColor = outlineBtnTextColor;

            mDismissButtonInfo.mButton = (ImageButton) holder.findViewById(R.id.banner_dismiss_btn);
            mDismissButtonInfo.setUpButton();

            final TextView subtitleView = (TextView) holder.findViewById(R.id.banner_subtitle);
            if (subtitleView != null) {
                subtitleView.setText(mSubtitle);
                subtitleView.setVisibility(mSubtitle == null ? View.GONE : View.VISIBLE);
            }

            TextView headerView = (TextView) holder.findViewById(R.id.banner_header);
            if (headerView != null) {
                headerView.setText(mHeader);
                headerView.setVisibility(TextUtils.isEmpty(mHeader) ? View.GONE : View.VISIBLE);
            }
        } else {
            holder.setDividerAllowedAbove(true);
            holder.setDividerAllowedBelow(true);
        }

        mPositiveButtonInfo.setUpButton();
        mNegativeButtonInfo.setUpButton();
        View buttonFrame = holder.findViewById(R.id.banner_buttons_frame);
        if (buttonFrame != null) {
            buttonFrame.setVisibility(
                    mPositiveButtonInfo.shouldBeVisible() || mNegativeButtonInfo.shouldBeVisible()
                            ? View.VISIBLE : View.GONE);

            LinearLayout linearLayout = (LinearLayout) buttonFrame;
            if (mButtonOrientation != linearLayout.getOrientation()) {
                int childCount = linearLayout.getChildCount();
                //reverse the order of the buttons
                for (int i = childCount - 1; i >= 0; i--) {
                    View child = linearLayout.getChildAt(i);
                    linearLayout.removeViewAt(i);
                    linearLayout.addView(child);
                }
                linearLayout.setOrientation(mButtonOrientation);
            }
        }

        View buttonSpace = holder.findViewById(R.id.banner_button_space);
        if (buttonSpace != null) {
            if (mPositiveButtonInfo.shouldBeVisible() && mNegativeButtonInfo.shouldBeVisible()) {
                buttonSpace.setVisibility(View.VISIBLE);
            } else {
                buttonSpace.setVisibility(View.GONE);
            }
        }

        if (mResolutionData != null) {
            new ResolutionAnimator(mResolutionData, holder).startResolutionAnimation();
        } else {
            ResolutionAnimator.resetBannerState(holder);
        }
    }

    /**
     * Sets the visibility state of the positive button.
     */
    @NonNull
    public BannerMessagePreference setPositiveButtonVisible(boolean isVisible) {
        if (isVisible != mPositiveButtonInfo.mIsVisible) {
            mPositiveButtonInfo.mIsVisible = isVisible;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the visibility state of the negative button.
     */
    @NonNull
    public BannerMessagePreference setNegativeButtonVisible(boolean isVisible) {
        if (isVisible != mNegativeButtonInfo.mIsVisible) {
            mNegativeButtonInfo.mIsVisible = isVisible;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the visibility state of the dismiss button.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    @NonNull
    public BannerMessagePreference setDismissButtonVisible(boolean isVisible) {
        if (isVisible != mDismissButtonInfo.mIsVisible) {
            mDismissButtonInfo.mIsVisible = isVisible;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the enabled state of the positive button.
     */
    @NonNull
    public BannerMessagePreference setPositiveButtonEnabled(boolean isEnabled) {
        if (isEnabled != mPositiveButtonInfo.mIsEnabled) {
            mPositiveButtonInfo.mIsEnabled = isEnabled;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the enabled state of the negative button.
     */
    @NonNull
    public BannerMessagePreference setNegativeButtonEnabled(boolean isEnabled) {
        if (isEnabled != mNegativeButtonInfo.mIsEnabled) {
            mNegativeButtonInfo.mIsEnabled = isEnabled;
            notifyChanged();
        }
        return this;
    }

    /**
     * Registers a callback to be invoked when positive button is clicked.
     */
    @NonNull
    public BannerMessagePreference setPositiveButtonOnClickListener(
            @Nullable View.OnClickListener listener) {
        if (listener != mPositiveButtonInfo.mListener) {
            mPositiveButtonInfo.mListener = listener;
            notifyChanged();
        }
        return this;
    }

    /**
     * Registers a callback to be invoked when negative button is clicked.
     */
    @NonNull
    public BannerMessagePreference setNegativeButtonOnClickListener(
            @Nullable View.OnClickListener listener) {
        if (listener != mNegativeButtonInfo.mListener) {
            mNegativeButtonInfo.mListener = listener;
            notifyChanged();
        }
        return this;
    }

    /**
     * Registers a callback to be invoked when the dismiss button is clicked.
     * <p>
     * By default, the banner will automatically animate a collapse transition
     * before invoking the listener.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    @NonNull
    public BannerMessagePreference setDismissButtonOnClickListener(
            @Nullable View.OnClickListener listener) {
        return setDismissButtonOnClickListener(listener, true);
    }

    /**
     * Registers a callback to be invoked when the dismiss button is clicked.
     *
     * @param listener     The callback that will run.
     * @param autoCollapse If true, the banner animates away BEFORE calling the listener.
     *                     If false, the banner stays visible, and the listener must
     *                     manually call {@link #animateDismiss(Runnable)} to remove it.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    @NonNull
    public BannerMessagePreference setDismissButtonOnClickListener(
            @Nullable View.OnClickListener listener, boolean autoCollapse) {
        if (listener != mDismissButtonInfo.mUserCallback) {
            mDismissButtonInfo.mUserCallback = listener;

            if (listener != null) {
                mDismissButtonInfo.mListener = v -> {
                    v.setEnabled(false);
                    if (autoCollapse) {
                        animateDismiss(() -> listener.onClick(v));
                    } else {
                        listener.onClick(v);
                    }
                };
            } else {
                mDismissButtonInfo.mListener = null;
            }
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the text to be displayed in positive button.
     */
    @NonNull
    public BannerMessagePreference setPositiveButtonText(@StringRes int textResId) {
        return setPositiveButtonText(getContext().getString(textResId));
    }

    /**
     * Sets the text to be displayed in positive button.
     */
    @NonNull
    public BannerMessagePreference setPositiveButtonText(
            @Nullable CharSequence positiveButtonText) {
        if (!TextUtils.equals(positiveButtonText, mPositiveButtonInfo.mText)) {
            mPositiveButtonInfo.mText = positiveButtonText;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the text to be displayed in negative button.
     */
    @NonNull
    public BannerMessagePreference setNegativeButtonText(@StringRes int textResId) {
        return setNegativeButtonText(getContext().getString(textResId));
    }

    /**
     * Sets the text to be displayed in negative button.
     */
    @NonNull
    public BannerMessagePreference setNegativeButtonText(
            @Nullable CharSequence negativeButtonText) {
        if (!TextUtils.equals(negativeButtonText, mNegativeButtonInfo.mText)) {
            mNegativeButtonInfo.mText = negativeButtonText;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets button orientation.
     */
    @NonNull
    public BannerMessagePreference setButtonOrientation(int orientation) {
        if (!SettingsThemeHelper.isExpressiveTheme(getContext())) {
            return this;
        }

        if (mButtonOrientation != orientation) {
            mButtonOrientation = orientation;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the subtitle.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    @NonNull
    public BannerMessagePreference setSubtitle(@StringRes int textResId) {
        return setSubtitle(getContext().getString(textResId));
    }

    /**
     * Sets the subtitle.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    @NonNull
    public BannerMessagePreference setSubtitle(@Nullable CharSequence subtitle) {
        if (!TextUtils.equals(subtitle, mSubtitle)) {
            mSubtitle = subtitle;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the header.
     */
    @NonNull
    public BannerMessagePreference setHeader(@StringRes int textResId) {
        return setHeader(getContext().getString(textResId));
    }

    /**
     * Sets the header.
     */
    @NonNull
    public BannerMessagePreference setHeader(@Nullable CharSequence header) {
        if (!SettingsThemeHelper.isExpressiveTheme(getContext())) {
            return this;
        }

        if (!TextUtils.equals(header, mHeader)) {
            mHeader = header;
            notifyChanged();
        }
        return this;
    }

    /**
     * Plays a resolution animation, showing the given message.
     */
    @NonNull
    public BannerMessagePreference showResolutionAnimation(
            @NonNull CharSequence resolutionMessage,
            @NonNull ResolutionCompletedCallback onCompletionCallback) {
        if (!SettingsThemeHelper.isExpressiveTheme(getContext())) {
            return this;
        }
        ResolutionAnimator.Data resolutionData =
                new ResolutionAnimator.Data(resolutionMessage, onCompletionCallback);
        if (!Objects.equals(mResolutionData, resolutionData)) {
            mResolutionData = resolutionData;
            notifyChanged();
        }
        return this;
    }

    /**
     * Removes the resolution animation from this preference.
     *
     * <p>Should be called after the resolution animation completes if this preference will be
     * reused. Otherwise the resolution animation will be played everytime this preference is
     * displayed.
     */
    @NonNull
    public BannerMessagePreference clearResolutionAnimation() {
        if (!SettingsThemeHelper.isExpressiveTheme(getContext())) {
            return this;
        }
        if (mResolutionData != null) {
            mResolutionData = null;
            notifyChanged();
        }
        return this;
    }

    /**
     * Sets the attention level. This will update the color theme of the preference.
     */
    @NonNull
    public BannerMessagePreference setAttentionLevel(@NonNull AttentionLevel attentionLevel) {
        if (attentionLevel == mAttentionLevel) {
            return this;
        }

        mAttentionLevel = attentionLevel;
        notifyChanged();
        return this;
    }

    static class ButtonInfo {
        @Nullable
        private Button mButton;
        @Nullable
        private CharSequence mText;
        @Nullable
        private View.OnClickListener mListener;
        private boolean mIsVisible = true;
        private boolean mIsEnabled = true;
        @ColorInt
        private int mColor;
        @Nullable
        private ColorStateList mBackgroundColor;
        @Nullable
        private ColorStateList mStrokeColor;
        @Nullable
        private ColorStateList mTextColor;

        void setUpButton() {
            if (mButton == null) {
                return;
            }

            mButton.setText(mText);
            mButton.setOnClickListener(mListener);
            mButton.setEnabled(mIsEnabled);

            MaterialButton btn = null;
            if (mButton instanceof MaterialButton) {
                btn = (MaterialButton) mButton;
            }

            if (IS_AT_LEAST_S) {
                if (btn != null && SettingsThemeHelper.isExpressiveTheme(btn.getContext())) {
                    if (mBackgroundColor != null) {
                        btn.setBackgroundTintList(mBackgroundColor);
                    }
                    if (mStrokeColor != null) {
                        btn.setStrokeColor(mStrokeColor);
                    }
                    if (mTextColor != null) {
                        btn.setTextColor(mTextColor);
                    }
                } else {
                    mButton.setTextColor(mColor);
                }
            }

            if (shouldBeVisible()) {
                mButton.setVisibility(View.VISIBLE);
            } else {
                mButton.setVisibility(View.GONE);
            }
        }

        /**
         * By default, two buttons are visible.
         * If user didn't set a text for a button, then it should not be shown.
         */
        private boolean shouldBeVisible() {
            return mIsVisible && (!TextUtils.isEmpty(mText));
        }
    }

    static class DismissButtonInfo {
        @Nullable
        private ImageButton mButton;
        @Nullable
        private View.OnClickListener mListener;
        @Nullable
        private View.OnClickListener mUserCallback;
        private boolean mIsVisible = true;

        void setUpButton() {
            if (mButton == null) {
                return;
            }

            mButton.setOnClickListener(mListener);
            if (shouldBeVisible()) {
                mButton.setVisibility(View.VISIBLE);
            } else {
                mButton.setVisibility(View.GONE);
            }
        }

        /**
         * By default, dismiss button is visible if it has a click listener.
         */
        private boolean shouldBeVisible() {
            return mIsVisible && (mListener != null);
        }
    }
}
