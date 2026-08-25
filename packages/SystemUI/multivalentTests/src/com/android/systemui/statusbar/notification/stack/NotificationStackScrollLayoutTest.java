/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack;

import static android.view.WindowInsets.Type.ime;

import static com.android.systemui.Flags.FLAG_ANIMATE_SHADE_LS_ALPHA;
import static com.android.systemui.Flags.FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN;
import static com.android.systemui.flags.SceneContainerFlagParameterizationKt.parameterizeSceneContainerFlag;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.ROWS_ALL;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.ROWS_GENTLE;
import static com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout.RUBBER_BAND_FACTOR_NORMAL;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertTrue;

import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.DimenRes;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.testing.TestableLooper;
import android.testing.TestableResources;
import android.util.MathUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;

import com.android.keyguard.BouncerPanelExpansionCalculator;
import com.android.systemui.ExpandHelper;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.flags.DisableSceneContainer;
import com.android.systemui.flags.EnableSceneContainer;
import com.android.systemui.flags.FakeFeatureFlags;
import com.android.systemui.flags.FeatureFlags;
import com.android.systemui.flags.Flags;
import com.android.systemui.headline.shared.EnableHeadline;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.notifications.ui.YSpace;
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository;
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus;
import com.android.systemui.res.R;
import com.android.systemui.shade.QSHeaderBoundsProvider;
import com.android.systemui.shade.ShadeController;
import com.android.systemui.shade.transition.LargeScreenShadeInterpolator;
import com.android.systemui.statusbar.NotificationShelf;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.statusbar.SysuiStatusBarStateController;
import com.android.systemui.statusbar.notification.collection.EntryAdapter;
import com.android.systemui.statusbar.notification.collection.render.GroupExpansionManager;
import com.android.systemui.statusbar.notification.collection.render.GroupMembershipManager;
import com.android.systemui.statusbar.notification.emptyshade.ui.view.EmptyShadeView;
import com.android.systemui.statusbar.notification.footer.ui.view.FooterView;
import com.android.systemui.statusbar.notification.headsup.AvalancheController;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.row.ExpandableView;
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimBounds;
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimShape;
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationScrollViewModel.HeightSuppressionState;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.phone.ScreenOffAnimationController;
import com.android.systemui.statusbar.phone.StatusBarKeyguardViewManager;
import com.android.systemui.statusbar.policy.ResourcesSplitShadeStateController;

import kotlin.Unit;

import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Tests for {@link NotificationStackScrollLayout}.
 */
@SmallTest
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper
public class NotificationStackScrollLayoutTest extends SysuiTestCase {

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return parameterizeSceneContainerFlag();
    }

    private final FakeFeatureFlags mFeatureFlags = new FakeFeatureFlags();
    private NotificationStackScrollLayout mStackScroller;  // Normally test this
    private NotificationStackScrollLayout mStackScrollerInternal;  // See explanation below
    private AmbientState mAmbientState;
    private TestableResources mTestableResources;
    @Rule public MockitoRule mockito = MockitoJUnit.rule();
    @Mock private SysuiStatusBarStateController mBarState;
    @Mock private GroupMembershipManager mGroupMembershipManger;
    @Mock private GroupExpansionManager mGroupExpansionManager;
    @Mock private DumpManager mDumpManager;
    @Mock private ExpandHelper mExpandHelper;
    @Mock private EmptyShadeView mEmptyShadeView;
    @Mock private NotificationRoundnessManager mNotificationRoundnessManager;
    @Mock private KeyguardBypassController mBypassController;
    @Mock private NotificationSectionsManager mNotificationSectionsManager;
    @Mock private NotificationSection mNotificationSection;
    @Mock private NotificationSwipeHelper mNotificationSwipeHelper;
    @Mock private NotificationStackScrollLayoutController mStackScrollLayoutController;
    @Mock private ScreenOffAnimationController mScreenOffAnimationController;
    @Mock private NotificationShelf mNotificationShelf;
    @Mock private NotificationStackSizeCalculator mStackSizeCalculator;
    @Mock private StatusBarKeyguardViewManager mStatusBarKeyguardViewManager;
    @Mock private LargeScreenShadeInterpolator mLargeScreenShadeInterpolator;
    @Mock private AvalancheController mAvalancheController;
    @Mock private HeadsUpRepository mHeadsUpRepository;
    private final KosmosJavaAdapter mKosmos = new KosmosJavaAdapter(this);

    public NotificationStackScrollLayoutTest(FlagsParameterization flags) {
        super();
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() throws Exception {
        allowTestableLooperAsMainThread();
        mTestableResources = mContext.getOrCreateTestableResources();

        // Interact with real instance of AmbientState.
        mAmbientState = spy(new AmbientState(
                mContext,
                mDumpManager,
                mNotificationSectionsManager,
                mBypassController,
                mStatusBarKeyguardViewManager,
                mLargeScreenShadeInterpolator,
                mHeadsUpRepository,
                mAvalancheController
        ));

        // Register the debug flags we use
        mFeatureFlags.set(Flags.LOCKSCREEN_ENABLE_LANDSCAPE, false);

        // Inject dependencies before initializing the layout
        mDependency.injectTestDependency(FeatureFlags.class, mFeatureFlags);
        mDependency.injectTestDependency(SysuiStatusBarStateController.class, mBarState);
        mDependency.injectMockDependency(ShadeController.class);
        mDependency.injectTestDependency(
                NotificationSectionsManager.class, mNotificationSectionsManager);
        mDependency.injectTestDependency(GroupMembershipManager.class, mGroupMembershipManger);
        mDependency.injectTestDependency(GroupExpansionManager.class, mGroupExpansionManager);
        mDependency.injectTestDependency(AmbientState.class, mAmbientState);
        mDependency.injectTestDependency(NotificationShelf.class, mNotificationShelf);
        mDependency.injectTestDependency(
                ScreenOffAnimationController.class, mScreenOffAnimationController);

        // The actual class under test.  You may need to work with this class directly when
        // testing anonymous class members of mStackScroller, like mMenuEventListener,
        // which refer to members of NotificationStackScrollLayout. The spy
        // holds a copy of the CUT's instances of these KeyguardBypassController, so they still
        // refer to the CUT's member variables, not the spy's member variables.
        mStackScrollerInternal = new NotificationStackScrollLayout(getContext(), null);
        mStackScrollerInternal.initView(getContext(), mNotificationSwipeHelper,
                mStackSizeCalculator);
        mStackScroller = spy(mStackScrollerInternal);
        mStackScroller.setResetUserExpandedStatesRunnable(() -> {});
        mStackScroller.setEmptyShadeView(mEmptyShadeView);
        when(mStackScrollLayoutController.isHistoryEnabled()).thenReturn(true);
        when(mStackScrollLayoutController.getNotificationRoundnessManager())
                .thenReturn(mNotificationRoundnessManager);
        mStackScroller.setController(mStackScrollLayoutController);
        mStackScroller.setShelf(mNotificationShelf);
        when(mStackScroller.getExpandHelper()).thenReturn(mExpandHelper);

        doNothing().when(mGroupExpansionManager).collapseGroups();
        doNothing().when(mExpandHelper).cancelImmediately();
        doNothing().when(mNotificationShelf).setAnimationsEnabled(anyBoolean());
    }

    @Test
    @DisableSceneContainer // TODO(b/332574413) cover stack bounds integration with tests
    public void testUpdateStackHeight_qsExpansionGreaterThanZero() {
        final float expansionFraction = 0.2f;
        final float overExpansion = 50f;

        mStackScroller.setQsExpansionFraction(1f);
        mAmbientState.setExpansionFraction(expansionFraction);
        mAmbientState.setOverExpansion(overExpansion);
        when(mAmbientState.isBouncerInTransit()).thenReturn(true);


        mStackScroller.setExpandedHeight(100f);

        float expected = MathUtils.lerp(0, overExpansion,
                BouncerPanelExpansionCalculator.aboutToShowBouncerProgress(expansionFraction));
        assertThat(mAmbientState.getStackY()).isEqualTo(expected);
    }

    @Test
    @EnableSceneContainer
    public void updateInterpolatedStackHeight_suppressEndHeight_shouldSkipUpdateStackEndHeight() {
        // Before: QS is fully expanded
        final float expansionFraction = 0.2f;
        final float endHeight = 200f;

        mStackScroller.setQsExpandFraction(1f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.EndHeightOnly);
        mAmbientState.setExpansionFraction(expansionFraction);
        mAmbientState.setStackEndHeight(endHeight);

        // When: update StackEndHeightAndStackHeight
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // Then: stackEndHeight is not updated
        float expected = mStackScroller
                .calculateInterpolatedStackHeight(endHeight, expansionFraction);

        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(expected);
    }

    @Test
    @EnableSceneContainer
    public void updateInterpolatedStackHeight_onLockScreenStack_shouldUpdateStackEndHeight() {
        // Before: QS is fully collapsed, on lockscreen
        final float expansionFraction = 0.2f;
        final float endHeight = 200f;

        mStackScroller.setQsExpandFraction(0f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.None);
        mStackScroller.setMaxDisplayedNotifications(2);
        mAmbientState.setExpansionFraction(expansionFraction);
        mAmbientState.setStackEndHeight(endHeight);


        // When: update StackEndHeightAndStackHeight
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // Then: updatedEndHeight should be mStackScroller.getIntrinsicStackHeight()
        float updatedEndHeight = mStackScroller.getIntrinsicStackHeight();
        float expected = mStackScroller.calculateInterpolatedStackHeight(
                updatedEndHeight, expansionFraction);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(expected);
    }

    @Test
    @EnableSceneContainer
    public void updateInterpolatedStackHeight_onExpandedShade_shouldUpdateStackEndHeight() {
        // Before: QS is fully collapsed, on expanded Shade
        final float expansionFraction = 0.2f;
        final float endHeight = 200f;

        mStackScroller.setQsExpandFraction(0f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.None);
        mStackScroller.setMaxDisplayedNotifications(-1);
        mAmbientState.setExpansionFraction(expansionFraction);
        mAmbientState.setStackEndHeight(endHeight);


        // When: update StackEndHeightAndStackHeight
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // Then: updatedEndHeight should be determined by the stack cutoffs
        float updatedEndHeight = Math.max(
                0f, mAmbientState.getStackCutoff() - mAmbientState.getStackScrollTop());
        float expected = mStackScroller.calculateInterpolatedStackHeight(
                updatedEndHeight, expansionFraction);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(expected);
    }

    @Test
    @EnableSceneContainer
    public void updateSuppressHeightStateFromAllToNone_shouldUpdateStackEndHeight() {
        final float expansionFraction = 1.0f;

        mStackScroller.setMaxDisplayedNotifications(-1);
        reset(mStackScroller);

        // Set stack expand fraction while height update is suppressed: All
        mStackScroller.setQsExpandFraction(0f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.All);
        mStackScroller.setExpandFraction(expansionFraction);
        verify(mStackScroller, never()).updateStackEndHeightAndStackHeight(anyFloat());

        // Check that the height update is triggered when the suppression is disabled
        reset(mStackScroller);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.None);
        verify(mStackScroller, times(1)).updateStackEndHeightAndStackHeight(eq(expansionFraction));
    }

    @Test
    @EnableSceneContainer
    public void updateSuppressHeightStateEndHeightOnly_shouldSkipStackEndHeightOnly() {
        final float expansionFraction = 1.0f;

        mStackScroller.setMaxDisplayedNotifications(-1);
        reset(mStackScroller);

        // Set stack expand fraction while height update is suppressed: endHeightOnly
        mStackScroller.setQsExpandFraction(0f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.EndHeightOnly);
        mStackScroller.setExpandFraction(expansionFraction);

        // The endHeight should not be updated, but updateStackEndHeightAndStackHeight,
        // and updateExpandedHeight are called
        verify(mStackScroller, atLeast(1)).updateStackEndHeightAndStackHeight(anyFloat());
        verify(mStackScroller, atLeast(1)).updateExpandedHeight(anyFloat());
        verify(mStackScroller, never()).updateStackEndHeight();
    }

    @Test
    @EnableSceneContainer
    public void updateSuppressHeightStateFromEndHeightOnlyToNone_shouldUpdateStackEndHeight() {
        final float expansionFraction = 1.0f;

        mStackScroller.setMaxDisplayedNotifications(-1);
        reset(mStackScroller);

        // Set height update is suppressed: endHeightOnly
        mStackScroller.setQsExpandFraction(0f);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.EndHeightOnly);

        // Check that the height update is triggered when the suppression is disabled
        reset(mStackScroller);
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.None);
        verify(mStackScroller, times(1)).updateStackEndHeight();
    }

    @Test
    @EnableSceneContainer
    public void testIntrinsicStackHeight() {
        int stackHeight = 300;
        when(mStackSizeCalculator.computeHeight(eq(mStackScroller), anyInt(), anyFloat(), any()))
                .thenReturn((float) stackHeight);

        mStackScroller.updateIntrinsicStackHeight();

        assertThat(mStackScroller.getIntrinsicStackHeight()).isEqualTo(stackHeight);
    }

    @Test
    @DisableSceneContainer // TODO(b/312473478): address disabled test
    public void testUpdateStackHeight_qsExpansionZero() {
        final float expansionFraction = 0.2f;
        final float overExpansion = 50f;

        mStackScroller.setQsExpansionFraction(0f);
        mAmbientState.setExpansionFraction(expansionFraction);
        mAmbientState.setOverExpansion(overExpansion);
        when(mAmbientState.isBouncerInTransit()).thenReturn(true);

        mStackScroller.setExpandedHeight(100f);

        float expected = MathUtils.lerp(0, overExpansion, expansionFraction);
        assertThat(mAmbientState.getStackY()).isEqualTo(expected);
    }

    @Test
    public void testUpdateStackHeight_withExpansionAmount_whenDozeNotChanging() {
        final float endHeight = 8f;
        final float expansionFraction = 0.5f;
        final float expected = mStackScroller.calculateInterpolatedStackHeight(
                endHeight, expansionFraction);

        mStackScroller.updateInterpolatedStackHeight(endHeight, expansionFraction);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(expected);
    }

    @Test
    @EnableSceneContainer
    public void updateStackEndHeightAndStackHeight_shadeFullyExpanded_withSceneContainer() {
        final float stackTop = 200f;
        final float stackBottom = 1000f;
        final float stackEndHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        clearInvocations(mAmbientState);

        // WHEN shade is fully expanded
        mStackScroller.updateStackEndHeightAndStackHeight(/* fraction = */ 1.0f);

        // THEN stackHeight and stackEndHeight are the same
        verify(mAmbientState).setStackEndHeight(stackEndHeight);
        verify(mAmbientState).setInterpolatedStackHeight(stackEndHeight);
    }

    @Test
    @EnableSceneContainer
    public void updateStackEndHeightAndStackHeight_shadeExpanding_withSceneContainer() {
        final float stackTop = 200f;
        final float stackBottom = 1000f;
        final float stackEndHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        clearInvocations(mAmbientState);

        // WHEN shade is expanding
        final float expansionFraction = 0.5f;
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // THEN stackHeight is changed by the expansion frac
        verify(mAmbientState).setStackEndHeight(stackEndHeight);
        verify(mAmbientState).setInterpolatedStackHeight(stackEndHeight * 0.75f);
    }

    @Test
    @EnableSceneContainer
    @EnableFlags({
        com.android.systemui.Flags.FLAG_DUAL_SHADE,
        com.android.systemui.Flags.FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX
    })
    public void updateStackEndHeightAndStackHeight_shadeExpanding_accordionDisabled() {
        final float stackTop = 200f;
        final float stackBottom = 1000f;
        final float stackEndHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        mStackScroller.setUseAccordionExpansion(false);
        clearInvocations(mAmbientState);

        // WHEN shade is expanding
        final float expansionFraction = 0.5f;
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // THEN stackHeight is stackEndHeight directly (1:1 with expansion)
        verify(mAmbientState).setStackEndHeight(stackEndHeight);
        verify(mAmbientState).setInterpolatedStackHeight(stackEndHeight);
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(com.android.systemui.Flags.FLAG_DUAL_SHADE)
    @DisableFlags(com.android.systemui.Flags.FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX)
    public void updateStackEndHeightAndStackHeight_shadeExpanding_accordionDisabled_flagDisabled() {
        final float stackTop = 200f;
        final float stackBottom = 1000f;
        final float stackEndHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        mStackScroller.setUseAccordionExpansion(false);
        clearInvocations(mAmbientState);

        // WHEN shade is expanding
        final float expansionFraction = 0.5f;
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);

        // THEN stackHeight is changed by the expansion frac (falls back to classic 0.75f)
        verify(mAmbientState).setStackEndHeight(stackEndHeight);
        verify(mAmbientState).setInterpolatedStackHeight(stackEndHeight * 0.75f);
    }

    @Test
    @EnableSceneContainer
    public void updateStackEndHeightAndStackHeight_shadeOverscrolledToTop_withSceneContainer() {
        // GIVEN stack scrolled over the top, stack top is negative
        final float stackTop = -2000f;
        final float stackBottom = 1000f;
        final float stackEndHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        clearInvocations(mAmbientState);

        // WHEN stack is updated
        mStackScroller.updateStackEndHeightAndStackHeight(/* fraction = */ 1.0f);

        // THEN stackHeight is measured from the stack top
        verify(mAmbientState).setStackEndHeight(stackEndHeight);
        verify(mAmbientState).setInterpolatedStackHeight(stackEndHeight);
    }

    @Test
    @EnableSceneContainer
    public void updateDrawBounds_updatesStackEndHeight() {
        // GIVEN shade is fully open
        final float stackTop = 200f;
        final float stackBottom = 1000f;
        final float stackWidth = 400f;
        final float stackHeight = stackBottom - stackTop;
        mAmbientState.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));
        mAmbientState.setStatusBarState(StatusBarState.SHADE);
        mStackScroller.setMaxDisplayedNotifications(-1); // no limit on the shade
        mStackScroller.setExpandFraction(1f); // shade is fully expanded
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeight);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(stackHeight);

        // WHEN stackBottom changes
        final float newStackBottom = 800;
        mStackScroller.updateStackBounds(new YSpace(stackTop, newStackBottom));

        // THEN stackEndHeight is updated
        final float newStackHeight = newStackBottom - stackTop;
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(newStackHeight);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(newStackHeight);
    }

    @Test
    @EnableSceneContainer
    public void updateStackEndHeightAndStackHeight_maxNotificationsSet_withSceneContainer() {
        float stackHeight = 300f;
        mStackScroller.suppressHeightUpdates(HeightSuppressionState.None);
        when(mStackSizeCalculator.computeHeight(eq(mStackScroller), anyInt(), anyFloat(), any()))
                .thenReturn(stackHeight);
        mStackScroller.setMaxDisplayedNotifications(3); // any non-zero amount

        clearInvocations(mAmbientState);
        mStackScroller.updateStackEndHeightAndStackHeight(1f);

        verify(mAmbientState).setInterpolatedStackHeight(eq(300f));
    }

    @Test
    @DisableSceneContainer
    public void updateStackEndHeightAndStackHeight_onlyUpdatesStackHeightDuringSwipeUp() {
        final float expansionFraction = 0.5f;
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        mAmbientState.setSwipingUp(true);

        // Validate that when the gesture is in progress, we update only the stackHeight
        clearInvocations(mAmbientState);
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);
        verify(mAmbientState, never()).setStackEndHeight(anyFloat());
        verify(mAmbientState).setInterpolatedStackHeight(anyFloat());
    }

    @Test
    @DisableSceneContainer
    public void setPanelFlinging_updatesStackEndHeightOnlyOnFinish() {
        final float expansionFraction = 0.5f;
        mAmbientState.setStatusBarState(StatusBarState.KEYGUARD);
        mAmbientState.setSwipingUp(true);
        mStackScroller.setPanelFlinging(true);
        mAmbientState.setSwipingUp(false);

        // Validate that when the animation is running, we update only the stackHeight
        clearInvocations(mAmbientState);
        mStackScroller.updateStackEndHeightAndStackHeight(expansionFraction);
        verify(mAmbientState, never()).setStackEndHeight(anyFloat());
        verify(mAmbientState).setInterpolatedStackHeight(anyFloat());

        // Validate that when the animation ends the stackEndHeight is recalculated immediately
        clearInvocations(mAmbientState);
        mStackScroller.setPanelFlinging(false);
        verify(mAmbientState).setFlinging(eq(false));
        verify(mAmbientState).setStackEndHeight(anyFloat());
        verify(mAmbientState).setInterpolatedStackHeight(anyFloat());
    }

    @Test
    @EnableSceneContainer
    public void setExpandFraction_fullyCollapsed() {
        // Given: NSSL has a height
        when(mStackScroller.getHeight()).thenReturn(1200);
        // And: stack bounds are set
        float expandFraction = 0.0f;
        float stackTop = 100;
        float stackBottom = 1100;
        float stackHeight = stackBottom - stackTop;
        float stackWidth = 400;
        mStackScroller.setStackScrollTop(stackTop);
        mAmbientState.setStackBounds(new YSpace(stackTop, stackBottom));

        // When: panel is fully collapsed
        mStackScroller.setExpandFraction(expandFraction);

        // Then
        assertThat(mAmbientState.getExpansionFraction()).isEqualTo(expandFraction);
        assertThat(mAmbientState.isExpansionChanging()).isFalse();
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeight);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(
                stackHeight * StackScrollAlgorithm.START_FRACTION);
        assertThat(mAmbientState.isShadeExpanded()).isFalse();
        assertThat(mStackScroller.getExpandedHeight()).isZero();
    }

    @Test
    @EnableSceneContainer
    public void setExpandFraction_expanding() {
        // Given: NSSL has a height
        when(mStackScroller.getHeight()).thenReturn(1200);
        // And: stack bounds are set
        float expandFraction = 0.6f;
        float stackTop = 100;
        float stackBottom = 1100;
        float stackHeight = stackBottom - stackTop;
        float stackWidth = 400;
        mStackScroller.setStackScrollTop(stackTop);
        mStackScroller.updateStackBounds(new YSpace(stackTop, stackBottom));

        // When: panel is expanding
        mStackScroller.setExpandFraction(expandFraction);

        // Then
        assertThat(mAmbientState.getExpansionFraction()).isEqualTo(expandFraction);
        assertThat(mAmbientState.isExpansionChanging()).isTrue();
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeight);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isGreaterThan(
                stackHeight * StackScrollAlgorithm.START_FRACTION);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isLessThan(stackHeight);
        assertThat(mStackScroller.getExpandedHeight()).isGreaterThan(0f);
        assertThat(mAmbientState.isShadeExpanded()).isTrue();
    }

    @Test
    @EnableSceneContainer
    public void setExpandFraction_fullyExpanded() {
        // Given: NSSL has a height
        int viewHeight = 1200;
        when(mStackScroller.getHeight()).thenReturn(viewHeight);
        // And: stack bounds are set
        float expandFraction = 1.0f;
        float stackTop = 100;
        float stackBottom = 1100;
        float stackHeight = stackBottom - stackTop;
        mStackScroller.setStackScrollTop(stackTop);
        mStackScroller.updateStackBounds(new YSpace(stackTop, stackBottom));

        // When: panel is fully expanded
        mStackScroller.setExpandFraction(expandFraction);

        // Then
        assertThat(mAmbientState.getExpansionFraction()).isEqualTo(expandFraction);
        assertThat(mAmbientState.isExpansionChanging()).isFalse();
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeight);
        assertThat(mAmbientState.getInterpolatedStackHeight()).isEqualTo(stackHeight);
        assertThat(mStackScroller.getExpandedHeight()).isEqualTo(viewHeight);
        assertThat(mAmbientState.isShadeExpanded()).isTrue();
    }

    @Test
    @DisableSceneContainer
    public void testSetExpandedHeight_listenerReceivedCallbacks() {
        final float expectedHeight = 0f;

        mStackScroller.addOnExpandedHeightChangedListener((height, appear) -> {
            Assert.assertEquals(expectedHeight, height, 0);
        });
        mStackScroller.setExpandedHeight(expectedHeight);
    }

    @Test
    public void testAppearFractionCalculationIsNotNegativeWhenShelfBecomesSmaller() {
        // this situation might occur if status bar height is defined in pixels while shelf height
        // in dp and screen density changes - appear start position
        // (calculated in NSSL#getMinExpansionHeight) that is adjusting for status bar might
        // increase and become bigger that end position, which should be prevented

        // appear start position
        when(mNotificationShelf.getIntrinsicHeight()).thenReturn(80);
        mStackScroller.mStatusBarHeight = 100;
        // appear end position
        when(mEmptyShadeView.getHeight()).thenReturn(90);

        assertThat(mStackScroller.calculateAppearFraction(100)).isAtLeast(0);
    }

    @Test
    @DisableSceneContainer
    public void testSetExpandedHeight_withSplitShade_doesntInterpolateStackHeight() {
        mTestableResources
                .addOverride(R.bool.config_use_split_notification_shade, /* value= */ true);
        final int[] expectedStackHeight = {0};

        mStackScroller.addOnExpandedHeightChangedListener((expandedHeight, appear) -> {
            assertWithMessage("Given shade enabled: %s",
                    true)
                    .that(mStackScroller.getHeight())
                    .isEqualTo(expectedStackHeight[0]);
        });

        mTestableResources
                .addOverride(R.bool.config_use_split_notification_shade, /* value= */ false);
        expectedStackHeight[0] = 0;
        mStackScroller.setExpandedHeight(100f);

        mTestableResources
                .addOverride(R.bool.config_use_split_notification_shade, /* value= */ true);
        expectedStackHeight[0] = 100;
        mStackScroller.setExpandedHeight(100f);
    }

    @Test
    public void testFooterPosition_atEnd() {
        // add footer
        FooterView view = mock(FooterView.class);
        mStackScroller.setFooterView(view);

        // add notification
        ExpandableNotificationRow row = createClearableRow();
        mStackScroller.addContainerView(row);

        mStackScroller.onUpdateRowStates();

        // Expecting the footer to be the last child
        int expected = mStackScroller.getChildCount() - 1;
        verify(mStackScroller).changeViewPosition(any(FooterView.class), eq(expected));
    }

    @Test
    public void testSetIsBeingDraggedResetsExposedMenu() {
        mStackScroller.setIsBeingDragged(true);
        verify(mNotificationSwipeHelper).resetExposedMenuView(true, true);
    }

    @Test
    public void testPanelTrackingStartResetsExposedMenu() {
        mStackScroller.onPanelTrackingStarted();
        verify(mNotificationSwipeHelper).resetExposedMenuView(true, true);
    }

    @Test
    public void testDarkModeResetsExposedMenu() {
        mStackScroller.setHideAmount(0.1f, 0.1f);
        verify(mNotificationSwipeHelper).resetExposedMenuView(true, true);
    }

    @Test
    public void testClearNotifications_All() {
        final int[] numCalls = {0};
        final int[] selected = {-1};
        mStackScroller.setClearAllListener(selectedRows -> {
            numCalls[0]++;
            selected[0] = selectedRows;
        });

        mStackScroller.clearNotifications(ROWS_ALL,
                /* closeShade = */ true,
                /* hideSilentSection = */ true);
        assertEquals(1, numCalls[0]);
        assertEquals(ROWS_ALL, selected[0]);
    }

    @Test
    public void testClearNotifications_Gentle() {
        final int[] numCalls = {0};
        final int[] selected = {-1};
        mStackScroller.setClearAllListener(selectedRows -> {
            numCalls[0]++;
            selected[0] = selectedRows;
        });

        mStackScroller.clearNotifications(NotificationStackScrollLayout.ROWS_GENTLE,
                /* closeShade = */ false,
                /* hideSilentSection = */ true);
        assertEquals(1, numCalls[0]);
        assertEquals(ROWS_GENTLE, selected[0]);
    }

    @Test
    public void testClearNotifications_clearAllInProgress() {
        ExpandableNotificationRow row = createClearableRow();
        when(row.hasFinishedInitialization()).thenReturn(true);
        doReturn(true).when(mStackScroller).isVisible(row);
        mStackScroller.addContainerView(row);

        mStackScroller.clearNotifications(ROWS_ALL,
                /* closeShade = */ false,
                /* hideSilentSection = */ false);

        assertClearAllInProgress(true);
        verify(mNotificationRoundnessManager).setClearAllInProgress(true);
    }

    @Test
    public void testOnChildAnimationFinished_resetsClearAllInProgress() {
        mStackScroller.setClearAllInProgress(true);

        mStackScroller.onChildAnimationFinished();

        assertClearAllInProgress(false);
        verify(mNotificationRoundnessManager).setClearAllInProgress(false);
    }

    @Test
    public void testShadeCollapsed_resetsClearAllInProgress() {
        mStackScroller.setClearAllInProgress(true);

        mStackScroller.setIsExpanded(false);

        assertClearAllInProgress(false);
        verify(mNotificationRoundnessManager).setClearAllInProgress(false);
    }

    @Test
    public void testShadeExpanded_doesntChangeClearAllInProgress() {
        mStackScroller.setClearAllInProgress(true);
        clearInvocations(mNotificationRoundnessManager);

        mStackScroller.setIsExpanded(true);

        assertClearAllInProgress(true);
        verify(mNotificationRoundnessManager, never()).setClearAllInProgress(anyBoolean());
    }


    @Test
    @DisableSceneContainer
    public void testInsideQSHeader_noOffset() {
        ViewGroup qsHeader = mock(ViewGroup.class);
        Rect boundsOnScreen = new Rect(0, 0, 1000, 1000);
        mockBoundsOnScreen(qsHeader, boundsOnScreen);

        QSHeaderBoundsProvider provider = new QSHeaderBoundsProvider(
                () -> 0,
                boundsOnScreen::height,
                rect -> {
                    qsHeader.getBoundsOnScreen(rect);
                    return Unit.INSTANCE;
                }
        );

        mStackScroller.setQsHeaderBoundsProvider(provider);
        mStackScroller.setLeftTopRightBottom(0, 0, 2000, 2000);

        MotionEvent event1 = transformEventForView(createMotionEvent(100f, 100f), mStackScroller);
        assertTrue(mStackScroller.isInsideQsHeader(event1));

        MotionEvent event2 = transformEventForView(createMotionEvent(1100f, 100f), mStackScroller);
        assertFalse(mStackScroller.isInsideQsHeader(event2));
    }

    @Test
    @DisableSceneContainer
    public void testInsideQSHeader_Offset() {
        ViewGroup qsHeader = mock(ViewGroup.class);
        Rect boundsOnScreen = new Rect(100, 100, 1000, 1000);
        mockBoundsOnScreen(qsHeader, boundsOnScreen);

        QSHeaderBoundsProvider provider = new QSHeaderBoundsProvider(
                () -> 0,
                boundsOnScreen::height,
                rect -> {
                    qsHeader.getBoundsOnScreen(rect);
                    return Unit.INSTANCE;
                }
        );

        mStackScroller.setQsHeaderBoundsProvider(provider);
        mStackScroller.setLeftTopRightBottom(200, 200, 2000, 2000);

        MotionEvent event1 = transformEventForView(createMotionEvent(50f, 50f), mStackScroller);
        assertFalse(mStackScroller.isInsideQsHeader(event1));

        MotionEvent event2 = transformEventForView(createMotionEvent(150f, 150f), mStackScroller);
        assertFalse(mStackScroller.isInsideQsHeader(event2));

        MotionEvent event3 = transformEventForView(createMotionEvent(250f, 250f), mStackScroller);
        assertTrue(mStackScroller.isInsideQsHeader(event3));
    }

    @Test
    @EnableSceneContainer
    public void testIsInsideScrollableRegion_noScrim() {
        mStackScroller.setLeftTopRightBottom(0, 0, 2000, 2000);

        MotionEvent event = transformEventForView(createMotionEvent(250f, 250f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event)).isTrue();
    }

    @Test
    @EnableSceneContainer
    public void testIsInsideScrollableRegion_noOffset() {
        mStackScroller.setLeftTopRightBottom(0, 0, 1000, 2000);
        mStackScroller.setClippingShape(createScrimShape(100, 500, 900, 2000));

        MotionEvent event1 = transformEventForView(createMotionEvent(500f, 400f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event1)).isFalse();

        MotionEvent event2 = transformEventForView(createMotionEvent(50, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event2)).isFalse();

        MotionEvent event3 = transformEventForView(createMotionEvent(950f, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event3)).isFalse();

        MotionEvent event4 = transformEventForView(createMotionEvent(500f, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event4)).isTrue();
    }

    @Test
    @EnableSceneContainer
    public void testIsInsideScrollableRegion_offset() {
        mStackScroller.setLeftTopRightBottom(1000, 0, 2000, 2000);
        mStackScroller.setClippingShape(createScrimShape(100, 500, 900, 2000));

        MotionEvent event1 = transformEventForView(createMotionEvent(1500f, 400f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event1)).isFalse();

        MotionEvent event2 = transformEventForView(createMotionEvent(1050, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event2)).isFalse();

        MotionEvent event3 = transformEventForView(createMotionEvent(1950f, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event3)).isFalse();

        MotionEvent event4 = transformEventForView(createMotionEvent(1500f, 1000f), mStackScroller);
        assertThat(mStackScroller.isInScrollableRegion(event4)).isTrue();
    }

    @Test
    @EnableSceneContainer
    public void testOutsideScrimBounds() {
        mStackScroller.setLeftTopRightBottom(1000, 0, 2000, 2000);
        mStackScroller.setClippingShape(createScrimShape(100, 500, 900, 2000));

        MotionEvent event1 = createMotionEvent(1500f, 400f);
        assertTrue(mStackScroller.outsideScrimBounds(event1.getX(), event1.getY()));

        MotionEvent event2 = createMotionEvent(400f, 1000f);
        assertFalse(mStackScroller.outsideScrimBounds(event2.getX(), event2.getY()));

        mStackScroller.setClippingShape(null);
        assertFalse(mStackScroller.outsideScrimBounds(event1.getX(), event1.getY()));
        assertFalse(mStackScroller.outsideScrimBounds(event2.getX(), event2.getY()));
    }

    @Test
    @DisableSceneContainer // TODO(b/312473478): address disabled test
    public void setFractionToShade_recomputesStackHeight() {
        mStackScroller.setFractionToShade(1f);
        verify(mStackSizeCalculator).computeHeight(
                any(), anyInt(), anyFloat(), eq("updateContentHeight"));
    }

    @Test
    @DisableSceneContainer // TODO(b/312473478): address disabled test
    public void testSetOwnScrollY_shadeNotClosing_scrollYChanges() {
        // Given: shade is not closing, scrollY is 0
        mAmbientState.setScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
        mAmbientState.setIsClosing(false);

        // When: call NotificationStackScrollLayout.setOwnScrollY to set scrollY to 1
        mStackScroller.setOwnScrollY(1);

        // Then: scrollY should be set to 1
        assertEquals(1, mAmbientState.getScrollY());

        // Reset scrollY back to 0 to avoid interfering with other tests
        mStackScroller.setOwnScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
    }

    @Test
    public void testSetOwnScrollY_shadeClosing_scrollYDoesNotChange() {
        // Given: shade is closing, scrollY is 0
        mAmbientState.setScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
        mAmbientState.setIsClosing(true);

        // When: call NotificationStackScrollLayout.setOwnScrollY to set scrollY to 1
        mStackScroller.setOwnScrollY(1);

        // Then: scrollY should not change, it should still be 0
        assertEquals(0, mAmbientState.getScrollY());

        // Reset scrollY and mAmbientState.mIsClosing to avoid interfering with other tests
        mAmbientState.setIsClosing(false);
        mStackScroller.setOwnScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
    }

    @Test
    public void testSetOwnScrollY_clearAllInProgress_scrollYDoesNotChange() {
        // Given: clear all is in progress, scrollY is 0
        mAmbientState.setScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
        mAmbientState.setClearAllInProgress(true);

        // When: call NotificationStackScrollLayout.setOwnScrollY to set scrollY to 1
        mStackScroller.setOwnScrollY(1);

        // Then: scrollY should not change, it should still be 0
        assertEquals(0, mAmbientState.getScrollY());

        // Reset scrollY and mAmbientState.mIsClosing to avoid interfering with other tests
        mAmbientState.setClearAllInProgress(false);
        mStackScroller.setOwnScrollY(0);
        assertEquals(0, mAmbientState.getScrollY());
    }

    @Test
    public void onShadeFlingClosingEnd_scrollYShouldBeSetToZero() {
        // Given: mAmbientState.mIsClosing is set to be true
        // mIsExpanded is set to be false
        mAmbientState.setIsClosing(true);
        mStackScroller.setIsExpanded(false);

        // When: onExpansionStopped is called
        mStackScroller.onExpansionStopped();

        // Then: mAmbientState.scrollY should be set to be 0
        assertEquals(mAmbientState.getScrollY(), 0);
    }

    @Test
    public void onShadeClosesWithAnimationWillResetTouchState() {
        // GIVEN shade is expanded
        mStackScroller.setIsExpanded(true);
        clearInvocations(mNotificationSwipeHelper);

        // WHEN closing the shade with the animations
        mStackScroller.onExpansionStarted();
        mStackScroller.setIsExpanded(false);
        mStackScroller.onExpansionStopped();

        // VERIFY touch is reset
        verify(mNotificationSwipeHelper).resetTouchState();
    }

    @Test
    public void onShadeClosesWithoutAnimationWillResetTouchState() {
        // GIVEN shade is expanded
        mStackScroller.setIsExpanded(true);
        clearInvocations(mNotificationSwipeHelper);

        // WHEN closing the shade without the animation
        mStackScroller.setIsExpanded(false);

        // VERIFY touch is reset
        verify(mNotificationSwipeHelper).resetTouchState();
    }

    @Test
    @DisableSceneContainer // TODO(b/312473478): address disabled test
    public void testSplitShade_hasTopOverscroll() {
        mTestableResources
                .addOverride(R.bool.config_use_split_notification_shade, /* value= */ true);
        mStackScroller.passSplitShadeStateController(new ResourcesSplitShadeStateController());
        mStackScroller.updateSplitNotificationShade();
        mAmbientState.setExpansionFraction(1f);

        int topOverscrollPixels = 100;
        mStackScroller.setOverScrolledPixels(topOverscrollPixels, true, false);

        float expectedTopOverscrollAmount = topOverscrollPixels * RUBBER_BAND_FACTOR_NORMAL;
        assertEquals(expectedTopOverscrollAmount, mStackScroller.getCurrentOverScrollAmount(true));
        assertEquals(expectedTopOverscrollAmount, mAmbientState.getStackY());
    }

    @Test
    @DisableSceneContainer // NSSL has no more scroll logic when SceneContainer is on
    public void testNormalShade_hasNoTopOverscroll() {
        mTestableResources
                .addOverride(R.bool.config_use_split_notification_shade, /* value= */ false);
        mStackScroller.passSplitShadeStateController(new ResourcesSplitShadeStateController());
        mStackScroller.updateSplitNotificationShade();
        mAmbientState.setExpansionFraction(1f);

        int topOverscrollPixels = 100;
        mStackScroller.setOverScrolledPixels(topOverscrollPixels, true, false);

        float expectedTopOverscrollAmount = topOverscrollPixels * RUBBER_BAND_FACTOR_NORMAL;
        assertEquals(expectedTopOverscrollAmount, mStackScroller.getCurrentOverScrollAmount(true));
        // When not in split shade mode, then the overscroll effect is handled in
        // NotificationPanelViewController and not in NotificationStackScrollLayout. Therefore
        // mAmbientState must have stackY set to 0
        assertEquals(0f, mAmbientState.getStackY());
    }

    @Test
    @DisableSceneContainer
    public void testWindowInsetAnimationProgress_updatesBottomInset() {
        int imeInset = 100;
        WindowInsets windowInsets = new WindowInsets.Builder()
                .setInsets(ime(), Insets.of(0, 0, 0, imeInset)).build();
        ArrayList<WindowInsetsAnimation> windowInsetsAnimations = new ArrayList<>();
        mStackScrollerInternal
                .dispatchWindowInsetsAnimationProgress(windowInsets, windowInsetsAnimations);

        assertEquals(imeInset, mStackScrollerInternal.mImeInset);
    }

    @Test
    @EnableSceneContainer
    public void testSetMaxDisplayedNotifications_updatesStackHeight() {
        int fullStackHeight = 300;
        int limitedStackHeight = 100;
        int maxNotifs = 2; // any non-zero limit
        float stackTop = 100;
        float stackBottom = 1100;
        float stackViewPortHeight = stackBottom - stackTop;
        mStackScroller.setStackScrollTop(stackTop);
        mStackScroller.updateStackBounds(new YSpace(stackTop, stackBottom));
        when(mStackSizeCalculator.computeHeight(
                eq(mStackScroller),
                eq(-1),
                anyFloat(),
                any())
        ).thenReturn((float) fullStackHeight);
        when(mStackSizeCalculator.computeHeight(
                eq(mStackScroller),
                eq(maxNotifs),
                anyFloat(),
                any())
        ).thenReturn((float) limitedStackHeight);

        // When we set a limit on max displayed notifications
        mStackScroller.setMaxDisplayedNotifications(maxNotifs);

        // Then
        assertThat(mStackScroller.getIntrinsicStackHeight()).isEqualTo(limitedStackHeight);
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(limitedStackHeight);

        // When there is no limit on max displayed notifications
        mStackScroller.setMaxDisplayedNotifications(-1);

        // Then
        assertThat(mStackScroller.getIntrinsicStackHeight()).isEqualTo(fullStackHeight);
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackViewPortHeight);
    }

    @Test
    @EnableSceneContainer
    public void testChildHeightUpdated_whenMaxDisplayedNotificationsSet_updatesStackHeight() {
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        int maxNotifs = 1; // any non-zero limit
        float stackTop = 100;
        float stackBottom = 1100;
        float stackWidth = 400;
        mStackScroller.setStackScrollTop(stackTop);
        mStackScroller.updateStackBounds(new YSpace(stackTop, stackBottom));

        // Given we have a limit on max displayed notifications
        int stackHeightBeforeUpdate = 100;
        when(mStackSizeCalculator.computeHeight(
                eq(mStackScroller),
                eq(maxNotifs),
                anyFloat(),
                any())
        ).thenReturn((float) stackHeightBeforeUpdate);
        mStackScroller.setMaxDisplayedNotifications(maxNotifs);

        // And the stack heights are set
        assertThat(mStackScroller.getIntrinsicStackHeight()).isEqualTo(stackHeightBeforeUpdate);
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeightBeforeUpdate);

        // When a child changes its height
        int stackHeightAfterUpdate = 300;
        when(mStackSizeCalculator.computeHeight(
                eq(mStackScroller),
                eq(maxNotifs),
                anyFloat(),
                any())
        ).thenReturn((float) stackHeightAfterUpdate);
        mStackScroller.onChildHeightChanged(row, /* needsAnimation = */ false, "test");

        // Then the stack heights are updated
        assertThat(mStackScroller.getIntrinsicStackHeight()).isEqualTo(stackHeightAfterUpdate);
        assertThat(mAmbientState.getStackEndHeight()).isEqualTo(stackHeightAfterUpdate);
    }

    @Test
    @DisableSceneContainer
    public void testSetMaxDisplayedNotifications_notifiesListeners() {
        ExpandableView.OnHeightChangedListener listener =
                mock(ExpandableView.OnHeightChangedListener.class);
        Runnable runnable = mock(Runnable.class);
        mStackScroller.setOnHeightChangedListener(listener);
        mStackScroller.setOnHeightChangedRunnable(runnable);

        mStackScroller.setMaxDisplayedNotifications(50);

        verify(listener).onHeightChanged(eq(mNotificationShelf), eq(false), anyString());
        verify(runnable).run();
    }

    @Test
    @DisableSceneContainer
    public void testDispatchTouchEvent_sceneContainerDisabled() {
        MotionEvent event = MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                0,
                0,
                0
        );

        mStackScroller.dispatchTouchEvent(event);

        verify(mStackScrollLayoutController, never()).sendTouchToSceneFramework(any());
    }

    @Test
    @EnableSceneContainer
    public void testDispatchTouchEvent_sceneContainerEnabled() {
        mStackScroller.setIsBeingDragged(false);
        mStackScroller.setIsBeingDragged(true);

        clearInvocations(mStackScrollLayoutController);
        long downTime = SystemClock.uptimeMillis() - 100;
        MotionEvent moveEvent1 = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                101,
                201,
                0
        );
        // When a MOVE event is received without a prior DOWN, NSSL synthesizes a DOWN event
        // to send to the Scene Framework, so that it receives a valid gesture start.
        MotionEvent syntheticDownEvent = moveEvent1.copy();
        syntheticDownEvent.setAction(MotionEvent.ACTION_DOWN);

        // Use doAnswer instead of Captor to avoid test failures due to MotionEvent#recyle
        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(syntheticDownEvent.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(moveEvent1);

        assertTrue(mStackScroller.getIsBeingDragged());
        clearInvocations(mStackScrollLayoutController);

        MotionEvent moveEvent2 = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                102,
                202,
                0
        );

        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(moveEvent2.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(moveEvent2);

        assertTrue(mStackScroller.getIsBeingDragged());
        clearInvocations(mStackScrollLayoutController);

        MotionEvent upEvent = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                103,
                203,
                0
        );

        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(upEvent.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(upEvent);

        assertFalse(mStackScroller.getIsBeingDragged());
    }

    @Test
    @EnableSceneContainer
    public void testDispatchTouchEvent_sceneContainerEnabled_ignoresInitialActionUp() {
        mStackScroller.setIsBeingDragged(true);

        MotionEvent upEvent = MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                0,
                0,
                0
        );

        mStackScroller.dispatchTouchEvent(upEvent);
        verify(mStackScrollLayoutController, never()).sendTouchToSceneFramework(any());
        assertFalse(mStackScroller.getIsBeingDragged());
    }

    @Test
    @EnableSceneContainer
    public void testDispatchTouchEvent_sceneContainerEnabled_refusesTouchesWhenRootInvisible() {
        // GIVEN NSSL would handle touches and the root view is invisible
        mStackScroller.setIsBeingDragged(true);
        View rootView = mock(View.class);
        when(rootView.getVisibility()).thenReturn(View.INVISIBLE);
        doReturn(rootView).when(mStackScroller).getRootView();

        // WHEN a touch event is dispatched
        MotionEvent moveEvent = MotionEvent.obtain(
                SystemClock.uptimeMillis(),
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                0,
                0,
                0
        );

        boolean dispatchResult = mStackScroller.dispatchTouchEvent(moveEvent);
        boolean onTouchResult = mStackScroller.onTouchEvent(moveEvent);
        boolean onInterceptResult = mStackScroller.onInterceptTouchEvent(moveEvent);

        // THEN the touch is refused
        assertFalse(dispatchResult);
        assertFalse(onTouchResult);
        assertTrue(onInterceptResult); // true to prevent events from propagating to children
        verify(mStackScrollLayoutController, never()).sendTouchToSceneFramework(any());
    }

    @Test
    @EnableSceneContainer
    public void testDispatchTouchEvent_sceneContainerEnabled_sendLastActionUp() {
        mStackScroller.setIsBeingDragged(false);
        mStackScroller.setIsExpandingNotification(true);

        long downTime = SystemClock.uptimeMillis() - 100;
        MotionEvent moveEvent1 = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                101,
                201,
                0
        );
        // When a MOVE event is received without a prior DOWN, NSSL synthesizes a DOWN event
        // to send to the Scene Framework, so that it receives a valid gesture start.
        MotionEvent syntheticDownEvent = MotionEvent.obtain(moveEvent1);
        syntheticDownEvent.setAction(MotionEvent.ACTION_DOWN);

        // Use doAnswer instead of Captor to avoid test failures due to MotionEvent#recyle
        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(syntheticDownEvent.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(moveEvent1);

        assertTrue(mStackScroller.isExpandingNotification());
        clearInvocations(mStackScrollLayoutController);

        MotionEvent moveEvent2 = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_MOVE,
                102,
                202,
                0
        );

        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(moveEvent2.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(moveEvent2);

        assertTrue(mStackScroller.isExpandingNotification());
        clearInvocations(mStackScrollLayoutController);

        mStackScroller.setIsExpandingNotification(false);

        MotionEvent upEvent = MotionEvent.obtain(
                /* downTime= */ downTime,
                /* eventTime= */ SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                103,
                203,
                0
        );

        doAnswer(input -> {
            MotionEvent ev = input.getArgument(0);
            assertThat(upEvent.getAction()).isEqualTo(ev.getAction());
            return null;
        }).when(mStackScrollLayoutController).sendTouchToSceneFramework(any(MotionEvent.class));
        mStackScroller.dispatchTouchEvent(upEvent);

        assertFalse(mStackScroller.isExpandingNotification());
    }


    @Test
    @EnableSceneContainer
    public void testGenerateHeadsUpDisappearEvent_setsHeadsUpAnimatingAway() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);

        // WHEN we generate a disappear event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ null);

        // THEN headsUpAnimatingAway is true
        verify(headsUpAnimatingAwayListener).accept(true);
        assertTrue(mStackScroller.mHeadsUpAnimatingAway);
    }

    @Test
    @EnableSceneContainer
    public void testGenerateHeadsUpDisappearEvent_hasNoStatusBarChips() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);

        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ null);

        verify(row).setHasStatusBarChipDuringHeadsUpAnimation(false);
    }

    @Test
    @EnableSceneContainer
    @EnableHeadline
    public void testGenerateHeadsUpDisappearEvent_hasStatusBarChips_smallScreen() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);
        when(mStackScrollLayoutController.isLargeScreen()).thenReturn(false);

        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ new RectF(0f, 0f, 1f, 1f));

        verify(row).setHasStatusBarChipDuringHeadsUpAnimation(true);
    }

    @Test
    @EnableSceneContainer
    @EnableHeadline
    public void testGenerateHeadsUpDisappearEvent_hasStatusBarChips_largeScreen() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);
        when(mStackScrollLayoutController.isLargeScreen()).thenReturn(true);

        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ new RectF(0f, 0f, 1f, 1f));

        verify(row).setHasStatusBarChipDuringHeadsUpAnimation(false);
    }

    @Test
    @EnableSceneContainer
    public void testGenerateHeadsUpDisappearEvent_stackExpanded_headsUpAnimatingAwayNotSet() {
        // GIVEN NSSL would be ready for HUN animations, BUT it is expanded
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        assertTrue("Should be expanded by default.", mStackScroller.isExpanded());
        mStackScroller.setHeadsUpAnimatingAwayListener(headsUpAnimatingAwayListener);
        mStackScroller.setAnimationsEnabled(true);
        mStackScroller.setHeadsUpGoingAwayAnimationsAllowed(true);

        // WHEN we generate a disappear event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ null);

        // THEN nothing happens
        verify(headsUpAnimatingAwayListener, never()).accept(anyBoolean());
        assertFalse(mStackScroller.mHeadsUpAnimatingAway);
    }

    @Test
    @EnableSceneContainer
    public void testGenerateHeadsUpDisappearEvent_pendingAppearEvent_headsUpAnimatingAwayNotSet() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);
        // BUT there is a pending appear event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ true, /* statusBarChipBounds= */ null);

        // WHEN we generate a disappear event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false, /* statusBarChipBounds= */ null);

        // THEN nothing happens
        verify(headsUpAnimatingAwayListener, never()).accept(anyBoolean());
        assertFalse(mStackScroller.mHeadsUpAnimatingAway);
    }

    @Test
    @EnableSceneContainer
    public void testGenerateHeadsUpAppearEvent_headsUpAnimatingAwayNotSet() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);

        // WHEN we generate a disappear event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ true, /* statusBarChipBounds= */ null);

        // THEN headsUpAnimatingWay is not set
        verify(headsUpAnimatingAwayListener, never()).accept(anyBoolean());
        assertFalse(mStackScroller.mHeadsUpAnimatingAway);
    }

    @Test
    public void testGenerateHeadsUpAnimation_isSeenInShade_noAnimation() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);

        // Entry was seen in shade
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        EntryAdapter entryAdapter = mock(EntryAdapter.class);
        when(entryAdapter.isSeenInShade()).thenReturn(true);
        when(row.getEntryAdapter()).thenReturn(entryAdapter);

        // WHEN we generate an add event
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ true, /* statusBarChipBounds= */ null);

        // THEN nothing happens
        assertThat(mStackScroller.isAddOrRemoveAnimationPending()).isFalse();
    }

    @Test
    @EnableSceneContainer
    public void testOnChildAnimationsFinished_resetsheadsUpAnimatingAway() {
        // GIVEN NSSL is ready for HUN animations
        Consumer<Boolean> headsUpAnimatingAwayListener = mock(BooleanConsumer.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        prepareStackScrollerForHunAnimations(headsUpAnimatingAwayListener);

        // AND there is a HUN animating away
        mStackScroller.generateHeadsUpAnimation(
                row, /* isHeadsUp = */ false,  /* statusBarChipBounds= */ null);
        assertTrue("a HUN should be animating away", mStackScroller.mHeadsUpAnimatingAway);

        // WHEN the child animations are finished
        mStackScroller.onChildAnimationFinished();

        // THEN headsUpAnimatingAway is false
        verify(headsUpAnimatingAwayListener).accept(false);
        assertFalse(mStackScroller.mHeadsUpAnimatingAway);
    }

    @Test
    @EnableHeadline
    public void testRemoteHeadsUpWithoutAnimation() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.removeHeadsUpWithoutAnimation(firstRow.getKey());
        verify(mStackScrollLayoutController).removeActiveHun(firstRow.getKey());
    }

    @Test
    public void testOverlapOnTop() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(50f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 1;
        viewState.applyToView(secondRow);
        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap not calculated accurately", secondRow.getTopOverlap() >= 50);
        assertTrue("BottomOverlap not calculated accurately", secondRow.getBottomOverlap() == 0);
        assertTrue("TopOverlap not calculated accurately", firstRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", firstRow.getBottomOverlap() == 0);
    }

    @Test
    public void testOverlapOnTop_groupCollapsed() {
        ExpandableNotificationRow firstRow = createRowGroup();
        mStackScroller.addContainerView(firstRow);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(50f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 1;
        viewState.applyToView(secondRow);
        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap not calculated accurately", secondRow.getTopOverlap() >= 50);
        assertTrue("BottomOverlap not calculated accurately", secondRow.getBottomOverlap() == 0);
        assertTrue("TopOverlap not calculated accurately", firstRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", firstRow.getBottomOverlap() == 0);
    }

    @Test
    public void testOverlapOnTop_groupExpanded() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 0;
        viewState.applyToView(parent);

        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(400f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(430f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 5;
        viewState.applyToView(secondRow);
        mKosmos.getGroupExpansionManager().setGroupExpanded(parent.getEntryAdapter(), true);
        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap not calculated accurately", secondRow.getTopOverlap() >= 70);
        assertTrue("BottomOverlap not calculated accurately", secondRow.getBottomOverlap() == 0);
        assertTrue("TopOverlap not calculated accurately", child.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", child.getBottomOverlap() == 0);
    }

    @Test
    public void testOverlapOnBottom_groupExpanded_Transient() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.setYTranslation(0f, "test");
        viewState.height = 200;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1.0f, "test");
        viewState.applyToView(parent);

        // Inset more to reflect header inset
        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(400f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);
        parent.removeChildNotification(child);
        child.setTransientContainer(parent.getChildrenContainer());
        parent.getChildrenContainer().addTransientView(child, 0);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(430f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 5;
        viewState.applyToView(secondRow);
        mKosmos.getGroupExpansionManager().setGroupExpanded(parent.getEntryAdapter(), true);
        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap of transient child not calculated accurately",
                child.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", child.getBottomOverlap() >= 70);
        assertTrue("TopOverlap of child after group not calculated accurately",
                secondRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", secondRow.getBottomOverlap() == 0);
    }

    @Test
    public void testOverlapOnBottom_whenTransient() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addTransientView(firstRow, 0);
        firstRow.setTransientContainer(mStackScroller);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(50f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 1;
        viewState.applyToView(secondRow);
        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap not calculated accurately for first view",
                firstRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately for first view",
                firstRow.getBottomOverlap() >= 50);
        assertTrue("TopOverlap not calculated accurately for second view",
                secondRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately for second view",
                secondRow.getBottomOverlap() == 0);
    }

    @NonNull
    private ExpandableNotificationRow createRow() {
        ExpandableNotificationRow row = mKosmos.createRow();
        row.setIsBlurSupported(true);
        return row;
    }

    @NonNull
    private ExpandableNotificationRow createRowGroup() {
        ExpandableNotificationRow rowGroup = mKosmos.createRowGroup();
        rowGroup.setIsBlurSupported(true);
        List<ExpandableNotificationRow> children = rowGroup.getAttachedChildren();
        children.forEach((it) -> it.setIsBlurSupported(true));
        return rowGroup;
    }

    @Test
    public void testOverlapListCreation_baseline() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(50f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 1;
        viewState.hidden = false;
        viewState.setAlpha(1f, "test");
        viewState.applyToView(secondRow);
        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("First row wasn't returned as the first element",
                !overlapList.isEmpty() && overlapList.get(0) == firstRow);
        assertTrue("Second row wasn't returned as the first element",
                overlapList.size() >= 2 && overlapList.get(1) == secondRow);
        assertTrue("The first view should not be non-overlapping",
                !nonOverlapList.contains(firstRow));
        assertTrue("The second view should not be non-overlapping",
                !nonOverlapList.contains(secondRow));
    }

    @Test
    public void testOverlapListCreation_sorted() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);
        ExpandableNotificationRow thirdRow = createRow();
        mStackScroller.addContainerView(thirdRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.height = 100;
        viewState.notGoneIndex = 2;
        viewState.setAlpha(1f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.height = 100;
        viewState.notGoneIndex = 1;
        viewState.hidden = false;
        viewState.setAlpha(1f, "test");
        viewState.applyToView(secondRow);

        viewState = thirdRow.getViewState();
        viewState.initFrom(thirdRow);
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.hidden = false;
        viewState.setAlpha(1f, "test");
        viewState.applyToView(thirdRow);


        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("Third row wasn't returned as the first element",
                !overlapList.isEmpty() && overlapList.get(0) == thirdRow);
        assertTrue("Second row wasn't returned as the second element",
                overlapList.size() > 1 &&overlapList.get(1) == secondRow);
        assertTrue("First row wasn't returned as the last element",
                overlapList.size() > 2 &&overlapList.get(2) == firstRow);
        assertTrue("The first view should not be non-overlapping",
                !nonOverlapList.contains(firstRow));
        assertTrue("The second view should not be non-overlapping",
                !nonOverlapList.contains(secondRow));
        assertTrue("The third view should not be non-overlapping",
                !nonOverlapList.contains(thirdRow));
    }

    @Test
    public void testOverlapListCreation_transient() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addTransientView(firstRow, 0);
        firstRow.setTransientContainer(mStackScroller);
        ExpandableNotificationRow secondRow = createRow();
        mStackScroller.addContainerView(secondRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);

        viewState = secondRow.getViewState();
        viewState.initFrom(secondRow);
        viewState.setYTranslation(0, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.hidden = false;
        viewState.setAlpha(1f, "test");
        viewState.applyToView(secondRow);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("First row wasn't returned as the first element",
                !overlapList.isEmpty() &&overlapList.get(0) == firstRow);
        assertTrue("Second row wasn't returned as the second element",
                overlapList.size() > 1 &&overlapList.get(1) == secondRow);
        assertTrue("The first view should not be non-overlapping",
                !nonOverlapList.contains(firstRow));
        assertTrue("The second view should not be non-overlapping",
                !nonOverlapList.contains(secondRow));
    }

    @Test
    public void testOverlapListCreation_alpha() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(0f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("A hidden view wasn't returned as non-overlapping",
                nonOverlapList.contains(firstRow));
        assertTrue("There was an unexpected overlapping view", overlapList.isEmpty());
    }

    @Test
    public void testOverlapListCreation_gone() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);
        firstRow.setVisibility(View.GONE);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("A gone view wasn't returned as non-overlapping",
                nonOverlapList.contains(firstRow));
        assertTrue("There was an unexpected overlapping view", overlapList.isEmpty());
    }

    @Test
    public void testOverlapListCreation_opaque() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1f, "test");
        viewState.hidden = false;
        viewState.applyToView(firstRow);
        // make it opaque
        firstRow.setIsBlurSupported(false);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("A opaque view was returned as foverlapping",
                nonOverlapList.contains(firstRow));
        assertTrue("There was an unexpected overlapping view", overlapList.isEmpty());
    }

    @Test
    public void testOverlapListCreation_invisible() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(0f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.setAlpha(1f, "test");
        viewState.applyToView(firstRow);
        firstRow.setVisibility(View.INVISIBLE);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("A hidden view wasn't returned as non-overlapping",
                nonOverlapList.contains(firstRow));
        assertTrue("There was an unexpected overlapping view", overlapList.isEmpty());
    }

    @Test
    public void testOverlapListCreation_collapsed_group() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 0;
        viewState.applyToView(parent);

        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(200f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("The parent wasn't added to the overlapping list",
                !overlapList.isEmpty() && overlapList.get(0) == parent);
        assertTrue("Children should only be added when expanded", !overlapList.contains(child));
        assertTrue("Children of collapsed group wasn't added non-overlapping",
                nonOverlapList.contains(child));
    }

    @Test
    public void testOverlapListCreation_expanded_group() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 0;
        viewState.applyToView(parent);

        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(200f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);

        mKosmos.getGroupExpansionManager().setGroupExpanded(parent.getEntryAdapter(), true);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("The parent wasn't added to the overlapping list",
                !overlapList.isEmpty() &&overlapList.get(0) == parent);
        assertTrue("Children should be added when expanded", overlapList.contains(child));
        assertTrue("Children of expanded group was added non-overlapping",
                !nonOverlapList.contains(child));
    }

    @Test
    public void testOverlapListCreation_expanded_group_alpha() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 0;
        viewState.applyToView(parent);

        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(200f, "test");
        viewState.height = 100;
        viewState.setAlpha(0.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);

        mKosmos.getGroupExpansionManager().setGroupExpanded(parent.getEntryAdapter(), true);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("The parent wasn't added to the overlapping list",
                !overlapList.isEmpty() &&overlapList.get(0) == parent);
        assertTrue("Children only should be added when expanded and visible",
                !overlapList.contains(child));
        assertTrue("Children of expanded group was added non-overlapping",
                nonOverlapList.contains(child));
    }

    @Test
    public void testOverlapListCreation_expanded_group_transient() {
        ExpandableNotificationRow parent = createRowGroup();
        mStackScroller.addContainerView(parent);

        ExpandableViewState viewState = parent.getViewState();
        viewState.initFrom(parent);
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 0;
        viewState.applyToView(parent);

        ExpandableNotificationRow child = parent.getAttachedChildren().getLast();
        viewState = child.getViewState();
        viewState.initFrom(child);
        viewState.setYTranslation(200f, "test");
        viewState.height = 100;
        viewState.setAlpha(1.0f, "test");
        viewState.notGoneIndex = 4;
        viewState.applyToView(child);
        parent.removeChildNotification(child);
        child.setTransientContainer(parent.getChildrenContainer());
        parent.getChildrenContainer().addTransientView(child, 0);

        mKosmos.getGroupExpansionManager().setGroupExpanded(parent.getEntryAdapter(), true);

        ArrayList<ExpandableView> overlapList = new ArrayList<>();
        ArrayList<ExpandableView> nonOverlapList = new ArrayList<>();
        mStackScroller.createSortedNotificationLists(overlapList, nonOverlapList);

        assertTrue("The parent wasn't added to the overlapping list",
                !overlapList.isEmpty() && overlapList.get(0) == parent);
        assertTrue("Transient children should be added overlapping when expanded",
                overlapList.contains(child));
        assertTrue("Transient child of expanded group was added non-overlapping",
                !nonOverlapList.contains(child));
    }

    @Test
    public void testOverlapWhenOutOfBounds() {
        ExpandableNotificationRow firstRow = createRow();
        mStackScroller.addContainerView(firstRow);

        ExpandableViewState viewState = firstRow.getViewState();
        viewState.initFrom(firstRow);
        viewState.setYTranslation(-100f, "test");
        viewState.height = 100;
        viewState.notGoneIndex = 0;
        viewState.applyToView(firstRow);

        mStackScroller.avoidNotificationOverlaps();
        // bigger than because of padding
        assertTrue("TopOverlap not calculated accurately", firstRow.getTopOverlap() == 0);
        assertTrue("BottomOverlap not calculated accurately", firstRow.getBottomOverlap() == 0);
    }

    /**
     * This test confirms that when a partially visible child is removed, the scroll position is
     * adjusted relatively to maintain visual stability, preventing any jump
     */
    @Test
    @DisableSceneContainer
    public void updateScrollStateForRemovedChild_partiallyVisible_bundleUiFlagOn_adjustsRelative() {
        // GIVEN: A scrollable list with two rows, where we can control the height of the first.
        final int rowHeight = 200;
        final int padding = mContext.getResources()
                .getDimensionPixelSize(R.dimen.notification_divider_height);
        final int childHeight = rowHeight + padding;

        ExpandableNotificationRow row1 = spy(mKosmos.createRow());
        doReturn(rowHeight).when(row1).getIntrinsicHeight();
        ExpandableNotificationRow row2 = mKosmos.createRow();
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);

        // GIVEN: The NSSL is scrolled down by 100px, making row1 partially visible at the top.
        mStackScroller.setOwnScrollY(100);
        assertThat(mStackScroller.getOwnScrollY()).isEqualTo(100);

        // WHEN: The partially visible row1 is removed (simulating auto-grouping).
        mStackScroller.removeContainerView(row1);

        // THEN: The scroll position should be adjusted by the height of the removed child to
        // maintain stability. The new scrollY will be (currentScrollY - childHeight).
        assertThat(mStackScroller.getOwnScrollY()).isEqualTo(100 - childHeight);
    }

    @Test
    @EnableSceneContainer
    public void testRequestScrollToRemoteInput_singleRow() {
        final Consumer<Float> scroller = mock(FloatConsumer.class);
        mStackScroller.setRemoteInputRowBottomBoundConsumer(scroller);

        // GIVEN a non-grouped notification row with specific dimensions and offsets
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        when(row.getTranslationY()).thenReturn(100f);
        when(row.getActualHeight()).thenReturn(200);
        when(row.getRemoteInputActionsContainerExpandedOffset()).thenReturn(50f);
        mTestableResources.addOverride(
                com.android.internal.R.dimen.notification_margin, 10);

        // WHEN requestScrollToRemoteInput is called
        mStackScroller.requestScrollToRemoteInput(row);

        // THEN the correct bottom bound is sent
        // expected = translationY + height + remoteInputOffset + contentMargin
        // expected = 100 + 200 + 50 + 10 = 360
        verify(scroller).accept(360f);

        // WHEN requestScrollToRemoteInput is called with null
        mStackScroller.requestScrollToRemoteInput(null);

        // THEN null is sent
        verify(scroller).accept(null);
    }

    @Test
    @EnableSceneContainer
    public void testRequestScrollToRemoteInput_childInGroup() {
        final Consumer<Float> scroller = mock(FloatConsumer.class);
        mStackScroller.setRemoteInputRowBottomBoundConsumer(scroller);

        // GIVEN a grouped notification row
        ExpandableNotificationRow parent = mock(ExpandableNotificationRow.class);
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);
        when(row.getEntryAdapter()).thenReturn(mock(EntryAdapter.class));
        when(mGroupMembershipManger.isChildInGroup(row.getEntryAdapter())).thenReturn(true);
        when(row.getTranslationY()).thenReturn(100f);
        when(row.getActualHeight()).thenReturn(200);
        when(row.getRemoteInputActionsContainerExpandedOffset()).thenReturn(50f);
        when(parent.getTranslationY()).thenReturn(50f);
        when(row.getNotificationParent()).thenReturn(parent);
        mTestableResources.addOverride(
                com.android.internal.R.dimen.notification_margin, 10);

        // WHEN requestScrollToRemoteInput is called for the grouped row
        mStackScroller.requestScrollToRemoteInput(row);

        // THEN the correct bottom bound is sent, including the parent's translation
        // expected = parentTranslationY + translationY + height + remoteInputOffset + contentMargin
        // expected = 50 + 100 + 200 + 50 + 10 = 410
        verify(scroller).accept(410f);

        // WHEN requestScrollToRemoteInput is called with null
        mStackScroller.requestScrollToRemoteInput(null);

        // THEN null is sent
        verify(scroller).accept(null);
    }

    private void setBarStateForTest(int state) {
        // Can't inject this through the listener or we end up on the actual implementation
        // rather than the mock because the spy just coppied the anonymous inner /shruggie.
        mStackScroller.setStatusBarState(state);
    }

    private void prepareStackScrollerForHunAnimations(
            Consumer<Boolean> headsUpAnimatingAwayListener) {
        mStackScroller.setHeadsUpAnimatingAwayListener(headsUpAnimatingAwayListener);
        mStackScroller.setIsExpanded(false);
        mStackScroller.setAnimationsEnabled(true);
        mStackScroller.setHeadsUpGoingAwayAnimationsAllowed(true);
    }

    private ExpandableNotificationRow createClearableRow() {
        ExpandableNotificationRow row = mock(ExpandableNotificationRow.class);

        when(row.canViewBeCleared()).thenReturn(true);
        EntryAdapter entryAdapter = mock(EntryAdapter.class);
        when(entryAdapter.isClearable()).thenReturn(true);
        when(row.getEntryAdapter()).thenReturn(entryAdapter);

        return row;
    }

    private void assertClearAllInProgress(boolean expected) {
        assertEquals(expected, mStackScroller.getClearAllInProgress());
        assertEquals(expected, mAmbientState.isClearAllInProgress());
    }

    private int px(@DimenRes int id) {
        return mTestableResources.getResources().getDimensionPixelSize(id);
    }

    private static void mockBoundsOnScreen(View view, Rect bounds) {
        doAnswer(invocation -> {
            Rect out = invocation.getArgument(0);
            out.set(bounds);
            return null;
        }).when(view).getBoundsOnScreen(any());
    }

    private static MotionEvent transformEventForView(MotionEvent event, View view) {
        // From `ViewGroup#dispatchTransformedTouchEvent`
        MotionEvent transformed = event.copy();
        transformed.offsetLocation(/* deltaX = */-view.getLeft(), /* deltaY = */ -view.getTop());
        return transformed;
    }

    private static MotionEvent createMotionEvent(float x, float y) {
        return MotionEvent.obtain(
                /* downTime= */0,
                /* eventTime= */0,
                MotionEvent.ACTION_DOWN,
                x,
                y,
                /* metaState= */0
        );
    }

    private MotionEventSubject assertThatMotionEvent(MotionEvent actual) {
        return new MotionEventSubject(actual);
    }

    private static class MotionEventSubject {
        private final MotionEvent mActual;

        MotionEventSubject(MotionEvent actual) {
            mActual = actual;
        }

        public void matches(MotionEvent expected) {
            assertThat(mActual.getActionMasked()).isEqualTo(expected.getActionMasked());
            assertThat(mActual.getDownTime()).isEqualTo(expected.getDownTime());
            assertThat(mActual.getEventTime()).isEqualTo(expected.getEventTime());
            assertThat(mActual.getX()).isEqualTo(expected.getX());
            assertThat(mActual.getY()).isEqualTo(expected.getY());
        }
    }

    private abstract static class BooleanConsumer implements Consumer<Boolean> { }

    private abstract static class FloatConsumer implements Consumer<Float> { }

    private ShadeScrimShape createScrimShape(int left, int top, int right, int bottom) {
        ShadeScrimBounds bounds = new ShadeScrimBounds(left, top, right, bottom);
        return new ShadeScrimShape(bounds, 0, 0);
    }

    @Test
    @EnableSceneContainer
    public void testUpdateSidePadding_useSceneContainerState() {
        // GIVEN: landscape orientation
        Configuration configuration = new Configuration();
        configuration.orientation = Configuration.ORIENTATION_LANDSCAPE;
        mTestableResources.overrideConfiguration(configuration);
        final int mMinimumPaddings = px(R.dimen.notification_side_paddings_single);
        mStackScroller.setSidePaddingConfig(mMinimumPaddings, false);

        // WHEN: alignToInnerQqsTiles is true
        mStackScroller.setSidePaddingConfig(mMinimumPaddings, true);
        mStackScroller.updateSidePadding(1000);
        // THEN: side paddings are greater than minimum
        assertThat(mStackScroller.getSidePaddings()).isGreaterThan(mMinimumPaddings);

        // WHEN: alignToInnerQqsTiles is false
        mStackScroller.setSidePaddingConfig(mMinimumPaddings, false);
        mStackScroller.updateSidePadding(1000);
        // THEN: side paddings are equal to minimum
        assertThat(mStackScroller.getSidePaddings()).isEqualTo(mMinimumPaddings);

        // WHEN: baseSidePadding is custom
        int customPadding = 123;
        mStackScroller.setSidePaddingConfig(customPadding, false);
        mStackScroller.updateSidePadding(1000);
        // THEN: side paddings are equal to custom
        assertThat(mStackScroller.getSidePaddings()).isEqualTo(customPadding);
    }

    @Test
    @EnableSceneContainer
    public void testSetSidePaddingConfig_callsRequestLayoutWhenChanged() {
        // GIVEN: initial padding config
        mStackScroller.setSidePaddingConfig(10, true);
        clearInvocations(mStackScroller);

        // WHEN: padding config changes
        mStackScroller.setSidePaddingConfig(20, true);
        // THEN: requestLayout is called
        verify(mStackScroller).requestLayout();

        // WHEN: padding config doesn't change
        clearInvocations(mStackScroller);
        mStackScroller.setSidePaddingConfig(20, true);
        // THEN: requestLayout is NOT called
        verify(mStackScroller, never()).requestLayout();

        // WHEN: alignToInnerQqsTiles changes
        clearInvocations(mStackScroller);
        mStackScroller.setSidePaddingConfig(20, false);
        // THEN: requestLayout is called
        verify(mStackScroller).requestLayout();
    }

    @Test
    @DisableSceneContainer
    public void testUpdateSidePadding_usesSplitShadeStatus() {
        // GIVEN: landscape orientation
        Configuration configuration = new Configuration();
        configuration.orientation = Configuration.ORIENTATION_LANDSCAPE;
        mTestableResources.overrideConfiguration(configuration);
        final int mMinimumPaddings = px(R.dimen.notification_side_paddings_single);

        // WHEN: split shade is disabled
        mStackScroller.setFullWidthShade(true);
        mStackScroller.updateSidePadding(1000);
        // THEN: side paddings are greater than minimum
        assertThat(mStackScroller.getSidePaddings()).isGreaterThan(mMinimumPaddings);

        // WHEN: split shade is enabled
        mStackScroller.setFullWidthShade(false);
        mStackScroller.updateSidePadding(1000);
        // THEN: side paddings are equal to minimum
        assertThat(mStackScroller.getSidePaddings()).isEqualTo(mMinimumPaddings);
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testAlphaForLockscreenFadeIn_callsRequestChildrenUpdate_onlyFor0And1() {
        // Check that for 1f, requestChildrenUpdate is called
        mStackScroller.setAlphaForLockscreenFadeIn(1f);
        verify(mStackScroller).requestChildrenUpdate();

        // Check that for 0f, requestChildrenUpdate is called
        clearInvocations(mStackScroller);
        mStackScroller.setAlphaForLockscreenFadeIn(0f);
        verify(mStackScroller).requestChildrenUpdate();

        // Check that for other values, requestChildrenUpdate is not called
        clearInvocations(mStackScroller);
        mStackScroller.setAlphaForLockscreenFadeIn(0.5f);
        verify(mStackScroller, never()).requestChildrenUpdate();
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testAlphaForLockscreenFadeIn_callsRequestChildrenUpdate_always() {
        // Check that for 1f, requestChildrenUpdate is called
        mStackScroller.setAlphaForLockscreenFadeIn(1f);
        verify(mStackScroller).requestChildrenUpdate();

        // Check that for 0f, requestChildrenUpdate is called
        clearInvocations(mStackScroller);
        mStackScroller.setAlphaForLockscreenFadeIn(0f);
        verify(mStackScroller).requestChildrenUpdate();

        // Check that for other values, requestChildrenUpdate is called
        clearInvocations(mStackScroller);
        mStackScroller.setAlphaForLockscreenFadeIn(0.5f);
        verify(mStackScroller).requestChildrenUpdate();
    }


    @Test
    public void dump_justCreatedNssl_noCrash() {
        StringWriter stringWriter = new StringWriter();

        mStackScroller.dump(new PrintWriter(stringWriter), new String[0]);

        assertThat(stringWriter.toString()).isNotEmpty();
    }

    @Test
    public void testSetAnimationsEnabled_false_clearsGroupTemporaryViews() {
        // GIVEN: a group row child attached to NSSL
        ExpandableNotificationRow groupRow = mKosmos.createRowGroup();
        mStackScroller.addView(groupRow);
        NotificationChildrenContainer childrenContainer = groupRow.getChildrenContainer();
        ExpandableNotificationRow childRow = groupRow.getAttachedChildren().get(0);

        // GIVEN: the child row is added as a transient view inside the children container
        groupRow.removeChildNotification(childRow);
        childRow.setTransientContainer(childrenContainer);
        childrenContainer.addTransientView(childRow, 0);

        assertEquals(1, childrenContainer.getTransientViewCount());

        // WHEN: animations are disabled on NSSL
        mStackScroller.setAnimationsEnabled(false);

        // THEN: the group row's children container's transient views are cleared
        assertEquals(0, childrenContainer.getTransientViewCount());
    }

    @Test
    @EnableSceneContainer
    public void testFocusSearch_delegatesToParent() {
        ViewGroup parent = spy(new FrameLayout(mContext));
        parent.addView(mStackScroller);

        View child = new View(mContext);
        mStackScroller.addView(child);

        View expectedNext = new View(mContext);
        doReturn(expectedNext).when(parent).focusSearch(child, View.FOCUS_FORWARD);

        View result = mStackScroller.focusSearch(child, View.FOCUS_FORWARD);

        assertThat(result).isEqualTo(expectedNext);
        verify(parent).focusSearch(child, View.FOCUS_FORWARD);
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testGeneratePositionChangeEvents_skipIfTopPaddingAnimation() throws Exception {
        mStackScroller.setAnimationsEnabled(true);
        // GIVEN we have some children in NSSL
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();

        // add notification
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // We need to set mTopPaddingNeedsAnimation = true
        mStackScroller.setStackScrollTop(1234.0f);

        // Check that mAnimationEvents is empty initially
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());

        // WHEN we call generatePositionChangeEvents()
        mStackScroller.generatePositionChangeEvents();

        // Check that there no ANIMATION_TYPE_CHANGE_POSITION
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testGeneratePositionChangeEvents_skipIfShadeToLSAlphaAnimation() throws Exception {
        mStackScroller.setAnimationsEnabled(true);
        // GIVEN we have some children in NSSL
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();

        // add notification
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // We need to set mTopPaddingNeedsAnimation = true
        mStackScroller.setAlphaForLockscreenFadeIn(0.9f);

        // Check that mAnimationEvents is empty initially
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());

        // WHEN we call generatePositionChangeEvents()
        mStackScroller.generatePositionChangeEvents();

        // Check that there no ANIMATION_TYPE_CHANGE_POSITION
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testGeneratePositionChangeEvents_created_ifNoTopPaddingAnimation()
            throws Exception {
        mStackScroller.setAnimationsEnabled(true);
        // GIVEN we have some children in NSSL
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();

        // add notification
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // BUT mTopPaddingNeedsAnimation == false

        // Check that mAnimationEvents is empty initially
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());

        // WHEN we call generatePositionChangeEvents()
        mStackScroller.generatePositionChangeEvents();

        // Check that there are 2 events of type ANIMATION_TYPE_CHANGE_POSITION
        assertEquals(2, mStackScroller.getAnimationEvents().size());
        for (NotificationStackScrollLayout.AnimationEvent event :
                    mStackScroller.getAnimationEvents()) {
            assertEquals(
                    NotificationStackScrollLayout.AnimationEvent.ANIMATION_TYPE_CHANGE_POSITION,
                    event.animationType);
            // Also check that they are for our rows
            assertTrue(event.mChangingView == row1 || event.mChangingView == row2);
        }
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void testGeneratePositionChangeEvents_created_ifNoShadeToLSAlphaAnimation()
            throws Exception {
        mStackScroller.setAnimationsEnabled(true);
        // GIVEN we have some children in NSSL
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();

        // add notification
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // BUT mShadeToLSNeedsAnimation == false

        // Check that mAnimationEvents is empty initially
        assertTrue(mStackScroller.getAnimationEvents().isEmpty());

        // WHEN we call generatePositionChangeEvents()
        mStackScroller.generatePositionChangeEvents();

        // Check that there are 2 events of type ANIMATION_TYPE_CHANGE_POSITION
        assertEquals(2, mStackScroller.getAnimationEvents().size());
        for (NotificationStackScrollLayout.AnimationEvent event :
                mStackScroller.getAnimationEvents()) {
            assertEquals(
                    NotificationStackScrollLayout.AnimationEvent.ANIMATION_TYPE_CHANGE_POSITION,
                    event.animationType);
            // Also check that they are for our rows
            assertTrue(event.mChangingView == row1 || event.mChangingView == row2);
        }
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN)
    public void testChildrenFocusabilityAndA11y() {
        // GIVEN: NSSL is not interactive initially to ensure setInteractive(true) triggers update
        mStackScroller.setInteractive(false);
        mStackScroller.setQsExpandFraction(1f);

        ExpandableNotificationRow hunRow = createRow();
        hunRow.setHeadsUp(true);
        hunRow.setPinnedStatus(PinnedStatus.PinnedBySystem);
        ExpandableNotificationRow nonHunRow = createRow();
        nonHunRow.setHeadsUp(false);

        mStackScroller.addContainerView(hunRow);
        mStackScroller.addContainerView(nonHunRow);

        // WHEN: NSSL is interactive
        mStackScroller.setInteractive(true);

        // THEN: Both are interactive
        assertChildInteractive(hunRow, true);
        assertChildInteractive(nonHunRow, true);

        // WHEN: NSSL is NOT interactive
        mStackScroller.setInteractive(false);

        // THEN: HUN stays interactive, non-HUN is not
        assertChildInteractive(hunRow, true);
        assertChildInteractive(nonHunRow, false);
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN)
    public void testChildrenFocusabilityAndA11y_flagDisabled() {
        // GIVEN: NSSL is not interactive initially
        mStackScroller.setInteractive(false);
        mStackScroller.setQsExpandFraction(1f);

        ExpandableNotificationRow hunRow = createRow();
        hunRow.setHeadsUp(true);
        hunRow.setPinnedStatus(PinnedStatus.PinnedBySystem);
        ExpandableNotificationRow nonHunRow = createRow();
        nonHunRow.setHeadsUp(false);

        // Set initial state
        hunRow.setFocusable(true);
        nonHunRow.setFocusable(true);

        mStackScroller.addContainerView(hunRow);
        mStackScroller.addContainerView(nonHunRow);

        // WHEN: NSSL is interactive
        mStackScroller.setInteractive(true);

        // THEN: Children focusability is NOT updated
        assertThat(hunRow.isFocusable()).isTrue();
        assertThat(nonHunRow.isFocusable()).isTrue();

        // WHEN: NSSL is NOT interactive
        mStackScroller.setInteractive(false);

        // THEN: Children focusability is STILL NOT updated
        assertThat(hunRow.isFocusable()).isTrue();
        assertThat(nonHunRow.isFocusable()).isTrue();
    }

    private void assertChildInteractive(ExpandableView child, boolean interactive) {
        assertThat(child.isFocusable()).isEqualTo(interactive);
        assertThat(child.getDescendantFocusability())
                .isEqualTo(
                        interactive
                                ? ViewGroup.FOCUS_BEFORE_DESCENDANTS
                                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        assertThat(child.getImportantForAccessibility())
                .isEqualTo(
                        interactive
                                ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Test
    @EnableSceneContainer
    @DisableFlags(FLAG_ANIMATE_SHADE_LS_ALPHA)
    public void generateRowStateAnimationEvents() {
        // GIVEN: Shade is expanded, animations enabled
        mStackScroller.setIsExpanded(true);
        mStackScroller.setAnimationsEnabled(true);
        // AND: new children added, positions have changed
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // WHEN
        mStackScroller.generatePositionChangeEvents();

        // THEN: Pending animation requests are generated
        assertThat(mStackScroller.getAnimationEvents()).isNotEmpty();
    }

    @Test
    @EnableSceneContainer
    public void shadeCollapse_clearsRowStateAnimationRequests() {
        // GIVEN: Shade is expanded, animations enabled
        mStackScroller.setIsExpanded(true);
        mStackScroller.setAnimationsEnabled(true);
        // AND: new children added, positions have changed
        ExpandableNotificationRow row1 = createRow();
        ExpandableNotificationRow row2 = createRow();
        mStackScroller.addContainerView(row1);
        mStackScroller.addContainerView(row2);
        mStackScroller.onUpdateRowStates();
        mStackScroller.changeViewPosition(row1, 1);
        mStackScroller.changeViewPosition(row2, 0);

        // WHEN: Shade is collapsed
        mStackScroller.setIsExpanded(false);

        // THEN: Pending animation requests are cleared, no AnimationEvents are generated
        mStackScroller.generatePositionChangeEvents();
        assertThat(mStackScroller.getAnimationEvents()).isEmpty();
    }

    @Test
    @EnableSceneContainer
    public void generateGoToFullShadeAnimationEvents() {
        // GIVEN: Shade is expanded, animations enabled
        mStackScroller.setIsExpanded(true);
        mStackScroller.setAnimationsEnabled(true);
        // AND: goToFullShade animation is requested
        mStackScroller.animateGoToFullShade();

        // WHEN
        mStackScroller.generateGoToFullShadeEvent();

        // THEN: Pending animation requests are generated
        assertThat(mStackScroller.getAnimationEvents()).isNotEmpty();
    }

    @Test
    @EnableSceneContainer
    public void shadeCollapse_clearsGoToFullShadeAnimationRequests() {
        // GIVEN: Shade is expanded, animations enabled
        mStackScroller.setIsExpanded(true);
        mStackScroller.setAnimationsEnabled(true);
        // AND: goToFullShade animation is requested
        mStackScroller.animateGoToFullShade();

        // WHEN: Shade is collapsed
        mStackScroller.setIsExpanded(false);

        // THEN: Pending animation requests are cleared, no AnimationEvents are generated
        mStackScroller.generateGoToFullShadeEvent();
        assertThat(mStackScroller.getAnimationEvents()).isEmpty();
    }

    @Test
    @EnableSceneContainer
    public void shadeCollapse_removesTransientViewsWhenClearingAnimations() {
        // GIVEN: Shade is expanded, animations enabled
        mStackScroller.setIsExpanded(true);
        mStackScroller.setAnimationsEnabled(true);

        // AND: a row is populated and removed (simulating animation out)
        ExpandableNotificationRow row = createRow();
        mStackScroller.addContainerView(row);

        // Simulate what StackStateAnimator does during a removal animation:
        // The row is removed from the parent but kept around as a transient view to animate out.
        mStackScroller.removeContainerView(row);
        mStackScroller.addTransientView(row, 0);
        row.setTransientContainer(mStackScroller);

        assertThat(row.getTransientContainer()).isNotNull();

        // WHEN: Shade is collapsed
        mStackScroller.setIsExpanded(false);

        // THEN: Transient Views are cleared.
        assertThat(row.getTransientContainer()).isNull();
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_shelfVisibleInShade_setsCompositeShaderOnOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager, shelf visible in expanded
        // shade
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 600f, /* bottom= */ 2600f);

        when(mNotificationShelf.getVisibility()).thenReturn(View.VISIBLE);
        doReturn(100).when(mNotificationShelf).getActualHeight();
        doReturn(2300f).when(mNotificationShelf).getTranslationY();
        when(mAmbientState.isOnKeyguard()).thenReturn(false);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: setCompositeShader is called
        verify(sectionOverlay).setCompositeShader(any(ComposeShader.class));
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_hunPresent_setsCompositeShaderOnOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager, HUN present
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 100f, /* bottom= */ 600f);

        ExpandableNotificationRow hun = mock(ExpandableNotificationRow.class);
        mStackScroller.setTopHeadsUpRow(hun);
        when(hun.getTranslationY()).thenReturn(0f);
        when(hun.getActualHeight()).thenReturn(250);
        when(hun.isHeadsUpState()).thenReturn(true);

        when(mAmbientState.isOnKeyguard()).thenReturn(false);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: setCompositeShader is called
        verify(sectionOverlay).setCompositeShader(any(ComposeShader.class));
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_hunAndShelfPresent_setsCompositeShaderOnOverlay() {
        // Given: both HUN and shelf are present and close to the highlighted section
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 100f, /* bottom= */ 2600f);

        ExpandableNotificationRow hun = mock(ExpandableNotificationRow.class);
        mStackScroller.setTopHeadsUpRow(hun);
        when(hun.getTranslationY()).thenReturn(0f);
        when(hun.getActualHeight()).thenReturn(250);
        when(hun.isHeadsUpState()).thenReturn(true);

        when(mNotificationShelf.getVisibility()).thenReturn(View.VISIBLE);
        doReturn(100).when(mNotificationShelf).getActualHeight();
        doReturn(2300f).when(mNotificationShelf).getTranslationY();

        when(mAmbientState.isOnKeyguard()).thenReturn(false);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: setCompositeShader is called with a ComposeShader
        verify(sectionOverlay).setCompositeShader(any(ComposeShader.class));
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_onKeyguard_clearsCompositeShaderOnOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager, but on Keyguard lockscreen
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 500f, /* bottom= */ 2600f);

        when(mNotificationShelf.getVisibility()).thenReturn(View.VISIBLE);
        doReturn(100).when(mNotificationShelf).getActualHeight();
        doReturn(2300f).when(mNotificationShelf).getTranslationY();
        when(mAmbientState.isOnKeyguard()).thenReturn(true); // On lockscreen
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: fade is suppressed on lockscreen (setCompositeShader is called with null)
        verify(sectionOverlay).setCompositeShader(null);
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_shelfGone_clearsCompositeShaderOnOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager, but shelf is hidden/GONE
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 600f, /* bottom= */ 1100f);

        when(mNotificationShelf.getVisibility()).thenReturn(View.GONE); // Shelf hidden
        when(mAmbientState.isOnKeyguard()).thenReturn(false);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: composite shader is set to null
        verify(sectionOverlay).setCompositeShader(null);
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_highlightsSectionEmpty_hidesSectionOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager, but section has no visible
        // items
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupEmptyNotificationSectionMock();
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: show is never called and hide(false) is called
        verify(sectionOverlay, never()).show(anyBoolean());
        verify(sectionOverlay).hide(/* animated= */ false);
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_highlightsSectionHasItems_showsSectionOverlay() {
        // Given: SectionOverlay returned by NotificationSectionsManager and section has visible
        // items
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 600f, /* bottom= */ 1100f);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: show(true) is called on the overlay, hide is never called
        verify(sectionOverlay).show(/* animated= */ true);
        verify(sectionOverlay, never()).hide(anyBoolean());
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_highlightsSection_onLockscreen_usesClippingForBounds() {
        // Given: SectionOverlay returned by NotificationSectionsManager, with bottom notif clipped
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(
                /* top= */ 1450f, /* bottom= */ 1950f, /* clipTop= */ 0, /* clipBottom= */ 250);

        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);
        when(mAmbientState.isOnKeyguard()).thenReturn(true);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: setBounds accounts for the clipping
        verify(sectionOverlay.getDrawable()).setBounds(anyInt(), eq(1450), anyInt(), eq(1700));
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_highlightsSection_notOnLockscreen_ignoresClipping() {
        // Given: SectionOverlay returned by NotificationSectionsManager, with bottom notif clipped
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(
                /* top= */ 1450f, /* bottom= */ 1950f, /* clipTop= */ 0, /* clipBottom= */ 250);

        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);
        when(mAmbientState.isOnKeyguard()).thenReturn(false);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: setBounds ignores clipping
        verify(sectionOverlay.getDrawable()).setBounds(anyInt(), eq(1450), anyInt(), eq(1950));
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_expansionLessOrEq70_hidesSectionOverlayWithoutAnimation() {
        // Given: SectionOverlay returned by NotificationSectionsManager, section has visible items
        // but expansion is less than or equal to 0.7f
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 600f, /* bottom= */ 1100f);
        when(mAmbientState.getExpansionFraction()).thenReturn(0.7f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: hide(false) is called on the overlay, show is never called
        verify(sectionOverlay, never()).show(anyBoolean());
        verify(sectionOverlay).hide(/* animated= */ false);
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_expansionLess1_hidesSectionOverlayWithAnimation() {
        // Given: SectionOverlay returned by NotificationSectionsManager, section has visible items
        // and expansion is greater than 0.7 but less than 1f
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 600f, /* bottom= */ 1100f);
        when(mAmbientState.getExpansionFraction()).thenReturn(0.9f);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: hide(true) is called on the overlay, show is never called
        verify(sectionOverlay, never()).show(anyBoolean());
        verify(sectionOverlay).hide(/* animated= */ true);
    }

    @Test
    @EnableFlags({
        android.app.Flags.FLAG_HIGHLIGHTS_SECTION_UI,
        android.app.Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH
    })
    public void dispatchDraw_isDozing_hidesSectionOverlayWithAnimation() {
        // Given: SectionOverlay returned by NotificationSectionsManager, section has visible items
        // and expansion is 1.0f but the device is dozing
        SectionOverlay sectionOverlay = setupSectionOverlayMock();
        setupNotificationSectionMock(/* top= */ 500f, /* bottom= */ 1100f);
        when(mAmbientState.getExpansionFraction()).thenReturn(1.0f);
        when(mAmbientState.isDozing()).thenReturn(true);

        // When: dispatchDraw is called
        Canvas canvas = mock(Canvas.class);
        mStackScroller.dispatchDraw(canvas);

        // Then: hide(true) is called on the overlay, show is never called
        verify(sectionOverlay, never()).show(anyBoolean());
        verify(sectionOverlay).hide(/* animated= */ true);
    }

    private void setupEmptyNotificationSectionMock() {
        NotificationSection section = mock(NotificationSection.class);
        when(section.getFirstVisibleChild()).thenReturn(null);
        when(section.getLastVisibleChild()).thenReturn(null);
        when(section.isEmpty()).thenReturn(true);
        when(section.isNotEmpty()).thenReturn(false);
        when(mNotificationSectionsManager.getSection(anyInt())).thenReturn(section);
        mStackScroller.mOverlaySection = section;
        mStackScrollerInternal.mOverlaySection = section;
    }

    private void setupNotificationSectionMock(float top, float bottom) {
        setupNotificationSectionMock(top, bottom, /* clipTop= */ 0, /* clipBottom= */ 0);
    }

    private void setupNotificationSectionMock(
            float top, float bottom, int clipTop, int clipBottom) {
        NotificationSection section = mock(NotificationSection.class);

        ExpandableNotificationRow firstChild = mock(ExpandableNotificationRow.class);
        ExpandableNotificationRow lastChild = mock(ExpandableNotificationRow.class);
        when(section.getFirstVisibleChild()).thenReturn(firstChild);
        when(section.getLastVisibleChild()).thenReturn(lastChild);

        when(section.isEmpty()).thenReturn(false);
        when(section.isNotEmpty()).thenReturn(true);

        when(firstChild.getTranslationY()).thenReturn(top);
        when(firstChild.getClipTopAmount()).thenReturn(clipTop);
        float lastChildHeight = 250f;
        when(lastChild.getTranslationY()).thenReturn(bottom - lastChildHeight);
        when(lastChild.getActualHeight()).thenReturn((int) lastChildHeight);
        when(lastChild.getClipBottomAmount()).thenReturn(clipBottom);

        when(mNotificationSectionsManager.getSection(anyInt())).thenReturn(section);
        mStackScroller.mOverlaySection = section;
        mStackScrollerInternal.mOverlaySection = section;
    }

    private SectionOverlay setupSectionOverlayMock() {
        SectionOverlay sectionOverlay = mock(SectionOverlay.class);
        Drawable mockDrawable = mock(Drawable.class);
        when(sectionOverlay.getDrawable()).thenReturn(mockDrawable);

        final AtomicBoolean showing = new AtomicBoolean(false);
        when(sectionOverlay.isShowing()).thenAnswer(inv -> showing.get());
        doAnswer(
                        inv -> {
                            showing.set(true);
                            return null;
                        })
                .when(sectionOverlay)
                .show(anyBoolean());
        doAnswer(
                        inv -> {
                            showing.set(false);
                            return null;
                        })
                .when(sectionOverlay)
                .hide(anyBoolean());

        when(mNotificationSectionsManager.getSectionOverlay()).thenReturn(sectionOverlay);
        mStackScroller.mSectionOverlay = sectionOverlay;
        mStackScrollerInternal.mSectionOverlay = sectionOverlay;
        return sectionOverlay;
    }

    @Test
    @EnableSceneContainer
    public void setPlaceholderAlpha_updatesAlphaAndRequestsChildrenUpdate() {
        // Assert initial state
        mAmbientState.setPlaceholderAlpha(1f);
        clearInvocations(mStackScroller);

        // When setting to a different alpha
        mStackScroller.setPlaceholderAlpha(0.5f);

        // Then
        assertThat(mAmbientState.getPlaceholderAlpha()).isEqualTo(0.5f);
        verify(mStackScroller).requestChildrenUpdate();
    }

    @Test
    @EnableSceneContainer
    public void setPlaceholderAlpha_sameAlpha_doesNotRequestChildrenUpdate() {
        // Given existing alpha
        mAmbientState.setPlaceholderAlpha(0.5f);
        clearInvocations(mStackScroller);

        // When setting to the same alpha again
        mStackScroller.setPlaceholderAlpha(0.5f);

        // Then no layout update requested
        verify(mStackScroller, never()).requestChildrenUpdate();
    }

    @Test
    public void setDozing_AmbientStateUpdated() {
        mAmbientState.setDozing(false);
        clearInvocations(mStackScroller);

        mStackScroller.setDozing(true);

        verify(mAmbientState).setDozing(true);
        // TODO: add logic for rows sozing state check.
    }
}
