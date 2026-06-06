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
import android.os.Handler;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.Size;
import android.view.View;
import android.widget.LinearLayout;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.R;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.pip.PipMediaController;
import com.android.wm.shell.common.pip.PipUiEventLogger;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Unit test against {@link PipUmoMenuView}.
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner.class)
public class PipUmoMenuViewTest extends ShellTestCase {

    private PipUmoMenuView mPipUmoMenuView;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private PhonePipMenuController mMockController;
    @Mock private ShellExecutor mMockExecutor;
    @Mock private Handler mMockHandler;
    @Mock private PipUiEventLogger mMockPipUiEventLogger;
    @Mock private PipMediaController mMockMediaController;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mSetFlagsRule.enableFlags(android.app.Flags.FLAG_ENABLE_PIP_UMO_EXPERIENCE);
        when(mMockController.getMediaController()).thenReturn(mMockMediaController);
        mPipUmoMenuView = new PipUmoMenuView(mContext, mMockController, mMockExecutor,
                mMockHandler, mMockPipUiEventLogger);
    }

    @Test
    public void showMenu_fullState_visible() {
        mPipUmoMenuView.showMenu(MENU_STATE_FULL, new Rect(0, 0, 100, 100),
                true /* allowMenuTimeout */, false /* resizeMenuOnShow */, false /* withDelay */);

        assertEquals(View.VISIBLE, mPipUmoMenuView.getVisibility());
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
    public void setActions_primaryAction_tintsIconDark() {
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
    public void setActions_landscapeWithMedia_scrubberVisible() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        Rect landscapeBounds = new Rect(0, 0, 500, 200);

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
        assertTrue("Scrubber should be visible in landscape with media session", hasScrubber);
    }

    @Test
    public void setActions_portraitWithMedia_scrubberHidden() {
        when(mMockMediaController.hasActiveMediaSession()).thenReturn(true);
        Rect portraitBounds = new Rect(0, 0, 200, 500);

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
        Rect landscapeBounds = new Rect(0, 0, 500, 200);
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

    private RemoteAction createRemoteAction(String title) {
        return new RemoteAction(Icon.createWithResource(mContext, R.drawable.pip_expand),
                title, title, mock(PendingIntent.class));
    }
}
