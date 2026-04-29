/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static android.view.WindowInsets.Type.ime;
import static android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
import static android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
import static android.window.BackEvent.EDGE_LEFT;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.WindowConfiguration;
import android.content.Context;
import android.graphics.Insets;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;
import android.view.animation.BackGestureInterpolator;
import android.view.animation.Interpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.window.BackEvent;
import android.window.ImeBackCallbackProxy;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

import java.lang.reflect.Field;

/**
 * Tests for {@link ImeBackAnimationController}.
 *
 * <p>Build/Install/Run:
 * atest FrameworksMockingCoreTests:ImeBackAnimationControllerTest
 *
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ImeBackAnimationControllerTest {

    private static final float PEEK_FRACTION = 0.1f;
    private static final Interpolator BACK_GESTURE = new BackGestureInterpolator();
    private static final int IME_HEIGHT = 200;
    private static final Insets IME_INSETS = Insets.of(0, 0, 0, IME_HEIGHT);

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .setStrictness(Strictness.LENIENT)
            .build();

    @Mock
    private InsetsController mInsetsController;
    @Mock
    private WindowInsetsAnimationController mWindowInsetsAnimationController;
    @Mock
    private ViewRootInsetsControllerHost mViewRootInsetsControllerHost;
    @Mock
    private InputMethodManager mInputMethodManager;
    @Mock
    private ImeBackCallbackProxy mImeBackCallbackProxy;

    private ViewRootImpl mViewRoot;
    private ImeBackAnimationController mBackAnimationController;

    @Before
    public void setup() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            // cannot mock ViewRootImpl since it's final.
            mViewRoot = new ViewRootImpl(context, context.getDisplayNoVerify());
            try {
                mViewRoot.setView(new TextView(context), new WindowManager.LayoutParams(), null);
            } catch (WindowManager.BadTokenException e) {
                // activity isn't running, we will ignore BadTokenException.
            }
            mViewRoot.setOnContentApplyWindowInsetsListener(
                    mock(Window.OnContentApplyWindowInsetsListener.class));
            mBackAnimationController = new ImeBackAnimationController(mViewRoot, mInsetsController);
            mViewRoot.mContext.getResources().getConfiguration().windowConfiguration
                    .setWindowingMode(WindowConfiguration.WINDOWING_MODE_FULLSCREEN);

            when(mWindowInsetsAnimationController.getHiddenStateInsets()).thenReturn(Insets.NONE);
            when(mWindowInsetsAnimationController.getShownStateInsets()).thenReturn(IME_INSETS);
            when(mWindowInsetsAnimationController.getCurrentInsets()).thenReturn(IME_INSETS);
            when(mInsetsController.getHost()).thenReturn(mViewRootInsetsControllerHost);
            when(mViewRootInsetsControllerHost.getInputMethodManager()).thenReturn(
                    mInputMethodManager);
            when(mInputMethodManager.getImeBackCallbackProxy()).thenReturn(mImeBackCallbackProxy);
            try {
                Field field = InsetsController.class.getDeclaredField("mSourceConsumers");
                field.setAccessible(true);
                field.set(mInsetsController, new SparseArray<InsetsSourceConsumer>());
            } catch (NoSuchFieldException | IllegalAccessException e) {
                throw new RuntimeException("Unable to set mSourceConsumers", e);
            }
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    @Test
    public void testAdjustResizeWithAppWindowInsetsListenerPlaysAnim() {
        // setup ViewRoot with InsetsAnimationCallback and softInputMode=adjustResize
        mViewRoot.getView()
                .setWindowInsetsAnimationCallback(mock(WindowInsetsAnimation.Callback.class));
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
        // verify that ImeBackAnimationController takes control over IME insets
        verify(mInsetsController, times(1)).controlWindowInsetsAnimation(anyInt(), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    @EnableFlags({
            com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION,
            com.android.window.flags.Flags.FLAG_PREDICTIVE_BACK_SYNCED_IME_ANIMATION
    })
    public void testAdjustResizeWithoutAppWindowInsetsListenerPlaysAnim() {
        // setup ViewRoot with softInputMode=adjustResize
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mViewRoot.setOnContentApplyWindowInsetsListener(null);
        });
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));

        // verify that ImeBackAnimationController takes control over IME insets
        verify(mInsetsController, times(1)).controlWindowInsetsAnimation(eq(ime()), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testFullscreenModeNotPlayingAnim() {
        // setup ViewRoot with softInputMode=adjustResize
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
        when(mInputMethodManager.isFullscreenMode()).thenReturn(true);

        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
        // progress back gesture
        mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, 0.5f, EDGE_LEFT));
        // commit back gesture
        mBackAnimationController.onBackInvoked();

        // verify that ImeOnBackInvokedDispatcher#preliminaryClear is called
        verify(mImeBackCallbackProxy, times(1)).preliminaryClear();
        // verify that ImeBackAnimationController does not take control over IME insets
        verify(mInsetsController, never()).controlWindowInsetsAnimation(anyInt(), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    public void testAdjustResizeWithEdgeToEdgePlaysAnim() {
        // set OnContentApplyWindowInsetsListener to null (to simulate edge-to-edge enabled) and
        // softInputMode=adjustResize
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mViewRoot.setOnContentApplyWindowInsetsListener(null);
        });
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
        // verify that ImeBackAnimationController takes control over IME insets
        verify(mInsetsController, times(1)).controlWindowInsetsAnimation(anyInt(), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    @DisableFlags({
            com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION,
            com.android.window.flags.Flags.FLAG_PREDICTIVE_BACK_SYNCED_IME_ANIMATION
    })
    public void testAdjustResizeWithoutAppWindowInsetsListenerNotPlayingAnim() {
        // setup ViewRoot with softInputMode=adjustResize
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
        // progress back gesture
        mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, 0.5f, EDGE_LEFT));
        // commit back gesture
        mBackAnimationController.onBackInvoked();
        // verify that ImeOnBackInvokedDispatcher#preliminaryClear is called
        verify(mImeBackCallbackProxy, times(1)).preliminaryClear();
        // verify that ImeBackAnimationController does not take control over IME insets
        verify(mInsetsController, never()).controlWindowInsetsAnimation(anyInt(), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    public void testMultiWindowModeNotPlayingAnim() {
        // setup ViewRoot with WINDOWING_MODE_MULTI_WINDOW
        mViewRoot.mContext.getResources().getConfiguration().windowConfiguration.setWindowingMode(
                WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW);
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
        // progress back gesture
        mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, 0.5f, EDGE_LEFT));
        // commit back gesture
        mBackAnimationController.onBackInvoked();
        // verify that ImeOnBackInvokedDispatcher#preliminaryClear is called
        verify(mImeBackCallbackProxy, times(1)).preliminaryClear();
        // verify that ImeBackAnimationController does not take control over IME insets
        verify(mInsetsController, never()).controlWindowInsetsAnimation(anyInt(), any(), any(),
                anyLong(), any(), anyInt(), anyBoolean());
    }

    @Test
    public void testAdjustPanScrollsViewRoot() {
        // simulate view root being panned upwards by 50px
        int appPan = 50;
        mViewRoot.setScrollY(appPan);
        // setup ViewRoot with softInputMode=adjustPan
        mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_PAN;

        // start back gesture
        WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
        // simulate ImeBackAnimationController receiving control
        animationControlListener.onReady(mWindowInsetsAnimationController, ime());

        // progress back gesture
        float progress = 0.5f;
        mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, progress, EDGE_LEFT));

        // verify that view root is scrolled by expected amount
        float interpolatedProgress = BACK_GESTURE.getInterpolation(progress);
        int imeMovement = (int) (interpolatedProgress * PEEK_FRACTION * IME_HEIGHT);
        int expectedViewRootScroll = appPan - imeMovement;
        // Allow a difference of 1 pixel due to float-to-int rounding
        assertEquals((float) expectedViewRootScroll, (float) mViewRoot.getScrollY(), 1f);
    }

    @Test
    public void testNewGestureAfterCancelSeamlessTakeover() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // start back gesture
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
            // simulate ImeBackAnimationController receiving control
            animationControlListener.onReady(mWindowInsetsAnimationController, ime());
            // verify initial animation insets are set
            verify(mWindowInsetsAnimationController, times(1)).setInsetsAndAlpha(
                    eq(Insets.of(0, 0, 0, IME_HEIGHT)), eq(1f), anyFloat());

            // progress back gesture
            mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, 0.5f, EDGE_LEFT));

            // cancel back gesture
            mBackAnimationController.onBackCancelled();
            // verify that InsetsController does not notified of a hide-anim (because the gesture
            // was cancelled)
            verify(mInsetsController, never()).setPredictiveBackImeHideAnimInProgress(eq(true));

            Mockito.clearInvocations(mWindowInsetsAnimationController);
            // restart back gesture
            mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));
            // verify that animation controller is reused and initial insets are set immediately
            verify(mWindowInsetsAnimationController, times(1)).setInsetsAndAlpha(
                    eq(Insets.of(0, 0, 0, IME_HEIGHT)), eq(1f), anyFloat());
        });
    }

    @Test
    public void testImeInsetsManipulationCurve() {
        // start back gesture
        WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
        // simulate ImeBackAnimationController receiving control
        animationControlListener.onReady(mWindowInsetsAnimationController, ime());
        // verify initial animation insets are set
        verify(mWindowInsetsAnimationController, times(1)).setInsetsAndAlpha(
                eq(Insets.of(0, 0, 0, IME_HEIGHT)), eq(1f), anyFloat());

        Mockito.clearInvocations(mWindowInsetsAnimationController);
        // progress back gesture
        float progress = 0.5f;
        mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, progress, EDGE_LEFT));
        // verify correct ime insets manipulation
        verify(mWindowInsetsAnimationController, times(1)).setInsetsAndAlpha(
                eq(Insets.of(0, 0, 0, getImeHeight(progress))), eq(1f), anyFloat());
    }

    @Test
    public void testOnReadyAfterGestureFinished() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // start back gesture
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();

            // progress back gesture
            float progress = 0.5f;
            mBackAnimationController.onBackProgressed(new BackEvent(100f, 0f, progress, EDGE_LEFT));

            // commit back gesture
            mBackAnimationController.onBackInvoked();

            // verify setInsetsAndAlpha never called due to onReady delayed
            verify(mWindowInsetsAnimationController, never()).setInsetsAndAlpha(any(), anyInt(),
                    anyFloat());
            verify(mInsetsController, never()).setPredictiveBackImeHideAnimInProgress(eq(true));

            // simulate ImeBackAnimationController receiving control
            animationControlListener.onReady(mWindowInsetsAnimationController, ime());

            // verify setInsetsAndAlpha immediately called
            verify(mWindowInsetsAnimationController, times(1)).setInsetsAndAlpha(
                    eq(Insets.of(0, 0, 0, getImeHeight(progress))), eq(1f), anyFloat());
            // verify post-commit hide anim has started
            verify(mInsetsController, times(1)).setPredictiveBackImeHideAnimInProgress(eq(true));
        });
    }

    @Test
    public void testOnBackInvokedHidesImeEvenIfInsetsControlCancelled() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // start back gesture
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();

            // simulate ImeBackAnimationController not receiving control (e.g. due to split screen)
            animationControlListener.onCancelled(mWindowInsetsAnimationController);

            // commit back gesture
            mBackAnimationController.onBackInvoked();
            // verify that ImeOnBackInvokedDispatcher#preliminaryClear is called
            verify(mImeBackCallbackProxy, times(1)).preliminaryClear();
        });
    }

    @Test
    @EnableFlags({
            com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION,
            com.android.window.flags.Flags.FLAG_PREDICTIVE_BACK_SYNCED_IME_ANIMATION})
    public void testPostCommitInterpolator_withFlagsEnabled() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
            mViewRoot.setUsesSyncedInsetsAnimationByDefault(true);
            mViewRoot.getView().setWindowInsetsAnimationCallback(null);
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
            animationControlListener.onReady(mWindowInsetsAnimationController, ime());
            mBackAnimationController.onBackInvoked();

            try {
                Field field = ImeBackAnimationController.class.getDeclaredField(
                        "mPostCommitAnimator");
                field.setAccessible(true);
                android.animation.ValueAnimator animator =
                        (android.animation.ValueAnimator) field.get(mBackAnimationController);
                assertNotNull(animator);
                // Duration should be ANIMATION_DURATION_SYNC_IME_MS
                assertEquals(InsetsController.ANIMATION_DURATION_SYNC_IME_MS,
                        animator.getDuration());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    @EnableFlags({
            com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION,
            com.android.window.flags.Flags.FLAG_PREDICTIVE_BACK_SYNCED_IME_ANIMATION})
    public void testPostCommitInterpolator_withFlagsEnabled_notSyncedByDefault() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_RESIZE;
            mViewRoot.setUsesSyncedInsetsAnimationByDefault(false);
            mViewRoot.getView().setWindowInsetsAnimationCallback(null);
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
            animationControlListener.onReady(mWindowInsetsAnimationController, ime());
            mBackAnimationController.onBackInvoked();

            try {
                Field field = ImeBackAnimationController.class.getDeclaredField(
                        "mPostCommitAnimator");
                field.setAccessible(true);
                android.animation.ValueAnimator animator =
                        (android.animation.ValueAnimator) field.get(mBackAnimationController);
                assertNotNull(animator);
                // Duration should be ANIMATION_DURATION_UNSYNC_IME_MS
                assertEquals(InsetsController.ANIMATION_DURATION_UNSYNC_IME_MS,
                        animator.getDuration());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    @DisableFlags({
            com.android.window.flags.Flags.FLAG_SYNCED_INSETS_ANIMATION,
            com.android.window.flags.Flags.FLAG_PREDICTIVE_BACK_SYNCED_IME_ANIMATION
    })
    public void testPostCommitInterpolator_withFlagsDisabled() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mViewRoot.mWindowAttributes.softInputMode = SOFT_INPUT_ADJUST_PAN;
            mViewRoot.setUsesSyncedInsetsAnimationByDefault(true);
            mViewRoot.getView().setWindowInsetsAnimationCallback(null);
            WindowInsetsAnimationControlListener animationControlListener = startBackGesture();
            animationControlListener.onReady(mWindowInsetsAnimationController, ime());
            mBackAnimationController.onBackInvoked();

            try {
                Field field = ImeBackAnimationController.class.getDeclaredField(
                        "mPostCommitAnimator");
                field.setAccessible(true);
                android.animation.ValueAnimator animator =
                        (android.animation.ValueAnimator) field.get(mBackAnimationController);
                assertNotNull(animator);
                // Duration should be ANIMATION_DURATION_UNSYNC_IME_MS
                assertEquals(InsetsController.ANIMATION_DURATION_UNSYNC_IME_MS,
                        animator.getDuration());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private WindowInsetsAnimationControlListener startBackGesture() {
        // start back gesture
        mBackAnimationController.onBackStarted(new BackEvent(0f, 0f, 0f, EDGE_LEFT));

        // verify controlWindowInsetsAnimation is called and capture animationControlListener
        ArgumentCaptor<WindowInsetsAnimationControlListener> animationControlListener =
                ArgumentCaptor.forClass(WindowInsetsAnimationControlListener.class);
        verify(mInsetsController, times(1)).controlWindowInsetsAnimation(anyInt(), any(),
                animationControlListener.capture(), anyLong(), any(), anyInt(),
                anyBoolean());

        return animationControlListener.getValue();
    }

    private int getImeHeight(float gestureProgress) {
        float interpolatedProgress = BACK_GESTURE.getInterpolation(gestureProgress);
        return (int) (IME_HEIGHT - interpolatedProgress * PEEK_FRACTION * IME_HEIGHT);
    }
}
