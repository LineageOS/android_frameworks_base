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

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Trace;
import android.os.UserHandle;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.graphics.ColorUtils;
import com.android.wm.shell.R;
import com.android.wm.shell.common.pip.PipUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Overlay menu view that sits on top of standard or UMO menu views. It is shown conditionally based
 * on the presence of overlay actions in PictureInPictureParams.
 */
public class PipOverlayMenuView extends FrameLayout {

    private static final String TRACE_SECTION_SHOW_CTA = "PipOverlayMenu::showCta";

    private Button mPrimaryActionView;
    private LinearLayout mSecondaryActionsContainer;
    private boolean mHasOverlayActions = false;

    @Nullable private RemoteAction mPrimaryAction;
    private List<RemoteAction> mSecondaryActions = new ArrayList<>();
    private boolean mIsPrimaryPill = false;

    private Context mContextForUser;
    private Handler mMainHandler;

    public PipOverlayMenuView(@NonNull Context context) {
        super(context);
        initOverlay();
    }

    public PipOverlayMenuView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        initOverlay();
    }

    public PipOverlayMenuView(
            @NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initOverlay();
    }

    private void initOverlay() {
        Looper looper = Looper.myLooper();
        mMainHandler = new Handler(looper != null ? looper : Looper.getMainLooper());
        setContextForUser();
    }

    private void setContextForUser() {
        int userId = ActivityManager.getCurrentUser();
        Context context = getContext();
        if (context.getUserId() != userId) {
            try {
                mContextForUser = context.createPackageContextAsUser(context.getPackageName(),
                        Context.CONTEXT_RESTRICTED, new UserHandle(userId));
            } catch (PackageManager.NameNotFoundException e) {
                mContextForUser = context;
            }
        } else {
            mContextForUser = context;
        }
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        mPrimaryActionView = findViewById(R.id.primary_overlay_action);
        mSecondaryActionsContainer = findViewById(R.id.secondary_overlay_actions);

        // Attach listener to container size changes so that the primary action flips
        // between Icon and Text modes when the 284dp threshold is crossed.
        addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    int width = right - left;
                    int oldWidth = oldRight - oldLeft;
                    if (width != oldWidth) {
                        updateOverlayActions();
                    }
                });
    }

    /**
     * @return whether this overlay menu currently has active overlay actions.
     */
    public boolean hasOverlayActions() {
        return mHasOverlayActions;
    }

    /** Sets the overlay actions to be rendered in this view. */
    public void setOverlayActions(
            @Nullable List<RemoteAction> overlayActions,
            @Nullable RemoteAction primaryOverlayAction) {
        if (!android.app.Flags.enablePipOverlayActions()
                || overlayActions == null
                || overlayActions.isEmpty()) {
            mHasOverlayActions = false;
            mPrimaryAction = null;
            mSecondaryActions.clear();
            setVisibility(View.GONE);
            if (mPrimaryActionView != null) {
                mPrimaryActionView.setVisibility(View.GONE);
            }
            if (mSecondaryActionsContainer != null) {
                mSecondaryActionsContainer.setVisibility(View.GONE);
            }
            return;
        }

        mHasOverlayActions = true;
        setVisibility(View.VISIBLE);

        RemoteAction primary = primaryOverlayAction;
        List<RemoteAction> secondaryActions = new ArrayList<>();

        if (primary != null) {
            for (RemoteAction action : overlayActions) {
                if (!PipUtils.remoteActionsMatch(action, primary)) {
                    secondaryActions.add(action);
                }
            }
        } else if (!overlayActions.isEmpty()) {
            for (int i = 1; i < overlayActions.size(); i++) {
                secondaryActions.add(overlayActions.get(i));
            }
        }

        if (secondaryActions.size() > 2) {
            secondaryActions = secondaryActions.subList(0, 2);
        }

        mPrimaryAction = primary;
        mSecondaryActions = secondaryActions;

        updateOverlayActions();
    }

    private void updateOverlayActions() {
        if (!mHasOverlayActions) {
            return;
        }

        Trace.beginSection(TRACE_SECTION_SHOW_CTA);
        boolean isCompact = isCompactWidth();
        updatePrimaryActionView(mPrimaryAction, !isCompact);
        updateSecondaryActionViews(mSecondaryActions);
        Trace.endSection();
    }

    private void updatePrimaryActionView(RemoteAction action, boolean isPill) {
        if (mPrimaryActionView == null) {
            return;
        }

        if (action == null) {
            mPrimaryActionView.setVisibility(View.GONE);
            return;
        }

        mIsPrimaryPill = isPill;

        mPrimaryActionView.setVisibility(View.VISIBLE);
        mPrimaryActionView.setEnabled(action.isEnabled());
        mPrimaryActionView.setContentDescription(action.getContentDescription());
        mPrimaryActionView.setOnClickListener(
                v -> {
                    try {
                        action.getActionIntent().send();
                    } catch (PendingIntent.CanceledException e) {
                        // Ignore
                    }
                });

        // Set layout params dynamically based on pill vs circular modes
        ViewGroup.LayoutParams lp = mPrimaryActionView.getLayoutParams();
        int actionSize = getResources().getDimensionPixelSize(R.dimen.pip_overlay_action_size);
        int visualSize = getResources().getDimensionPixelSize(
                R.dimen.pip_overlay_action_visual_size);
        int heightPx = actionSize;
        int widthPx =
                isPill
                        ? ViewGroup.LayoutParams.WRAP_CONTENT
                        : actionSize;
        if (lp == null) {
            lp = new FrameLayout.LayoutParams(widthPx, heightPx);
        } else {
            lp.width = widthPx;
            lp.height = heightPx;
        }
        mPrimaryActionView.setLayoutParams(lp);

        // Remove default minimum dimensions of Button that interfere with layout
        mPrimaryActionView.setMinimumWidth(0);
        mPrimaryActionView.setMinimumHeight(0);

        int accentColor = getThemeColor(android.R.attr.colorAccent);
        int textColor = getThemeColor(android.R.attr.textColorPrimaryInverse);

        // Apply background drawables dynamically and directly colored with accentColor.
        // Clearing backgroundTintList prevents background color flooding on the centered icon
        // layer!
        mPrimaryActionView.setBackground(createPrimaryBackground(isPill, null, 0, accentColor));
        mPrimaryActionView.setBackgroundTintList(null);

        mPrimaryActionView.setTextColor(textColor);

        if (isPill) {
            // Scenario A (PiP Width > 284dp): Text-based Pill
            mPrimaryActionView.setText(action.getTitle());
            mPrimaryActionView.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
            int targetVisiblePadding = getResources().getDimensionPixelSize(
                    R.dimen.pip_overlay_action_text_padding); // 8dp
            int insetHorizontal = (actionSize - visualSize) / 2; // 8dp
            int totalPaddingHoriz = targetVisiblePadding + insetHorizontal; // 16dp
            mPrimaryActionView.setPadding(totalPaddingHoriz, 0, totalPaddingHoriz, 0);
        } else {
            // Scenario B (PiP Width <= 284dp): Icon-based Circle
            mPrimaryActionView.setText("");
            mPrimaryActionView.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
            mPrimaryActionView.setPadding(0, 0, 0, 0);

            // Use mContextForUser and mMainHandler to run view hierarchy modifications on the
            // correct user/thread
            action.getIcon()
                    .loadDrawableAsync(
                            mContextForUser,
                            d -> {
                                if (d != null
                                        && !mIsPrimaryPill
                                        && PipUtils.remoteActionsMatch(mPrimaryAction, action)) {
                                    mPrimaryActionView.setBackground(
                                            createPrimaryBackground(
                                                    false, d, textColor, accentColor));
                                    mPrimaryActionView.setBackgroundTintList(null);
                                }
                            },
                            mMainHandler);
        }
    }

    private void updateSecondaryActionViews(List<RemoteAction> secondaryActions) {
        if (mSecondaryActionsContainer == null) {
            return;
        }

        if (secondaryActions == null || secondaryActions.isEmpty()) {
            mSecondaryActionsContainer.setVisibility(View.GONE);
            return;
        }

        mSecondaryActionsContainer.setVisibility(View.VISIBLE);

        final LayoutInflater inflater = LayoutInflater.from(getContext());
        final int actionSize =
                getResources().getDimensionPixelSize(R.dimen.pip_action_size);
        final int iconInnerSize =
                getResources().getDimensionPixelSize(R.dimen.pip_action_inner_size);

        // Remove extra views if any
        while (mSecondaryActionsContainer.getChildCount() > secondaryActions.size()) {
            mSecondaryActionsContainer.removeViewAt(mSecondaryActionsContainer.getChildCount() - 1);
        }

        // Add views if needed
        while (mSecondaryActionsContainer.getChildCount() < secondaryActions.size()) {
            final PipMenuActionView actionView =
                    (PipMenuActionView)
                            inflater.inflate(
                                    R.layout.pip2_menu_action, mSecondaryActionsContainer, false);
            mSecondaryActionsContainer.addView(actionView);
        }

        for (int i = 0; i < secondaryActions.size(); i++) {
            final RemoteAction action = secondaryActions.get(i);
            final PipMenuActionView actionView =
                    (PipMenuActionView) mSecondaryActionsContainer.getChildAt(i);

            actionView.setVisibility(View.VISIBLE);
            actionView.setCustomCloseBackgroundVisibility(View.GONE);

            // Clear any elevation or outline provider from actionView itself
            actionView.setElevation(0f);
            actionView.setOutlineProvider(null);
            actionView.setClipToOutline(false);

            // Clear any elevation or outline provider from the inner iconView as well
            ImageView iconView = actionView.findViewById(R.id.image);
            if (iconView != null) {
                iconView.setElevation(0f);
                iconView.setOutlineProvider(null);
                iconView.setClipToOutline(false);

                // Set layout params to actionSize to prevent shadow clipping
                ViewGroup.LayoutParams lpIcon = iconView.getLayoutParams();
                if (lpIcon != null) {
                    lpIcon.width = actionSize;
                    lpIcon.height = actionSize;
                    iconView.setLayoutParams(lpIcon);
                }
            }

            actionView.setContentDescription(action.getContentDescription());
            actionView.setEnabled(action.isEnabled());
            actionView.setAlpha(action.isEnabled() ? 1f : 0.54f);

            actionView.setOnClickListener(
                    v -> {
                        try {
                            action.getActionIntent().send();
                        } catch (PendingIntent.CanceledException e) {
                            // Ignore
                        }
                    });

            // Load the icon and tint it with Color.WHITE to ensure static white rendering,
            // then wrap with a high-contrast outline to meet the GAR accessibility standard
            action.getIcon()
                    .loadDrawableAsync(
                            mContextForUser,
                            d -> {
                                if (d != null) {
                                    d.setTint(Color.WHITE);
                                    int outlineColor = mContextForUser.getColor(
                                            R.color.pip_overlay_action_outline_color);
                                    actionView.setImageDrawable(new OutlinedIconDrawable(
                                            d,
                                            getResources().getDisplayMetrics().density,
                                            iconInnerSize,
                                            outlineColor));
                                }
                            },
                            mMainHandler);

            // Apply margin identical to standard control buttons
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) actionView.getLayoutParams();
            if (lp != null) {
                lp.width = actionSize;
                lp.height = actionSize;
                lp.leftMargin = 0;
                actionView.setLayoutParams(lp);
            }
        }
    }

    private Drawable createPrimaryBackground(
            boolean isPill, @Nullable Drawable icon, int iconColor, int backgroundColor) {
        int actionSize = getResources().getDimensionPixelSize(R.dimen.pip_overlay_action_size);
        int visualSize = getResources().getDimensionPixelSize(
                R.dimen.pip_overlay_action_visual_size);

        if (isPill || icon == null) {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setColor(
                    backgroundColor); // Set background color directly to avoid tint list overrides
            int radius = getResources().getDimensionPixelSize(
                    R.dimen.pip_overlay_action_corner_radius);
            gd.setCornerRadius(radius);

            // Restrict drawn pill height to exactly 32dp centered vertically inside the 48dp
            // layout bounds
            int insetVertical = (actionSize - visualSize) / 2;
            int insetHorizontal = (actionSize - visualSize) / 2;
            return new android.graphics.drawable.InsetDrawable(gd, insetHorizontal, insetVertical,
                    insetHorizontal, insetVertical);
        }

        // Programmatically calculate and guarantee contrast (Approach B)
        int opaqueIconColor = iconColor | 0xFF000000;
        int opaqueBgColor = backgroundColor | 0xFF000000;
        double contrast = ColorUtils.calculateContrast(opaqueIconColor, opaqueBgColor);

        if (contrast < 3.0) {
            // Decide optimal icon color based on background luminance to guarantee contrast
            boolean isBgLight = ColorUtils.calculateLuminance(opaqueBgColor) > 0.5;
            iconColor = isBgLight ? Color.BLACK : Color.WHITE;
        }

        int iconSize = getResources().getDimensionPixelSize(R.dimen.pip_action_inner_size);
        return new CenteredIconBackground(backgroundColor, icon, iconColor, iconSize, visualSize);
    }

    private static class CenteredIconBackground extends Drawable {
        private final Paint mBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable mIcon;
        private final int mIconSize;
        private final int mVisualSize;

        CenteredIconBackground(int bgColor, Drawable icon, int iconColor, int iconSize,
                int visualSize) {
            mBgPaint.setColor(bgColor);
            mIcon = icon.mutate();
            mIcon.setTintList(null);
            mIcon.setColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN);
            mIconSize = iconSize;
            mVisualSize = visualSize;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();

            // 1. Draw the circular background centered inside the 48dp layout bounds
            float radius = mVisualSize / 2f;
            canvas.drawCircle(cx, cy, radius, mBgPaint);

            // 2. Draw the icon perfectly centered!
            int left = (int) (cx - mIconSize / 2f);
            int top = (int) (cy - mIconSize / 2f);
            mIcon.setBounds(left, top, left + mIconSize, top + mIconSize);
            mIcon.draw(canvas);
        }

        @Override
        public void setAlpha(int alpha) {
            mBgPaint.setAlpha(alpha);
            mIcon.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            // Overridden to do nothing, preventing external tints from altering our color filter
        }

        @Override
        public void setTintList(@Nullable ColorStateList tint) {
            // Overridden to do nothing, preventing Button background tints from flooding the icon
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static class OutlinedIconDrawable extends Drawable {
        private final Drawable mIcon;
        private final float mDensity;
        private final int mIconSize;
        private final int mOutlineColor;

        OutlinedIconDrawable(Drawable icon, float density, int iconSize, int outlineColor) {
            mIcon = icon.mutate();
            mDensity = density;
            mIconSize = iconSize;
            mOutlineColor = outlineColor;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();

            try {
                int left = (int) (cx - mIconSize / 2f);
                int top = (int) (cy - mIconSize / 2f);
                mIcon.setBounds(left, top, left + mIconSize, top + mIconSize);

                // 1. Draw the 8-directional outline directly to the target canvas
                int alpha = Color.alpha(mOutlineColor);
                mIcon.setColorFilter(mOutlineColor | 0xFF000000, PorterDuff.Mode.SRC_IN);
                mIcon.setAlpha(alpha);

                float d = 0.8f * mDensity;
                for (float dx = -d; dx <= d; dx += d) {
                    for (float dy = -d; dy <= d; dy += d) {
                        if (dx == 0 && dy == 0) continue;
                        canvas.save();
                        canvas.translate(dx, dy);
                        mIcon.draw(canvas);
                        canvas.restore();
                    }
                }

                // 2. Draw the white icon perfectly aligned on top
                mIcon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
                mIcon.setAlpha(0xFF);
                mIcon.draw(canvas);
            } catch (Throwable t) {
                // Unconditional fail-safe fallback to ensure the system NEVER crashes.
                try {
                    int left = (int) (cx - mIconSize / 2f);
                    int top = (int) (cy - mIconSize / 2f);
                    mIcon.setBounds(left, top, left + mIconSize, top + mIconSize);
                    mIcon.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
                    mIcon.setAlpha(0xFF);
                    mIcon.draw(canvas);
                } catch (Throwable ignore) {
                    // Ignore completely if drawing fails entirely
                }
            }
        }

        @Override
        public void setAlpha(int alpha) {
            mIcon.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            // No-op
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private boolean isCompactWidth() {
        int thresholdPx = getResources().getDimensionPixelSize(
                R.dimen.pip_overlay_compact_width_threshold);
        return getWidth() <= thresholdPx;
    }

    private int getThemeColor(int attr) {
        int color;
        try (TypedArray ta = getContext().obtainStyledAttributes(new int[]{attr})) {
            color = ta.getColor(0, 0);
        }
        return color;
    }
}
