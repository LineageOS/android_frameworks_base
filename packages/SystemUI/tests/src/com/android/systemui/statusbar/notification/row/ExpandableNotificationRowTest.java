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

package com.android.systemui.statusbar.notification.row;

import static android.app.Flags.FLAG_ENABLE_ANIMATED_NOTIFICATION_UI;
import static android.app.Flags.FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI;
import static android.app.Notification.FLAG_FSI_REQUESTED_BUT_DENIED;
import static android.app.NotificationChannel.NEWS_ID;

import static com.android.systemui.Flags.FLAG_DEFAULT_HUN_EXPANSION;
import static com.android.systemui.Flags.FLAG_HEADS_UP_NOTIFICATION_ACCESSIBILITY_HIDE;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.content.Context;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.testing.TestableLooper;
import android.testing.TestableLooper.RunWithLooper;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.R;
import com.android.internal.widget.CachingIconView;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.SysuiTestableContext;
import com.android.systemui.flags.EnableSceneContainer;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus;
import com.android.systemui.plugins.statusbar.NotificationMenuRowPlugin;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.statusbar.SysuiStatusBarStateController;
import com.android.systemui.statusbar.notification.AboveShelfChangedListener;
import com.android.systemui.statusbar.notification.LaunchAnimationParameters;
import com.android.systemui.statusbar.notification.SourceType;
import com.android.systemui.statusbar.notification.collection.BundleSpec;
import com.android.systemui.statusbar.notification.collection.EntryAdapter;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.icon.IconPack;
import com.android.systemui.statusbar.notification.row.ExpandableView.ClipSide;
import com.android.systemui.statusbar.notification.row.ExpandableView.OnHeightChangedListener;
import com.android.systemui.statusbar.notification.row.wrapper.NotificationViewWrapper;
import com.android.systemui.statusbar.notification.stack.NotificationChildrenContainer;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.util.OverrideAnimationScaleRule;
import com.android.systemui.util.animation.data.repository.FakeAnimationStatusRepository;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

@SmallTest
@RunWith(AndroidJUnit4.class)
@RunWithLooper
public class ExpandableNotificationRowTest extends SysuiTestCase {

    private KosmosJavaAdapter mKosmos;
    @Rule public MockitoRule mockito = MockitoJUnit.rule();
    @Rule
    public OverrideAnimationScaleRule overrideAnimationScaleRule =
            new OverrideAnimationScaleRule(0f);

    private FakeAnimatedNotificationBackground mAnimatedNotificationBackground;
    private AnimatedNotificationBackgroundProvider mAnimatedNotificationBackgroundProvider =
            new AnimatedNotificationBackgroundProvider() {
                @Override
                public AnimatedNotificationBackground get(Context context) {
                    return mAnimatedNotificationBackground;
                }
            };

    @Before
    public void setUp() throws Exception {
        allowTestableLooperAsMainThread();
        mAnimatedNotificationBackground =
                new FakeAnimatedNotificationBackground(
                        mContext, mock(AnimatedNotificationBackground.class));

        mKosmos = new KosmosJavaAdapter(this);
        mKosmos.getGroupExpansionManager()
                .registerGroupExpansionChangeListener(
                        (changedRow, expanded) -> {
                            if (changedRow.isGroupRoot()) {
                                changedRow.setChildrenExpanded(expanded);
                            }
                        });
    }

    @Test
    @EnableSceneContainer
    public void canShowHeadsUp_onKeyguard_isHeadsUpState_returnsTrue() {
        ExpandableNotificationRow row = mKosmos.createRow();
        StatusBarStateController statusBarStateController = mKosmos.getStatusBarStateController();
        KeyguardBypassController bypassController = mKosmos.getKeyguardBypassController();

        // GIVEN: Keyguard is showing, dozing is false (waking up), bypass is false
        row.setOnKeyguard(true);
        when(statusBarStateController.isDozing()).thenReturn(false);
        when(bypassController.getBypassEnabled()).thenReturn(false);

        // GIVEN: We are trying to save space
        row.setSaveSpaceOnLockscreen(true);

        // GIVEN: the row is heads up
        row.setHeadsUp(true);

        // WHEN
        boolean canShow = row.canShowHeadsUp();

        // THEN: show HUN layout instead of collapsed layout
        assertTrue(canShow);
    }

    @Test
    public void testCanShowHeadsUp_notOnKeyguard_true() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        row.setOnKeyguard(false);

        assertTrue(row.canShowHeadsUp());
    }

    @Test
    public void testCanShowHeadsUp_dozing_true() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        mKosmos.getStatusBarStateController().setIsDozing(true);

        assertTrue(row.canShowHeadsUp());
    }

    @Test
    public void testCanShowHeadsUp_bypassEnabled_true() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        KeyguardBypassController keyguardBypassControllerMock =
                mKosmos.getKeyguardBypassController();
        when(keyguardBypassControllerMock.getBypassEnabled()).thenReturn(true);

        assertTrue(row.canShowHeadsUp());
    }

    @Test
    public void testCanShowHeadsUp_stickyAndNotDemoted_true() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow(
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(R.drawable.ic_menu_archive)
                        .setFlag(FLAG_FSI_REQUESTED_BUT_DENIED, true)
                        .build());

        assertTrue(row.canShowHeadsUp());
    }

    @Test
    public void testCanShowHeadsUp_false() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        row.setOnKeyguard(true);

        StatusBarStateController statusBarStateControllerMock =
                mKosmos.getStatusBarStateController();
        when(statusBarStateControllerMock.isDozing()).thenReturn(false);

        KeyguardBypassController keyguardBypassControllerMock =
                mKosmos.getKeyguardBypassController();
        when(keyguardBypassControllerMock.getBypassEnabled()).thenReturn(false);

        assertFalse(row.canShowHeadsUp());
    }

    @Test
    public void setSensitive_doesNothingIfCalledAgain() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        measureAndLayout(row);

        // GIVEN a mocked public layout
        NotificationContentView mockPublicLayout = mock(NotificationContentView.class);
        row.setPublicLayout(mockPublicLayout);

        // GIVEN a sensitive notification row that's currently redacted
        row.setHideSensitiveForIntrinsicHeight(true);
        row.setSensitive(true, true);
        assertThat(row.getShowingLayout()).isSameInstanceAs(row.getPublicLayout());
        verify(mockPublicLayout).requestSelectLayout(eq(true));
        clearInvocations(mockPublicLayout);

        // WHEN the row is set to the same sensitive settings
        row.setSensitive(true, true);

        // VERIFY that the layout is not updated again
        assertThat(row.getShowingLayout()).isSameInstanceAs(row.getPublicLayout());
        verify(mockPublicLayout, never()).requestSelectLayout(anyBoolean());
    }

    @Test
    public void testSetSensitiveOnNotifRowUpdatesLayout() throws Exception {
        // GIVEN a sensitive notification row that's currently redacted
        ExpandableNotificationRow row = mKosmos.createRow();
        measureAndLayout(row);
        row.setHideSensitiveForIntrinsicHeight(true);
        row.setSensitive(true, true);
        assertThat(row.getShowingLayout()).isSameInstanceAs(row.getPublicLayout());

        // GIVEN a mocked private layout
        NotificationContentView mockPrivateLayout = mock(NotificationContentView.class);
        row.setPrivateLayout(mockPrivateLayout);

        // WHEN the row is set to no longer be sensitive
        row.setSensitive(false, true);

        // VERIFY that the layout is updated
        assertThat(row.getShowingLayout()).isSameInstanceAs(row.getPrivateLayout());
        verify(mockPrivateLayout).requestSelectLayout(eq(true));
    }

    @Test
    public void testSetSensitiveOnGroupRowNotifiesOfHeightChange() throws Exception {
        // GIVEN a sensitive group row that's currently redacted
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        measureAndLayout(group);
        group.setHideSensitiveForIntrinsicHeight(true);
        group.setSensitive(true, true);
        assertThat(group.getShowingLayout()).isSameInstanceAs(group.getPublicLayout());
        assertThat(group.getIntrinsicHeight()).isGreaterThan(0);

        // GIVEN that the row has a height change listener
        OnHeightChangedListener listener = mock(OnHeightChangedListener.class);
        group.setOnHeightChangedListener(listener);

        // WHEN the row is set to no longer be sensitive
        group.setSensitive(false, true);

        // VERIFY that the height change listener is invoked
        assertThat(group.getShowingLayout()).isSameInstanceAs(group.getPrivateLayout());
        assertThat(group.getIntrinsicHeight()).isGreaterThan(0);
        verify(listener).onHeightChanged(eq(group), eq(true), anyString());
    }

    @Test
    public void testGroupWithinGroupIntrinsicHeightCalculationWhenGroupExpanded() throws Exception {
        // GIVEN a group within a group
        final ExpandableNotificationRow bundle = mKosmos.createRowBundle(
                BundleSpec.Companion.getNEWS());

        ExpandableNotificationRow group = mKosmos.createRowGroup(
                new NotificationChannel(NEWS_ID, "News", 2));
        bundle.addChildNotification(group, 0);

        OnClickListener l = mock(OnClickListener.class);
        group.setOnClickListener(l);

        // WHEN group is expanded
        group.expandNotification();
        mKosmos.getGroupExpansionManager().setGroupExpanded(group.getEntryAdapter(), true);

        // THEN group is expanded and has correct intrinsic height
        assertThat(group.isGroupExpanded()).isEqualTo(true);
        assertThat(group.getIntrinsicHeight())
                .isEqualTo(group.getChildrenContainer().getIntrinsicHeight());
    }

    @Test
    public void testGroupWithinGroupIntrinsicHeightCalculationWhenGroupCollapsed() {
        // GIVEN a group within a group
        final ExpandableNotificationRow bundle = mKosmos.createRowBundle(
                BundleSpec.Companion.getNEWS());

        ExpandableNotificationRow group = mKosmos.createRowGroup(
                new NotificationChannel(NEWS_ID, "News", 2));
        bundle.addChildNotification(group, 0);

        OnClickListener l = mock(OnClickListener.class);
        group.setOnClickListener(l);

        // WHEN group is collapsed
        group.expandNotification();
        mKosmos.getGroupExpansionManager().setGroupExpanded(group.getEntryAdapter(), false);

        // THEN group is collapsed and has correct intrinsic height
        assertThat(group.isGroupExpanded()).isEqualTo(false);
        assertThat(group.getIntrinsicHeight())
                .isEqualTo(group.getChildrenContainer().getIntrinsicHeight());
    }

    @Test
    public void testGroupsInsideBundles_clickableWhenExpanded() throws Exception {
        // GIVEN a group within a group
        final ExpandableNotificationRow bundle = mKosmos.createRowBundle(
                BundleSpec.Companion.getNEWS());

        ExpandableNotificationRow group = mKosmos.createRowGroup(
                new NotificationChannel(NEWS_ID, "News", 2));
        bundle.addChildNotification(group, 0);

        OnClickListener l = mock(OnClickListener.class);
        group.setOnClickListener(l);

        bundle.expandNotification();
        mKosmos.getGroupExpansionManager().setGroupExpanded(bundle.getEntryAdapter(), true);
        // Check that the group summary is clickable before it is expanded
        assertThat(group.isGroupExpanded()).isEqualTo(false);
        assertThat(group.isClickable()).isTrue();
        assertThat(group.isBundledSummaryClickable()).isTrue();
        assertThat(group.isSummaryWithChildren()).isTrue();
        assertThat(group.getChildNotificationAt(0).isClickable()).isFalse();

        // Check that the touch events are handled
        MotionEvent touchDown = MotionEvent.obtain(
                /* downTime= */ 1234,
                /* eventTime= */ 1234,
                MotionEvent.ACTION_DOWN,
                101,
                201,
                0);
        assertThat(group.onTouchEvent(touchDown)).isTrue();
        MotionEvent touchUp = MotionEvent.obtain(
                /* downTime= */ 1235,
                /* eventTime= */ 1235,
                MotionEvent.ACTION_UP,
                101,
                201,
                0);
        assertThat(group.onTouchEvent(touchUp)).isTrue();

        // WHEN group is expanded
        group.expandNotification();
        mKosmos.getGroupExpansionManager().setGroupExpanded(group.getEntryAdapter(), true);

        // THEN group is expanded and is not clickable
        assertThat(group.isGroupExpanded()).isEqualTo(true);
        assertThat(group.isBundledSummaryClickable()).isFalse();
    }

    @Test
    public void testSetSensitiveOnPublicRowDoesNotNotifyOfHeightChange() throws Exception {
        // create a notification row whose public version is identical
        Notification publicNotif = new Notification();
        publicNotif.setSmallIcon(Icon.createWithResource(mContext, R.drawable.ic_menu_archive));
        publicNotif.publicVersion = new Notification();
        publicNotif.publicVersion.setSmallIcon(
                Icon.createWithResource(mContext, R.drawable.ic_menu_archive));
        ExpandableNotificationRow publicRow = mKosmos.createRow(publicNotif);

        // GIVEN a sensitive public row that's currently redacted
        measureAndLayout(publicRow);
        publicRow.setHideSensitiveForIntrinsicHeight(true);
        publicRow.setSensitive(true, true);
        assertThat(publicRow.getShowingLayout()).isSameInstanceAs(publicRow.getPublicLayout());
        assertThat(publicRow.getIntrinsicHeight()).isGreaterThan(0);

        // GIVEN that the row has a height change listener
        OnHeightChangedListener listener = mock(OnHeightChangedListener.class);
        publicRow.setOnHeightChangedListener(listener);

        // WHEN the row is set to no longer be sensitive
        publicRow.setSensitive(false, true);

        // VERIFY that the height change listener is not invoked, because the height didn't change
        assertThat(publicRow.getShowingLayout()).isSameInstanceAs(publicRow.getPrivateLayout());
        assertThat(publicRow.getIntrinsicHeight()).isGreaterThan(0);
        assertThat(publicRow.getPrivateLayout().getMinHeight())
                .isEqualTo(publicRow.getPublicLayout().getMinHeight());
        verify(listener, never()).onHeightChanged(eq(publicRow), anyBoolean(), anyString());
    }

    private void measureAndLayout(ExpandableNotificationRow row) {
        DisplayMetrics dm = new DisplayMetrics();
        getContext().getDisplay().getRealMetrics(dm);
        int width = (int) Math.ceil(400f * dm.density);
        int height = (int) Math.ceil(600f * dm.density);

        row.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.UNSPECIFIED)
        );
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
    }

    @Test
    public void testGroupSummaryNotShowingIconWhenPublic() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        group.setSensitive(true, true);
        group.setHideSensitiveForIntrinsicHeight(true);
        assertTrue(group.isSummaryWithChildren());
        assertFalse(group.isShowingIcon());
    }

    @Test
    public void testNotificationHeaderVisibleWhenAnimating() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        group.setSensitive(true, true);
        group.setHideSensitive(true, false, 0, 0);
        group.setHideSensitive(false, true, 0, 0);
        assertEquals(View.VISIBLE, group.getChildrenContainer().getVisibleWrapper()
                .getNotificationHeader().getVisibility());
    }

    @Test
    public void testUserSwipingResetEvenWhenNoChildren() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        group.setUserSwipingToExpandRow(true);
        group.setUserSwipingToExpandRow(false);
        assertFalse("The childrencontainer should not be userlocked but is, the state "
                + "seems out of sync.", group.getChildrenContainer().isUserSwipingToExpandRow());
    }

    @Test
    public void setHideSensitive_shouldNotDisturbAnimation() throws Exception {
        //Given: A row that is during alpha animation
        ExpandableNotificationRow row = mKosmos.createRow();

        assertEquals(row.getPrivateLayout(), row.getContentView());
        row.setContentAlpha(0.5f);

        //When: Set its hideSensitive without changing the content view to show
        row.setHideSensitive(
                /* hideSensitive= */ false,
                /* animated= */ false,
                /* delay=  */ 0L,
                /* duration=  */ 0L
        );
        assertEquals(row.getPrivateLayout(), row.getContentView());

        //Then: The alpha value should not be reset
        assertEquals(0.5f, row.getPrivateLayout().getAlpha(), 0);
    }

    @Test
    public void setHideSensitive_changeContent_shouldResetAlpha() throws Exception {

        // Given: A sensitive row that has public version but is not hiding sensitive,
        // and is during an animation that sets its alpha value to be 0.5f
        Notification publicNotif = new Notification();
        publicNotif.setSmallIcon(Icon.createWithResource(mContext, R.drawable.ic_menu_archive));
        publicNotif.publicVersion = new Notification();
        publicNotif.publicVersion.setSmallIcon(
                Icon.createWithResource(mContext, R.drawable.ic_menu_archive));
        ExpandableNotificationRow row = mKosmos.createRow(publicNotif);
        row.setSensitive(true, false);
        row.setContentAlpha(0.5f);

        assertEquals(0.5f, row.getPrivateLayout().getAlpha(), 0);
        assertEquals(View.VISIBLE, row.getPrivateLayout().getVisibility());

        // When: Change its hideSensitive and changes the content view to show the public version
        row.setHideSensitive(
                /* hideSensitive= */ true,
                /* animated= */ false,
                /* delay=  */ 0L,
                /* duration=  */ 0L
        );

        // Then: The alpha value of private layout should be reset to 1, private layout be
        // INVISIBLE;
        // The alpha value of public layout should be reset to 1 to avoid remaining transparent,
        // public layout should be VISIBLE
        assertEquals(View.INVISIBLE, row.getPrivateLayout().getVisibility());
        assertEquals(1f, row.getPrivateLayout().getAlpha(), 0);
        assertEquals(View.VISIBLE, row.getPublicLayout().getVisibility());
        assertEquals(1f, row.getPublicLayout().getAlpha(), 0);
    }

    @Test
    public void testReinflatedOnDensityChange() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        NotificationChildrenContainer mockContainer = mock(NotificationChildrenContainer.class);
        row.setChildrenContainer(mockContainer);

        row.onDensityOrFontScaleChanged();

        verify(mockContainer).reInflateViews();
    }

    @Test
    public void testIconColorShouldBeUpdatedWhenSensitive() throws Exception {
        ExpandableNotificationRow row = spy(mKosmos.createRow());
        row.setSensitive(true, true);
        row.setHideSensitive(true, false, 0, 0);
        verify(row).updateShelfIconColor();
    }

    @Test
    public void testAboveShelfChangedListenerCalled() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        AboveShelfChangedListener listener = mock(AboveShelfChangedListener.class);
        row.setAboveShelfChangedListener(listener);
        row.setHeadsUp(true);
        verify(listener).onAboveShelfStateChanged(true);
    }

    @Test
    public void testAboveShelfChangedListenerCalledPinned() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        AboveShelfChangedListener listener = mock(AboveShelfChangedListener.class);
        row.setAboveShelfChangedListener(listener);
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);
        verify(listener).onAboveShelfStateChanged(true);
    }

    @Test
    public void testAboveShelfChangedListenerCalledHeadsUpAnimatingAway() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        AboveShelfChangedListener listener = mock(AboveShelfChangedListener.class);
        row.setAboveShelfChangedListener(listener);
        row.setHeadsUpAnimatingAway(true);
        verify(listener).onAboveShelfStateChanged(true);
    }
    @Test
    public void testAboveShelfChangedListenerCalledWhenGoingBelow() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        AboveShelfChangedListener listener = mock(AboveShelfChangedListener.class);
        row.setAboveShelfChangedListener(listener);
        Mockito.reset(listener);
        row.setHeadsUp(true);
        row.setAboveShelf(false);
        verify(listener).onAboveShelfStateChanged(false);
    }

    @Test
    public void testClickSound() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        assertTrue("Should play sounds by default.", group.isSoundEffectsEnabled());
        SysuiStatusBarStateController sbsc = mKosmos.getStatusBarStateController();
        sbsc.setIsDozing(true);
        group.setSecureStateProvider(()-> false);
        assertFalse("Shouldn't play sounds when dark and trusted.",
                group.isSoundEffectsEnabled());
        group.setSecureStateProvider(()-> true);
        assertTrue("Should always play sounds when not trusted.",
                group.isSoundEffectsEnabled());
    }

    @Test
    public void testDoLongClickCallback_invokesLongPressListener() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        ExpandableNotificationRow.LongPressListener listener =
                mock(ExpandableNotificationRow.LongPressListener.class);
        row.setLongPressListener(listener);

        row.doLongClickCallback(10, 20);

        verify(listener, times(1)).onLongPress(eq(row), eq(10), eq(20),
                any());
    }

    @Test
    public void testSetDismissed_longPressListenerRemoved() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        ExpandableNotificationRow.LongPressListener listener =
                mock(ExpandableNotificationRow.LongPressListener.class);
        group.setLongPressListener(listener);
        group.doLongClickCallback(0, 0);
        verify(listener, times(1)).onLongPress(eq(group), eq(0), eq(0),
                any(NotificationMenuRowPlugin.MenuItem.class));
        reset(listener);

        group.dismiss(true);
        group.doLongClickCallback(0, 0);
        verify(listener, times(0)).onLongPress(eq(group), eq(0), eq(0),
                any(NotificationMenuRowPlugin.MenuItem.class));
    }

    @Test
    public void testHeadsUpAnimatingAwayListener() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        Consumer<Boolean> headsUpListener = mock(Consumer.class);
        AboveShelfChangedListener aboveShelfChangedListener = mock(AboveShelfChangedListener.class);
        group.setHeadsUpAnimatingAwayListener(headsUpListener);
        group.setAboveShelfChangedListener(aboveShelfChangedListener);

        group.setHeadsUpAnimatingAway(true);
        verify(headsUpListener).accept(true);
        verify(aboveShelfChangedListener).onAboveShelfStateChanged(true);

        group.setHeadsUpAnimatingAway(false);
        verify(headsUpListener).accept(false);
        verify(aboveShelfChangedListener).onAboveShelfStateChanged(false);
    }

    @Test
    public void testIconScrollXAfterTranslationAndReset() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        group.setDismissUsingRowTranslationX(false, false);
        group.setTranslation(50);
        IconPack icons = group.getEntryAdapter().getIcons();

        assertEquals(50, -icons.getShelfIcon().getScrollX());

        group.resetTranslation();
        assertEquals(0, icons.getShelfIcon().getScrollX());
    }

    @Test
    public void testIsExpanded_userExpanded() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();

        group.setExpandable(true);
        Assert.assertFalse(group.isExpanded());
        group.setUserExpanded(true);
        Assert.assertTrue(group.isExpanded());
    }

    @Test
    public void testCanDismiss() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        when(mKosmos.getMockNotificationDismissibilityProvider().isDismissable(
                row.getKey()))
                .thenReturn(true);
        row.performDismiss(false);
        TestableLooper.get(this).processAllMessages();
        verify(mKosmos.getMockNotifCollection())
                .registerFutureDismissal(any(NotificationEntry.class), anyInt(), any());
    }

    @Test
    public void testCannotDismiss() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();
        when(mKosmos.getMockNotificationDismissibilityProvider().isDismissable(
                row.getKey()))
                .thenReturn(false);
        row.performDismiss(false);
        TestableLooper.get(this).processAllMessages();
        verify(mKosmos.getMockNotifCollection(), never())
                .registerFutureDismissal(any(NotificationEntry.class), anyInt(), any());
    }

    @Test
    public void testAddChildNotification() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        ExpandableNotificationRow child = mKosmos.createRow();

        group.addChildNotification(child, 0);

        Assert.assertEquals(child, group.getChildNotificationAt(0));
        Assert.assertEquals(group, child.getNotificationParent());
        Assert.assertTrue(child.isChildInGroup());
    }

    @Test
    public void testAddChildNotification_childSkipped() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRow(
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(R.drawable.ic_menu)
                        .setGroupSummary(true)
                        .setGroup("group")
                        .build());
        ExpandableNotificationRow child = mKosmos.createRow();
        child.setKeepInParentForDismissAnimation(true);

        group.addChildNotification(child);

        Assert.assertTrue(group.getAttachedChildren().isEmpty());
        Assert.assertNotEquals(group, child.getNotificationParent());
        verify(mKosmos.getExpandableNotificationRowLogger()).logSkipAttachingKeepInParentChild(
                /*child=*/ child.getLoggingKey(),
                /*newParent=*/ group.getLoggingKey()
        );
    }

    @Test
    public void testRemoveChildNotification() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        ExpandableNotificationRow child = group.getAttachedChildren().get(0);
        child.setKeepInParentForDismissAnimation(true);

        group.removeChildNotification(child);

        Assert.assertNull(child.getParent());
        Assert.assertNull(child.getNotificationParent());
        Assert.assertFalse(child.keepInParentForDismissAnimation());
    }

    @Test
    public void testRemoveChildrenWithKeepInParent_removesChildWithKeepInParent() throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        ExpandableNotificationRow child = group.getAttachedChildren().get(0);
        child.setKeepInParentForDismissAnimation(true);

        group.removeChildrenWithKeepInParent();

        Assert.assertNull(child.getParent());
        Assert.assertNull(child.getNotificationParent());
        Assert.assertFalse(child.keepInParentForDismissAnimation());
        verify(mKosmos.getExpandableNotificationRowLogger()).logKeepInParentChildDetached(
                /*child=*/ child.getLoggingKey(),
                /*oldParent=*/ group.getLoggingKey()
        );
    }

    @Test
    public void testRemoveChildrenWithKeepInParent_skipsChildrenWithoutKeepInParent()
            throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        ExpandableNotificationRow child = group.getAttachedChildren().get(0);

        group.removeChildrenWithKeepInParent();

        Assert.assertEquals(group, child.getNotificationParent());
        Assert.assertFalse(child.keepInParentForDismissAnimation());
        verify(mKosmos.getExpandableNotificationRowLogger(), never()).logKeepInParentChildDetached(
                /*child=*/ any(),
                /*oldParent=*/ any()
        );
    }

    @Test
    public void applyRoundnessAndInvalidate_should_be_immediately_applied_on_childrenContainer()
            throws Exception {
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        Assert.assertEquals(0f, group.getBottomRoundness(), 0.001f);
        Assert.assertEquals(0f, group.getChildrenContainer().getBottomRoundness(), 0.001f);

        group.requestBottomRoundness(1f, SourceType.from(""), false);

        Assert.assertEquals(1f, group.getBottomRoundness(), 0.001f);
        Assert.assertEquals(1f, group.getChildrenContainer().getBottomRoundness(), 0.001f);
    }

    @Test
    public void testSetContentAnimationRunning_Run() throws Exception {
        // Create views for the notification row.
        ExpandableNotificationRow row = mKosmos.createRow();
        NotificationContentView publicLayout = mock(NotificationContentView.class);
        row.setPublicLayout(publicLayout);
        NotificationContentView privateLayout = mock(NotificationContentView.class);
        row.setPrivateLayout(privateLayout);

        row.setAnimationRunning(true);
        verify(publicLayout, times(1)).setContentAnimationRunning(true);
        verify(privateLayout, times(1)).setContentAnimationRunning(true);
    }

    @Test
    public void testSetContentAnimationRunning_Stop() throws Exception {
        // Create views for the notification row.
        ExpandableNotificationRow row = mKosmos.createRow();
        NotificationContentView publicLayout = mock(NotificationContentView.class);
        row.setPublicLayout(publicLayout);
        NotificationContentView privateLayout = mock(NotificationContentView.class);
        row.setPrivateLayout(privateLayout);

        row.setAnimationRunning(false);
        verify(publicLayout, times(1)).setContentAnimationRunning(false);
        verify(privateLayout, times(1)).setContentAnimationRunning(false);
    }

    @Test
    public void testSetContentAnimationRunningInGroupChild_Run() throws Exception {
        // Creates parent views on groupRow.
        ExpandableNotificationRow groupRow = mKosmos.createRowGroup();
        NotificationContentView publicParentLayout = mock(NotificationContentView.class);
        groupRow.setPublicLayout(publicParentLayout);
        NotificationContentView privateParentLayout = mock(NotificationContentView.class);
        groupRow.setPrivateLayout(privateParentLayout);

        // Create child views on row.
        ExpandableNotificationRow row = mKosmos.createRow();
        NotificationContentView publicChildLayout = mock(NotificationContentView.class);
        row.setPublicLayout(publicChildLayout);
        NotificationContentView privateChildLayout = mock(NotificationContentView.class);
        row.setPrivateLayout(privateChildLayout);
        setMockChildrenContainer(groupRow, row);

        groupRow.setAnimationRunning(true);
        verify(publicParentLayout, times(1)).setContentAnimationRunning(true);
        verify(privateParentLayout, times(1)).setContentAnimationRunning(true);
        // The child layouts should be started too.
        verify(publicChildLayout, times(1)).setContentAnimationRunning(true);
        verify(privateChildLayout, times(1)).setContentAnimationRunning(true);
    }


    @Test
    public void testSetIconAnimationRunningGroup_Run() throws Exception {
        // Create views for a group row.
        ExpandableNotificationRow group = mKosmos.createRowGroup();
        ExpandableNotificationRow child = mKosmos.createRow();
        NotificationContentView publicParentLayout = mock(NotificationContentView.class);
        group.setPublicLayout(publicParentLayout);
        NotificationContentView privateParentLayout = mock(NotificationContentView.class);
        group.setPrivateLayout(privateParentLayout);
        group.expandNotification();

        // Add the child to the group.
        NotificationContentView publicChildLayout = mock(NotificationContentView.class);
        child.setPublicLayout(publicChildLayout);
        NotificationContentView privateChildLayout = mock(NotificationContentView.class);
        child.setPrivateLayout(privateChildLayout);

        NotificationChildrenContainer mockContainer =
                setMockChildrenContainer(group, child);

        // Mock the children view wrappers, and give them each an icon.
        NotificationViewWrapper mockViewWrapper = mock(NotificationViewWrapper.class);
        when(mockContainer.getNotificationViewWrapper()).thenReturn(mockViewWrapper);
        CachingIconView mockIcon = mock(CachingIconView.class);
        when(mockViewWrapper.getIcon()).thenReturn(mockIcon);

        NotificationViewWrapper mockLowPriorityViewWrapper = mock(NotificationViewWrapper.class);
        when(mockContainer.getMinimizedGroupHeaderWrapper()).thenReturn(mockLowPriorityViewWrapper);
        CachingIconView mockLowPriorityIcon = mock(CachingIconView.class);
        when(mockLowPriorityViewWrapper.getIcon()).thenReturn(mockLowPriorityIcon);

        // Give the icon image views drawables, so we can make sure they animate.
        // We use both AnimationDrawables and AnimatedVectorDrawables to ensure both work.
        AnimationDrawable drawable = mock(AnimationDrawable.class);
        AnimatedVectorDrawable vectorDrawable = mock(AnimatedVectorDrawable.class);
        setDrawableIconsInImageView(mockIcon, drawable, vectorDrawable);

        AnimationDrawable lowPriDrawable = mock(AnimationDrawable.class);
        AnimatedVectorDrawable lowPriVectorDrawable = mock(AnimatedVectorDrawable.class);
        setDrawableIconsInImageView(mockLowPriorityIcon, lowPriDrawable, lowPriVectorDrawable);

        group.setAnimationRunning(true);
        verify(drawable, times(1)).start();
        verify(vectorDrawable, times(1)).start();
        verify(lowPriDrawable, times(1)).start();
        verify(lowPriVectorDrawable, times(1)).start();
    }

    @Test
    public void isExpanded_hideSensitive_sensitiveNotExpanded()
            throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setUserExpanded(true);
        row.setOnKeyguard(false);
        row.setSensitive(/* sensitive= */true, /* hideSensitive= */false);
        row.setHideSensitiveForIntrinsicHeight(/* hideSensitive= */true);

        // THEN
        assertThat(row.isExpanded()).isFalse();
    }

    @Test
    public void isExpanded_hideSensitive_nonSensitiveExpanded()
            throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setUserExpanded(true);
        row.setOnKeyguard(false);
        row.setSensitive(/* sensitive= */true, /* hideSensitive= */false);
        row.setHideSensitiveForIntrinsicHeight(/* hideSensitive= */false);

        // THEN
        assertThat(row.isExpanded()).isTrue();
    }

    @Test
    public void isExpanded_onKeyguard_allowOnKeyguardExpanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(true);
        row.setUserExpanded(true);

        // THEN
        assertThat(row.isExpanded(/*allowOnKeyguard =*/ true)).isTrue();
    }
    @Test
    public void isExpanded_onKeyguard_notAllowOnKeyguardNotExpanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(true);
        row.setUserExpanded(true);

        // THEN
        assertThat(row.isExpanded(/*allowOnKeyguard =*/ false)).isFalse();
    }

    @Test
    public void isExpanded_systemExpanded_expanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(false);
        row.setSystemExpanded(true);

        // THEN
        assertThat(row.isExpanded()).isTrue();
    }

    @Test
    public void isExpanded_systemChildExpanded_expanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(false);
        row.setSystemChildExpanded(true);

        // THEN
        assertThat(row.isExpanded()).isTrue();
    }

    @Test
    public void isExpanded_userExpanded_expanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(false);
        row.setSystemExpanded(true);
        row.setUserExpanded(true);

        // THEN
        assertThat(row.isExpanded()).isTrue();
    }

    @Test
    public void isExpanded_userExpandedFalse_notExpanded() throws Exception {
        // GIVEN
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setOnKeyguard(false);
        row.setSystemExpanded(true);
        row.setUserExpanded(false);

        // THEN
        assertThat(row.isExpanded()).isFalse();
    }

    @Test
    public void onDisappearAnimationFinished_shouldSetFalse_headsUpAnimatingAway()
            throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();

        // Initial state: suppose heads up animation in progress
        row.setHeadsUpAnimatingAway(true);
        assertThat(row.isHeadsUpAnimatingAway()).isTrue();

        // on disappear animation ends
        row.onAppearAnimationFinished(/* wasAppearing = */ false, /* cancelled = */ false);
        assertThat(row.isHeadsUpAnimatingAway()).isFalse();
    }

    @Test
    public void onAppearAnimationFinished_wasAppearing_shouldResetValues() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.onAppearAnimationStarted(true /* isAppear */, ClipSide.BOTTOM);

        row.setContentAlpha(0.3f);
        row.getShowingLayout().setScaleX(0.4f);
        row.getShowingLayout().setScaleY(0.5f);

        // on appear animation ends
        row.onAppearAnimationFinished(/* wasAppearing= */ true, /* cancelled= */ false);
        TestableLooper.get(this).processAllMessages();

        // Verify values are reset.
        assertThat(row.getShowingLayout().getAlpha()).isEqualTo(1f);
        assertThat(row.getShowingLayout().getScaleX()).isEqualTo(1f);
        assertThat(row.getShowingLayout().getScaleY()).isEqualTo(1f);
    }

    @Test
    public void onHUNAppear_cancelAppearDrawing_shouldResetAnimationState() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.performAddAnimation(/* delay */ 0, /* duration */ 1000, /* isHeadsUpAppear */ true);

        waitForIdleSync();
        assertThat(row.isDrawingAppearAnimation()).isTrue();

        row.cancelAppearDrawing();

        waitForIdleSync();
        assertThat(row.isDrawingAppearAnimation()).isFalse();
    }

    @Test
    public void onHUNDisappear_cancelAppearDrawing_shouldResetAnimationState() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.performAddAnimation(/* delay */ 0, /* duration */ 1000, /* isHeadsUpAppear */ false);

        waitForIdleSync();
        assertThat(row.isDrawingAppearAnimation()).isTrue();

        row.cancelAppearDrawing();

        waitForIdleSync();
        assertThat(row.isDrawingAppearAnimation()).isFalse();
    }

    @Test
    public void imageResolver_sameNotificationUser_usesContext() throws Exception {
        ExpandableNotificationRow row = mKosmos.createRow();

        assertThat(row.getImageResolver().getContext()).isSameInstanceAs(mContext);
    }

    @Test
    public void imageResolver_differentNotificationUser_createsUserContext() throws Exception {
        UserHandle user = new UserHandle(33);
        Context userContext = new SysuiTestableContext(mContext);
        mContext.prepareCreateContextAsUser(user, userContext);

        NotificationEntry entry = mKosmos.buildNotificationEntry(builder -> {
            builder.setUser(user);
            builder.setUid(user.getUid(1234));
            return builder.done();
        });
        ExpandableNotificationRow row = mKosmos.createRow(entry);

        assertThat(row.getImageResolver().getContext().getUser()).isEqualTo(userContext.getUser());
    }

    @Test
    public void mustStayOnScreen_false() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();
        assertThat(row.mustStayOnScreen()).isFalse();
    }

    @Test
    public void mustStayOnScreen_isHeadsUp_markedAsSeen() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();
        // When the row is a HUN
        row.setHeadsUp(true);
        //Then it must stay on screen
        assertThat(row.mustStayOnScreen()).isTrue();
        // And when the user has seen it
        row.markHeadsUpSeen();
        // Then it should NOT stay on screen anymore
        assertThat(row.mustStayOnScreen()).isFalse();
    }

    @Test
    public void mustStayOnScreen_isPinned_markedAsSeen() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();
        // When a HUN is pinned
        row.setHeadsUp(true);
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);
        //Then it must stay on screen
        assertThat(row.mustStayOnScreen()).isTrue();
        // And when the user has seen it
        row.markHeadsUpSeen();
        // Then it should still stay on screen
        assertThat(row.mustStayOnScreen()).isTrue();
    }

    @Test
    public void hasStatusBarChipDuringHeadsUpAnimation_returnsValue() throws Exception {
        final ExpandableNotificationRow row = mKosmos.createRow();

        assertThat(row.hasStatusBarChipDuringHeadsUpAnimation()).isFalse();

        row.setHasStatusBarChipDuringHeadsUpAnimation(true);
        assertThat(row.hasStatusBarChipDuringHeadsUpAnimation()).isTrue();

        row.setHasStatusBarChipDuringHeadsUpAnimation(false);
        assertThat(row.hasStatusBarChipDuringHeadsUpAnimation()).isFalse();
    }

    @Test
    public void testToggleNotificationExpansion() {
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.toggleExpansionState();
        assertThat(row.isExpanded()).isTrue();
        assertThat(row.isUserExpanded()).isTrue();
        assertThat(row.hasUserChangedExpansion()).isTrue();

        row.toggleExpansionState();
        assertThat(row.isExpanded()).isFalse();
        assertThat(row.isUserExpanded()).isFalse();
        assertThat(row.hasUserChangedExpansion()).isTrue();
    }

    @Test
    public void testToggleGroupNotificationExpansion() {
        final ExpandableNotificationRow row = mKosmos.createRowGroup();
        row.toggleExpansionState();
        assertThat(row.isExpanded()).isTrue();
        assertThat(row.isUserExpanded()).isTrue();
        assertThat(row.hasUserChangedExpansion()).isTrue();
        assertThat(row.areChildrenExpanded()).isTrue();
        assertThat(row.getAttachedChildren().get(0).isExpanded()).isFalse();

        row.toggleExpansionState();
        assertThat(row.isExpanded()).isFalse();
        assertThat(row.isUserExpanded()).isFalse();
        assertThat(row.hasUserChangedExpansion()).isTrue();
        assertThat(row.areChildrenExpanded()).isFalse();
        assertThat(row.getAttachedChildren().get(0).isExpanded()).isFalse();
    }

    @Test
    public void testToggleGroupNotificationExpansion_minimized() {
        final ExpandableNotificationRow row = mKosmos.createRowGroup();
        row.setIsMinimized(true);

        // expand into the same state as collapsed non-minimized groups
        row.toggleExpansionState();
        assertThat(row.isExpanded()).isTrue();
        assertThat(row.isUserExpanded()).isTrue();
        assertThat(row.hasUserChangedExpansion()).isTrue();
        assertThat(row.areChildrenExpanded()).isFalse();
        assertThat(row.getAttachedChildren().get(0).isExpanded()).isFalse();

        // fully expand
        row.toggleExpansionState();
        assertThat(row.isExpanded()).isTrue();
        assertThat(row.isUserExpanded()).isTrue();
        assertThat(row.hasUserChangedExpansion()).isTrue();
        assertThat(row.areChildrenExpanded()).isTrue();
        assertThat(row.getAttachedChildren().get(0).isExpanded()).isFalse();

        // back to  fully minimized state
        row.toggleExpansionState();
        assertThat(row.isExpanded()).isFalse();
        assertThat(row.isUserExpanded()).isFalse();
        assertThat(row.hasUserChangedExpansion()).isTrue();
        assertThat(row.areChildrenExpanded()).isFalse();
        assertThat(row.getAttachedChildren().get(0).isExpanded()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_DEFAULT_HUN_EXPANSION)
    public void setPinned_expands_whenDefaultHunExpansionEnabled() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.systemui.res.R.bool.config_enableHUNExpansion, true);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);

        assertTrue("Row should be expanded when pinned and flag and config are enabled",
                row.isPinnedAndExpanded());
        assertTrue("Row should be user expanded when pinned and flag and config are enabled",
                row.isUserExpanded());
    }

    @Test
    @EnableFlags(FLAG_DEFAULT_HUN_EXPANSION)
    public void setPinned_doesNotExpand_whenDefaultHunExpansionConfigIsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.systemui.res.R.bool.config_enableHUNExpansion, false);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);

        assertFalse("Row should not be expanded when pinned and config is false",
                row.isPinnedAndExpanded());
        assertFalse("Row should not be user expanded when config is false",
                row.isUserExpanded());
    }

    @Test
    @DisableFlags(FLAG_DEFAULT_HUN_EXPANSION)
    public void setPinned_doesNotExpand_whenDefaultHunExpansionFlagIsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.systemui.res.R.bool.config_enableHUNExpansion, true);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);

        assertFalse("Row should not be expanded when pinned and flag is false",
                row.isPinnedAndExpanded());
        assertFalse("Row should not be user expanded when flag is false",
                row.isUserExpanded());
    }

    @Test
    @DisableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void bothBgFlagsOff_setAnimatedBgEnabled_noAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void automationBgFlagOnOnly_setAnimatedBgDisabled_noAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(false);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void automationBgFlagOnOnly_setAnimatedBgEnabled_hasAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isTrue();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void automationBgFlagOnOnly_setAnimatedBgEnabledThenDisabled_hasNoAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        row.setAnimatedBackgroundEnabled(false);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
    }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @EnableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void animationBgFlagOnOnly_setAnimatedBgEnabled_hasNoAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
    }


    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void bothFlagsOn_setAnimatedBgDisabled_noAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(false);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void bothFlagsOn_setAnimatedBgEnabled_hasAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isTrue();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void bothFlagsOn_setAnimatedBgEnabledThenDisabled_hasNoAnimatedBg() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        row.setAnimatedBackgroundEnabled(false);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isFalse();
        verify(mAnimatedNotificationBackground.getWrappedMock()).reset();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void bothFlagsOn_resetNotifRow_animatedBackgroundDoesNotReset() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        assertThat(hasChildWithType(row, AnimatedNotificationBackground.class)).isTrue();
        verify(mAnimatedNotificationBackground.getWrappedMock(), never()).reset();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void updateBackgroundColors_resetsAnimatedBgColors() {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        row.updateBackgroundColors();

        verify(mAnimatedNotificationBackground.getWrappedMock()).resetColors();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void automationBgFlagOn_onAppearAnimationStarted_isAppear_animatedBgIsCalled() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        boolean isAppear = true;
        int targetWidth = row.getWidth();
        int targetHeight = row.getIntrinsicHeight();
        ClipSide clipSide = ClipSide.BOTTOM;

        row.onAppearAnimationStarted(isAppear, clipSide);

        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onAppearAnimationStarted(eq(targetWidth), eq(targetHeight), eq(clipSide));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void automationBgFlagOn_onAppearAnimationStarted_isNotAppear_animatedBgIsNotCalled() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        boolean isAppear = false;
        ClipSide clipSide = ClipSide.BOTTOM;

        row.onAppearAnimationStarted(isAppear, clipSide);

        verify(mAnimatedNotificationBackground.getWrappedMock(), never())
                .onAppearAnimationStarted(anyInt(), anyInt(), any());
    }

    @Test
    @DisableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void hideBackground_bothBgBgFlagsOff_returnsFalse() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        assertThat(row.hideBackground()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void hideBackground_automationBgFlagOnOnly_animatedBgPresent_returnsTrue() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        assertThat(row.hideBackground()).isTrue();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @DisableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void hideBackground_automationBgFlagOnOnly_animatedBgNotPresent_returnsFalse() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(false);

        assertThat(row.hideBackground()).isFalse();
    }

    @Test
    @DisableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    @EnableFlags(FLAG_ENABLE_ANIMATED_NOTIFICATION_UI)
    public void hideBackground_animatedBgFlagOnOnly_animatedBgPresent_returnsFalse() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        assertThat(row.hideBackground()).isFalse();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void hideBackground_bothBgFlagsOn_animatedBgPresent_returnsTrue() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        assertThat(row.hideBackground()).isTrue();
    }

    @Test
    @EnableFlags({FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI, FLAG_ENABLE_ANIMATED_NOTIFICATION_UI})
    public void hideBackground_bothBgFlagsOn_animatedBgNotPresent_returnsFalse() {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(false);

        assertThat(row.hideBackground()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void setActualHeight_propagatesToAnimatedBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(
                mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        row.setActualHeight(100, true);

        verify(mAnimatedNotificationBackground.getWrappedMock()).setActualHeight(100);
        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onAppearAnimationFinished(
                        /* wasAppearing= */ false, /* isCycling */ false, /* cancelled= */ false);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void cycleToAnotherAnimatedNotification_setHeight_propagatesToAnimatedBackground()
            throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);
        mAnimatedNotificationBackground.getWrappedMock().reset();

        // Reset the state when already using the animated background to replicate updating the
        // notification and both having animated backgrounds.
        row.setAnimatedBackgroundEnabled(true);
        row.setActualHeight(100, true);

        verify(mAnimatedNotificationBackground.getWrappedMock()).setActualHeight(100);
        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onAppearAnimationFinished(
                        /* wasAppearing= */ false, /* isCycling */ true, /* cancelled= */ false);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void cycleToAnotherAnimatedNotification_animFinished_propagatesToAnimatedBackground()
            throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        // Reset the state when already using the animated background to replicate updating the
        // notification and both having animated backgrounds.
        row.setAnimatedBackgroundEnabled(true);
        row.onAppearAnimationFinished(/* wasAppearing= */ false, /* cancelled= */ false);

        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onAppearAnimationFinished(
                        /* wasAppearing= */ false, /* isCycling */ true, /* cancelled= */ false);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void applyLaunchAnimationParams_propagatesRadiiToAnimatedBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        LaunchAnimationParameters params =
                new LaunchAnimationParameters(
                        /* top= */ 0,
                        /* bottom= */ 100,
                        /* left= */ 0,
                        /* right= */ 100,
                        /* topCornerRadius= */ 32f,
                        /* bottomCornerRadius= */ 32f);
        params.setVisible(true);
        row.applyLaunchAnimationParams(params);

        verify(mAnimatedNotificationBackground.getWrappedMock()).setRadii(32f, 32f);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void disappearAnimation_callsCorrectAnimatedUICallbacks() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        boolean isAppear = false;
        boolean cancelled = false;
        ClipSide clipSide = ClipSide.BOTTOM;
        row.onAppearAnimationStarted(isAppear, clipSide);
        row.onAppearAnimationFinished(isAppear, cancelled);

        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onDisappearAnimationStarted(clipSide);
        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onDisappearAnimationFinished(cancelled);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void applyRoundnessAndInvalidate_radiiNotPropagatedToBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        row.applyRoundnessAndInvalidate();

        verify(mAnimatedNotificationBackground.getWrappedMock(), never())
                .setRadii(anyFloat(), anyFloat());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void updatePath_radiiPropagatedToBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        row.setAppearRectToClipSide(ClipSide.BOTTOM, 100, 200, 50f /* animatingHeight */);
        row.getClipPath(false);
        waitForIdleSync();

        // Just make sure radii are set
        verify(mAnimatedNotificationBackground.getWrappedMock()).setRadii(anyFloat(), anyFloat());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void onAppearAnimationSkip_propagatesToAnimatedBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = spy(mKosmos.createRow());
        row.setAnimatedBackgroundEnabled(true);

        row.onAppearAnimationSkipped(true /* isAppear */);
        waitForIdleSync();

        verify(mAnimatedNotificationBackground.getWrappedMock()).onAppearAnimationSkipped();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void setAppearRectToClipSide_animationDisabled_overridesFractionsTo1() {
        ((FakeAnimationStatusRepository) mKosmos.getFakeAnimationStatusRepository())
                .onAnimationStatusChanged(/* enabled= */ false);
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);

        ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);
        row.onAppearAnimationStarted(true /* isAppear */, ClipSide.BOTTOM);

        int fullWidth = 200;
        int fullHeight = 100;
        row.setAppearRectToClipSide(
                ClipSide.BOTTOM, fullWidth, fullHeight, 50f /* animatingHeight */);

        verify(mAnimatedNotificationBackground.getWrappedMock())
                .onAppearAnimationUpdated(eq(1f), eq(0), eq(0), eq(fullWidth), eq(fullHeight));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void usingAnimatedBackground_clippingValuesAreCorrect() throws Exception {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        com.android.systemui.res.R.bool.config_clipNotificationsToOutline, true);
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        // In a static state (not animating), we should clip
        assertThat(row.getClipBounds()).isNotNull();
        assertThat(row.getClipToOutline()).isTrue();
        assertThat(row.getClipToPadding()).isTrue();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void usingAnimatedBackground_animating_clippingValuesAreCorrect() throws Exception {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        com.android.systemui.res.R.bool.config_clipNotificationsToOutline, true);
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);

        // Start the appear animation
        row.onAppearAnimationStarted(true /* isAppear */, ClipSide.BOTTOM);

        // Attempt to clipToActualHeight during the animation
        row.setClipToActualHeight(true);

        // During the appear animation, we should not clip to actual height (bounds are null)
        assertThat(row.getClipBounds()).isNull();
        // But padding and outline clipping are disabled to allow drawing out of bounds
        assertThat(row.getClipToOutline()).isFalse();
        assertThat(row.getClipToPadding()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void noLongerUsingAnimatedBackground_clippingValuesAreCorrect() throws Exception {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        com.android.systemui.res.R.bool.config_clipNotificationsToOutline, true);
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        row.setAnimatedBackgroundEnabled(false);

        assertThat(row.getClipBounds()).isNotNull();
        assertThat(row.getClipToOutline()).isTrue();
        assertThat(row.getClipToPadding()).isTrue();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void onAppearAnimationFinished_wasNotAppearingButAnimated_shouldResetValues()
            throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();

        row.setAnimatedBackgroundEnabled(true);
        row.onAppearAnimationStarted(true /* isAppear */, ClipSide.BOTTOM);

        row.setContentAlpha(0.3f);
        row.getShowingLayout().setScaleX(0.4f);
        row.getShowingLayout().setScaleY(0.5f);

        // on appear animation ends
        row.onAppearAnimationFinished(/* wasAppearing= */ false, /* cancelled= */ false);

        // Verify values are reset.
        assertThat(row.getShowingLayout().getAlpha()).isEqualTo(1f);
        assertThat(row.getShowingLayout().getScaleX()).isEqualTo(1f);
        assertThat(row.getShowingLayout().getScaleY()).isEqualTo(1f);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_AUTOMATION_NOTIFICATION_UI)
    public void onAppearAnimationFinished_syncsHeightWithBackground() throws Exception {
        mKosmos.setAnimatedNotificationBackgroundProvider(mAnimatedNotificationBackgroundProvider);
        final ExpandableNotificationRow row = mKosmos.createRow();
        row.setAnimatedBackgroundEnabled(true);

        // Start animation (sets mIsAppearing = true)
        row.onAppearAnimationStarted(true /* isAppear */, ClipSide.BOTTOM);

        // Stub background height
        int targetBgHeight = 189;
        when(mAnimatedNotificationBackground.getWrappedMock().getBackgroundHeight())
                .thenReturn(targetBgHeight);

        // Initially ENR height is not targetBgHeight
        row.setActualHeight(150);
        assertThat(row.getActualHeight()).isNotEqualTo(targetBgHeight);

        // Finish animation (should trigger sync)
        row.onAppearAnimationFinished(true /* wasAppearing */, false /* cancelled */);

        // Verify ENR height is now targetBgHeight
        assertThat(row.getActualHeight()).isEqualTo(targetBgHeight);
    }

    @Test
    public void testShiftF10_performsContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        KeyEvent shiftF10Down = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F10, 0, KeyEvent.META_SHIFT_ON);
        boolean handledDown = row.dispatchKeyEvent(shiftF10Down);

        KeyEvent shiftF10Up = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F10, 0, KeyEvent.META_SHIFT_ON);
        boolean handledUp = row.dispatchKeyEvent(shiftF10Up);

        assertTrue("Key down should be handled", handledDown);
        assertTrue("Key up should be handled", handledUp);
        verify(listener, times(1)).onContextClick(row);
    }

    @Test
    public void testShiftF10_dispatchedToFocusedChild_performsContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        // Add a focusable child to the row
        View child = new View(mContext);
        child.setFocusable(true);
        child.setFocusableInTouchMode(true);
        row.addView(child);
        child.requestFocus();
        assertTrue("Child should have focus", child.isFocused());

        KeyEvent shiftF10Down = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F10, 0, KeyEvent.META_SHIFT_ON);
        boolean handledDown = row.dispatchKeyEvent(shiftF10Down);

        KeyEvent shiftF10Up = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F10, 0, KeyEvent.META_SHIFT_ON);
        boolean handledUp = row.dispatchKeyEvent(shiftF10Up);

        assertTrue("Key down should be handled", handledDown);
        assertTrue("Key up should be handled", handledUp);
        verify(listener, times(1)).onContextClick(row);
    }

    @Test
    public void testF10WithoutShift_doesNotPerformContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        KeyEvent f10Down = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F10, 0, 0);
        boolean handledDown = row.dispatchKeyEvent(f10Down);

        KeyEvent f10Up = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F10, 0, 0);
        boolean handledUp = row.dispatchKeyEvent(f10Up);

        assertFalse("Key down without shift should not be handled", handledDown);
        assertFalse("Key up without shift should not be handled", handledUp);
        verify(listener, never()).onContextClick(row);
    }

    @Test
    public void testShiftAltVolumeUp_performsContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        KeyEvent shiftAltVolumeUpDown = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0,
                KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON);
        boolean handledDown = row.dispatchKeyEvent(shiftAltVolumeUpDown);

        KeyEvent shiftAltVolumeUpUp = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0,
                KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON);
        boolean handledUp = row.dispatchKeyEvent(shiftAltVolumeUpUp);

        assertTrue("Key down should be handled", handledDown);
        assertTrue("Key up should be handled", handledUp);
        verify(listener, times(1)).onContextClick(row);
    }

    @Test
    public void testShiftAltVolumeUp_dispatchedToFocusedChild_performsContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        // Add a focusable child to the row
        View child = new View(mContext);
        child.setFocusable(true);
        child.setFocusableInTouchMode(true);
        row.addView(child);
        child.requestFocus();
        assertTrue("Child should have focus", child.isFocused());

        KeyEvent shiftAltVolumeUpDown = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0,
                KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON);
        boolean handledDown = row.dispatchKeyEvent(shiftAltVolumeUpDown);

        KeyEvent shiftAltVolumeUpUp = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0,
                KeyEvent.META_SHIFT_ON | KeyEvent.META_ALT_ON);
        boolean handledUp = row.dispatchKeyEvent(shiftAltVolumeUpUp);

        assertTrue("Key down should be handled", handledDown);
        assertTrue("Key up should be handled", handledUp);
        verify(listener, times(1)).onContextClick(row);
    }

    @Test
    public void testShiftVolumeUpWithoutAltOrCtrl_doesNotPerformContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        KeyEvent shiftVolumeUpDown = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0, KeyEvent.META_SHIFT_ON);
        boolean handledDown = row.dispatchKeyEvent(shiftVolumeUpDown);

        KeyEvent shiftVolumeUpUp = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0, KeyEvent.META_SHIFT_ON);
        boolean handledUp = row.dispatchKeyEvent(shiftVolumeUpUp);

        assertFalse("Key down without Alt or Ctrl should not be handled", handledDown);
        assertFalse("Key up without Alt or Ctrl should not be handled", handledUp);
        verify(listener, never()).onContextClick(row);
    }

    @Test
    public void testVolumeUpWithoutShift_doesNotPerformContextClick() {
        ExpandableNotificationRow row = mKosmos.createRow();
        View.OnContextClickListener listener = mock(View.OnContextClickListener.class);
        row.setOnContextClickListener(listener);

        KeyEvent volumeUpDown = new KeyEvent(
                0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0, 0);
        boolean handledDown = row.dispatchKeyEvent(volumeUpDown);

        KeyEvent volumeUpUp = new KeyEvent(
                0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP, 0, 0);
        boolean handledUp = row.dispatchKeyEvent(volumeUpUp);

        assertFalse("Key down without shift should not be handled", handledDown);
        assertFalse("Key up without shift should not be handled", handledUp);
        verify(listener, never()).onContextClick(row);
    }

    @Test
    public void testOnInitializeAccessibilityNodeInfoInternal_longClickable_promotedOngoing() {
        // GIVEN a long-pressable row that is promoted ongoing
        AccessibilityNodeInfo info = mock(AccessibilityNodeInfo.class);
        ExpandableNotificationRow row = mKosmos.createRow();
        row.setLongPressListener((v, x, y, item) -> false);
        EntryAdapter entryAdapter = mock(EntryAdapter.class);
        when(entryAdapter.isPromotedOngoing()).thenReturn(true);
        row.setEntryAdapter(entryAdapter);

        // WHEN the a11y node info is initialized
        row.onInitializeAccessibilityNodeInfoInternal(info);

        // THEN a promoted notification long click action is added
        ArgumentCaptor<AccessibilityNodeInfo.AccessibilityAction> captor =
                ArgumentCaptor.forClass(AccessibilityNodeInfo.AccessibilityAction.class);
        verify(info, atLeast(1)).addAction(captor.capture());
        AccessibilityNodeInfo.AccessibilityAction captured = captor.getAllValues().getFirst();
        assertEquals(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK.getId(),
                captured.getId());
        assertEquals(
                getContext().getResources().getString(
                        com.android.systemui.res.R.string.notification_promoted_ongoing_long_click),
                captured.getLabel());
    }

    @Test
    public void testOnInitializeAccessibilityNodeInfoInternal_longClickable_notPromotedOngoing() {
        // GIVEN a long-pressable row that is not promoted ongoing
        AccessibilityNodeInfo info = mock(AccessibilityNodeInfo.class);
        ExpandableNotificationRow row = mKosmos.createRow();
        row.setLongPressListener((v, x, y, item) -> false);

        // WHEN the a11y node info is initialized
        row.onInitializeAccessibilityNodeInfoInternal(info);

        // THEN a default long click action is added
        verify(info).addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
    }

    @Test
    @EnableFlags(FLAG_HEADS_UP_NOTIFICATION_ACCESSIBILITY_HIDE)
    public void testOnInitializeAccessibilityNodeInfoInternal_pinnedHide() {
        // GIVEN a long-pressable row that is not promoted ongoing
        AccessibilityNodeInfo info = mock(AccessibilityNodeInfo.class);
        ExpandableNotificationRow row = mKosmos.createRow();
        row.setPinnedStatus(PinnedStatus.PinnedBySystem);

        // WHEN the a11y node info is initialized
        row.onInitializeAccessibilityNodeInfoInternal(info);

        // THEN a custom hide action is added
        ArgumentCaptor<AccessibilityNodeInfo.AccessibilityAction> captor =
                ArgumentCaptor.forClass(AccessibilityNodeInfo.AccessibilityAction.class);
        verify(info, atLeast(1)).addAction(captor.capture());
        AccessibilityNodeInfo.AccessibilityAction captured = captor.getAllValues().getFirst();
        assertEquals(com.android.systemui.res.R.id.action_hide, captured.getId());
        assertEquals(
                getContext().getResources().getString(
                        com.android.systemui.res.R.string.notification_heads_up_hide_action),
                captured.getLabel());
    }

    @Test
    public void testOnInitializeAccessibilityNodeInfoInternal_dismissable() {
        // GIVEN a dismissable row
        AccessibilityNodeInfo info = mock(AccessibilityNodeInfo.class);
        ExpandableNotificationRow row = mKosmos.createRow();
        when(mKosmos.getMockNotificationDismissibilityProvider().isDismissable(
                row.getKey()))
                .thenReturn(true);

        // WHEN the a11y node info is initialized
        row.onInitializeAccessibilityNodeInfoInternal(info);

        // THEN a dismiss action is added
        verify(info).addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
    }

    @After
    public void tearDown() throws Exception {
        TestableLooper.get(this).processAllMessages();
        Mockito.framework().clearInlineMocks();
    }

    private void setDrawableIconsInImageView(CachingIconView icon, Drawable iconDrawable,
            Drawable rightIconDrawable) {
        ImageView iconView = mock(ImageView.class);
        when(icon.findViewById(com.android.internal.R.id.icon)).thenReturn(iconView);
        when(iconView.getDrawable()).thenReturn(iconDrawable);

        ImageView rightIconView = mock(ImageView.class);
        when(icon.findViewById(com.android.internal.R.id.right_icon)).thenReturn(rightIconView);
        when(rightIconView.getDrawable()).thenReturn(rightIconDrawable);
    }

    private NotificationChildrenContainer setMockChildrenContainer(
            ExpandableNotificationRow parentRow, ExpandableNotificationRow childRow) {
        List<ExpandableNotificationRow> rowList = Arrays.asList(childRow);
        NotificationChildrenContainer mockContainer = mock(NotificationChildrenContainer.class);
        when(mockContainer.getNotificationChildCount()).thenReturn(1);
        when(mockContainer.getAttachedChildren()).thenReturn(rowList);
        parentRow.setChildrenContainer(mockContainer);
        return mockContainer;
    }

    private boolean hasChildWithType(ViewGroup parent, Class childClss) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            if (childClss.isInstance(parent.getChildAt(i))) {
                return true;
            }
        }
        return false;
    }
}
