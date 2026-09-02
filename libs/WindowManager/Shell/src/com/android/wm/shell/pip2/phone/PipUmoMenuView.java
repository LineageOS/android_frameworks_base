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

package com.android.wm.shell.pip2.phone;

import static com.android.wm.shell.pip2.phone.PhonePipMenuController.MENU_STATE_FULL;
import static com.android.wm.shell.pip2.phone.PhonePipMenuController.MENU_STATE_NONE;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Trace;
import android.util.Size;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;

import com.android.internal.graphics.ColorUtils;
import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.R;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.pip.PipUiEventLogger;
import com.android.wm.shell.protolog.ShellProtoLogGroup;
import com.android.wm.shell.shared.animation.Interpolators;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * UMO PiP menu view.
 */
public class PipUmoMenuView extends PipMenuView {

    private static final String TAG = "PipUmoMenuView";
    private static final int ANIMATION_HIDE_DURATION_MS = 125;
    private static final float MENU_BACKGROUND_ALPHA = 0.54f;

    private Drawable mBackgroundDrawable;
    private View mBackground;
    private View mMenuContainer;
    private View mDismissButton;
    private View mSettingsButton;
    private View mExpandButton;
    private LinearLayout mBottomActionsContainer;
    private LinearLayout mExtraActionsGroup;
    private PipMenuActionView mPrimaryActionView;
    private MediaScrubberView mScrubberView;

    @Nullable
    private List<RemoteAction> mActions;
    private RemoteAction mPrimaryAction;
    @Nullable
    private MediaMetadata mMetadata;
    @Nullable
    private PlaybackState mPlaybackState;
    private Rect mBounds;

    private final List<PipMenuActionView> mSecondaryActionViews = new ArrayList<>();

    private AnimatorSet mMenuAnimator;
    private final PipUmoMenuSpec mMenuSpec = new PipUmoMenuSpec();

    private ValueAnimator.AnimatorUpdateListener mMenuBgUpdateListener =
            animation -> {
                final float alpha = (float) animation.getAnimatedValue();
                mBackgroundDrawable.setAlpha((int) (MENU_BACKGROUND_ALPHA * alpha * 255));
            };

    public PipUmoMenuView(Context context, PhonePipMenuController controller,
            ShellExecutor mainExecutor, Handler mainHandler, PipUiEventLogger pipUiEventLogger) {
        super(context, controller, mainExecutor, mainHandler, pipUiEventLogger);

        inflate(context, R.layout.pip_umo_menu, this);

        mBackgroundDrawable = mContext.getDrawable(R.drawable.pip_menu_background);
        mBackgroundDrawable.setAlpha(0);
        mBackground = findViewById(R.id.background);
        mBackground.setBackground(mBackgroundDrawable);

        mMenuContainer = findViewById(R.id.menu_container);
        mMenuContainer.setAlpha(0);

        mDismissButton = findViewById(R.id.dismiss);
        mDismissButton.setAlpha(0);
        mDismissButton.setOnClickListener(v -> {
            if (v.getAlpha() != 0) {
                dismissPip();
            }
        });

        mSettingsButton = findViewById(R.id.settings);
        mSettingsButton.setAlpha(0);
        mSettingsButton.setOnClickListener(v -> {
            if (v.getAlpha() != 0) {
                showSettings();
            }
        });

        mExpandButton = findViewById(R.id.expand_button);
        mExpandButton.setAlpha(0);
        mExpandButton.setOnClickListener(v -> {
            if (mMenuContainer.getAlpha() != 0) {
                expandPip();
            }
        });

        mBottomActionsContainer = findViewById(R.id.bottom_actions_container);
        mBottomActionsContainer.setAlpha(0);
        mExtraActionsGroup = findViewById(R.id.extra_actions_group);
        mPrimaryActionView = findViewById(R.id.primary_action);

        mScrubberView = new MediaScrubberView(context, mainHandler);
    }

    @Override
    public void showMenu(int menuState, Rect bounds, boolean allowMenuTimeout,
            boolean resizeMenuOnShow, boolean withDelay) {
        mAllowMenuTimeout = allowMenuTimeout;
        mBounds = bounds;
        updateBottomRowLayout(/* rebuildViews= */ false);
        mMenuContainer.setVisibility(View.VISIBLE);
        mDismissButton.setVisibility(View.VISIBLE);
        mSettingsButton.setVisibility(View.VISIBLE);
        mBottomActionsContainer.setVisibility(View.VISIBLE);
        mExpandButton.setVisibility(View.VISIBLE);
        if (mMenuState != menuState) {
            cancelDelayedHide();
            if (mMenuAnimator != null) {
                mMenuAnimator.cancel();
            }
            mMenuAnimator = new AnimatorSet();
            ObjectAnimator menuAnim = ObjectAnimator.ofFloat(mMenuContainer, View.ALPHA,
                    mMenuContainer.getAlpha(), 1f);
            menuAnim.addUpdateListener(mMenuBgUpdateListener);
            ObjectAnimator dismissAnim = ObjectAnimator.ofFloat(mDismissButton, View.ALPHA,
                    mDismissButton.getAlpha(), 1f);
            ObjectAnimator settingsAnim = ObjectAnimator.ofFloat(mSettingsButton, View.ALPHA,
                    mSettingsButton.getAlpha(), 1f);
            ObjectAnimator actionsAnim = ObjectAnimator.ofFloat(mBottomActionsContainer, View.ALPHA,
                    mBottomActionsContainer.getAlpha(), 1f);
            ObjectAnimator expandAnim = ObjectAnimator.ofFloat(mExpandButton, View.ALPHA,
                    mExpandButton.getAlpha(), 1f);

            if (menuState == MENU_STATE_FULL) {
                mMenuAnimator.playTogether(menuAnim, dismissAnim, settingsAnim, actionsAnim,
                        expandAnim);
            }

            mMenuAnimator.setInterpolator(Interpolators.ALPHA_IN);
            mMenuAnimator.setDuration(ANIMATION_HIDE_DURATION_MS);
            mMenuAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    notifyMenuStateChangeFinish(menuState);
                    if (allowMenuTimeout) {
                        repostDelayedHide(INITIAL_DISMISS_DELAY);
                    }
                    Trace.endAsyncSection(TRACE_SECTION_NAME_SHOW_MENU, TRACE_COOKIE_SHOW_MENU);
                }
            });

            Trace.beginAsyncSection(TRACE_SECTION_NAME_SHOW_MENU, TRACE_COOKIE_SHOW_MENU);
            if (withDelay) {
                notifyMenuStateChangeStart(menuState, resizeMenuOnShow, () -> {
                    mMenuAnimator.setStartDelay(MENU_SHOW_ON_EXPAND_START_DELAY);
                    setVisibility(VISIBLE);
                    mMenuAnimator.start();
                });
            } else {
                notifyMenuStateChangeStart(menuState, resizeMenuOnShow, null);
                setVisibility(VISIBLE);
                mMenuAnimator.start();
            }
        } else {
            if (allowMenuTimeout) {
                repostDelayedHide(POST_INTERACTION_DISMISS_DELAY);
            }
        }
    }

    @Override
    public void hideMenu(Runnable animationFinishedRunnable, boolean notifyMenuVisibility,
            boolean resize, @AnimationType int animationType) {
        if (mMenuState != MENU_STATE_NONE) {
            cancelDelayedHide();
            if (notifyMenuVisibility) {
                notifyMenuStateChangeStart(MENU_STATE_NONE, resize, null);
            }

            if (animationType == ANIM_TYPE_NONE) {
                fadeOutMenu();
                mBackgroundDrawable.setAlpha(0);
                if (hasOverlayActions()) {
                    setVisibility(VISIBLE);
                } else {
                    setVisibility(GONE);
                }
                if (notifyMenuVisibility) {
                    notifyMenuStateChangeFinish(MENU_STATE_NONE);
                }
                if (animationFinishedRunnable != null) {
                    animationFinishedRunnable.run();
                }
                return;
            }

            mMenuAnimator = new AnimatorSet();
            ObjectAnimator menuAnim = ObjectAnimator.ofFloat(mMenuContainer, View.ALPHA,
                    mMenuContainer.getAlpha(), 0f);
            menuAnim.addUpdateListener(mMenuBgUpdateListener);
            ObjectAnimator dismissAnim = ObjectAnimator.ofFloat(mDismissButton, View.ALPHA,
                    mDismissButton.getAlpha(), 0f);
            ObjectAnimator settingsAnim = ObjectAnimator.ofFloat(mSettingsButton, View.ALPHA,
                    mSettingsButton.getAlpha(), 0f);
            ObjectAnimator actionsAnim = ObjectAnimator.ofFloat(mBottomActionsContainer, View.ALPHA,
                    mBottomActionsContainer.getAlpha(), 0f);
            ObjectAnimator expandAnim = ObjectAnimator.ofFloat(mExpandButton, View.ALPHA,
                    mExpandButton.getAlpha(), 0f);

            mMenuAnimator.playTogether(menuAnim, dismissAnim, settingsAnim, actionsAnim,
                    expandAnim);
            mMenuAnimator.setInterpolator(Interpolators.ALPHA_OUT);
            mMenuAnimator.setDuration(getFadeOutDuration(animationType));
            mMenuAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (hasOverlayActions()) {
                        setVisibility(VISIBLE);
                        mMenuContainer.setAlpha(0f);
                        mDismissButton.setAlpha(0f);
                        mSettingsButton.setAlpha(0f);
                        mBottomActionsContainer.setAlpha(0f);
                        mExpandButton.setAlpha(0f);
                        mMenuContainer.setVisibility(View.GONE);
                        mDismissButton.setVisibility(View.GONE);
                        mSettingsButton.setVisibility(View.GONE);
                        mBottomActionsContainer.setVisibility(View.GONE);
                        mExpandButton.setVisibility(View.GONE);
                    } else {
                        setVisibility(GONE);
                    }
                    if (notifyMenuVisibility) {
                        notifyMenuStateChangeFinish(MENU_STATE_NONE);
                    }
                    if (animationFinishedRunnable != null) {
                        animationFinishedRunnable.run();
                    }
                }
            });
            mMenuAnimator.start();
        }
    }

    private long getFadeOutDuration(@AnimationType int animationType) {
        switch (animationType) {
            case ANIM_TYPE_NONE:
                return 0;
            case ANIM_TYPE_HIDE:
                return ANIMATION_HIDE_DURATION_MS;
            case ANIM_TYPE_DISMISS:
                return mPipForceCloseDelay;
            default:
                throw new IllegalStateException("Invalid animation type " + animationType);
        }
    }

    @Override
    public void fadeOutMenu() {
        mMenuContainer.setAlpha(0f);
        mDismissButton.setAlpha(0f);
        mSettingsButton.setAlpha(0f);
        mBottomActionsContainer.setAlpha(0f);
        mExpandButton.setAlpha(0f);
        mMenuContainer.setVisibility(View.GONE);
        mDismissButton.setVisibility(View.GONE);
        mSettingsButton.setVisibility(View.GONE);
        mBottomActionsContainer.setVisibility(View.GONE);
        mExpandButton.setVisibility(View.GONE);
    }

    @Override
    public void setActions(Rect bounds, List<RemoteAction> actions,
            RemoteAction closeAction, RemoteAction primaryAction) {
        if (Objects.equals(mActions, actions)
                && Objects.equals(mPrimaryAction, primaryAction)
                && Objects.equals(mBounds, bounds)) {
            return;
        }
        mBounds = bounds;
        mActions = actions != null ? new ArrayList<>(actions) : null;
        mPrimaryAction = primaryAction;

        mSecondaryActionViews.clear();
        if (mActions != null) {
            List<RemoteAction> extraActions = mActions.stream()
                    .filter(a -> !Objects.equals(a, mPrimaryAction))
                    .collect(Collectors.toList());

            LayoutInflater inflater = LayoutInflater.from(mContext);
            for (RemoteAction action : extraActions) {
                PipMenuActionView actionView = (PipMenuActionView) inflater.inflate(
                        R.layout.pip2_menu_action, mExtraActionsGroup, false);
                bindAction(actionView, action);
                mSecondaryActionViews.add(actionView);
            }
        }

        if (mPrimaryAction != null) {
            bindAction(mPrimaryActionView, mPrimaryAction);
            mPrimaryActionView.setVisibility(View.VISIBLE);
        } else {
            mPrimaryActionView.setVisibility(View.GONE);
        }

        updateBottomRowLayout(/* rebuildViews= */ true);
    }

    private void updateMenuLayout(int width, int height) {
        float density = mContext.getResources().getDisplayMetrics().density;
        mMenuSpec.update(width, height, density);

        // Adjust visibility of Scrubber view
        if (mScrubberView != null) {
            boolean shouldShowScrubber = mController.getMediaController().hasActiveMediaSession()
                    && !hasOverlayActions()
                    && mMenuSpec.isScrubberVisible();
            int newVisibility = shouldShowScrubber ? View.VISIBLE : View.GONE;
            if (mScrubberView.getVisibility() != newVisibility) {
                mScrubberView.setVisibility(newVisibility);
            }
        }

        // Adjust layout parameters / gravity of the non-primary actions container
        // to achieve start/left alignment when required.
        if (mExtraActionsGroup != null) {
            int extraActionsVisibility = mMenuSpec.getMaxRegularActionsCount() == 0
                    ? View.GONE : View.VISIBLE;
            if (mExtraActionsGroup.getVisibility() != extraActionsVisibility) {
                mExtraActionsGroup.setVisibility(extraActionsVisibility);
            }

            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) mExtraActionsGroup.getLayoutParams();
            int expectedGravity = Gravity.START | Gravity.CENTER_VERTICAL;

            mExtraActionsGroup.setGravity(expectedGravity);

            // Keep width = 0 and weight = 1 to ensure the primary action is
            // always at the bottom right corner.
            if (lp.width != 0 || lp.weight != 1f) {
                lp.width = 0;
                lp.weight = 1f;
                mExtraActionsGroup.setLayoutParams(lp);
            }
        }

        // Adjust gravity of the bottom actions container to center primary action if needed.
        if (mBottomActionsContainer != null) {
            int expectedContainerGravity = mMenuSpec.isPrimaryActionCentered()
                    ? (Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM)
                    : Gravity.BOTTOM;
            mBottomActionsContainer.setGravity(expectedContainerGravity);
        }

        // Adjust marginEnd of the primary action view based on centering to keep it centered.
        if (mPrimaryActionView != null) {
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) mPrimaryActionView.getLayoutParams();
            int expectedMarginEnd = mMenuSpec.isPrimaryActionCentered()
                    ? 0
                    : getResources().getDimensionPixelSize(R.dimen.pip_action_padding);
            if (lp.getMarginEnd() != expectedMarginEnd) {
                lp.setMarginEnd(expectedMarginEnd);
                mPrimaryActionView.setLayoutParams(lp);
            }
        }
    }

    private void updateBottomRowLayout(boolean rebuildViews) {
        if (hasOverlayActions()) {
            mBottomActionsContainer.setVisibility(View.GONE);
            return;
        }
        mBottomActionsContainer.setVisibility(View.VISIBLE);

        if (mBounds != null) {
            float density = mContext.getResources().getDisplayMetrics().density;
            mMenuSpec.update(mBounds.width(), mBounds.height(), density);
        }

        boolean isScrubberVisible = calculateIsScrubberVisible();
        boolean scrubberVisibilityChanged = mScrubberView != null
                && (mScrubberView.getVisibility() == View.VISIBLE) != isScrubberVisible;

        if (isScrubberVisible) {
            mScrubberView.setDuration(mMetadata != null
                    ? mMetadata.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0);
            mScrubberView.setPlaybackState(mPlaybackState);
        }

        if (rebuildViews || scrubberVisibilityChanged) {
            mExtraActionsGroup.removeAllViews();

            int maxRegularActions = mMenuSpec.getMaxRegularActionsCount();
            List<PipMenuActionView> visibleSecondaryViews = mSecondaryActionViews.stream()
                    .limit(maxRegularActions)
                    .collect(Collectors.toList());

            if (isScrubberVisible) {
                LinearLayout.LayoutParams scrubberLp = new LinearLayout.LayoutParams(0,
                        getResources().getDimensionPixelSize(R.dimen.pip_umo_seekbar_height), 1f);

                if (visibleSecondaryViews.isEmpty()) {
                    mExtraActionsGroup.addView(mScrubberView, scrubberLp);
                } else if (visibleSecondaryViews.size() == 1) {
                    mExtraActionsGroup.addView(visibleSecondaryViews.get(0));
                    mExtraActionsGroup.addView(mScrubberView, scrubberLp);
                } else {
                    // For 2+ extra actions: [First] [Scrubber] [Rest...]
                    mExtraActionsGroup.addView(visibleSecondaryViews.get(0));
                    mExtraActionsGroup.addView(mScrubberView, scrubberLp);
                    for (int i = 1; i < visibleSecondaryViews.size(); i++) {
                        mExtraActionsGroup.addView(visibleSecondaryViews.get(i));
                    }
                }
            } else {
                for (PipMenuActionView actionView : visibleSecondaryViews) {
                    mExtraActionsGroup.addView(actionView);
                }
            }
        }

        if (mBounds != null) {
            updateMenuLayout(mBounds.width(), mBounds.height());
        }
    }

    private boolean calculateIsScrubberVisible() {
        if (hasOverlayActions()) {
            return false;
        }
        if (mBounds == null) {
            return false;
        }
        float density = mContext.getResources().getDisplayMetrics().density;
        mMenuSpec.update(mBounds.width(), mBounds.height(), density);
        return mController.getMediaController().hasActiveMediaSession()
                && mMenuSpec.isScrubberVisible();
    }

    @Override
    public void onMediaMetadataChanged(@Nullable MediaMetadata metadata) {
        mMetadata = metadata;
        updateBottomRowLayout(/* rebuildViews= */ false);
    }

    @Override
    public void onPlaybackStateChanged(@Nullable PlaybackState state) {
        mPlaybackState = state;
        updateBottomRowLayout(/* rebuildViews= */ false);
    }

    private void bindAction(PipMenuActionView actionView, RemoteAction action) {
        final int iconType = action.getIcon().getType();
        if (iconType == Icon.TYPE_URI || iconType == Icon.TYPE_URI_ADAPTIVE_BITMAP) {
            actionView.setImageDrawable(null);
        } else {
            action.getIcon().loadDrawableAsync(mContextForUser, d -> {
                if (d != null) {
                    if (actionView == mPrimaryActionView) {
                        // Tint primary action icon based on dynamic contrast check.
                        int accentColor = getThemeColor(android.R.attr.colorAccent);
                        int defaultIconColor = 0xFF1C1C17;
                        int opaqueIconColor = defaultIconColor | 0xFF000000;
                        int opaqueBgColor = accentColor | 0xFF000000;
                        double contrast = ColorUtils.calculateContrast(
                                opaqueIconColor, opaqueBgColor);
                        int finalIconColor;
                        if (contrast < 3.0) {
                            boolean isBgLight = ColorUtils.calculateLuminance(opaqueBgColor) > 0.5;
                            finalIconColor = isBgLight ? defaultIconColor : Color.WHITE;
                        } else {
                            finalIconColor = defaultIconColor;
                        }
                        d.setTint(finalIconColor);
                    } else {
                        d.setTint(Color.WHITE);
                    }
                    actionView.setImageDrawable(d);
                }
            }, mMainHandler);
        }
        actionView.setContentDescription(action.getContentDescription());
        if (action.isEnabled()) {
            actionView.setOnClickListener(v -> {
                if (mBottomActionsContainer.getAlpha() != 0) {
                    onActionClicked(action.getActionIntent());
                }
            });
        }
        actionView.setEnabled(action.isEnabled());
        actionView.setAlpha(action.isEnabled() ? 1f : 0.54f);
    }

    private int getThemeColor(int attr) {
        try (TypedArray ta = mContext.obtainStyledAttributes(new int[]{attr})) {
            return ta.getColor(0, 0);
        }
    }

    private void onActionClicked(PendingIntent intent) {
        try {
            intent.send();
        } catch (PendingIntent.CanceledException e) {
            ProtoLog.w(ShellProtoLogGroup.WM_SHELL_PICTURE_IN_PICTURE,
                    "%s: Failed to send action, %s", TAG, e);
        }
    }

    @Override
    public Size getEstimatedMinMenuSize() {
        float density = mContext.getResources().getDisplayMetrics().density;
        boolean isLandscape = mBounds != null && mBounds.width() > mBounds.height();

        int extraActionsCount = 0;
        if (mActions != null) {
            extraActionsCount = (int) mActions.stream()
                    .filter(a -> !Objects.equals(a, mPrimaryAction))
                    .count();
        }

        int widthDp;
        if (isLandscape) {
            widthDp = PipUmoMenuSpec.BREAKPOINT_LANDSCAPE_MIN_WIDTH_DP;
        } else {
            if (extraActionsCount > 1) {
                widthDp = PipUmoMenuSpec.BREAKPOINT_PORTRAIT_MID_WIDTH_DP;
            } else {
                widthDp = PipUmoMenuSpec.BREAKPOINT_PORTRAIT_MIN_WIDTH_DP;
            }
        }

        int width = Math.round(widthDp * density);
        final int height = getResources().getDimensionPixelSize(R.dimen.pip_expand_action_size)
                + getResources().getDimensionPixelSize(R.dimen.pip_action_padding)
                + getResources().getDimensionPixelSize(R.dimen.pip_expand_container_edge_margin);
        return new Size(width, height);
    }
}
