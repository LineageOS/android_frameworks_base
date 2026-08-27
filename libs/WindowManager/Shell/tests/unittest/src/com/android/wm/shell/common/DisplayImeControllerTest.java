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

package com.android.wm.shell.common;

import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.InsetsSource.ID_IME;
import static android.view.Surface.ROTATION_0;
import static android.view.WindowInsets.Type.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.graphics.Insets;
import android.graphics.Point;
import android.os.Looper;
import android.os.SystemProperties;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.view.IWindowManager;
import android.view.InsetsSource;
import android.view.InsetsSourceControl;
import android.view.InsetsState;
import android.view.SurfaceControl;
import android.view.inputmethod.Flags;
import android.view.inputmethod.ImeTracker;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.shared.TransactionPool;
import com.android.wm.shell.sysui.ShellInit;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.Executor;

/**
 * Tests for the display IME controller.
 *
 * <p> Build/Install/Run:
 *  atest WMShellUnitTests:DisplayImeControllerTest
 */
@SmallTest
public class DisplayImeControllerTest extends ShellTestCase {
    @Mock
    private SurfaceControl.Transaction mT;
    @Mock
    private ShellInit mShellInit;
    @Mock
    private IWindowManager mWm;
    @Mock
    private DisplayController mDisplayController;
    @Mock
    private DisplayInsetsController mDisplayInsetsController;
    @Mock
    private DisplayLayout mDisplayLayout;
    private DisplayImeController mDisplayImeController;
    private DisplayImeController.PerDisplay mPerDisplay;
    private Executor mExecutor;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mExecutor = spy(Runnable::run);
        when(mDisplayController.getDisplayLayout(anyInt())).thenReturn(mDisplayLayout);
        mDisplayImeController = new DisplayImeController(mWm, mShellInit, mDisplayController,
                mDisplayInsetsController,
                new TransactionPool() {
                    @Override
                    public SurfaceControl.Transaction acquire() {
                        return mT;
                    }

                    @Override
                    public void release(SurfaceControl.Transaction t) {
                    }
                }, mExecutor);
        mPerDisplay = mDisplayImeController.new PerDisplay(DEFAULT_DISPLAY, ROTATION_0);
    }

    @Test
    public void instantiateController_addInitCallback() {
        verify(mShellInit, times(1)).addInitCallback(any(), any());
    }

    @Test
    public void insetsControlChanged_schedulesNoWorkOnExecutor() {
        Looper.prepare();
        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());
        verifyNoMoreInteractions(mExecutor);
    }

    @Test
    public void insetsChanged_schedulesNoWorkOnExecutor() {
        Looper.prepare();
        mPerDisplay.insetsChanged(insetsStateWithIme(false));
        verifyNoMoreInteractions(mExecutor);
    }

    @Test
    public void showInsets_schedulesNoWorkOnExecutor() {
        mPerDisplay.showInsets(ime(), ImeTracker.Token.empty());
        verifyNoMoreInteractions(mExecutor);
    }

    @Test
    public void hideInsets_schedulesNoWorkOnExecutor() {
        mPerDisplay.hideInsets(ime(), ImeTracker.Token.empty());
        verifyNoMoreInteractions(mExecutor);
    }

    @Test
    public void insetsControlChanged_updateImeSourceControl() {
        Looper.prepare();
        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());
        assertNotNull(mPerDisplay.mImeSourceControl);

        mPerDisplay.insetsControlChanged(new InsetsState(), new InsetsSourceControl[]{});
        assertNull(mPerDisplay.mImeSourceControl);
    }

    @Test
    public void setImeInputTargetRequestedVisibility_invokeOnImeRequested() {
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        mPerDisplay.setImeInputTargetRequestedVisibility(true, null /* statsToken */);
        verify(mockPp).onImeRequested(anyInt(), eq(true));

        mPerDisplay.setImeInputTargetRequestedVisibility(false, null /* statsToken */);
        verify(mockPp).onImeRequested(anyInt(), eq(false));
    }

    @Test
    public void setImeInsetsUpdatesPaused_dispatchUpdatesOnUnpause() {
        Looper.prepare();
        mPerDisplay.setImeInsetsUpdatesPaused(true /* paused */);

        InsetsState state = insetsStateWithIme(true /* visible */);
        InsetsSourceControl[] controls = insetsSourceControl();
        mPerDisplay.insetsControlChanged(state, controls);

        // State not updated yet
        assertNull(mPerDisplay.mImeSourceControl);

        mPerDisplay.setImeInsetsUpdatesPaused(false /* paused */);

        // Updates after unpause
        assertNotNull(mPerDisplay.mImeSourceControl);
    }

    @Test
    public void insetsControlChanged_retryAnimationIfLeashReady() {
        Looper.prepare();
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        // Request IME visible. Animation won't start because no leash.
        mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());

        // Control changed with a leash.
        mPerDisplay.insetsControlChanged(insetsStateWithIme(true), insetsSourceControl());

        // Verify animation started.
        verify(mockPp)
                .onImeStartPositioning(anyInt(), anyInt(), anyInt(), eq(true), anyBoolean(), any());
    }

    @RequiresFlagsEnabled(
            android.view.inputmethod.Flags.FLAG_RESTART_DISPLAY_IME_ANIMATION_ON_LEASH_CHANGE)
    @Test
    public void insetsControlChanged_retryAnimationIfLeashChanged() {
        Looper.prepare();

        // Request IME visible. Animation won't start because no leash.
        mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());

        // Control changed with a leash.
        mPerDisplay.insetsControlChanged(insetsStateWithIme(true), insetsSourceControl());

        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        // Control changed with a different leash.
        mPerDisplay.insetsControlChanged(insetsStateWithIme(true), insetsSourceControl());

        // Verify animation started.
        verify(mockPp).onImeStartPositioning(anyInt(), anyInt(), anyInt(), eq(true), anyBoolean(),
                any());
    }

    @RequiresFlagsEnabled(
            android.view.inputmethod.Flags.FLAG_DISPLAY_IME_CONTROLLER_ANIMATION_LIBERATION)
    @Test
    public void setImeInputTargetRequestedVisibility_hideWithNullLeash_startsAnimation() {
        Looper.prepare();
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        // Control changed with a null leash
        mPerDisplay.insetsControlChanged(
                insetsStateWithIme(true), insetsSourceControlWithNullLeash());

        // Request IME hide
        clearInvocations(mockPp);
        mPerDisplay.setImeInputTargetRequestedVisibility(false, ImeTracker.Token.empty());

        // Verify hide animation started despite the null leash
        verify(mockPp).onImeStartPositioning(
                anyInt(), anyInt(), anyInt(), eq(false) /* isShow */, anyBoolean(), any());
        verify(mockPp, never()).onImeStartPositioning(
                anyInt(), anyInt(), anyInt(), eq(true) /* isShow */, anyBoolean(), any());
    }

    @RequiresFlagsEnabled(
            android.view.inputmethod.Flags.FLAG_DISPLAY_IME_CONTROLLER_ANIMATION_LIBERATION)
    @Test
    public void setImeInputTargetRequestedVisibility_showWithNullLeash_doesNotStartAnimation() {
        Looper.prepare();
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        // Control changed with a null leash
        mPerDisplay.insetsControlChanged(
                insetsStateWithIme(false), insetsSourceControlWithNullLeash());

        // Request IME show
        clearInvocations(mockPp);
        mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());

        // Verify show animation did not start because leash is null and direction is show
        verify(mockPp, never()).onImeStartPositioning(
                anyInt(), anyInt(), anyInt(), anyBoolean(), anyBoolean(), any());
    }

    @RequiresFlagsEnabled(
            android.view.inputmethod.Flags.FLAG_DISPLAY_IME_CONTROLLER_ANIMATION_LIBERATION)
    @Test
    public void insetsControlChanged_hideAnimationWithNullLeash_doesNotCancelAnimation() {
        Looper.prepare();
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);

        // Setup active leash
        mPerDisplay.insetsControlChanged(insetsStateWithIme(true), insetsSourceControl());

        // Start hide animation
        mPerDisplay.setImeInputTargetRequestedVisibility(false, ImeTracker.Token.empty());
        verify(mockPp).onImeStartPositioning(
                anyInt(), anyInt(), anyInt(), eq(false) /* isShow */, anyBoolean(), any());

        // Control changed with null leash (simulating leash destruction during animation)
        mPerDisplay.insetsControlChanged(
                insetsStateWithIme(true), insetsSourceControlWithNullLeash());

        // Verify animation was not cancelled
        verify(mockPp, never()).onImeEndPositioning(anyInt(), eq(true) /* cancel */, any());
    }

    @RequiresFlagsEnabled(
            android.view.inputmethod.Flags.FLAG_DISPLAY_IME_CONTROLLER_ANIMATION_LIBERATION)
    @Test
    public void insetsControlChanged_showAnimationWithNullLeash_cancelsAnimation() {
        Looper.prepare();
        var mockPp = mock(DisplayImeController.ImePositionProcessor.class);
        mDisplayImeController.addPositionProcessor(mockPp);
        InOrder inOrder = inOrder(mockPp);

        // Setup active leash (IME hidden)
        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());

        // Start show animation
        mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());

        // Control changed with null leash (simulating leash destruction during animation)
        mPerDisplay.insetsControlChanged(
                insetsStateWithIme(true), insetsSourceControlWithNullLeash());

        // Verify animation was cancelled
        inOrder.verify(mockPp).onImeStartPositioning(
                anyInt(), anyInt(), anyInt(), eq(true) /* show */, anyBoolean(), any());
        inOrder.verify(mockPp).onImeEndPositioning(
                anyInt(), eq(true) /* cancel */, any());
        inOrder.verifyNoMoreInteractions();
    }

    @EnableFlags(Flags.FLAG_DISPLAY_IME_CONTROLLER_CONFIGURABLE_ANIMATION_DURATION_FOR_TESTING)
    @Test
    public void animationDuration_defaultsToStaticFieldsWhenNoOverride() {
        Looper.prepare();

        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());

        final String originalShowDuration =
                SystemProperties.get("persist.wm.debug.ime_show_shell_animation_duration", "");
        final String originalHideDuration =
                SystemProperties.get("persist.wm.debug.ime_hide_shell_animation_duration", "");
        try {
            // Clear any overrides (mostly in case there is a test isolation issue)
            SystemProperties.set("persist.wm.debug.ime_show_shell_animation_duration", "");
            SystemProperties.set("persist.wm.debug.ime_hide_shell_animation_duration", "");

            // Request IME visible to trigger show animation
            mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(
                    DisplayImeController.ANIMATION_DURATION_SHOW_MS,
                    mPerDisplay.mAnimation.getDuration());

            // Request IME hidden to trigger hide animation
            mPerDisplay.setImeInputTargetRequestedVisibility(false, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(
                    DisplayImeController.ANIMATION_DURATION_HIDE_MS,
                    mPerDisplay.mAnimation.getDuration());
        } finally {
            SystemProperties.set(
                    "persist.wm.debug.ime_show_shell_animation_duration", originalShowDuration);
            SystemProperties.set(
                    "persist.wm.debug.ime_hide_shell_animation_duration", originalHideDuration);
        }
    }

    @EnableFlags(Flags.FLAG_DISPLAY_IME_CONTROLLER_CONFIGURABLE_ANIMATION_DURATION_FOR_TESTING)
    @Test
    public void animationDuration_canBeOverriddenBySystemProperties() {
        Looper.prepare();

        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());

        final String originalShowDuration =
                SystemProperties.get("persist.wm.debug.ime_show_shell_animation_duration", "");
        final String originalHideDuration =
                SystemProperties.get("persist.wm.debug.ime_hide_shell_animation_duration", "");
        try {
            // These numbers do not carry any meaning besides being different from default animation
            // durations
            final int showDurationOverrideMillis = 634;
            final int hideDurationOverrideMillis = 798;
            SystemProperties.set(
                    "persist.wm.debug.ime_show_shell_animation_duration",
                    String.valueOf(showDurationOverrideMillis));
            SystemProperties.set(
                    "persist.wm.debug.ime_hide_shell_animation_duration",
                    String.valueOf(hideDurationOverrideMillis));

            // Request IME visible to trigger startAnimation()
            mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(showDurationOverrideMillis, mPerDisplay.mAnimation.getDuration());

            // Request IME hidden to trigger hide animation
            mPerDisplay.setImeInputTargetRequestedVisibility(false, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(hideDurationOverrideMillis, mPerDisplay.mAnimation.getDuration());
        } finally {
            SystemProperties.set(
                    "persist.wm.debug.ime_show_shell_animation_duration", originalShowDuration);
            SystemProperties.set(
                    "persist.wm.debug.ime_hide_shell_animation_duration", originalHideDuration);
        }
    }

    @DisableFlags(Flags.FLAG_DISPLAY_IME_CONTROLLER_CONFIGURABLE_ANIMATION_DURATION_FOR_TESTING)
    @Test
    public void animationDuration_cannotBeOverriddenBySystemPropertiesWhenFlagDisabled() {
        Looper.prepare();

        mPerDisplay.insetsControlChanged(insetsStateWithIme(false), insetsSourceControl());

        final String originalShowDuration =
                SystemProperties.get("persist.wm.debug.ime_show_shell_animation_duration", "");
        final String originalHideDuration =
                SystemProperties.get("persist.wm.debug.ime_hide_shell_animation_duration", "");
        try {
            // These numbers do not carry any meaning besides being different from default animation
            // durations
            final int showDurationOverrideMillis = 634;
            final int hideDurationOverrideMillis = 798;
            SystemProperties.set(
                    "persist.wm.debug.ime_show_shell_animation_duration",
                    String.valueOf(showDurationOverrideMillis));
            SystemProperties.set(
                    "persist.wm.debug.ime_hide_shell_animation_duration",
                    String.valueOf(hideDurationOverrideMillis));

            // Request IME visible to trigger startAnimation()
            mPerDisplay.setImeInputTargetRequestedVisibility(true, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(
                    DisplayImeController.ANIMATION_DURATION_SHOW_MS,
                    mPerDisplay.mAnimation.getDuration());

            // Request IME hidden to trigger hide animation
            mPerDisplay.setImeInputTargetRequestedVisibility(false, ImeTracker.Token.empty());
            assertNotNull(mPerDisplay.mAnimation);
            assertEquals(
                    DisplayImeController.ANIMATION_DURATION_HIDE_MS,
                    mPerDisplay.mAnimation.getDuration());
        } finally {
            SystemProperties.set(
                    "persist.wm.debug.ime_show_shell_animation_duration", originalShowDuration);
            SystemProperties.set(
                    "persist.wm.debug.ime_hide_shell_animation_duration", originalHideDuration);
        }
    }

    private InsetsSourceControl[] insetsSourceControl() {
        return new InsetsSourceControl[]{
                new InsetsSourceControl(
                        ID_IME, ime(), mock(SurfaceControl.class), false, new Point(0, 0),
                        Insets.NONE)
        };
    }

    private InsetsSourceControl[] insetsSourceControlWithNullLeash() {
        return new InsetsSourceControl[]{
                new InsetsSourceControl(
                        ID_IME, ime(), null /* leash */, false, new Point(0, 0), Insets.NONE)
        };
    }

    private InsetsState insetsStateWithIme(boolean visible) {
        InsetsState state = new InsetsState();
        state.addSource(new InsetsSource(ID_IME, ime()));
        state.setSourceVisible(ID_IME, visible);
        return state;
    }

}
