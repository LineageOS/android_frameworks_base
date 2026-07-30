/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */
package com.android.systemui.statusbar.phone;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Icon;
import android.util.AttributeSet;
import android.util.Property;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;

import androidx.annotation.VisibleForTesting;
import androidx.collection.ArrayMap;

import com.android.app.animation.Interpolators;
import com.android.internal.statusbar.StatusBarIcon;
import com.android.settingslib.Utils;
import com.android.systemui.headline.shared.StatusBarHeadline;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.StatusBarIconView;
import com.android.systemui.statusbar.notification.stack.AnimationFilter;
import com.android.systemui.statusbar.notification.stack.AnimationProperties;
import com.android.systemui.statusbar.notification.stack.ViewState;

import java.util.HashMap;
import java.util.function.Consumer;

/**
 * A container for notification icons. It handles overflowing icons properly and positions them
 * correctly on the screen.
 */
public class NotificationIconContainer extends ViewGroup {
    private static final String TAG = "NotifIconContainer";
    private static final int NO_VALUE = Integer.MIN_VALUE;
    private static final boolean DEBUG = false;
    private static final boolean DEBUG_OVERFLOW = false;
    private static final int CANNED_ANIMATION_DURATION = 100;
    private static final AnimationProperties DOT_ANIMATION_PROPERTIES = new AnimationProperties() {
        private final AnimationFilter mAnimationFilter = new AnimationFilter().animateX();

        @Override
        public AnimationFilter getAnimationFilter() {
            return mAnimationFilter;
        }
    }.setDuration(200);

    private static final AnimationProperties ICON_ANIMATION_PROPERTIES = new AnimationProperties() {
        private final AnimationFilter mAnimationFilter = new AnimationFilter()
                .animateX()
                .animateY()
                .animateAlpha()
                .animateScale();

        @Override
        public AnimationFilter getAnimationFilter() {
            return mAnimationFilter;
        }

    }.setDuration(CANNED_ANIMATION_DURATION);

    /**
     * Temporary AnimationProperties to avoid unnecessary allocations.
     */
    private static final AnimationProperties sTempProperties = new AnimationProperties() {
        private final AnimationFilter mAnimationFilter = new AnimationFilter();

        @Override
        public AnimationFilter getAnimationFilter() {
            return mAnimationFilter;
        }
    };

    private static final AnimationProperties ADD_ICON_PROPERTIES = new AnimationProperties() {
        private final AnimationFilter mAnimationFilter = new AnimationFilter().animateAlpha();

        @Override
        public AnimationFilter getAnimationFilter() {
            return mAnimationFilter;
        }
    }.setDuration(200).setDelay(50);

    private final Paint mPaint = new Paint();
    private int mMaxIcons = Integer.MAX_VALUE;
    private boolean mEnableOverflowDot = true;
    private boolean mOverrideIconColor;
    private boolean mUseInverseOverrideIconColor;
    private boolean mIsStaticLayout = true;
    private final HashMap<View, IconState> mIconStates = new HashMap<>();
    private int mDotPadding;
    private int mStaticDotDiameter;
    private int mActualLayoutWidth = NO_VALUE;
    private float mActualPaddingEnd = NO_VALUE;
    private float mActualPaddingStart = NO_VALUE;
    private boolean mChangingViewPositions;
    private int mAddAnimationStartIndex = -1;
    private int mCannedAnimationStartIndex = -1;
    private int mIconSize;
    private boolean mDisallowNextAnimation;
    private boolean mAnimationsEnabled = true;
    private ArrayMap<String, StatusBarIcon> mReplacingIcons;
    // Keep track of the last visible icon so collapsed container can report on its location
    private IconState mLastVisibleIconState;
    private IconState mFirstVisibleIconState;
    private float mVisualOverflowStart;
    private boolean mIsShowingOverflowDot;
    private int mFirstOverflowIndex;
    private boolean mWasOverflowForced;
    private final int[] mAbsolutePosition = new int[2];
    private int mThemedTextColorPrimary;
    private int mThemedTextColorPrimaryInverse;
    private boolean mUseIncreasedIconScale;
    private String mLogTag = "none";

    public NotificationIconContainer(Context context, AttributeSet attrs) {
        super(context, attrs);
        initResources();
        setWillNotDraw(!(DEBUG || DEBUG_OVERFLOW));
    }

    private void initResources() {
        mDotPadding = getResources().getDimensionPixelSize(R.dimen.overflow_icon_dot_padding);
        int staticDotRadius = getResources().getDimensionPixelSize(R.dimen.overflow_dot_radius);
        mStaticDotDiameter = 2 * staticDotRadius;

        final Context themedContext = new ContextThemeWrapper(getContext(),
                com.android.internal.R.style.Theme_DeviceDefault_DayNight);
        mThemedTextColorPrimary = Utils.getColorAttr(themedContext,
                com.android.internal.R.attr.textColorPrimary).getDefaultColor();
        mThemedTextColorPrimaryInverse = Utils.getColorAttr(themedContext,
                com.android.internal.R.attr.textColorPrimaryInverse).getDefaultColor();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        mPaint.setColor(Color.RED);
        mPaint.setStyle(Paint.Style.STROKE);
        canvas.drawRect(getActualPaddingStart(), 0, getRightBound(), getHeight(), mPaint);

        if (DEBUG_OVERFLOW) {
            if (mLastVisibleIconState == null) {
                return;
            }

            int height = getHeight();
            int end = getFinalTranslationX();

            // Visualize the "end" of the layout
            mPaint.setColor(Color.BLUE);
            canvas.drawLine(end, 0, end, height, mPaint);

            mPaint.setColor(Color.GREEN);
            int lastIcon = (int) mLastVisibleIconState.getXTranslation();
            canvas.drawLine(lastIcon, 0, lastIcon, height, mPaint);

            if (mFirstVisibleIconState != null) {
                int firstIcon = (int) mFirstVisibleIconState.getXTranslation();
                canvas.drawLine(firstIcon, 0, firstIcon, height, mPaint);
            }

            mPaint.setColor(Color.RED);
            canvas.drawLine(mVisualOverflowStart, 0, mVisualOverflowStart, height, mPaint);
        }
    }

    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        initResources();
    }

    @Override
    public boolean hasOverlappingRendering() {
        // Does the same as "AlphaOptimizedFrameLayout".
        return false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int childCount = getChildCount();
        final int maxVisibleIcons = mMaxIcons;
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int childWidthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.UNSPECIFIED);
        int totalWidth = (int) (getActualPaddingStart() + getActualPaddingEnd());
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            measureChild(child, childWidthSpec, heightMeasureSpec);
            // When overflow dot is disabled, no dot is rendered and overflowing icons are hidden,
            // so we only measure up to maxVisibleIcons items
            int maxIconsToMeasure = mEnableOverflowDot ? maxVisibleIcons : maxVisibleIcons - 1;
            if (i <= maxIconsToMeasure) {
                totalWidth += child.getMeasuredWidth();
            }
        }
        final int measuredWidth = resolveSize(totalWidth, widthMeasureSpec);
        final int measuredHeight = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(measuredWidth, measuredHeight);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        float centerY = getHeight() / 2.0f;
        // we layout all our children on the left at the top
        mIconSize = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            // We need to layout all children even the GONE ones, such that the heights are
            // calculated correctly as they are used to calculate how many we can fit on the screen
            int width = child.getMeasuredWidth();
            int height = child.getMeasuredHeight();
            int top = (int) (centerY - height / 2.0f);
            child.layout(0, top, width, top + height);
            if (i == 0) {
                setIconSize(child.getWidth());
            }
        }
        getLocationOnScreen(mAbsolutePosition);
        if (mIsStaticLayout) {
            updateState();
        }
    }

    @Override
    public String toString() {
        return super.toString()
                + " {"
                + " logTag=" + mLogTag
                + ", overrideIconColor=" + mOverrideIconColor
                + ", maxIcons=" + mMaxIcons
                + ", isStaticLayout=" + mIsStaticLayout
                + ", iconSize=" + mIconSize
                + ", rightBound=" + getRightBound()
                + ", themedTextColorPrimary=#" + Integer.toHexString(mThemedTextColorPrimary)
                + ", showingOverflowDot=" + mIsShowingOverflowDot
                + ", firstOverflowIndex=" + mFirstOverflowIndex
                + ", wasOverflowForced=" + mWasOverflowForced
                + " }";
    }

    @VisibleForTesting
    public void setIconSize(int size) {
        mIconSize = size;
    }

    private void updateState() {
        resetViewStates();
        calculateIconXTranslations();
        applyIconStates();
    }

    public void applyIconStates() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            ViewState childState = mIconStates.get(child);
            if (childState != null) {
                childState.applyToView(child);
            }
        }
        mAddAnimationStartIndex = -1;
        mCannedAnimationStartIndex = -1;
        mDisallowNextAnimation = false;
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        boolean isReplacingIcon = isReplacingIcon(child);
        if (!mChangingViewPositions) {
            IconState v = new IconState(child);
            if (isReplacingIcon) {
                v.justAdded = false;
                v.justReplaced = true;
            }
            mIconStates.put(child, v);
        }
        int childIndex = indexOfChild(child);
        if (childIndex < getChildCount() - 1 && !isReplacingIcon) {
            View nextChild = getChildAt(childIndex + 1);
            IconState nextChildIconState = mIconStates.get(nextChild);
            if (nextChildIconState == null) {
                // TODO(b/465733688): Somehow this IconContainer has a child without an IconState
                throw new IllegalStateException(
                        "onViewAdded: nextChildIconState is null.\n"
                                + "Container tag = " + mLogTag + ", nextChild =" + nextChild);
            }
            if (nextChildIconState.iconAppearAmount > 0.0f) {
                if (mAddAnimationStartIndex < 0) {
                    mAddAnimationStartIndex = childIndex;
                } else {
                    mAddAnimationStartIndex = Math.min(mAddAnimationStartIndex, childIndex);
                }
            }
        }
        if (child instanceof StatusBarIconView) {
            if (!mChangingViewPositions) {
                ((StatusBarIconView) child).updateIconDimens();
            }
        }
    }

    private boolean isReplacingIcon(View child) {
        if (!(child instanceof StatusBarIconView)) {
            return false;
        }
        StatusBarIconView iconView = (StatusBarIconView) child;
        Icon sourceIcon = iconView.getSourceIcon();
        String groupKey = iconView.getNotification() != null
                ? iconView.getNotification().getGroupKey()
                : null;
        if (mReplacingIcons == null) {
            return false;
        }
        StatusBarIcon replacedIcon = mReplacingIcons.get(groupKey);
        return replacedIcon != null && sourceIcon.sameAs(replacedIcon.icon);
    }

    @Override
    public void onViewRemoved(View child) {
        super.onViewRemoved(child);

        if (child instanceof StatusBarIconView) {
            boolean isReplacingIcon = isReplacingIcon(child);
            final StatusBarIconView icon = (StatusBarIconView) child;
            if (mAnimationsEnabled && icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN
                    && child.getVisibility() == VISIBLE && isReplacingIcon) {
                int animationStartIndex = findFirstViewIndexAfter(icon.getTranslationX());
                if (mAddAnimationStartIndex < 0) {
                    mAddAnimationStartIndex = animationStartIndex;
                } else {
                    mAddAnimationStartIndex = Math.min(mAddAnimationStartIndex,
                            animationStartIndex);
                }
            }
            if (!mChangingViewPositions) {
                mIconStates.remove(child);
                if (mAnimationsEnabled && !isReplacingIcon) {
                    addTransientView(icon, 0);
                    icon.setVisibleState(StatusBarIconView.STATE_HIDDEN, true /* animate */,
                            () -> removeTransientView(icon), 0);
                }
            }
        }
    }

    /**
     * Removes all child {@link StatusBarIconView} instances from this container, immediately and
     * without animation. This should be called when tearing down this container so that external
     * icon views are not holding onto a reference thru {@link View#getParent()}.
     */
    public void detachAllIcons() {
        boolean animsWereEnabled = mAnimationsEnabled;
        boolean wasChangingPositions = mChangingViewPositions;
        mAnimationsEnabled = false;
        mChangingViewPositions = true;
        removeAllViews();
        mChangingViewPositions = wasChangingPositions;
        mAnimationsEnabled = animsWereEnabled;
    }

    public boolean areIconsOverflowing() {
        return mIsShowingOverflowDot;
    }

    /**
     * Finds the first view with a translation bigger then a given value
     */
    private int findFirstViewIndexAfter(float translationX) {
        for (int i = 0; i < getChildCount(); i++) {
            View view = getChildAt(i);
            if (view.getTranslationX() > translationX) {
                return i;
            }
        }
        return getChildCount();
    }

    public void resetViewStates() {
        for (int i = 0; i < getChildCount(); i++) {
            View view = getChildAt(i);
            ViewState iconState = mIconStates.get(view);
            if (iconState == null) {
                // TODO(b/465733688): Somehow this IconContainer has a child without an IconState
                throw new IllegalStateException(
                        "resetViewStates: iconState is null.\n"
                                + "Container tag = " + mLogTag + ", view =" + view);
            }
            iconState.initFrom(view);
            iconState.setAlpha(1.0f, "notifIconContainer reset");
            iconState.hidden = false;
        }
    }

    public void setLogTag(String tag) {
        mLogTag = tag;
    }

    /**
     * @return Width of shelf for the given number of icons
     */
    public float calculateWidthFor(float numIcons) {
        if (numIcons == 0) {
            return 0f;
        }
        final float contentWidth = mIconSize * numIcons;
        return getActualPaddingStart() + contentWidth + getActualPaddingEnd();
    }

    @VisibleForTesting
    boolean shouldForceOverflow(int i, float iconAppearAmount, int maxVisibleIcons) {
        return i >= maxVisibleIcons && iconAppearAmount > 0.0f;
    }

    @VisibleForTesting
    boolean isOverflowing(boolean isLastChild, float translationX, float layoutEnd,
            float iconSize) {
        if (isLastChild || !mEnableOverflowDot) {
            return translationX + iconSize > layoutEnd;
        } else {
            // If the child is not the last child, we need to ensure that we have room for the next
            // icon and the dot. The dot could be as large as an icon, so verify that we have room
            // for 2 icons.
            return translationX + iconSize * 2f > layoutEnd;
        }
    }

    /**
     * Calculate the horizontal translations for each notification based on how much the icons
     * are inserted into the notification container.
     * If this is not a whole number, the fraction means by how much the icon is appearing.
     */
    public void calculateIconXTranslations() {
        float translationX = getLeftBound();
        mFirstOverflowIndex = -1;
        mIsShowingOverflowDot = false;
        mWasOverflowForced = false;
        int childCount = getChildCount();
        int maxVisibleIcons = mMaxIcons;
        float layoutRight = getRightBound();
        mVisualOverflowStart = 0;
        mFirstVisibleIconState = null;
        for (int i = 0; i < childCount; i++) {
            View view = getChildAt(i);
            IconState iconState = mIconStates.get(view);
            if (iconState.iconAppearAmount == 1.0f) {
                // We only modify the xTranslation if it's fully inside of the container
                // since during the transition to the shelf, the translations are controlled
                // from the outside
                iconState.setXTranslation(translationX);
            }
            if (mFirstVisibleIconState == null) {
                mFirstVisibleIconState = iconState;
            }
            iconState.visibleState = iconState.hidden
                    ? StatusBarIconView.STATE_HIDDEN
                    : StatusBarIconView.STATE_ICON;

            final boolean forceOverflow =
                    shouldForceOverflow(i, iconState.iconAppearAmount, maxVisibleIcons);
            final boolean isOverflowing = forceOverflow || isOverflowing(
                    /* isLastChild= */ i == childCount - 1, translationX, layoutRight, mIconSize);

            // First icon to overflow.
            if (mFirstOverflowIndex == -1 && isOverflowing) {
                mFirstOverflowIndex = i;
                mWasOverflowForced = forceOverflow;
                mVisualOverflowStart = translationX;
            }

            final float drawingScale = getDrawingScale(view);
            translationX += iconState.iconAppearAmount * view.getWidth() * drawingScale;
        }
        if (mFirstOverflowIndex != -1) {
            translationX = mVisualOverflowStart;
            for (int i = mFirstOverflowIndex; i < childCount; i++) {
                View view = getChildAt(i);
                IconState iconState = mIconStates.get(view);
                int dotWidth = mStaticDotDiameter + mDotPadding;
                iconState.setXTranslation(translationX);
                if (mEnableOverflowDot) {
                    boolean isLastChild = i == childCount - 1;
                    if (!mIsShowingOverflowDot) {
                        if (iconState.iconAppearAmount < 0.8f && isLastChild) {
                            iconState.visibleState = StatusBarIconView.STATE_ICON;
                        } else {
                            iconState.visibleState =
                                    isLastChild
                                            ? StatusBarIconView.STATE_DOT
                                            : StatusBarIconView.STATE_HIDDEN;
                            mIsShowingOverflowDot = true;
                        }
                        mLastVisibleIconState = iconState;
                    } else {
                        iconState.visibleState = isLastChild ?
                                StatusBarIconView.STATE_DOT :
                                StatusBarIconView.STATE_HIDDEN;
                    }
                } else {
                    iconState.visibleState = StatusBarIconView.STATE_HIDDEN;
                }
            }
            // When overflow dot is disabled, the last visible icon is the one immediately preceding
            // mFirstOverflowIndex.
            if (!mEnableOverflowDot) {
                if (mFirstOverflowIndex > 0) {
                    mLastVisibleIconState = mIconStates.get(getChildAt(mFirstOverflowIndex - 1));
                } else {
                    mLastVisibleIconState = null;
                    mFirstVisibleIconState = null;
                }
            }
        } else if (childCount > 0) {
            View lastChild = getChildAt(childCount - 1);
            mLastVisibleIconState = mIconStates.get(lastChild);
            mFirstVisibleIconState = mIconStates.get(getChildAt(0));
        }
        if (isLayoutRtl()) {
            for (int i = 0; i < childCount; i++) {
                View view = getChildAt(i);
                IconState iconState = mIconStates.get(view);
                iconState.setXTranslation(getRtlIconTranslationX(iconState, view));
            }
        }
    }

    /** We need this to keep icons ordered from right to left when RTL. */
    protected float getRtlIconTranslationX(IconState iconState, View iconView) {
        return getWidth() - iconState.getXTranslation() - iconView.getWidth();
    }

    private float getDrawingScale(View view) {
        return mUseIncreasedIconScale && view instanceof StatusBarIconView
                ? ((StatusBarIconView) view).getIconScaleIncreased()
                : 1f;
    }

    public void setUseIncreasedIconScale(boolean useIncreasedIconScale) {
        mUseIncreasedIconScale = useIncreasedIconScale;
    }

    /**
     * @return The right boundary (not the RTL compatible end) of the area that icons can be added.
     */
    protected float getRightBound() {
        return getActualWidth() - getActualPaddingEnd();
    }

    /**
     * @return The left boundary (not the RTL compatible start) of the area that icons can be added.
     */
    protected float getLeftBound() {
        return getActualPaddingStart();
    }

    protected float getActualPaddingEnd() {
        if (mActualPaddingEnd == NO_VALUE) {
            return getPaddingEnd();
        }
        return mActualPaddingEnd;
    }

    /**
     * @return the actual startPadding of this view
     */
    public float getActualPaddingStart() {
        if (mActualPaddingStart == NO_VALUE) {
            return getPaddingStart();
        }
        return mActualPaddingStart;
    }

    /**
     * Sets whether the layout should always show the same number of icons.
     * If this is true, the icon positions will be updated on layout.
     * If this if false, the layout is managed from the outside and layouting won't trigger a
     * repositioning of the icons.
     */
    public void setIsStaticLayout(boolean isStaticLayout) {
        mIsStaticLayout = isStaticLayout;
    }

    public void setActualLayoutWidth(int actualLayoutWidth) {
        mActualLayoutWidth = actualLayoutWidth;
        if (DEBUG) {
            invalidate();
        }
    }

    public void setActualPaddingEnd(float paddingEnd) {
        mActualPaddingEnd = paddingEnd;
        if (DEBUG) {
            invalidate();
        }
    }

    public void setActualPaddingStart(float paddingStart) {
        mActualPaddingStart = paddingStart;
        if (DEBUG) {
            invalidate();
        }
    }

    public int getActualWidth() {
        if (mActualLayoutWidth == NO_VALUE) {
            return getWidth();
        }
        return mActualLayoutWidth;
    }

    public int getFinalTranslationX() {
        if (mLastVisibleIconState == null) {
            return 0;
        }

        int translation = (int) (isLayoutRtl()
                ? getWidth() - mLastVisibleIconState.getXTranslation()
                : mLastVisibleIconState.getXTranslation() + mIconSize);

        // There's a chance that last translation goes beyond the edge maybe
        return Math.min(getWidth(), translation);
    }

    public void setChangingViewPositions(boolean changingViewPositions) {
        mChangingViewPositions = changingViewPositions;
    }

    public IconState getIconState(StatusBarIconView icon) {
        return mIconStates.get(icon);
    }

    public void setMaxIconsAmount(int maxIcons) {
        if (StatusBarHeadline.isEnabled()) {
            if (mMaxIcons != maxIcons) {
                mMaxIcons = maxIcons;
                requestLayout();
            }
        } else {
            mMaxIcons = maxIcons;
        }
    }

    /**
     * Sets whether overflowing notification icons should render as a dot at the end of the
     * container. When set to {@code false}, overflowing icons are hidden and no dot is displayed.
     */
    public void setEnableOverflowDot(boolean enableOverflowDot) {
        if (mEnableOverflowDot != enableOverflowDot) {
            mEnableOverflowDot = enableOverflowDot;
            requestLayout();
        }
    }

    public int getIconSize() {
        return mIconSize;
    }

    public void setAnimationsEnabled(boolean enabled) {
        if (!enabled && mAnimationsEnabled) {
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                ViewState childState = mIconStates.get(child);
                if (childState != null) {
                    childState.cancelAnimations(child);
                    childState.applyToView(child);
                }
            }
        }
        mAnimationsEnabled = enabled;
    }

    public void setReplacingIcons(ArrayMap<String, StatusBarIcon> replacingIcons) {
        mReplacingIcons = replacingIcons;
    }

    public void setOverrideIconColor(boolean override) {
        mOverrideIconColor = override;
    }

    public void setUseInverseOverrideIconColor(boolean override) {
        mUseInverseOverrideIconColor = override;
    }

    public class IconState extends ViewState {
        public float iconAppearAmount = 1.0f;
        public float clampedAppearAmount = 1.0f;
        public int visibleState;
        public boolean justAdded = true;
        private boolean justReplaced;
        public boolean needsCannedAnimation;
        public int iconColor = StatusBarIconView.NO_COLOR;
        public boolean noAnimations;
        private final View mView;

        private final Consumer<Property> mCannedAnimationEndListener;

        public IconState(View child) {
            super(false /* usePhysicsForMovement */);
            mView = child;
            mCannedAnimationEndListener = (property) -> {
                // If we finished animating out of the shelf
                if (property == View.TRANSLATION_Y && iconAppearAmount == 0.0f
                        && mView.getVisibility() == VISIBLE) {
                    mView.setVisibility(INVISIBLE);
                }
            };
        }

        @Override
        public void applyToView(View view) {
            if (view instanceof StatusBarIconView) {
                StatusBarIconView icon = (StatusBarIconView) view;
                boolean animate = false;
                AnimationProperties animationProperties = null;
                final boolean animationsAllowed = animationsAllowed(icon);
                if (animationsAllowed) {
                    if (justAdded || justReplaced) {
                        super.applyToView(icon);
                        if (justAdded && iconAppearAmount != 0.0f) {
                            icon.setAlpha(0.0f);
                            icon.setVisibleState(StatusBarIconView.STATE_HIDDEN,
                                    false /* animate */);
                            animationProperties = ADD_ICON_PROPERTIES;
                            animate = true;
                        }
                    } else if (visibleState != icon.getVisibleState()) {
                        animationProperties = DOT_ANIMATION_PROPERTIES;
                        animate = true;
                    }
                    if (!animate && mAddAnimationStartIndex >= 0
                            && indexOfChild(view) >= mAddAnimationStartIndex
                            && (icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN
                            || visibleState != StatusBarIconView.STATE_HIDDEN)) {
                        animationProperties = DOT_ANIMATION_PROPERTIES;
                        animate = true;
                    }
                    if (needsCannedAnimation) {
                        AnimationFilter animationFilter = sTempProperties.getAnimationFilter();
                        animationFilter.reset();
                        animationFilter.combineFilter(
                                ICON_ANIMATION_PROPERTIES.getAnimationFilter());
                        sTempProperties.resetCustomInterpolators();
                        sTempProperties.combineCustomInterpolators(ICON_ANIMATION_PROPERTIES);
                        Interpolator interpolator;
                        if (icon.showsConversation()) {
                            interpolator = Interpolators.ICON_OVERSHOT_LESS;
                        } else {
                            interpolator = Interpolators.ICON_OVERSHOT;
                        }
                        sTempProperties.setCustomInterpolator(View.TRANSLATION_Y, interpolator);
                        sTempProperties.setAnimationEndAction(mCannedAnimationEndListener);
                        if (animationProperties != null) {
                            animationFilter.combineFilter(animationProperties.getAnimationFilter());
                            sTempProperties.combineCustomInterpolators(animationProperties);
                        }
                        animationProperties = sTempProperties;
                        animationProperties.setDuration(CANNED_ANIMATION_DURATION);
                        animate = true;
                        mCannedAnimationStartIndex = indexOfChild(view);
                    }
                    if (!animate && mCannedAnimationStartIndex >= 0
                            && indexOfChild(view) > mCannedAnimationStartIndex
                            && (icon.getVisibleState() != StatusBarIconView.STATE_HIDDEN
                            || visibleState != StatusBarIconView.STATE_HIDDEN)) {
                        AnimationFilter animationFilter = sTempProperties.getAnimationFilter();
                        animationFilter.reset();
                        animationFilter.animateX();
                        sTempProperties.resetCustomInterpolators();
                        animationProperties = sTempProperties;
                        animationProperties.setDuration(CANNED_ANIMATION_DURATION);
                        animate = true;
                    }
                }
                icon.setVisibleState(visibleState, animationsAllowed);
                if (mOverrideIconColor) {
                    int overrideIconColor = mUseInverseOverrideIconColor
                            ? mThemedTextColorPrimaryInverse : mThemedTextColorPrimary;
                    icon.setIconColor(overrideIconColor,
                            /* animate= */ needsCannedAnimation && animationsAllowed);
                }
                if (animate) {
                    animateTo(icon, animationProperties);
                } else {
                    super.applyToView(view);
                }
                sTempProperties.setAnimationEndAction(null);
            }
            justAdded = false;
            justReplaced = false;
            needsCannedAnimation = false;
        }

        private boolean animationsAllowed(StatusBarIconView icon) {
            final boolean isLowPriorityIconChange =
                    (visibleState == StatusBarIconView.STATE_HIDDEN
                            && icon.getVisibleState() == StatusBarIconView.STATE_DOT)
                            || (visibleState == StatusBarIconView.STATE_DOT
                            && icon.getVisibleState() == StatusBarIconView.STATE_HIDDEN);
            return mAnimationsEnabled
                    && !mDisallowNextAnimation
                    && !noAnimations
                    && !isLowPriorityIconChange;
        }

        @Override
        public void initFrom(View view) {
            super.initFrom(view);
            if (view instanceof StatusBarIconView) {
                iconColor = ((StatusBarIconView) view).getStaticDrawableColor();
            }
        }
    }
}
