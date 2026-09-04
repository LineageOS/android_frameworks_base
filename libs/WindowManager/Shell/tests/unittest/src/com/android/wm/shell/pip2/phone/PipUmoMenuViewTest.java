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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.PendingIntent;
import android.app.RemoteAction;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.R;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.pip.PipMediaController;
import com.android.wm.shell.common.pip.PipUiEventLogger;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Unit test against {@link PipUmoMenuView}.
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner.class)
@RequiresFlagsEnabled(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE)
public class PipUmoMenuViewTest extends ShellTestCase {

    private PipUmoMenuView mPipUmoMenuView;

    @Mock private PhonePipMenuController mMockController;
    @Mock private ShellExecutor mMockExecutor;
    @Mock private Handler mMockHandler;
    @Mock private PipUiEventLogger mMockPipUiEventLogger;
    @Mock private PipMediaController mMockMediaController;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockController.getMediaController()).thenReturn(mMockMediaController);
        mPipUmoMenuView = new PipUmoMenuView(mContext, mMockController, mMockExecutor,
                mMockHandler, mMockPipUiEventLogger);
    }

    @Test
    public void showMenu_fullState_visible() {
        mPipUmoMenuView.showMenu(MENU_STATE_FULL, new Rect(0, 0, 100, 100),
                true /* allowMenuTimeout */,
                false /* resizeMenuOnShow */,
                false /* withDelay */);

        assertEquals(View.VISIBLE, mPipUmoMenuView.getVisibility());
    }

    @Test
    public void showMenu_smallLandscape_extraActionsGroupStartAligned() {
        // Landscape, width < 320dp
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (300 * density);
        int height = (int) (200 * density);
        Rect smallLandscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.showMenu(MENU_STATE_FULL, smallLandscapeBounds,
                true, false, false);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) extraActionsGroup.getLayoutParams();

        assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, extraActionsGroup.getGravity());
        assertEquals(0, lp.width);
        assertEquals(1f, lp.weight, 0.01f);
    }

    @Test
    public void showMenu_largeLandscape_extraActionsGroupNotStartAligned() {
        // Landscape, width >= 320dp
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect largeLandscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.showMenu(MENU_STATE_FULL, largeLandscapeBounds,
                true, false, false);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) extraActionsGroup.getLayoutParams();

        assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, extraActionsGroup.getGravity());
        assertEquals(0, lp.width);
        assertEquals(1f, lp.weight, 0.01f);
    }

    @Test
    public void hideMenu_noneState_gone() {
        // First show it
        mPipUmoMenuView.showMenu(MENU_STATE_FULL, new Rect(0, 0, 100, 100),
                true, false, false);
        // Manually notify finish to update mMenuState, as animations are async in unit tests
        mPipUmoMenuView.notifyMenuStateChangeFinish(MENU_STATE_FULL);

        mPipUmoMenuView.hideMenu(null, true /* notifyMenuVisibility */,
                false /* resize */, PipMenuView.ANIM_TYPE_NONE);

        assertEquals(View.GONE, mPipUmoMenuView.getVisibility());
    }

    @Test
    public void onDismissClick_zeroAlpha_doesNotDismiss() {
        View dismissButton = mPipUmoMenuView.findViewById(R.id.dismiss);
        dismissButton.setAlpha(0f);

        dismissButton.performClick();

        verify(mMockController, never()).onPipDismiss();
    }

    @Test
    public void onExpandClick_zeroAlpha_doesNotExpand() {
        View expandButton = mPipUmoMenuView.findViewById(R.id.expand_button);
        expandButton.setAlpha(0f);

        expandButton.performClick();

        verify(mMockController, never()).onPipExpand();
    }

    @Test
    public void setActions_withPrimaryAction_bindsToPrimaryView() {
        RemoteAction primaryAction = createRemoteAction("Primary");
        mPipUmoMenuView.setActions(new Rect(0, 0, 100, 100), Collections.emptyList(),
                null /* closeAction */, primaryAction);

        View primaryActionView = mPipUmoMenuView.findViewById(R.id.primary_action);
        assertEquals(View.VISIBLE, primaryActionView.getVisibility());
    }

    @Test
    public void getEstimatedMinMenuSize_always_returnsNonZeroSize() {
        Size size = mPipUmoMenuView.getEstimatedMinMenuSize();

        assertNotEquals(0, size.getWidth());
        assertNotEquals(0, size.getHeight());
    }

    @Test
    public void getEstimatedMinMenuSize_portrait_zeroOrOneRegularActions_minPortraitWidth() {
        List<RemoteAction> actions = new ArrayList<>();
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        // Portrait bounds (width < height)
        mPipUmoMenuView.setActions(new Rect(0, 0, 100, 150), actions, null, primary);

        Size size = mPipUmoMenuView.getEstimatedMinMenuSize();
        float density = mContext.getResources().getDisplayMetrics().density;
        int expectedWidth = Math.round(PipUmoMenuSpec.BREAKPOINT_PORTRAIT_MIN_WIDTH_DP * density);

        assertEquals(expectedWidth, size.getWidth());
    }

    @Test
    public void getEstimatedMinMenuSize_portrait_twoOrMoreRegularActions_midPortraitWidth() {
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        // Portrait bounds (width < height)
        mPipUmoMenuView.setActions(new Rect(0, 0, 100, 150), actions, null, primary);

        Size size = mPipUmoMenuView.getEstimatedMinMenuSize();
        float density = mContext.getResources().getDisplayMetrics().density;
        int expectedWidth = Math.round(PipUmoMenuSpec.BREAKPOINT_PORTRAIT_MID_WIDTH_DP * density);

        assertEquals(expectedWidth, size.getWidth());
    }

    @Test
    public void getEstimatedMinMenuSize_landscape_zeroOrOneRegularActions_minLandscapeWidth() {
        List<RemoteAction> actions = new ArrayList<>();
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        // Landscape bounds (width > height)
        mPipUmoMenuView.setActions(new Rect(0, 0, 150, 100), actions, null, primary);

        Size size = mPipUmoMenuView.getEstimatedMinMenuSize();
        float density = mContext.getResources().getDisplayMetrics().density;
        int expectedWidth = Math.round(PipUmoMenuSpec.BREAKPOINT_LANDSCAPE_MIN_WIDTH_DP * density);

        assertEquals(expectedWidth, size.getWidth());
    }

    @Test
    public void getEstimatedMinMenuSize_landscape_twoOrMoreRegularActions_scrubberLandscapeWidth() {
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        // Landscape bounds (width > height)
        mPipUmoMenuView.setActions(new Rect(0, 0, 150, 100), actions, null, primary);

        Size size = mPipUmoMenuView.getEstimatedMinMenuSize();
        float density = mContext.getResources().getDisplayMetrics().density;
        int expectedWidth = Math.round(PipUmoMenuSpec.BREAKPOINT_LANDSCAPE_MIN_WIDTH_DP * density);

        assertEquals(expectedWidth, size.getWidth());
    }

    private void createMenuViewWithAccentColor(int accentColor) {
        android.content.res.Resources.Theme spyTheme = org.mockito.Mockito.spy(mContext.getTheme());
        android.content.res.TypedArray mockTypedArray = mock(android.content.res.TypedArray.class);

        org.mockito.Mockito.doAnswer(invocation -> {
            int[] attrs = invocation.getArgument(0);
            if (attrs != null && attrs.length > 0 && attrs[0] == android.R.attr.colorAccent) {
                return mockTypedArray;
            }
            return invocation.callRealMethod();
        }).when(spyTheme).obtainStyledAttributes(org.mockito.ArgumentMatchers.any(int[].class));

        when(mockTypedArray.getColor(
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(accentColor);

        android.content.Context contextWrapper = new android.content.ContextWrapper(mContext) {
            @Override
            public android.content.res.Resources.Theme getTheme() {
                return spyTheme;
            }
        };
        mPipUmoMenuView = new PipUmoMenuView(contextWrapper, mMockController, mMockExecutor,
                mMockHandler, mMockPipUiEventLogger);
    }

    @Test
    public void setActions_primaryAction_tintsIconDark() {
        createMenuViewWithAccentColor(0xFFFFFFFF); // High-contrast white accent

        RemoteAction primaryAction = mock(RemoteAction.class);
        Icon mockIcon = mock(Icon.class);
        when(primaryAction.getIcon()).thenReturn(mockIcon);
        when(primaryAction.isEnabled()).thenReturn(true);

        mPipUmoMenuView.setActions(new Rect(0, 0, 100, 100), Collections.emptyList(),
                null /* closeAction */, primaryAction);

        // Capture the listener passed to loadDrawableAsync
        ArgumentCaptor<Icon.OnDrawableLoadedListener> listenerCaptor =
                ArgumentCaptor.forClass(Icon.OnDrawableLoadedListener.class);
        verify(mockIcon).loadDrawableAsync(any(), listenerCaptor.capture(), any());

        Drawable mockDrawable = mock(Drawable.class);
        listenerCaptor.getValue().onDrawableLoaded(mockDrawable);

        // Verify tinting: 0xFF1C1C17 (black-ish color per UI mock)
        verify(mockDrawable).setTint(0xFF1C1C17);
    }

    @Test
    public void setActions_primaryAction_lowContrastBackground_tintsIconWhite() {
        createMenuViewWithAccentColor(0xFF000000); // Low-contrast black accent

        RemoteAction primaryAction = mock(RemoteAction.class);
        Icon mockIcon = mock(Icon.class);
        when(primaryAction.getIcon()).thenReturn(mockIcon);
        when(primaryAction.isEnabled()).thenReturn(true);

        mPipUmoMenuView.setActions(new Rect(0, 0, 100, 100), Collections.emptyList(),
                null /* closeAction */, primaryAction);

        // Capture the listener passed to loadDrawableAsync
        ArgumentCaptor<Icon.OnDrawableLoadedListener> listenerCaptor =
                ArgumentCaptor.forClass(Icon.OnDrawableLoadedListener.class);
        verify(mockIcon).loadDrawableAsync(any(), listenerCaptor.capture(), any());

        Drawable mockDrawable = mock(Drawable.class);
        listenerCaptor.getValue().onDrawableLoaded(mockDrawable);

        // Verify tinting: android.graphics.Color.WHITE because of low contrast with
        // dark background accent
        verify(mockDrawable).setTint(android.graphics.Color.WHITE);
    }

    @Test
    public void setActions_landscapeWithMedia_scrubberVisible() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.setActions(landscapeBounds, Collections.emptyList(),
                null /* closeAction */, createRemoteAction("Primary"));

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        boolean hasScrubber = false;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof MediaScrubberView) {
                hasScrubber = true;
                break;
            }
        }
        assertTrue("Scrubber should be visible in landscape with media session",
                hasScrubber);
    }

    @Test
    public void setActions_portraitWithMedia_scrubberHidden() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (200 * density);
        int height = (int) (350 * density);
        Rect portraitBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.setActions(portraitBounds, Collections.emptyList(),
                null /* closeAction */, createRemoteAction("Primary"));

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            assertFalse("Scrubber should be hidden in portrait mode",
                    extraActionsGroup.getChildAt(i) instanceof MediaScrubberView);
        }
    }

    @Test
    public void setActions_twoSecondaryActions_scrubberInMiddle() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);

        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        assertEquals(3, extraActionsGroup.getChildCount());
        assertTrue(extraActionsGroup.getChildAt(0) instanceof PipMenuActionView);
        assertTrue(extraActionsGroup.getChildAt(1) instanceof MediaScrubberView);
        assertTrue(extraActionsGroup.getChildAt(2) instanceof PipMenuActionView);
    }

    @Test
    public void setActions_smallLandscapeWithMedia_scrubberHidden() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        // Landscape, but width < 320dp (e.g. 300px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (300 * density);
        int height = (int) (200 * density);
        Rect smallLandscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.setActions(smallLandscapeBounds, Collections.emptyList(),
                null /* closeAction */, createRemoteAction("Primary"));

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        boolean hasScrubber = false;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof MediaScrubberView) {
                if (extraActionsGroup.getChildAt(i).getVisibility() == View.VISIBLE) {
                    hasScrubber = true;
                    break;
                }
            }
        }
        assertFalse("Scrubber should be hidden in small landscape", hasScrubber);
    }

    @Test
    public void setActions_smallLandscape_extraActionsGroupStartAligned() {
        // Landscape, width < 320dp
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (300 * density);
        int height = (int) (200 * density);
        Rect smallLandscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.setActions(smallLandscapeBounds, Collections.emptyList(),
                null, createRemoteAction("Primary"));

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) extraActionsGroup.getLayoutParams();

        assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, extraActionsGroup.getGravity());
        assertEquals(0, lp.width);
        assertEquals(1f, lp.weight, 0.01f);
    }

    @Test
    public void setActions_largeLandscape_extraActionsGroupNotStartAligned() {
        // Landscape, width >= 320dp
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect largeLandscapeBounds = new Rect(0, 0, width, height);

        mPipUmoMenuView.setActions(largeLandscapeBounds, Collections.emptyList(),
                null, createRemoteAction("Primary"));

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) extraActionsGroup.getLayoutParams();

        assertEquals(Gravity.START | Gravity.CENTER_VERTICAL, extraActionsGroup.getGravity());
        assertEquals(0, lp.width);
        assertEquals(1f, lp.weight, 0.01f);
    }

    @Test
    public void setActions_portraitWidthLessThan144dp_primaryActionCentered() {
        // Portrait, width < 144dp (e.g. 130px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (130 * density);
        int height = (int) (200 * density);
        Rect portraitBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        RemoteAction primary = createRemoteAction("Primary");

        mPipUmoMenuView.setActions(portraitBounds, actions, null, primary);

        LinearLayout extraActionsGroup =
                mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        LinearLayout bottomActionsContainer =
                mPipUmoMenuView.findViewById(R.id.bottom_actions_container);

        assertEquals("Extra actions group should be hidden (GONE)",
                View.GONE, extraActionsGroup.getVisibility());
        assertEquals("Bottom actions container should be centered horizontally at bottom",
                Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM,
                bottomActionsContainer.getGravity());

        View primaryActionView = mPipUmoMenuView.findViewById(R.id.primary_action);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) primaryActionView.getLayoutParams();
        assertEquals("Primary action view's marginEnd should be 0 when centered",
                0, lp.getMarginEnd());
    }

    @Test
    public void setActions_portraitWidthLessThan192dp_limitsTo1RegularAction() {
        // Portrait, 144dp <= width < 192dp (e.g. 180px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (180 * density);
        int height = (int) (250 * density);
        Rect portraitBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);

        mPipUmoMenuView.setActions(portraitBounds, actions, null, primary);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);

        int actionViewsCount = 0;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof PipMenuActionView) {
                actionViewsCount++;
            }
        }
        assertEquals("Should only add 1 regular action view to extraActionsGroup",
                1, actionViewsCount);

        View primaryActionView = mPipUmoMenuView.findViewById(R.id.primary_action);
        LinearLayout.LayoutParams lp =
                (LinearLayout.LayoutParams) primaryActionView.getLayoutParams();
        int expectedMarginEnd = mPipUmoMenuView.getResources()
                .getDimensionPixelSize(R.dimen.pip_action_padding);
        assertEquals("Primary action view's marginEnd should be default when not centered",
                expectedMarginEnd, lp.getMarginEnd());
    }

    @Test
    public void setActions_portraitWidthGreaterThanOrEqualTo192dp_noLimitRegularActions() {
        // Portrait, width >= 192dp (e.g. 250px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (250 * density);
        int height = (int) (300 * density);
        Rect portraitBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);

        mPipUmoMenuView.setActions(portraitBounds, actions, null, primary);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        int actionViewsCount = 0;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof PipMenuActionView) {
                actionViewsCount++;
            }
        }
        assertEquals("Should add all regular action views to extraActionsGroup",
                2, actionViewsCount);
    }

    @Test
    public void setActions_landscapeWidthLessThan192dp_limitsTo1RegularAction() {
        // Landscape, width < 192dp (e.g. 180px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (180 * density);
        int height = (int) (150 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);

        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);

        int actionViewsCount = 0;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof PipMenuActionView) {
                actionViewsCount++;
            }
        }
        assertEquals("Should only add 1 regular action view when landscape width < 192dp",
                1, actionViewsCount);
    }

    @Test
    public void setActions_landscapeWidthBetween192dpAnd320dp_noLimitRegularActions() {
        // Landscape, 192dp <= width < 320dp (e.g. 300px with 1.0 density)
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (300 * density);
        int height = (int) (180 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);

        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);

        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);

        int actionViewsCount = 0;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof PipMenuActionView) {
                actionViewsCount++;
            }
        }
        assertEquals("Should add all regular action views when landscape width >= 192dp",
                2, actionViewsCount);
    }

    @Test
    public void setActions_actionsAndBoundsUnchanged_doesNotRemoveChildViews() {
        // Setup PiP UMO menu in landscape with 2 secondary actions.
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);
        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        final AtomicInteger childRemovedCount = new AtomicInteger(0);
        extraActionsGroup.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {}

            @Override
            public void onChildViewRemoved(View parent, View child) {
                childRemovedCount.incrementAndGet();
            }
        });

        // Calling setActions with identical actions and bounds should bail early.
        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);

        // Verify that child views are not cleared or re-inflated.
        assertEquals("Child views should not be removed when setActions called with "
                        + "identical actions", 0, childRemovedCount.get());
    }

    @Test
    public void onPlaybackStateChanged_scrubberVisibilityUnchanged_doesNotRemoveChildViews() {
        // Setup PiP UMO menu in landscape with an active media session and 2 secondary actions.
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);
        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        final AtomicInteger childRemovedCount = new AtomicInteger(0);
        extraActionsGroup.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {}

            @Override
            public void onChildViewRemoved(View parent, View child) {
                childRemovedCount.incrementAndGet();
            }
        });

        mPipUmoMenuView.onPlaybackStateChanged(mock(PlaybackState.class));

        // Verify that child views are not detached when scrubber visibility is unchanged.
        assertEquals("Child views should not be removed when playback state updates",
                0, childRemovedCount.get());
    }

    @Test
    public void onPlaybackStateChanged_scrubberVisibilityToggled_updatesBottomRowLayout() {
        // Setup PiP UMO menu with scrubber visible, then simulate ending active media session.
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        actions.add(createRemoteAction("Secondary 2"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);
        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        assertEquals("Scrubber should be present initially", 3, extraActionsGroup.getChildCount());
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(false);

        mPipUmoMenuView.onPlaybackStateChanged(null);

        // Verify that the bottom row layout is rebuilt and scrubber removed when session ends.
        boolean hasScrubber = false;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof MediaScrubberView) {
                hasScrubber = true;
                break;
            }
        }
        assertFalse("Scrubber should be removed when media session becomes inactive", hasScrubber);
    }

    @Test
    public void onMediaMetadataChanged_updatesDurationWithoutRemovingChildViews() {
        // Setup PiP UMO menu with scrubber visible and register hierarchy listener.
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        float density = mContext.getResources().getDisplayMetrics().density;
        int width = (int) (350 * density);
        int height = (int) (200 * density);
        Rect landscapeBounds = new Rect(0, 0, width, height);
        List<RemoteAction> actions = new ArrayList<>();
        actions.add(createRemoteAction("Secondary 1"));
        RemoteAction primary = createRemoteAction("Primary");
        actions.add(primary);
        mPipUmoMenuView.setActions(landscapeBounds, actions, null, primary);
        LinearLayout extraActionsGroup = mPipUmoMenuView.findViewById(R.id.extra_actions_group);
        final AtomicInteger childRemovedCount = new AtomicInteger(0);
        extraActionsGroup.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {}

            @Override
            public void onChildViewRemoved(View parent, View child) {
                childRemovedCount.incrementAndGet();
            }
        });
        MediaMetadata metadata = new MediaMetadata.Builder()
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 12000L)
                .build();

        mPipUmoMenuView.onMediaMetadataChanged(metadata);

        // Verify that duration updates directly without detaching child action views.
        assertEquals("Child views should not be removed when metadata updates",
                0, childRemovedCount.get());
        MediaScrubberView scrubberView = null;
        for (int i = 0; i < extraActionsGroup.getChildCount(); i++) {
            if (extraActionsGroup.getChildAt(i) instanceof MediaScrubberView) {
                scrubberView = (MediaScrubberView) extraActionsGroup.getChildAt(i);
                break;
            }
        }
        assertEquals(12000, scrubberView.mSeekBar.getMax());
    }

    private RemoteAction createRemoteAction(String title) {
        return new RemoteAction(Icon.createWithResource(mContext, R.drawable.pip_expand),
                title, title, mock(PendingIntent.class));
    }
}
