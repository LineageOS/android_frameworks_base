/*
 * Copyright (C) 2014 The Android Open Source Project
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


package android.view;

import static android.view.Surface.ROTATION_0;
import static android.view.WindowInsets.Type.DISPLAY_CUTOUT;
import static android.view.WindowInsets.Type.IME;
import static android.view.WindowInsets.Type.MANDATORY_SYSTEM_GESTURES;
import static android.view.WindowInsets.Type.NAVIGATION_BARS;
import static android.view.WindowInsets.Type.STATUS_BARS;
import static android.view.WindowInsets.Type.SYSTEM_GESTURES;
import static android.view.WindowInsets.Type.TAPPABLE_ELEMENT;
import static android.view.WindowInsets.Type.TYPES;
import static android.view.WindowInsets.Type.all;
import static android.view.WindowInsets.Type.displayCutout;
import static android.view.WindowInsets.Type.ime;
import static android.view.WindowInsets.Type.indexOf;
import static android.view.WindowInsets.Type.systemBars;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.TestApi;
import android.compat.annotation.UnsupportedAppUsage;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.Rect;
import android.util.Size;
import android.view.View.OnApplyWindowInsetsListener;
import android.view.WindowInsets.Type.InsetsType;
import android.view.flags.Flags;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethod;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Describes a set of insets for window content.
 *
 * <p>WindowInsets are immutable and may be expanded to include more inset types in the future.
 * To adjust insets, use one of the supplied clone methods to obtain a new WindowInsets instance
 * with the adjusted properties.</p>
 *
 * <p>Note: Before {@link android.os.Build.VERSION_CODES#P P}, WindowInsets instances were only
 * immutable during a single layout pass (i.e. would return the same values between
 * {@link View#onApplyWindowInsets} and {@link View#onLayout}, but could return other values
 * otherwise). Starting with {@link android.os.Build.VERSION_CODES#P P}, WindowInsets are
 * always immutable and implement equality.
 *
 * @see View.OnApplyWindowInsetsListener
 * @see View#onApplyWindowInsets(WindowInsets)
 */
public final class WindowInsets {

    @NonNull
    private final Insets[] mTypeInsetsMap;
    @NonNull
    private final Insets[] mTypeMaxInsetsMap;
    @NonNull
    private final boolean[] mTypeVisibilityMap;
    @NonNull
    private final Rect[][] mTypeBoundingRectsMap;
    @NonNull
    private final Rect[][] mTypeMaxBoundingRectsMap;

    @Nullable
    private Rect mTempRect;
    private final boolean mIsRound;
    @Nullable
    private final DisplayCutout mDisplayCutout;
    @Nullable
    private final RoundedCorners mRoundedCorners;
    @Nullable
    private final PrivacyIndicatorBounds mPrivacyIndicatorBounds;
    @Nullable
    private final DisplayShape mDisplayShape;
    private final int mFrameWidth;
    private final int mFrameHeight;

    @InsetsType
    private final int mForceConsumingTypes;
    private final boolean mForceConsumingOpaqueCaptionBar;
    @InsetsType
    private final int mSuppressScrimTypes;
    private final boolean mSystemWindowInsetsConsumed;
    private final boolean mStableInsetsConsumed;
    private final boolean mDisplayCutoutConsumed;

    @InsetsType
    private final int mCompatInsetsTypes;
    private final boolean mCompatIgnoreVisibility;

    /**
     * A {@link WindowInsets} instance for which {@link #isConsumed()} returns {@code true}.
     * <p>
     * This can be used during insets dispatch in the view hierarchy by returning this value from
     * {@link View#onApplyWindowInsets(WindowInsets)} or
     * {@link OnApplyWindowInsetsListener#onApplyWindowInsets(View, WindowInsets)} to stop dispatch
     * the insets to its children to avoid traversing the entire view hierarchy.
     * <p>
     * The application should return this instance once it has taken care of all insets on a certain
     * level in the view hierarchy, and doesn't need to dispatch to its children anymore for better
     * performance.
     *
     * @see #isConsumed()
     */
    @NonNull
    public static final WindowInsets CONSUMED;

    static {
        CONSUMED = new WindowInsets(createCompatTypeMap(null), createCompatTypeMap(null),
                createCompatVisibilityMap(createCompatTypeMap(null)), false, 0, false, 0, null,
                null, null, null, systemBars(), false, null, null, 0, 0);
    }

    /**
     * Construct a new WindowInsets from individual insets.
     *
     * <p>{@code typeInsetsMap} and {@code typeMaxInsetsMap} are a map of indexOf(type) -> insets
     * that contain the information what kind of system bars causes how much insets. The insets in
     * this map are non-additive; i.e. they have the same origin. In other words: If two system bars
     * overlap on one side, the insets of the larger bar will also include the insets of the smaller
     * bar.
     *
     * <p>{@code null} type inset map indicates that the respective inset is fully consumed.
     */
    @Hide
    public WindowInsets(@Nullable Insets[] typeInsetsMap,
            @Nullable Insets[] typeMaxInsetsMap,
            @NonNull boolean[] typeVisibilityMap,
            boolean isRound,
            @InsetsType int forceConsumingTypes,
            boolean forceConsumingOpaqueCaptionBar,
            @InsetsType int suppressScrimTypes,
            @Nullable DisplayCutout displayCutout,
            @Nullable RoundedCorners roundedCorners,
            @Nullable PrivacyIndicatorBounds privacyIndicatorBounds,
            @Nullable DisplayShape displayShape,
            @InsetsType int compatInsetsTypes, boolean compatIgnoreVisibility,
            @Nullable Rect[][] typeBoundingRectsMap,
            @Nullable Rect[][] typeMaxBoundingRectsMap,
            int frameWidth, int frameHeight) {
        mSystemWindowInsetsConsumed = typeInsetsMap == null;
        mTypeInsetsMap = mSystemWindowInsetsConsumed
                ? new Insets[TYPES.length]
                : typeInsetsMap.clone();

        mStableInsetsConsumed = typeMaxInsetsMap == null;
        mTypeMaxInsetsMap = mStableInsetsConsumed
                ? new Insets[TYPES.length]
                : typeMaxInsetsMap.clone();

        mTypeVisibilityMap = typeVisibilityMap;
        mIsRound = isRound;
        mForceConsumingTypes = forceConsumingTypes;
        mForceConsumingOpaqueCaptionBar = forceConsumingOpaqueCaptionBar;
        mSuppressScrimTypes = suppressScrimTypes;
        mCompatInsetsTypes = compatInsetsTypes;
        mCompatIgnoreVisibility = compatIgnoreVisibility;

        mDisplayCutoutConsumed = displayCutout == null;
        mDisplayCutout = (mDisplayCutoutConsumed || displayCutout.isEmpty())
                ? null : displayCutout;

        mRoundedCorners = roundedCorners;
        mPrivacyIndicatorBounds = privacyIndicatorBounds;
        mDisplayShape = displayShape;
        mTypeBoundingRectsMap = (mSystemWindowInsetsConsumed || typeBoundingRectsMap == null)
                ? new Rect[TYPES.length][]
                : typeBoundingRectsMap.clone();
        mTypeMaxBoundingRectsMap = (mStableInsetsConsumed || typeMaxBoundingRectsMap == null)
                ? new Rect[TYPES.length][]
                : typeMaxBoundingRectsMap.clone();
        mFrameWidth = frameWidth;
        mFrameHeight = frameHeight;
    }

    /**
     * Construct a new WindowInsets, copying all values from a source WindowInsets.
     *
     * @param src Source to copy insets from
     */
    public WindowInsets(WindowInsets src) {
        this(src.mSystemWindowInsetsConsumed ? null : src.mTypeInsetsMap,
                src.mStableInsetsConsumed ? null : src.mTypeMaxInsetsMap,
                src.mTypeVisibilityMap, src.mIsRound,
                src.mForceConsumingTypes,
                src.mForceConsumingOpaqueCaptionBar,
                src.mSuppressScrimTypes,
                displayCutoutCopyConstructorArgument(src),
                src.mRoundedCorners,
                src.mPrivacyIndicatorBounds,
                src.mDisplayShape,
                src.mCompatInsetsTypes,
                src.mCompatIgnoreVisibility,
                src.mSystemWindowInsetsConsumed ? null : src.mTypeBoundingRectsMap,
                src.mStableInsetsConsumed ? null : src.mTypeMaxBoundingRectsMap,
                src.mFrameWidth,
                src.mFrameHeight);
    }

    @Nullable
    private static DisplayCutout displayCutoutCopyConstructorArgument(@NonNull WindowInsets w) {
        if (w.mDisplayCutoutConsumed) {
            return null;
        } else if (w.mDisplayCutout == null) {
            return DisplayCutout.NO_CUTOUT;
        } else {
            return w.mDisplayCutout;
        }
    }

    /**
     * @return The insets that include system bars indicated by {@code typeMask}, taken from
     *         {@code typeInsetsMap}.
     */
    @NonNull
    static Insets getInsets(@NonNull Insets[] typeInsetsMap, @InsetsType int typeMask) {
        Insets result = null;
        for (@InsetsType int type : TYPES) {
            if ((typeMask & type) == 0) {
                continue;
            }
            Insets insets = typeInsetsMap[indexOf(type)];
            if (insets == null) {
                continue;
            }
            if (result == null) {
                result = insets;
            } else {
                result = Insets.max(result, insets);
            }
        }
        return result == null ? Insets.NONE : result;
    }

    /**
     * Sets all entries in {@code typeInsetsMap} that belong to {@code typeMask} to {@code insets},
     */
    private static void setInsets(@NonNull Insets[] typeInsetsMap, @InsetsType int typeMask,
            @NonNull Insets insets) {
        for (@InsetsType int type : TYPES) {
            if ((typeMask & type) == 0) {
                continue;
            }
            typeInsetsMap[indexOf(type)] = insets;
        }
    }

    @Hide
    @UnsupportedAppUsage
    public WindowInsets(@Nullable Rect systemWindowInsets) {
        this(createCompatTypeMap(systemWindowInsets), null, new boolean[TYPES.length], false, 0,
                false, 0, null, null, null, null, systemBars(),
                false /* compatIgnoreVisibility */, new Rect[TYPES.length][], null, 0, 0);
    }

    /**
     * Creates a indexOf(type) -> inset map for which the {@code insets} is just mapped to
     * {@link Type#statusBars()} and {@link Type#navigationBars()}, depending on the
     * location of the inset.
     */
    @Hide
    @VisibleForTesting
    @Nullable
    public static Insets[] createCompatTypeMap(@Nullable Rect insets) {
        if (insets == null) {
            return null;
        }
        Insets[] typeInsetsMap = new Insets[TYPES.length];
        assignCompatInsets(typeInsetsMap, insets);
        return typeInsetsMap;
    }

    @Hide
    @VisibleForTesting
    public static void assignCompatInsets(@NonNull Insets[] typeInsetsMap, @NonNull Rect insets) {
        typeInsetsMap[indexOf(STATUS_BARS)] = Insets.of(0, insets.top, 0, 0);
        typeInsetsMap[indexOf(NAVIGATION_BARS)] =
                Insets.of(insets.left, 0, insets.right, insets.bottom);
    }

    @Hide
    @VisibleForTesting
    @NonNull
    private static boolean[] createCompatVisibilityMap(@Nullable Insets[] typeInsetsMap) {
        final boolean[] typeVisibilityMap = new boolean[TYPES.length];
        if (typeInsetsMap == null) {
            return typeVisibilityMap;
        }
        for (@InsetsType int type : TYPES) {
            final int index = indexOf(type);
            if (!Insets.NONE.equals(typeInsetsMap[index])) {
                typeVisibilityMap[index] = true;
            }
        }
        return typeVisibilityMap;
    }

    /**
     * Used to provide a safe copy of the system window insets to pass through
     * to the existing fitSystemWindows method and other similar internals.
     *
     * @deprecated use {@link #getSystemWindowInsets()} instead.
     */
    @Hide
    @Deprecated
    @NonNull
    public Rect getSystemWindowInsetsAsRect() {
        if (mTempRect == null) {
            mTempRect = new Rect();
        }
        Insets insets = getSystemWindowInsets();
        mTempRect.set(insets.left, insets.top, insets.right, insets.bottom);
        return mTempRect;
    }

    /**
     * Returns the system window insets in pixels.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return The system window insets
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     */
    @Deprecated
    @NonNull
    public Insets getSystemWindowInsets() {
        Insets result = mCompatIgnoreVisibility
                ? getInsetsIgnoringVisibility(mCompatInsetsTypes & ~ime())
                : getInsets(mCompatInsetsTypes);

        // We can't query max insets for IME, so we need to add it manually after.
        if ((mCompatInsetsTypes & ime()) != 0 && mCompatIgnoreVisibility) {
            result = Insets.max(result, getInsets(ime()));
        }
        return result;
    }

    /**
     * Returns the insets of a specific set of windows causing insets, denoted by the
     * {@code typeMask} bit mask of {@link Type}s.
     *
     * @param typeMask Bit mask of {@link Type}s to query the insets for.
     * @return The insets.
     */
    @NonNull
    public Insets getInsets(@InsetsType int typeMask) {
        return getInsets(mTypeInsetsMap, typeMask);
    }

    /**
     * Returns the insets a specific set of windows can cause, denoted by the
     * {@code typeMask} bit mask of {@link Type}s, regardless of whether that type is
     * currently visible or not.
     *
     * <p>The insets represents the area of a a window that that <b>may</b> be partially
     * or fully obscured by the system window identified by {@code type}. This value does not
     * change based on the visibility state of those elements. For example, if the status bar is
     * normally shown, but temporarily hidden, the inset returned here will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @param typeMask Bit mask of {@link Type}s to query the insets for.
     * @return The insets.
     *
     * @throws IllegalArgumentException If the caller tries to query {@link Type#ime()}. Insets are
     *                                  not available if the IME isn't visible as the height of the
     *                                  IME is dynamic depending on the {@link EditorInfo} of the
     *                                  currently focused view, as well as the UI state of the IME.
     */
    @NonNull
    public Insets getInsetsIgnoringVisibility(@InsetsType int typeMask) {
        if ((typeMask & IME) != 0) {
            throw new IllegalArgumentException("Unable to query the maximum insets for IME");
        }
        return getInsets(mTypeMaxInsetsMap, typeMask);
    }

    /**
     * Returns whether a set of windows that may cause insets is currently visible on screen,
     * regardless of whether it actually overlaps with this window.
     *
     * @param typeMask Bit mask of {@link Type}s to query visibility status.
     * @return {@code true} if and only if all windows included in {@code typeMask} are currently
     *         visible on screen.
     */
    public boolean isVisible(@InsetsType int typeMask) {
        for (@InsetsType int type : TYPES) {
            if ((typeMask & type) == 0) {
                continue;
            }
            if (!mTypeVisibilityMap[indexOf(type)]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the left system window inset in pixels.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return The left system window inset
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getSystemWindowInsetLeft() {
        return getSystemWindowInsets().left;
    }

    /**
     * Returns the top system window inset in pixels.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return The top system window inset
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getSystemWindowInsetTop() {
        return getSystemWindowInsets().top;
    }

    /**
     * Returns the right system window inset in pixels.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return The right system window inset
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getSystemWindowInsetRight() {
        return getSystemWindowInsets().right;
    }

    /**
     * Returns the bottom system window inset in pixels.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return The bottom system window inset
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getSystemWindowInsetBottom() {
        return getSystemWindowInsets().bottom;
    }

    /**
     * Returns true if this WindowInsets has nonzero system window insets.
     *
     * <p>The system window inset represents the area of a full-screen window that is
     * partially or fully obscured by the status bar, navigation bar, IME or other system windows.
     * </p>
     *
     * @return true if any of the system window inset values are nonzero
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public boolean hasSystemWindowInsets() {
        return !getSystemWindowInsets().equals(Insets.NONE);
    }

    /**
     * Returns true if this WindowInsets has any nonzero insets.
     *
     * @return true if any inset values are nonzero
     */
    public boolean hasInsets() {
        return !getInsets(mTypeInsetsMap, all()).equals(Insets.NONE)
                || !getInsets(mTypeMaxInsetsMap, all()).equals(Insets.NONE)
                || mDisplayCutout != null || mRoundedCorners != null;
    }

    /**
     * Returns a list of {@link Rect}s, each of which is the bounding rectangle for an area
     * that is being partially or fully obscured inside the window.
     *
     * <p>
     * May be used with or instead of {@link Insets} for finer avoidance of regions that may be
     * partially obscuring the window but may be smaller than those provided by
     * {@link #getInsets(int)}.
     * </p>
     *
     * <p>
     * The {@link Rect}s returned are always cropped to the bounds of the window frame and their
     * coordinate values are relative to the {@link #getFrame()}, regardless of the window's
     * position on screen.
     * </p>
     *
     * <p>
     * If inset by {@link #inset(Insets)}, bounding rects that intersect with the provided insets
     * will be resized to only include the intersection with the remaining frame. Bounding rects
     * may be completely removed if they no longer intersect with the new instance.
     * </p>
     *
     * @param typeMask the insets type for which to obtain the bounding rectangles
     * @return the bounding rectangles
     */
    @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
    @NonNull
    public List<Rect> getBoundingRects(@InsetsType int typeMask) {
        return getBoundingRects(mTypeBoundingRectsMap, typeMask);
    }

    /**
     * Returns a list of {@link Rect}s, each of which is the bounding rectangle for an area that
     * can be partially or fully obscured inside the window, regardless of whether
     * that type is currently visible or not.
     *
     * <p> The bounding rects represent areas of a window that <b>may</b> be partially or fully
     * obscured by the {@code type}. This value does not change based on the visibility state of
     * those elements. For example, if the status bar is normally shown, but temporarily hidden,
     * the bounding rects returned here will provide the rects associated with the status bar being
     * shown.</p>
     *
     * <p>
     * May be used with or instead of {@link Insets} for finer avoidance of regions that may be
     * partially obscuring the window but may be smaller than those provided by
     * {@link #getInsetsIgnoringVisibility(int)}.
     * </p>
     *
     * <p>
     * The {@link Rect}s returned are always cropped to the bounds of the window frame and their
     * coordinate values are relative to the {@link #getFrame()}, regardless of the window's
     * position on screen.
     * </p>
     *
     * @param typeMask the insets type for which to obtain the bounding rectangles
     * @return the bounding rectangles
     * @throws IllegalArgumentException If the caller tries to query {@link Type#ime()}. Bounding
     *                                  rects are not available if the IME isn't visible as the
     *                                  height of the IME is dynamic depending on the
     *                                  {@link EditorInfo} of the currently focused view, as well
     *                                  as the UI state of the IME.
     */
    @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
    @NonNull
    public List<Rect> getBoundingRectsIgnoringVisibility(@InsetsType int typeMask) {
        if ((typeMask & IME) != 0) {
            throw new IllegalArgumentException("Unable to query the bounding rects for IME");
        }
        return getBoundingRects(mTypeMaxBoundingRectsMap, typeMask);
    }

    @NonNull
    private List<Rect> getBoundingRects(@NonNull Rect[][] typeBoundingRectsMap,
            @InsetsType int typeMask) {
        Rect[] allRects = null;
        for (@InsetsType int type : TYPES) {
            if ((typeMask & type) == 0) {
                continue;
            }
            final Rect[] rects = typeBoundingRectsMap[indexOf(type)];
            if (rects == null) {
                continue;
            }
            if (allRects == null) {
                allRects = rects;
            } else {
                final Rect[] concat = new Rect[allRects.length + rects.length];
                System.arraycopy(allRects, 0, concat, 0, allRects.length);
                System.arraycopy(rects, 0, concat, allRects.length, rects.length);
                allRects = concat;
            }
        }
        if (allRects == null) {
            return Collections.emptyList();
        }
        return Arrays.asList(allRects);
    }

    /**
     * Returns the display cutout if there is one.
     *
     * <p>Note: the display cutout will already be {@link #consumeDisplayCutout consumed} during
     * dispatch to {@link View#onApplyWindowInsets}, unless the window has requested a
     * {@link WindowManager.LayoutParams#layoutInDisplayCutoutMode} other than
     * {@link WindowManager.LayoutParams#LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER never} or
     * {@link WindowManager.LayoutParams#LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT default}.
     *
     * @return the display cutout or null if there is none
     * @see DisplayCutout
     */
    @Nullable
    public DisplayCutout getDisplayCutout() {
        return mDisplayCutout;
    }

    /**
     * Returns the {@link RoundedCorner} of the given position if there is one.
     *
     * @param position the position of the rounded corner on the display. The value should be one of
     *                 the following:
     *                 {@link RoundedCorner#POSITION_TOP_LEFT},
     *                 {@link RoundedCorner#POSITION_TOP_RIGHT},
     *                 {@link RoundedCorner#POSITION_BOTTOM_RIGHT},
     *                 {@link RoundedCorner#POSITION_BOTTOM_LEFT}.
     * @return the rounded corner of the given position. Returns {@code null} if there is none or
     *         the rounded corner area is not inside the application's bounds.
     */
    @Nullable
    public RoundedCorner getRoundedCorner(@RoundedCorner.Position int position) {
        return mRoundedCorners == null ? null : mRoundedCorners.getRoundedCorner(position);
    }

    /**
     * Returns the {@link Rect} of the maximum bounds of the system privacy indicator, for the
     * current orientation, in relative coordinates, or null if the bounds have not been loaded yet.
     * <p>
     * The privacy indicator bounds are determined by SystemUI, and subsequently loaded once the
     * StatusBar window has been created and attached. The bounds for all rotations are calculated
     * and loaded at once, and this value is only expected to ever change on display or font scale
     * changes. As long as there is a StatusBar window, this value should not be expected to be
     * null.
     * <p>
     * The privacy indicator shows over apps when an app uses the microphone or camera permissions,
     * while an app is in immersive mode.
     *
     * @return A rectangle representing the maximum bounds of the indicator
     */
    @Nullable
    public Rect getPrivacyIndicatorBounds() {
        return mPrivacyIndicatorBounds == null ? null
                : mPrivacyIndicatorBounds.getStaticPrivacyIndicatorBounds();
    }

    /**
     * Returns the display shape in the coordinate space of the window.
     *
     * @return the display shape
     * @see DisplayShape
     */
    @Nullable
    public DisplayShape getDisplayShape() {
        return mDisplayShape;
    }

    /**
     * Returns a copy of this WindowInsets with the cutout fully consumed.
     *
     * @return A modified copy of this WindowInsets
     * @deprecated Consuming of different parts individually of a {@link WindowInsets} instance is
     * deprecated, since {@link WindowInsets} contains many different insets. Use {@link #CONSUMED}
     * instead to stop dispatching insets.
     */
    @Deprecated
    @NonNull
    public WindowInsets consumeDisplayCutout() {
        return new WindowInsets(mSystemWindowInsetsConsumed ? null : mTypeInsetsMap,
                mStableInsetsConsumed ? null : mTypeMaxInsetsMap,
                mTypeVisibilityMap,
                mIsRound, mForceConsumingTypes, mForceConsumingOpaqueCaptionBar,
                mSuppressScrimTypes, null /* displayCutout */, mRoundedCorners,
                mPrivacyIndicatorBounds, mDisplayShape, mCompatInsetsTypes,
                mCompatIgnoreVisibility, mSystemWindowInsetsConsumed ? null : mTypeBoundingRectsMap,
                mStableInsetsConsumed ? null : mTypeMaxBoundingRectsMap,
                mFrameWidth, mFrameHeight);
    }


    /**
     * Check if these insets have been fully consumed.
     *
     * <p>Insets are considered "consumed" if the applicable <code>consume*</code> methods
     * have been called such that all insets have been set to zero. This affects propagation of
     * insets through the view hierarchy; insets that have not been fully consumed will continue
     * to propagate down to child views.</p>
     *
     * <p>The result of this method is equivalent to the return value of
     * {@link View#fitSystemWindows(android.graphics.Rect)}.</p>
     *
     * @return true if the insets have been fully consumed.
     */
    public boolean isConsumed() {
        return mSystemWindowInsetsConsumed && mStableInsetsConsumed
                && mDisplayCutoutConsumed;
    }

    /**
     * Returns true if the associated window has a round shape.
     *
     * <p>A round window's left, top, right and bottom edges reach all the way to the
     * associated edges of the window but the corners may not be visible. Views responding
     * to round insets should take care to not lay out critical elements within the corners
     * where they may not be accessible.</p>
     *
     * @return True if the window is round
     */
    public boolean isRound() {
        return mIsRound;
    }

    /**
     * Returns a copy of this WindowInsets with the system window insets fully consumed.
     *
     * @return A modified copy of this WindowInsets
     * @deprecated Consuming of different parts individually of a {@link WindowInsets} instance is
     * deprecated, since {@link WindowInsets} contains many different insets. Use {@link #CONSUMED}
     * instead to stop dispatching insets.
     */
    @Deprecated
    @NonNull
    public WindowInsets consumeSystemWindowInsets() {
        return new WindowInsets(null, null,
                mTypeVisibilityMap,
                mIsRound, mForceConsumingTypes, mForceConsumingOpaqueCaptionBar,
                mSuppressScrimTypes,
                // If the system window insets types contain displayCutout, we should also consume
                // it.
                (mCompatInsetsTypes & displayCutout()) != 0
                        ? null : displayCutoutCopyConstructorArgument(this),
                mRoundedCorners, mPrivacyIndicatorBounds, mDisplayShape, mCompatInsetsTypes,
                mCompatIgnoreVisibility, null, null, mFrameWidth, mFrameHeight);
    }

    // TODO(b/119190588): replace @code with @link below
    /**
     * Returns a copy of this WindowInsets with selected system window insets replaced
     * with new values.
     *
     * <p>Note: If the system window insets are already consumed, this method will return them
     * unchanged on {@link android.os.Build.VERSION_CODES#Q Q} and later. Prior to
     * {@link android.os.Build.VERSION_CODES#Q Q}, the new values were applied regardless of
     * whether they were consumed, and this method returns invalid non-zero consumed insets.
     *
     * @param left New left inset in pixels
     * @param top New top inset in pixels
     * @param right New right inset in pixels
     * @param bottom New bottom inset in pixels
     * @return A modified copy of this WindowInsets
     * @deprecated use {@code Builder#Builder(WindowInsets)} with
     *             {@link Builder#setSystemWindowInsets(Insets)} instead.
     */
    @Deprecated
    @NonNull
    public WindowInsets replaceSystemWindowInsets(int left, int top, int right, int bottom) {
        // Compat edge case: what should this do if the insets have already been consumed?
        // On platforms prior to Q, the behavior was to override the insets with non-zero values,
        // but leave them consumed, which is invalid (consumed insets must be zero).
        // The behavior is now keeping them consumed and discarding the new insets.
        if (mSystemWindowInsetsConsumed) {
            return this;
        }
        return new Builder(this).setSystemWindowInsets(Insets.of(left, top, right, bottom)).build();
    }

    // TODO(b/119190588): replace @code with @link below
    /**
     * Returns a copy of this WindowInsets with selected system window insets replaced
     * with new values.
     *
     * <p>Note: If the system window insets are already consumed, this method will return them
     * unchanged on {@link android.os.Build.VERSION_CODES#Q Q} and later. Prior to
     * {@link android.os.Build.VERSION_CODES#Q Q}, the new values were applied regardless of
     * whether they were consumed, and this method returns invalid non-zero consumed insets.
     *
     * @param systemWindowInsets New system window insets. Each field is the inset in pixels
     *                           for that edge
     * @return A modified copy of this WindowInsets
     * @deprecated use {@code Builder#Builder(WindowInsets)} with
     *             {@link Builder#setSystemWindowInsets(Insets)} instead.
     */
    @Deprecated
    @NonNull
    public WindowInsets replaceSystemWindowInsets(Rect systemWindowInsets) {
        return replaceSystemWindowInsets(systemWindowInsets.left, systemWindowInsets.top,
                systemWindowInsets.right, systemWindowInsets.bottom);
    }

    /**
     * Returns the stable insets in pixels.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return The stable insets
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    @NonNull
    public Insets getStableInsets() {
        return getInsets(mTypeMaxInsetsMap, systemBars());
    }

    /**
     * Returns the top stable inset in pixels.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return The top stable inset
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getStableInsetTop() {
        return getStableInsets().top;
    }

    /**
     * Returns the left stable inset in pixels.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return The left stable inset
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getStableInsetLeft() {
        return getStableInsets().left;
    }

    /**
     * Returns the right stable inset in pixels.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return The right stable inset
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getStableInsetRight() {
        return getStableInsets().right;
    }

    /**
     * Returns the bottom stable inset in pixels.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return The bottom stable inset
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public int getStableInsetBottom() {
        return getStableInsets().bottom;
    }

    /**
     * Returns true if this WindowInsets has nonzero stable insets.
     *
     * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
     * partially or fully obscured by the system UI elements.  This value does not change
     * based on the visibility state of those elements; for example, if the status bar is
     * normally shown, but temporarily hidden, the stable inset will still provide the inset
     * associated with the status bar being shown.</p>
     *
     * @return true if any of the stable inset values are nonzero
     * @deprecated Use {@link #getInsetsIgnoringVisibility(int)} with {@link Type#systemBars()}
     * instead.
     */
    @Deprecated
    public boolean hasStableInsets() {
        return !getStableInsets().equals(Insets.NONE);
    }

    /**
     * Returns the system gesture insets.
     *
     * <p>The system gesture insets represent the area of a window where system gestures have
     * priority and may consume some or all touch input, e.g. due to the a system bar
     * occupying it, or it being reserved for touch-only gestures.
     *
     * <p>An app can declare priority over system gestures with
     * {@link View#setSystemGestureExclusionRects} outside of the
     * {@link #getMandatorySystemGestureInsets() mandatory system gesture insets}.
     *
     * <p>Note: the system will put a limit of <code>200dp</code> on the vertical extent of the
     * exclusions it takes into account. The limit does not apply while the navigation
     * bar is {@link View#SYSTEM_UI_FLAG_IMMERSIVE_STICKY stickily} hidden, nor to the
     * {@link android.inputmethodservice.InputMethodService input method} and
     * {@link Intent#CATEGORY_HOME home activity}.
     * </p>
     *
     *
     * <p>Simple taps are guaranteed to reach the window even within the system gesture insets,
     * as long as they are outside the {@link #getTappableElementInsets() system window insets}.
     *
     * <p>When {@link View#SYSTEM_UI_FLAG_LAYOUT_STABLE} is requested, an inset will be returned
     * even when the system gestures are inactive due to
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN} or
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION}.
     *
     * <p>This inset is consumed together with the {@link #getSystemWindowInsets()
     * system window insets} by {@link #consumeSystemWindowInsets()}.
     *
     * @see #getMandatorySystemGestureInsets
     * @deprecated Use {@link #getInsets(int)} with {@link Type#systemGestures()} instead.
     */
    @Deprecated
    @NonNull
    public Insets getSystemGestureInsets() {
        return getInsets(mTypeInsetsMap, SYSTEM_GESTURES);
    }

    /**
     * Returns the mandatory system gesture insets.
     *
     * <p>The mandatory system gesture insets represent the area of a window where mandatory system
     * gestures have priority and may consume some or all touch input, e.g. due to the a system bar
     * occupying it, or it being reserved for touch-only gestures.
     *
     * <p>In contrast to {@link #getSystemGestureInsets regular system gestures}, <b>mandatory</b>
     * system gestures cannot be overridden by {@link View#setSystemGestureExclusionRects}.
     *
     * <p>Simple taps are guaranteed to reach the window even within the system gesture insets,
     * as long as they are outside the {@link #getTappableElementInsets() system window insets}.
     *
     * <p>When {@link View#SYSTEM_UI_FLAG_LAYOUT_STABLE} is requested, an inset will be returned
     * even when the system gestures are inactive due to
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN} or
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION}.
     *
     * <p>This inset is consumed together with the {@link #getSystemWindowInsets()
     * system window insets} by {@link #consumeSystemWindowInsets()}.
     *
     * @see #getSystemGestureInsets
     * @deprecated Use {@link #getInsets(int)} with {@link Type#mandatorySystemGestures()} instead.
     */
    @Deprecated
    @NonNull
    public Insets getMandatorySystemGestureInsets() {
        return getInsets(mTypeInsetsMap, MANDATORY_SYSTEM_GESTURES);
    }

    /**
     * Returns the tappable element insets.
     *
     * <p>The tappable element insets represent how much tappable elements <b>must at least</b> be
     * inset to remain both tappable and visually unobstructed by persistent system windows.
     *
     * <p>This may be smaller than {@link #getSystemWindowInsets()} if the system window is
     * largely transparent and lets through simple taps (but not necessarily more complex gestures).
     *
     * <p>Note that generally, tappable elements <strong>should</strong> be aligned with the
     * {@link #getSystemWindowInsets() system window insets} instead to avoid overlapping with the
     * system bars.
     *
     * <p>When {@link View#SYSTEM_UI_FLAG_LAYOUT_STABLE} is requested, an inset will be returned
     * even when the area covered by the inset would be tappable due to
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN} or
     * {@link View#SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION}.
     *
     * <p>This inset is consumed together with the {@link #getSystemWindowInsets()
     * system window insets} by {@link #consumeSystemWindowInsets()}.
     *
     * @deprecated Use {@link #getInsets(int)} with {@link Type#tappableElement()} instead.
     */
    @Deprecated
    @NonNull
    public Insets getTappableElementInsets() {
        return getInsets(mTypeInsetsMap, TAPPABLE_ELEMENT);
    }

    /**
     * Returns a copy of this WindowInsets with the stable insets fully consumed.
     *
     * @return A modified copy of this WindowInsets
     * @deprecated Consuming of different parts individually of a {@link WindowInsets} instance is
     * deprecated, since {@link WindowInsets} contains many different insets. Use {@link #CONSUMED}
     * instead to stop dispatching insets. On {@link android.os.Build.VERSION_CODES#R R}, this
     * method has no effect.
     */
    @Deprecated
    @NonNull
    public WindowInsets consumeStableInsets() {
        return this;
    }

    @Hide
    @InsetsType
    public int getForceConsumingTypes() {
        return mForceConsumingTypes;
    }

    @Hide
    public boolean isForceConsumingOpaqueCaptionBar() {
        return mForceConsumingOpaqueCaptionBar;
    }

    @Hide
    @InsetsType
    public int getSuppressScrimTypes() {
        return mSuppressScrimTypes;
    }

    @Override
    public String toString() {
        final var result = new StringBuilder("WindowInsets{\n    ");
        for (@InsetsType int type : TYPES) {
            final int index = indexOf(type);
            final Insets insets = mTypeInsetsMap[index];
            final Insets maxInsets = mTypeMaxInsetsMap[index];
            final boolean visible = mTypeVisibilityMap[index];
            if (!Insets.NONE.equals(insets) || !Insets.NONE.equals(maxInsets) || visible) {
                result.append(Type.toString(type)).append("=").append(insets)
                        .append(" max=").append(maxInsets)
                        .append(" vis=").append(visible)
                        .append(" boundingRects=")
                        .append(Arrays.toString(mTypeBoundingRectsMap[index]))
                        .append(" maxBoundingRects=")
                        .append(Arrays.toString(mTypeMaxBoundingRectsMap[index]))
                        .append("\n    ");
            }
        }

        result.append(mDisplayCutout != null ? "cutout=" + mDisplayCutout : "");
        result.append("\n    ");
        result.append(mRoundedCorners != null ? "roundedCorners=" + mRoundedCorners : "");
        result.append("\n    ");
        result.append(mPrivacyIndicatorBounds != null ? "privacyIndicatorBounds="
                + mPrivacyIndicatorBounds : "");
        result.append("\n    ");
        result.append(mDisplayShape != null ? "displayShape=" + mDisplayShape : "");
        result.append("\n    ");
        result.append("forceConsumingTypes=").append(Type.toString(mForceConsumingTypes));
        result.append("\n    ");
        result.append("forceConsumingOpaqueCaptionBar=").append(mForceConsumingOpaqueCaptionBar);
        result.append("\n    ");
        result.append("suppressScrimTypes=").append(Type.toString(mSuppressScrimTypes));
        result.append("\n    ");
        result.append("compatInsetsTypes=").append(Type.toString(mCompatInsetsTypes));
        result.append("\n    ");
        result.append("compatIgnoreVisibility=").append(mCompatIgnoreVisibility);
        result.append("\n    ");
        result.append("systemWindowInsetsConsumed=").append(mSystemWindowInsetsConsumed);
        result.append("\n    ");
        result.append("stableInsetsConsumed=").append(mStableInsetsConsumed);
        result.append("\n    ");
        result.append("displayCutoutConsumed=").append(mDisplayCutoutConsumed);
        result.append("\n    ");
        result.append(isRound() ? "round" : "");
        result.append("\n    ");
        result.append("frameWidth=").append(mFrameWidth);
        result.append("\n    ");
        result.append("frameHeight=").append(mFrameHeight);
        result.append("}");
        return result.toString();
    }

    /**
     * Returns a string of the changes of critical fields for debug.
     */
    @SuppressLint("SwitchIntDef")
    @NonNull
    String toDiffString(@Nullable WindowInsets other) {
        final var result = new StringBuilder();
        if (other == null
                || mFrameWidth != other.mFrameWidth
                || mFrameHeight != other.mFrameHeight) {
            result.append(mFrameWidth).append("x").append(mFrameHeight).append(" ");
        }
        final Insets[] thisInsetsMap = mTypeInsetsMap;
        final Insets[] thatInsetsMap = other != null ? other.mTypeInsetsMap : null;
        for (int i = 0; i < TYPES.length; i++) {
            @InsetsType final int type = TYPES[i];
            switch (type) {
                // These are the types that we want to debug.
                case STATUS_BARS, NAVIGATION_BARS, IME, MANDATORY_SYSTEM_GESTURES -> {
                    final Insets thisInsets = thisInsetsMap[i];
                    final Insets thatInsets = thatInsetsMap != null ? thatInsetsMap[i] : null;
                    if (!Objects.equals(thisInsets, thatInsets)) {
                        result.append(Type.toString(type)).append(":")
                                .append(toShortString(thisInsets)).append(" ");
                    }
                }
            }
        }
        return result.toString();
    }

    @NonNull
    private static String toShortString(Insets insets) {
        if (insets == null) {
            return "null";
        }
        return "["
                + insets.left + ","
                + insets.top + ","
                + insets.right + ","
                + insets.bottom + "]";
    }

    /**
     * Returns a copy of this instance inset in the given directions.
     *
     * @see #inset(int, int, int, int)
     * @deprecated use {@link #inset(Insets)}
     */
    @Hide
    @Deprecated
    @NonNull
    public WindowInsets inset(Rect r) {
        return inset(r.left, r.top, r.right, r.bottom);
    }

    /**
     * Returns a copy of this instance inset in the given directions.
     *
     * <p>This is intended for dispatching insets to areas of the window that are smaller than the
     * current area.
     *
     * <p>Example:
     * <pre>
     * childView.dispatchApplyWindowInsets(insets.inset(childMargins));
     * </pre>
     *
     * @param insets the amount of insets to remove from all sides.
     *
     * @see #inset(int, int, int, int)
     */
    @NonNull
    public WindowInsets inset(@NonNull Insets insets) {
        Objects.requireNonNull(insets);
        return inset(insets.left, insets.top, insets.right, insets.bottom);
    }

    /**
     * Returns a copy of this instance inset in the given directions.
     *
     * <p>This is intended for dispatching insets to areas of the window that are smaller than the
     * current area.
     *
     * <p>Example:
     * <pre>
     * childView.dispatchApplyWindowInsets(insets.inset(
     *         childMarginLeft, childMarginTop, childMarginBottom, childMarginRight));
     * </pre>
     *
     * @param left the amount of insets to remove from the left. Must be non-negative.
     * @param top the amount of insets to remove from the top. Must be non-negative.
     * @param right the amount of insets to remove from the right. Must be non-negative.
     * @param bottom the amount of insets to remove from the bottom. Must be non-negative.
     *
     * @return the inset insets
     *
     * @see #inset(Insets)
     */
    @NonNull
    public WindowInsets inset(@IntRange(from = 0) int left, @IntRange(from = 0) int top,
            @IntRange(from = 0) int right, @IntRange(from = 0) int bottom) {
        Preconditions.checkArgumentNonnegative(left);
        Preconditions.checkArgumentNonnegative(top);
        Preconditions.checkArgumentNonnegative(right);
        Preconditions.checkArgumentNonnegative(bottom);

        return insetUnchecked(left, top, right, bottom);
    }

    /**
     * Returns the assumed size of the window, relative to which the {@link #getInsets} and
     * {@link #getBoundingRects} have been calculated.
     *
     * <p> May be used with {@link #getBoundingRects} to better understand their position within
     * the window, such as the area between the edge of a bounding rect and the edge of the window.
     *
     * <p>Note: the size may not match the actual size of the window, which is determined during
     * the layout pass - as {@link WindowInsets} are dispatched before layout.
     *
     * <p>Caution: using this value in determining the actual window size may make the result of
     * layout passes unstable and should be avoided.
     *
     * @return the assumed size of the window during the inset calculation
     */
    @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
    @NonNull
    public Size getFrame() {
        return new Size(mFrameWidth, mFrameHeight);
    }

    /**
     * @see #inset(int, int, int, int)
     */
    @Hide
    @NonNull
    public WindowInsets insetUnchecked(int left, int top, int right, int bottom) {
        return new WindowInsets(
                mSystemWindowInsetsConsumed
                        ? null
                        : insetInsets(mTypeInsetsMap, left, top, right, bottom),
                mStableInsetsConsumed
                        ? null
                        : insetInsets(mTypeMaxInsetsMap, left, top, right, bottom),
                mTypeVisibilityMap,
                mIsRound, mForceConsumingTypes, mForceConsumingOpaqueCaptionBar,
                mSuppressScrimTypes,
                mDisplayCutoutConsumed
                        ? null
                        : mDisplayCutout == null
                                ? DisplayCutout.NO_CUTOUT
                                : mDisplayCutout.inset(left, top, right, bottom),
                mRoundedCorners == null
                        ? RoundedCorners.NO_ROUNDED_CORNERS
                        : mRoundedCorners.inset(left, top, right, bottom),
                mPrivacyIndicatorBounds == null
                        ? null
                        : mPrivacyIndicatorBounds.inset(left, top, right, bottom),
                mDisplayShape,
                mCompatInsetsTypes, mCompatIgnoreVisibility,
                mSystemWindowInsetsConsumed
                        ? null
                        : insetBoundingRects(mTypeBoundingRectsMap, left, top, right, bottom,
                                mFrameWidth, mFrameHeight),
                mStableInsetsConsumed
                        ? null
                        : insetBoundingRects(mTypeMaxBoundingRectsMap, left, top, right, bottom,
                                mFrameWidth, mFrameHeight),
                Math.max(0, mFrameWidth - left - right),
                Math.max(0, mFrameHeight - top - bottom));
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || !(o instanceof WindowInsets)) return false;
        WindowInsets that = (WindowInsets) o;

        return mIsRound == that.mIsRound
                && mForceConsumingTypes == that.mForceConsumingTypes
                && mForceConsumingOpaqueCaptionBar == that.mForceConsumingOpaqueCaptionBar
                && mSuppressScrimTypes == that.mSuppressScrimTypes
                && mSystemWindowInsetsConsumed == that.mSystemWindowInsetsConsumed
                && mStableInsetsConsumed == that.mStableInsetsConsumed
                && mDisplayCutoutConsumed == that.mDisplayCutoutConsumed
                && Arrays.equals(mTypeInsetsMap, that.mTypeInsetsMap)
                && Arrays.equals(mTypeMaxInsetsMap, that.mTypeMaxInsetsMap)
                && Arrays.equals(mTypeVisibilityMap, that.mTypeVisibilityMap)
                && Objects.equals(mDisplayCutout, that.mDisplayCutout)
                && Objects.equals(mRoundedCorners, that.mRoundedCorners)
                && Objects.equals(mPrivacyIndicatorBounds, that.mPrivacyIndicatorBounds)
                && Objects.equals(mDisplayShape, that.mDisplayShape)
                && Arrays.deepEquals(mTypeBoundingRectsMap, that.mTypeBoundingRectsMap)
                && Arrays.deepEquals(mTypeMaxBoundingRectsMap, that.mTypeMaxBoundingRectsMap)
                && mFrameWidth == that.mFrameWidth
                && mFrameHeight == that.mFrameHeight;
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(mTypeInsetsMap), Arrays.hashCode(mTypeMaxInsetsMap),
                Arrays.hashCode(mTypeVisibilityMap), mIsRound, mDisplayCutout, mRoundedCorners,
                mForceConsumingTypes, mForceConsumingOpaqueCaptionBar, mSuppressScrimTypes,
                mSystemWindowInsetsConsumed, mStableInsetsConsumed, mDisplayCutoutConsumed,
                mPrivacyIndicatorBounds, mDisplayShape, Arrays.deepHashCode(mTypeBoundingRectsMap),
                Arrays.deepHashCode(mTypeMaxBoundingRectsMap), mFrameWidth, mFrameHeight);
    }


    /**
     * Insets every inset in {@code typeInsetsMap} by the specified left, top, right, bottom.
     *
     * @return {@code typeInsetsMap} if no inset was modified; a copy of the map with the modified
     *          insets otherwise.
     */
    @NonNull
    private static Insets[] insetInsets(
            @NonNull Insets[] typeInsetsMap, int left, int top, int right, int bottom) {
        boolean cloned = false;
        for (@InsetsType int type : TYPES) {
            final int index = indexOf(type);
            final Insets insets = typeInsetsMap[index];
            if (insets == null) {
                continue;
            }
            Insets insetInsets = insetInsets(insets, left, top, right, bottom);
            if (insetInsets != insets) {
                if (!cloned) {
                    typeInsetsMap = typeInsetsMap.clone();
                    cloned = true;
                }
                typeInsetsMap[index] = insetInsets;
            }
        }
        return typeInsetsMap;
    }

    @NonNull
    static Insets insetInsets(@NonNull Insets insets, int left, int top, int right, int bottom) {
        int newLeft = Math.max(0, insets.left - left);
        int newTop = Math.max(0, insets.top - top);
        int newRight = Math.max(0, insets.right - right);
        int newBottom = Math.max(0, insets.bottom - bottom);
        if (newLeft == insets.left && newTop == insets.top
                && newRight == insets.right && newBottom == insets.bottom) {
            return insets;
        }
        return Insets.of(newLeft, newTop, newRight, newBottom);
    }

    @NonNull
    static Rect[][] insetBoundingRects(@NonNull Rect[][] typeBoundingRectsMap,
            int insetLeft, int insetTop, int insetRight, int insetBottom, int frameWidth,
            int frameHeight) {
        if (insetLeft == 0 && insetTop == 0 && insetRight == 0 && insetBottom == 0) {
            return typeBoundingRectsMap;
        }
        boolean cloned = false;
        for (@InsetsType int type : TYPES) {
            final int index = indexOf(type);
            final Rect[] boundingRects = typeBoundingRectsMap[index];
            if (boundingRects == null) {
                continue;
            }
            final Rect[] insetBoundingRects = insetBoundingRects(boundingRects,
                    insetLeft, insetTop, insetRight, insetBottom, frameWidth, frameHeight);
            if (!Arrays.equals(insetBoundingRects, boundingRects)) {
                if (!cloned) {
                    typeBoundingRectsMap = typeBoundingRectsMap.clone();
                    cloned = true;
                }
                typeBoundingRectsMap[index] = insetBoundingRects;
            }
        }
        return typeBoundingRectsMap;
    }

    @NonNull
    static Rect[] insetBoundingRects(@NonNull Rect[] boundingRects,
            int left, int top, int right, int bottom, int frameWidth, int frameHeight) {
        final List<Rect> insetBoundingRectsList = new ArrayList<>();
        for (int i = 0; i < boundingRects.length; i++) {
            final Rect insetRect = insetRect(boundingRects[i], left, top, right, bottom,
                    frameWidth, frameHeight);
            if (insetRect != null) {
                insetBoundingRectsList.add(insetRect);
            }
        }
        return insetBoundingRectsList.toArray(new Rect[0]);
    }

    @Nullable
    private static Rect insetRect(@Nullable Rect orig, int insetLeft, int insetTop, int insetRight,
            int insetBottom, int frameWidth, int frameHeight) {
        if (orig == null) {
            return null;
        }

        // Calculate the inset frame, and leave it in that coordinate space for easier comparison
        // against the |orig| rect.
        final Rect insetFrame = new Rect(insetLeft, insetTop, frameWidth - insetRight,
                frameHeight - insetBottom);
        // Then the intersecting portion of |orig| with the inset |insetFrame|.
        final Rect insetRect = new Rect();
        if (insetRect.setIntersect(insetFrame, orig)) {
            // The intersection is the inset rect, but its position must be shifted to be relative
            // to the frame. Since the new frame will start at left=|insetLeft| and top=|insetTop|,
            // just offset that much back in the direction of the origin of the frame.
            insetRect.offset(-insetLeft, -insetTop);
            return insetRect;
        } else {
            // The |orig| rect does not intersect with the new frame at all, so don't report it.
            return null;
        }
    }

    /**
     * @return whether system window insets have been consumed.
     */
    boolean isSystemWindowInsetsConsumed() {
        return mSystemWindowInsetsConsumed;
    }

    /**
     * Builder for WindowInsets.
     */
    public static final class Builder {

        @NonNull
        private final Insets[] mTypeInsetsMap;
        @NonNull
        private final Insets[] mTypeMaxInsetsMap;
        @NonNull
        private final boolean[] mTypeVisibilityMap;
        @NonNull
        private final Rect[][] mTypeBoundingRectsMap;
        @NonNull
        private final Rect[][] mTypeMaxBoundingRectsMap;
        private @InsetsType int mCompatInsetTypes = systemBars();
        private boolean mCompatIgnoreVisibility;
        private boolean mSystemInsetsConsumed = true;
        private boolean mStableInsetsConsumed = true;

        @Nullable
        private DisplayCutout mDisplayCutout;
        @Nullable
        private RoundedCorners mRoundedCorners = RoundedCorners.NO_ROUNDED_CORNERS;
        @Nullable
        private DisplayShape mDisplayShape = DisplayShape.NONE;

        private boolean mIsRound;
        @InsetsType
        private int mForceConsumingTypes;
        private boolean mForceConsumingOpaqueCaptionBar;
        @InsetsType
        private int mSuppressScrimTypes;

        @Nullable
        private PrivacyIndicatorBounds mPrivacyIndicatorBounds = new PrivacyIndicatorBounds();
        private int mFrameWidth;
        private int mFrameHeight;

        /**
         * Creates a builder where all insets are initially consumed.
         */
        public Builder() {
            mTypeInsetsMap = new Insets[TYPES.length];
            mTypeMaxInsetsMap = new Insets[TYPES.length];
            mTypeVisibilityMap = new boolean[TYPES.length];
            mTypeBoundingRectsMap = new Rect[TYPES.length][];
            mTypeMaxBoundingRectsMap = new Rect[TYPES.length][];
        }

        /**
         * Creates a builder where all insets are initialized from {@link WindowInsets}.
         *
         * @param insets the instance to initialize from.
         */
        public Builder(@NonNull WindowInsets insets) {
            mTypeInsetsMap = insets.mTypeInsetsMap.clone();
            mTypeMaxInsetsMap = insets.mTypeMaxInsetsMap.clone();
            mTypeVisibilityMap = insets.mTypeVisibilityMap.clone();
            mCompatInsetTypes = insets.mCompatInsetsTypes;
            mCompatIgnoreVisibility = insets.mCompatIgnoreVisibility;
            mSystemInsetsConsumed = insets.mSystemWindowInsetsConsumed;
            mStableInsetsConsumed = insets.mStableInsetsConsumed;
            mDisplayCutout = displayCutoutCopyConstructorArgument(insets);
            mRoundedCorners = insets.mRoundedCorners;
            mIsRound = insets.mIsRound;
            mForceConsumingTypes = insets.mForceConsumingTypes;
            mForceConsumingOpaqueCaptionBar = insets.mForceConsumingOpaqueCaptionBar;
            mSuppressScrimTypes = insets.mSuppressScrimTypes;
            mPrivacyIndicatorBounds = insets.mPrivacyIndicatorBounds;
            mDisplayShape = insets.mDisplayShape;
            mTypeBoundingRectsMap = insets.mTypeBoundingRectsMap.clone();
            mTypeMaxBoundingRectsMap = insets.mTypeMaxBoundingRectsMap.clone();
            mFrameWidth = insets.mFrameWidth;
            mFrameHeight = insets.mFrameHeight;
        }

        /**
         * Sets system window insets in pixels.
         *
         * <p>The system window inset represents the area of a full-screen window that is
         * partially or fully obscured by the status bar, navigation bar, IME or other system
         * windows.</p>
         *
         * @see #getSystemWindowInsets()
         * @return itself
         * @deprecated Use {@link #setInsets(int, Insets)} with {@link Type#systemBars()} or
         *             {@link Type#displayCutout()}.
         */
        @Deprecated
        @NonNull
        public Builder setSystemWindowInsets(@NonNull Insets systemWindowInsets) {
            Objects.requireNonNull(systemWindowInsets);
            assignCompatInsets(mTypeInsetsMap, systemWindowInsets.toRect());
            // This should match the types used in assignCompatInsets.
            mCompatInsetTypes = STATUS_BARS | NAVIGATION_BARS;
            mCompatIgnoreVisibility = false;
            mSystemInsetsConsumed = false;
            return this;
        }

        /**
         * Sets system gesture insets in pixels.
         *
         * <p>The system gesture insets represent the area of a window where system gestures have
         * priority and may consume some or all touch input, e.g. due to the a system bar
         * occupying it, or it being reserved for touch-only gestures.
         *
         * @see #getSystemGestureInsets()
         * @return itself
         * @deprecated Use {@link #setInsets(int, Insets)} with {@link Type#systemGestures()}.
         */
        @Deprecated
        @NonNull
        public Builder setSystemGestureInsets(@NonNull Insets insets) {
            WindowInsets.setInsets(mTypeInsetsMap, SYSTEM_GESTURES, insets);
            return this;
        }

        /**
         * Sets mandatory system gesture insets in pixels.
         *
         * <p>The mandatory system gesture insets represent the area of a window where mandatory
         * system gestures have priority and may consume some or all touch input, e.g. due to the a
         * system bar occupying it, or it being reserved for touch-only gestures.
         *
         * <p>In contrast to {@link #setSystemGestureInsets regular system gestures},
         * <b>mandatory</b> system gestures cannot be overridden by
         * {@link View#setSystemGestureExclusionRects}.
         *
         * @see #getMandatorySystemGestureInsets()
         * @return itself
         * @deprecated Use {@link #setInsets(int, Insets)} with
         *             {@link Type#mandatorySystemGestures()}.
         */
        @Deprecated
        @NonNull
        public Builder setMandatorySystemGestureInsets(@NonNull Insets insets) {
            WindowInsets.setInsets(mTypeInsetsMap, MANDATORY_SYSTEM_GESTURES, insets);
            return this;
        }

        /**
         * Sets tappable element insets in pixels.
         *
         * <p>The tappable element insets represent how much tappable elements <b>must at least</b>
         * be inset to remain both tappable and visually unobstructed by persistent system windows.
         *
         * @see #getTappableElementInsets()
         * @return itself
         * @deprecated Use {@link #setInsets(int, Insets)} with {@link Type#tappableElement()}.
         */
        @Deprecated
        @NonNull
        public Builder setTappableElementInsets(@NonNull Insets insets) {
            WindowInsets.setInsets(mTypeInsetsMap, TAPPABLE_ELEMENT, insets);
            return this;
        }

        /**
         * Sets the insets of a specific window type in pixels.
         *
         * <p>The insets represents the area of a a window that is partially or fully obscured by
         * the system windows identified by {@code typeMask}.
         * </p>
         *
         * @see #getInsets(int)
         *
         * @param typeMask The bitmask of {@link Type} to set the insets for.
         * @param insets The insets to set.
         *
         * @return itself
         */
        @NonNull
        public Builder setInsets(@InsetsType int typeMask, @NonNull Insets insets) {
            Objects.requireNonNull(insets);
            WindowInsets.setInsets(mTypeInsetsMap, typeMask, insets);
            mSystemInsetsConsumed = false;
            return this;
        }

        /**
         * Sets the insets a specific window type in pixels, while ignoring its visibility state.
         *
         * <p>The insets represents the area of a a window that that <b>may</b> be partially
         * or fully obscured by the system window identified by {@code type}. This value does not
         * change based on the visibility state of those elements. For example, if the status bar is
         * normally shown, but temporarily hidden, the inset returned here will still provide the
         * inset associated with the status bar being shown.</p>
         *
         * @see #getInsetsIgnoringVisibility(int)
         *
         * @param typeMask The bitmask of {@link Type} to set the insets for.
         * @param insets The insets to set.
         *
         * @return itself
         *
         * @throws IllegalArgumentException If {@code typeMask} contains {@link Type#ime()}. Maximum
         *                                  insets are not available for this type as the height of
         *                                  the IME is dynamic depending on the {@link EditorInfo}
         *                                  of the currently focused view, as well as the UI
         *                                  state of the IME.
         */
        @NonNull
        public Builder setInsetsIgnoringVisibility(@InsetsType int typeMask, @NonNull Insets insets)
                throws IllegalArgumentException{
            if (typeMask == IME) {
                throw new IllegalArgumentException("Maximum inset not available for IME");
            }
            Objects.requireNonNull(insets);
            WindowInsets.setInsets(mTypeMaxInsetsMap, typeMask, insets);
            mStableInsetsConsumed = false;
            return this;
        }

        /**
         * Sets whether windows that can cause insets are currently visible on screen.
         *
         *
         * @see #isVisible(int)
         *
         * @param typeMask The bitmask of {@link Type} to set the visibility for.
         * @param visible Whether to mark the windows as visible or not.
         *
         * @return itself
         */
        @NonNull
        public Builder setVisible(@InsetsType int typeMask, boolean visible) {
            for (@InsetsType int type : TYPES) {
                if ((typeMask & type) == 0) {
                    continue;
                }
                mTypeVisibilityMap[indexOf(type)] = visible;
            }
            return this;
        }

        /**
         * Sets the stable insets in pixels.
         *
         * <p>The stable inset represents the area of a full-screen window that <b>may</b> be
         * partially or fully obscured by the system UI elements.  This value does not change
         * based on the visibility state of those elements; for example, if the status bar is
         * normally shown, but temporarily hidden, the stable inset will still provide the inset
         * associated with the status bar being shown.</p>
         *
         * @see #getStableInsets()
         * @return itself
         * @deprecated Use {@link #setInsetsIgnoringVisibility(int, Insets)} with
         *             {@link Type#systemBars()}.
         */
        @Deprecated
        @NonNull
        public Builder setStableInsets(@NonNull Insets stableInsets) {
            Objects.requireNonNull(stableInsets);
            assignCompatInsets(mTypeMaxInsetsMap, stableInsets.toRect());
            mStableInsetsConsumed = false;
            return this;
        }

        /**
         * Sets the display cutout.
         *
         * @see #getDisplayCutout()
         * @param displayCutout the display cutout or null if there is none
         * @return itself
         */
        @NonNull
        public Builder setDisplayCutout(@Nullable DisplayCutout displayCutout) {
            mDisplayCutout = displayCutout != null ? displayCutout : DisplayCutout.NO_CUTOUT;
            if (!mDisplayCutout.isEmpty()) {
                final Insets safeInsets = Insets.of(mDisplayCutout.getSafeInsets());
                final int index = indexOf(DISPLAY_CUTOUT);
                mTypeInsetsMap[index] = safeInsets;
                mTypeMaxInsetsMap[index] = safeInsets;
                mTypeVisibilityMap[index] = true;
            }
            return this;
        }

        @Hide
        @NonNull
        public Builder setRoundedCorners(@Nullable RoundedCorners roundedCorners) {
            mRoundedCorners = roundedCorners != null
                    ? roundedCorners : RoundedCorners.NO_ROUNDED_CORNERS;
            return this;
        }

        /**
         * Sets the rounded corner of given position.
         *
         * @see #getRoundedCorner(int)
         * @param position the position of this rounded corner
         * @param roundedCorner the rounded corner or null if there is none
         * @return itself
         */
        @NonNull
        public Builder setRoundedCorner(@RoundedCorner.Position int position,
                @Nullable RoundedCorner roundedCorner) {
            mRoundedCorners.setRoundedCorner(position, roundedCorner);
            return this;
        }

        @Hide
        @NonNull
        public Builder setPrivacyIndicatorBounds(@Nullable PrivacyIndicatorBounds bounds) {
            mPrivacyIndicatorBounds = bounds;
            return this;
        }

        /**
         * Sets the bounds of the system privacy indicator.
         *
         * @param bounds The bounds of the system privacy indicator
         */
        @NonNull
        public Builder setPrivacyIndicatorBounds(@Nullable Rect bounds) {
            //TODO 188788786: refactor the indicator bounds
            Rect[] boundsArr = { bounds, bounds, bounds, bounds };
            mPrivacyIndicatorBounds = new PrivacyIndicatorBounds(boundsArr, ROTATION_0);
            return this;
        }

        /**
         * Sets the display shape.
         *
         * @see #getDisplayShape()
         * @param displayShape the display shape.
         * @return itself.
         */
        @NonNull
        public Builder setDisplayShape(@NonNull DisplayShape displayShape) {
            mDisplayShape = displayShape;
            return this;
        }

        @Hide
        @NonNull
        public Builder setRound(boolean round) {
            mIsRound = round;
            return this;
        }

        @Hide
        @NonNull
        public Builder setForceConsumingTypes(@InsetsType int forceConsumingTypes) {
            mForceConsumingTypes = forceConsumingTypes;
            return this;
        }

        @Hide
        @NonNull
        public Builder setForceConsumingOpaqueCaptionBar(boolean forceConsumingOpaqueCaptionBar) {
            mForceConsumingOpaqueCaptionBar = forceConsumingOpaqueCaptionBar;
            return this;
        }

        @Hide
        @NonNull
        public Builder setSuppressScrimTypes(@InsetsType int suppressScrimTypes) {
            mSuppressScrimTypes = suppressScrimTypes;
            return this;
        }

        /**
         * Sets the bounding rects.
         *
         * @param typeMask the inset types to which these rects apply.
         * @param rects the bounding rects.
         * @return itself.
         */
        @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
        @NonNull
        public Builder setBoundingRects(@InsetsType int typeMask, @NonNull List<Rect> rects) {
            for (@InsetsType int type : TYPES) {
                if ((typeMask & type) == 0) {
                    continue;
                }
                mTypeBoundingRectsMap[indexOf(type)] = rects.toArray(new Rect[0]);
            }
            mSystemInsetsConsumed = false;
            return this;
        }

        /**
         * Sets the bounding rects while ignoring their visibility state.
         *
         * @param typeMask the inset types to which these rects apply.
         * @param rects the bounding rects.
         * @return itself.
         *
         * @throws IllegalArgumentException If {@code typeMask} contains {@link Type#ime()}.
         * Maximum bounding rects are not available for this type as the height of the IME is
         * dynamic depending on the {@link EditorInfo} of the currently focused view, as well as
         * the UI state of the IME.
         */
        @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
        @NonNull
        public Builder setBoundingRectsIgnoringVisibility(@InsetsType int typeMask,
                @NonNull List<Rect> rects) {
            if (typeMask == IME) {
                throw new IllegalArgumentException("Maximum bounding rects not available for IME");
            }
            for (@InsetsType int type : TYPES) {
                if ((typeMask & type) == 0) {
                    continue;
                }
                mTypeMaxBoundingRectsMap[indexOf(type)] = rects.toArray(new Rect[0]);
            }
            mStableInsetsConsumed = false;
            return this;
        }

        /**
         * Set the frame size.
         *
         * @param width the width of the frame.
         * @param height the height of the frame.
         * @return itself.
         */
        @FlaggedApi(Flags.FLAG_CUSTOMIZABLE_WINDOW_HEADERS)
        @NonNull
        public Builder setFrame(int width, int height) {
            mFrameWidth = width;
            mFrameHeight = height;
            return this;
        }

        /**
         * Builds a {@link WindowInsets} instance.
         *
         * @return the {@link WindowInsets} instance.
         */
        @NonNull
        public WindowInsets build() {
            return new WindowInsets(mSystemInsetsConsumed ? null : mTypeInsetsMap,
                    mStableInsetsConsumed ? null : mTypeMaxInsetsMap, mTypeVisibilityMap,
                    mIsRound, mForceConsumingTypes, mForceConsumingOpaqueCaptionBar,
                    mSuppressScrimTypes, mDisplayCutout, mRoundedCorners, mPrivacyIndicatorBounds,
                    mDisplayShape, mCompatInsetTypes, mCompatIgnoreVisibility,
                    mSystemInsetsConsumed ? null : mTypeBoundingRectsMap,
                    mStableInsetsConsumed ? null : mTypeMaxBoundingRectsMap,
                    mFrameWidth, mFrameHeight);
        }
    }

    /**
     * Class that defines different types of sources causing window insets.
     *
     * <p>Each type is represented by an integer bit flag. Types can be combined using bitwise OR
     * (e.g. {@code Type.statusBars() | Type.navigationBars()}) and passed to query methods such as
     * {@link WindowInsets#getInsets(int)}, {@link WindowInsets#getInsetsIgnoringVisibility(int)},
     * {@link WindowInsets#isVisible(int)}, {@link WindowInsets#getBoundingRects(int)}, or to
     * {@link WindowInsetsController} methods to request showing or hiding system elements.</p>
     */
    public static final class Type {

        static final int STATUS_BARS = 1 << 0;
        static final int NAVIGATION_BARS = 1 << 1;
        static final int CAPTION_BAR = 1 << 2;
        static final int IME = 1 << 3;
        static final int SYSTEM_GESTURES = 1 << 4;
        static final int MANDATORY_SYSTEM_GESTURES = 1 << 5;
        static final int TAPPABLE_ELEMENT = 1 << 6;
        static final int DISPLAY_CUTOUT = 1 << 7;
        static final int SYSTEM_OVERLAYS = 1 << 8;

        /**
         * The array of all insets types.
         */
        @Hide
        @NonNull
        public static final int[] TYPES = {
                STATUS_BARS,
                NAVIGATION_BARS,
                CAPTION_BAR,
                IME,
                SYSTEM_GESTURES,
                MANDATORY_SYSTEM_GESTURES,
                TAPPABLE_ELEMENT,
                DISPLAY_CUTOUT,
                SYSTEM_OVERLAYS,
        };

        /** The bitmask of all insets types combined. */
        @InsetsType
        static final int ALL = STATUS_BARS | NAVIGATION_BARS | CAPTION_BAR | IME | SYSTEM_GESTURES
                | MANDATORY_SYSTEM_GESTURES | TAPPABLE_ELEMENT | DISPLAY_CUTOUT | SYSTEM_OVERLAYS;

        /** The bitmask of default visible insets types. */
        @InsetsType
        static final int DEFAULT_VISIBLE = ALL & ~IME;

        /**
         * Gets the index of the bit corresponding to the given type.
         *
         * @param type the type to get the bit index of.
         */
        @Hide
        public static int indexOf(@InsetsType int type) {
            switch (type) {
                case STATUS_BARS:
                    return 0;
                case NAVIGATION_BARS:
                    return 1;
                case CAPTION_BAR:
                    return 2;
                case IME:
                    return 3;
                case SYSTEM_GESTURES:
                    return 4;
                case MANDATORY_SYSTEM_GESTURES:
                    return 5;
                case TAPPABLE_ELEMENT:
                    return 6;
                case DISPLAY_CUTOUT:
                    return 7;
                case SYSTEM_OVERLAYS:
                    return 8;
                default:
                    throw new IllegalArgumentException("Unknown insets type: " + type);
            }
        }

        @TestApi
        @NonNull
        @SuppressLint("UnflaggedApi") // @TestApi without associated feature.
        public static String toString(@InsetsType int types) {
            if (types == 0) {
                return "";
            }
            final StringBuilder result = new StringBuilder();
            if ((types & STATUS_BARS) != 0) {
                result.append("statusBars ");
            }
            if ((types & NAVIGATION_BARS) != 0) {
                result.append("navigationBars ");
            }
            if ((types & CAPTION_BAR) != 0) {
                result.append("captionBar ");
            }
            if ((types & IME) != 0) {
                result.append("ime ");
            }
            if ((types & SYSTEM_GESTURES) != 0) {
                result.append("systemGestures ");
            }
            if ((types & MANDATORY_SYSTEM_GESTURES) != 0) {
                result.append("mandatorySystemGestures ");
            }
            if ((types & TAPPABLE_ELEMENT) != 0) {
                result.append("tappableElement ");
            }
            if ((types & DISPLAY_CUTOUT) != 0) {
                result.append("displayCutout ");
            }
            if ((types & SYSTEM_OVERLAYS) != 0) {
                result.append("systemOverlays ");
            }
            if (result.length() > 0) {
                result.delete(result.length() - 1, result.length());
            }
            return result.toString();
        }

        private Type() {
        }

        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(flag = true, value = {
                STATUS_BARS,
                NAVIGATION_BARS,
                CAPTION_BAR,
                IME,
                SYSTEM_GESTURES,
                MANDATORY_SYSTEM_GESTURES,
                TAPPABLE_ELEMENT,
                DISPLAY_CUTOUT,
                SYSTEM_OVERLAYS,
        })
        public @interface InsetsType {
        }

        /**
         * Returns an insets type representing any system bars displaying device status.
         *
         * <p>Status bars typically display persistent indicators such as the clock, battery level,
         * signal strength, and notification icons.
         *
         * <p>This type of insets can be controlled dynamically via {@link WindowInsetsController}
         * APIs.
         *
         * @see #systemBars()
         * @see WindowInsetsController#show(int)
         * @see WindowInsetsController#hide(int)
         * @see WindowInsetsController#controlWindowInsetsAnimation
         */
        @InsetsType
        public static int statusBars() {
            return STATUS_BARS;
        }

        /**
         * Returns an insets type representing any system bars for navigation.
         *
         * <p>Navigation bars provide affordances for the user to navigate to other screens or
         * activities.
         *
         * <p>These insets can be controlled dynamically via {@link WindowInsetsController}
         * APIs.
         *
         * @see #systemBars()
         * @see WindowInsetsController#show(int)
         * @see WindowInsetsController#hide(int)
         * @see WindowInsetsController#controlWindowInsetsAnimation
         */
        @InsetsType
        public static int navigationBars() {
            return NAVIGATION_BARS;
        }

        /**
         * Returns an insets type representing the window of a caption bar.
         *
         * <p>A caption bar represents the window header / title bar provided by the system for
         * window decorations and management controls (such as minimize, maximize/restore, close,
         * and title text).
         *
         * <p>Applications targeting desktop environments can use this inset alongside
         * {@link WindowInsets#getBoundingRects(int)} to draw custom header content without
         * colliding with system window control buttons.
         *
         * @return An insets type representing the window of a caption bar.
         * @see #systemBars()
         * @see WindowInsets#getBoundingRects(int)
         */
        @InsetsType
        public static int captionBar() {
            return CAPTION_BAR;
        }

        /**
         * Returns an insets type representing the window of an on-screen Input Method Editor (IME).
         *
         * <p>The IME inset represents the area occupied by the on-screen software keyboard when
         * requested by an active text input field.
         *
         * <p><b>Floating & Undocked IMEs:</b> When the on-screen keyboard is configured in floating
         * or undocked mode (such as on tablets, foldables, desktop environments, or when selected
         * by the user), it floats above window content without docking to a screen edge. In
         * floating mode, the keyboard does not produce window insets, and querying {@link
         * WindowInsets#getInsets(int)} with {@code ime()} will return {@link Insets#NONE} (even
         * while the keyboard is visible). Applications should note that floating keyboards may
         * occlude underlying UI elements without causing the view hierarchy to inset or resize.
         *
         * <p><b>Note:</b> {@link WindowInsets#getInsetsIgnoringVisibility(int)} cannot be queried
         * for {@code ime()} because the height of the IME is determined dynamically by the focused
         * view's {@link EditorInfo} and the IME state; attempting to do so will throw an {@link
         * IllegalArgumentException}.
         *
         * @see WindowInsetsController#show(int)
         * @see WindowInsetsController#hide(int)
         * @see WindowInsetsAnimation.Callback
         */
        @InsetsType
        public static int ime() {
            return IME;
        }

        /**
         * Returns an insets type representing the system gesture insets.
         *
         * <p>The system gesture insets represent the area of a window where system gestures (such
         * as the edge-swipe back gesture or bottom-swipe home gesture) have priority and may
         * consume touch input before it reaches the window.
         *
         * <p>Simple taps are guaranteed to reach the window even within the system gesture insets,
         * as long as they are outside the areas reported by {@link #getSystemWindowInsets()
         * system window insets}.
         *
         * <p>Apps can declare priority over non-mandatory system gestures in specific sub-regions
         * using {@link View#setSystemGestureExclusionRects(List)}.
         *
         * @see #mandatorySystemGestures()
         * @see View#setSystemGestureExclusionRects(List)
         * @see WindowInsets#getInsetsIgnoringVisibility(int)
         */
        @InsetsType
        public static int systemGestures() {
            return SYSTEM_GESTURES;
        }

        /**
         * Returns an insets type representing the mandatory system gesture insets.
         *
         * <p>Mandatory system gesture insets represent the areas of a window where system gestures
         * are critical and <b>cannot</b> be overridden or opted out of by the application using
         * {@link View#setSystemGestureExclusionRects(List)}.
         *
         * @see #systemGestures()
         * @see View#setSystemGestureExclusionRects(List)
         */
        @InsetsType
        public static int mandatorySystemGestures() {
            return MANDATORY_SYSTEM_GESTURES;
        }

        /**
         * Returns an insets type representing the tappable element insets.
         *
         * <p>Apps should inset its tappable elements by at least this amount to ensure they can be
         * tapped.
         *
         * <p>This inset is always at most the size of {@link #systemBars}. It may be smaller than
         * the {@link #systemBars} inset if the system bars let through clean taps but not other
         * kinds of gestures.
         */
        @InsetsType
        public static int tappableElement() {
            return TAPPABLE_ELEMENT;
        }

        /**
         * Returns an insets type representing the area that used by {@link DisplayCutout}.
         *
         * <p>This is equivalent to the safe insets on {@link #getDisplayCutout()}.
         *
         * <p>Note: During dispatch to {@link View#onApplyWindowInsets}, if the window is using
         * the {@link WindowManager.LayoutParams#LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT default}
         * {@link WindowManager.LayoutParams#layoutInDisplayCutoutMode}, {@link #getDisplayCutout()}
         * will return {@code null} even if the window overlaps a display cutout area, in which case
         * the {@link #displayCutout() displayCutout() inset} will still report the accurate value.
         *
         * @see DisplayCutout#getSafeInsetLeft()
         * @see DisplayCutout#getSafeInsetTop()
         * @see DisplayCutout#getSafeInsetRight()
         * @see DisplayCutout#getSafeInsetBottom()
         */
        @InsetsType
        public static int displayCutout() {
            return DISPLAY_CUTOUT;
        }

        /**
         * Returns an insets type representing persistent, non-dismissible system overlays.
         *
         * <p>System overlays represent insets caused by system-provided UI elements overlaid on the
         * screen or window that cannot be hidden or controlled by client {@link
         * WindowInsetsController} requests.
         *
         * <p>For compatibility reasons, this type is included in {@link #systemBars()}, ensuring
         * views that fit {@link #systemBars()} automatically accommodate system overlays.
         *
         * @see #systemBars()
         */
        @InsetsType
        public static int systemOverlays() {
            return SYSTEM_OVERLAYS;
        }

        /**
         * Returns an aggregate insets type representing all system bars and persistent system
         * decorations.
         *
         * <p>Includes {@link #statusBars()}, {@link #navigationBars()}, {@link #captionBar()}, and
         * {@link #systemOverlays()}, but excludes {@link #ime()} and {@link #displayCutout()}.
         *
         * @see #statusBars()
         * @see #navigationBars()
         * @see #captionBar()
         * @see #systemOverlays()
         */
        @InsetsType
        public static int systemBars() {
            return STATUS_BARS | NAVIGATION_BARS | CAPTION_BAR | SYSTEM_OVERLAYS;
        }

        /**
         * @return Default visible types.
         */
        @Hide
        @InsetsType
        public static int defaultVisible() {
            return DEFAULT_VISIBLE;
        }

        /**
         * @return All inset types combined.
         */
        @Hide
        @InsetsType
        public static int all() {
            return ALL;
        }

        /**
         * @return System bars which can be controlled by {@link View.SystemUiVisibility}.
         */
        @Hide
        public static boolean hasCompatSystemBars(@InsetsType int types) {
            return (types & (STATUS_BARS | NAVIGATION_BARS)) != 0;
        }
    }

    /**
     * Class that defines different sides for insets.
     */
    public static final class Side {

        public static final int LEFT = 1 << 0;
        public static final int TOP = 1 << 1;
        public static final int RIGHT = 1 << 2;
        public static final int BOTTOM = 1 << 3;

        private Side() {
        }

        @Hide
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(flag = true, value = {
                LEFT,
                TOP,
                RIGHT,
                BOTTOM,
        })
        public @interface InsetsSide {
        }

        /**
         * @return all four sides.
         */
        @InsetsSide
        public static int all() {
            return LEFT | TOP | RIGHT | BOTTOM;
        }

        @Hide
        @NonNull
        public static String toString(@InsetsSide int sides) {
            final StringBuilder result = new StringBuilder();
            if ((sides & LEFT) != 0) {
                result.append("LEFT ");
            }
            if ((sides & TOP) != 0) {
                result.append("TOP ");
            }
            if ((sides & RIGHT) != 0) {
                result.append("RIGHT ");
            }
            if ((sides & BOTTOM) != 0) {
                result.append("BOTTOM ");
            }
            if (result.length() > 0) {
                result.delete(result.length() - 1, result.length());
            }
            return result.toString();
        }
    }
}
