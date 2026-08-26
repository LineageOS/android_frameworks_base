/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static android.app.UiModeManager.FORCE_INVERT_TYPE_DARK;
import static android.app.UiModeManager.MODE_NIGHT_YES;
import static android.util.SequenceUtils.getInitSeq;
import static android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING;
import static android.view.InputDevice.SOURCE_ROTARY_ENCODER;
import static android.view.Surface.FRAME_RATE_CATEGORY_DEFAULT;
import static android.view.Surface.FRAME_RATE_CATEGORY_HIGH;
import static android.view.Surface.FRAME_RATE_CATEGORY_HIGH_HINT;
import static android.view.Surface.FRAME_RATE_CATEGORY_LOW;
import static android.view.Surface.FRAME_RATE_CATEGORY_NORMAL;
import static android.view.Surface.FRAME_RATE_COMPATIBILITY_AT_LEAST;
import static android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE;
import static android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
import static android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
import static android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
import static android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
import static android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
import static android.view.View.SYSTEM_UI_FLAG_LOW_PROFILE;
import static android.view.WindowInsetsController.APPEARANCE_OPAQUE_STATUS_BARS;
import static android.view.WindowInsetsController.BEHAVIOR_DEFAULT;
import static android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
import static android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
import static android.view.WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;
import static android.view.WindowManager.LayoutParams.TYPE_TOAST;
import static android.view.flags.Flags.FLAG_CLEANUP_INITIAL_TOUCH_BOOST_ON_DETACH;
import static android.view.flags.Flags.FLAG_TOOLKIT_FRAME_RATE_BY_SIZE_READ_ONLY;
import static android.view.flags.Flags.FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY;
import static android.view.flags.Flags.FLAG_VIEW_VELOCITY_API;
import static android.view.flags.Flags.toolkitDisableCategoryOnMrr;

import static com.android.cts.input.inputeventmatchers.InputEventMatchersKt.withKeyCode;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.UiModeManager;
import android.app.jank.AppJankStats;
import android.app.jank.JankTracker;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.ContentCaptureOptions;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.ForceDarkType;
import android.graphics.Insets;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Binder;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.sysprop.ViewProperties;
import android.testing.TestableContext;
import android.util.ArrayMap;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.MergedConfiguration;
import android.util.SequenceUtils;
import android.view.WindowInsets.Side;
import android.view.WindowInsets.Type;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.window.ClientWindowFrames;
import android.window.OnBackInvokedDispatcher;

import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.compatibility.common.util.PollingCheck;
import com.android.compatibility.common.util.ShellIdentityUtils;
import com.android.compatibility.common.util.TestUtils;
import com.android.cts.input.BlockingQueueEventVerifier;
import com.android.frameworks.coretests.R;
import com.android.window.flags.Flags;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tests for {@link ViewRootImpl}
 *
 * Build/Install/Run:
 *  atest FrameworksCoreTests:ViewRootImplTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ViewRootImplTest {
    private static final String TAG = "ViewRootImplTest";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private static final long ENFORCE_THREAD_CHECKS_ON_VIEW_ROOT_IMPL_APIS = 464275874L;

    private ViewRootImpl mViewRootImpl;
    private View mView;

    private static Context sContext;
    private static Instrumentation sInstrumentation = InstrumentationRegistry.getInstrumentation();

    // The touch mode state before the test was started, needed to return the system to the original
    // state after the test completes.
    private static boolean sOriginalTouchMode;

    private CountDownLatch mAfterDrawLatch;
    private Throwable mAfterDrawThrowable;
    private native boolean nativeCreateASurfaceControlFromSurface(Surface surface);
    static {
        System.loadLibrary("viewRootImplTest_jni");
    }

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @BeforeClass
    public static void setUpClass() {
        sContext = sInstrumentation.getTargetContext();
        View view = new View(sContext);
        sOriginalTouchMode = view.isInTouchMode();
    }

    @AfterClass
    public static void tearDownClass() {
        sInstrumentation.setInTouchMode(sOriginalTouchMode);
    }

    @Before
    public void setUp() throws Exception {
        sInstrumentation.setInTouchMode(true);
        sInstrumentation.runOnMainSync(() ->
                mViewRootImpl = new ViewRootImpl(sContext,
                        sContext.getDisplayNoVerify()));
    }

    @After
    public void teardown() throws Exception {
        ShellIdentityUtils.invokeWithShellPermissions(() -> {
            Settings.Secure.resetToDefaults(sContext.getContentResolver(), TAG);
            Settings.System.resetToDefaults(sContext.getContentResolver(), TAG);

            var uiModeManager = sContext.getSystemService(UiModeManager.class);
            uiModeManager.setNightMode(UiModeManager.MODE_NIGHT_NO);
        });
        if (mView != null) {
            sInstrumentation.runOnMainSync(() -> {
                WindowManager wm = sContext.getSystemService(WindowManager.class);
                wm.removeView(mView);
            });
            mView = null;
        }
        mViewRootImpl = null;
        mAfterDrawLatch = null;
        mAfterDrawThrowable = null;
    }

    @Test
    public void adjustLayoutParamsForCompatibility_layoutFullscreen() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        attrs.systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        // Type.statusBars() must be removed.
        assertEquals(0, attrs.getFitInsetsTypes() & Type.statusBars());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_layoutInScreen() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        attrs.flags = FLAG_LAYOUT_IN_SCREEN;
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        // Type.statusBars() must be removed.
        assertEquals(0, attrs.getFitInsetsTypes() & Type.statusBars());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_layoutHideNavigation() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        attrs.systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        // Type.systemBars() must be removed.
        assertEquals(0, attrs.getFitInsetsTypes() & Type.systemBars());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_toast() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_TOAST);
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        assertTrue(attrs.isFitInsetsIgnoringVisibility());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_systemAlert() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_SYSTEM_ALERT);
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        assertTrue(attrs.isFitInsetsIgnoringVisibility());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_fitSystemBars() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        assertEquals(Type.systemBars(), attrs.getFitInsetsTypes());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_fitSystemBarsAndIme() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        attrs.softInputMode |= SOFT_INPUT_ADJUST_RESIZE;
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        assertEquals(Type.systemBars() | Type.ime(), attrs.getFitInsetsTypes());
    }

    @Test
    public void adjustLayoutParamsForCompatibility_noAdjustLayout() {
        final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams(TYPE_APPLICATION);
        final int types = Type.all();
        final int sides = Side.TOP | Side.LEFT;
        final boolean fitMaxInsets = true;
        attrs.systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        attrs.setFitInsetsTypes(types);
        attrs.setFitInsetsSides(sides);
        attrs.setFitInsetsIgnoringVisibility(fitMaxInsets);
        ViewRootImpl.adjustLayoutParamsForCompatibility(
                attrs, 0 /* appearanceControlled */, false /* behaviorControlled */);

        // Fit-insets related fields must not be adjusted due to legacy system UI visibility
        // after calling fit-insets related methods.
        assertEquals(types, attrs.getFitInsetsTypes());
        assertEquals(sides, attrs.getFitInsetsSides());
        assertEquals(fitMaxInsets, attrs.isFitInsetsIgnoringVisibility());
    }

    @UiThreadTest
    @Test
    public void adjustLayoutParamsForCompatibility_noAdjustAppearance() {
        final InsetsController controller = mViewRootImpl.getInsetsController();
        final WindowManager.LayoutParams attrs = mViewRootImpl.mWindowAttributes;
        final int appearance = APPEARANCE_OPAQUE_STATUS_BARS;
        controller.setSystemBarsAppearance(appearance, 0xffffffff);
        attrs.systemUiVisibility = SYSTEM_UI_FLAG_LOW_PROFILE
                | SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        ViewRootImpl.adjustLayoutParamsForCompatibility(attrs,
                controller.getAppearanceControlled(),
                controller.isBehaviorControlled());

        // Appearance must not be adjusted due to legacy system UI visibility after calling
        // setSystemBarsAppearance.
        assertEquals(appearance, controller.getSystemBarsAppearance());

        mViewRootImpl.setLayoutParams(new WindowManager.LayoutParams(), false);

        // Appearance must not be adjusted due to setting new LayoutParams.
        assertEquals(appearance, controller.getSystemBarsAppearance());
    }

    @UiThreadTest
    @Test
    public void adjustLayoutParamsForCompatibility_noAdjustBehavior() {
        final InsetsController controller = mViewRootImpl.getInsetsController();
        final WindowManager.LayoutParams attrs = mViewRootImpl.mWindowAttributes;
        final int behavior = BEHAVIOR_DEFAULT;
        controller.setSystemBarsBehavior(behavior);
        attrs.systemUiVisibility = SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        ViewRootImpl.adjustLayoutParamsForCompatibility(attrs,
                controller.getAppearanceControlled(),
                controller.isBehaviorControlled());

        // Behavior must not be adjusted due to legacy system UI visibility after calling
        // setSystemBarsBehavior.
        assertEquals(behavior, controller.getSystemBarsBehavior());

        mViewRootImpl.setLayoutParams(new WindowManager.LayoutParams(), false);

        // Behavior must not be adjusted due to setting new LayoutParams.
        assertEquals(behavior, controller.getSystemBarsBehavior());
    }

    /**
     * Ensure scroll capture request handles a ViewRootImpl with no view tree.
     */
    @Test
    public void requestScrollCapture_withoutContentRoot() {
        final CountDownLatch latch = new CountDownLatch(1);
        mViewRootImpl.handleScrollCaptureRequest(new IScrollCaptureResponseListener.Default() {
            @Override
            public void onScrollCaptureResponse(ScrollCaptureResponse response) {
                latch.countDown();
            }
        });
        try {
            if (latch.await(100, TimeUnit.MILLISECONDS)) {
                return; // pass
            }
        } catch (InterruptedException e) { /* ignore */ }
        fail("requestScrollCapture did not respond");
    }

    /**
     * Ensure scroll capture request handles a ViewRootImpl with no view tree.
     */
    @Test
    public void requestScrollCapture_timeout() {
        View view = new View(sContext);
        view.setScrollCaptureCallback(new TestScrollCaptureCallback()); // Does nothing
        sInstrumentation.runOnMainSync(() -> {
            WindowManager.LayoutParams wmlp =
                    new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
            // Set a fake token to bypass 'is your activity running' check
            wmlp.token = new Binder();
            view.setLayoutParams(wmlp);
            mViewRootImpl.setView(view, wmlp, null);
        });

        final CountDownLatch latch = new CountDownLatch(1);
        mViewRootImpl.setScrollCaptureRequestTimeout(100);
        mViewRootImpl.handleScrollCaptureRequest(new IScrollCaptureResponseListener.Default() {
            @Override
            public void onScrollCaptureResponse(ScrollCaptureResponse response) {
                latch.countDown();
            }
        });
        try {
            if (!latch.await(2500, TimeUnit.MILLISECONDS)) {
                fail("requestScrollCapture timeout did not occur");
            }
        } catch (InterruptedException e) { /* ignore */ }
    }

    @Test
    public void whenTouchModeChanges_viewRootIsNotified() throws Exception {
        mView = new View(sContext);
        attachViewToWindow(mView);
        ViewTreeObserver viewTreeObserver = mView.getRootView().getViewTreeObserver();
        CountDownLatch latch = new CountDownLatch(1);
        ViewTreeObserver.OnTouchModeChangeListener touchModeListener = (boolean inTouchMode) -> {
            assertWithMessage("addOnTouchModeChangeListener parameter").that(
                    inTouchMode).isFalse();
            latch.countDown();
        };
        viewTreeObserver.addOnTouchModeChangeListener(touchModeListener);

        try {
            mView.requestFocusFromTouch();

            assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue();
            assertThat(mView.isInTouchMode()).isFalse();
        } finally {
            viewTreeObserver.removeOnTouchModeChangeListener(touchModeListener);
        }
    }

    @Test
    public void enteringTouchMode_whenWindowIsFocused_nothingFocused_noChange() throws Throwable {
        sInstrumentation.setInTouchMode(false);
        setUpViewAndApplyFocusStates(/* windowFocused = */ true, /* viewFocused= */ false);

        assertThat(mView.hasFocus()).isFalse();

        sInstrumentation.setInTouchMode(true);
        waitForTouchMode(true);

        assertThat(mView.hasFocus()).isFalse();
    }

    @Test
    public void enteringTouchMode_whenWindowIsFocused_withFocusedItem_noChange() throws Throwable {
        sInstrumentation.setInTouchMode(false);
        setUpViewAndApplyFocusStates(/* windowFocused= */ true, /* viewFocused= */ true);

        assertThat(mView.hasFocus()).isTrue();

        sInstrumentation.setInTouchMode(true);
        waitForTouchMode(true);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    public void enteringTouchMode_whenWindowIsNotFocused_nothingFocused_noChange()
            throws Throwable {
        sInstrumentation.setInTouchMode(false);
        setUpViewAndApplyFocusStates(/* windowFocused= */ false, /* viewFocused= */ false);

        assertThat(mView.hasFocus()).isFalse();

        sInstrumentation.setInTouchMode(true);
        waitForTouchMode(true);

        assertThat(mView.hasFocus()).isFalse();
    }

    @Test
    public void enteringTouchMode_whenWindowIsNotFocused_withFocusedItem_noChange()
            throws Throwable {
        sInstrumentation.setInTouchMode(false);
        setUpViewAndApplyFocusStates(/* windowFocused= */ false, /* viewFocused= */ true);

        assertThat(mView.hasFocus()).isTrue();

        sInstrumentation.setInTouchMode(true);
        waitForTouchMode(true);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    public void leavingTouchMode_whenWindowIsFocused_nothingFocused_assignsDefaultFocus()
            throws Throwable {
        sInstrumentation.setInTouchMode(true);
        setUpViewAndApplyFocusStates(/* windowFocused = */ true, /* viewFocused= */ false);

        assertThat(mView.hasFocus()).isFalse();

        sInstrumentation.setInTouchMode(false);
        waitForTouchMode(false);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    public void leavingTouchMode_whenWindowIsFocused_withFocusedItem_noChange() throws Throwable {
        sInstrumentation.setInTouchMode(true);
        setUpViewAndApplyFocusStates(/* windowFocused= */ true, /* viewFocused= */ true);

        assertThat(mView.hasFocus()).isTrue();

        sInstrumentation.setInTouchMode(false);
        waitForTouchMode(false);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    public void leavingTouchMode_whenWindowIsNotFocused_withFocusedItem_noChange()
            throws Throwable {
        sInstrumentation.setInTouchMode(true);
        setUpViewAndApplyFocusStates(/* windowFocused= */ false, /* viewFocused= */ true);

        assertThat(mView.hasFocus()).isTrue();

        sInstrumentation.setInTouchMode(false);
        waitForTouchMode(false);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_DEFER_RESUME_FOCUS_IN_NON_FOCUSED_WINDOW)
    public void leavingTouchMode_whenWindowIsNotFocused_nothingFocused_noChange() throws Throwable {
        sInstrumentation.setInTouchMode(true);
        setUpViewAndApplyFocusStates(/* windowFocused = */ false, /* viewFocused= */ false);

        assertThat(mView.hasFocus()).isFalse();

        sInstrumentation.setInTouchMode(false);
        waitForTouchMode(false);

        assertThat(mView.hasFocus()).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_DEFER_RESUME_FOCUS_IN_NON_FOCUSED_WINDOW)
    public void leavingTouchMode_whenWindowIsNotFocused_nothingFocused_assignsDefaultFocus() throws
            Throwable {
        sInstrumentation.setInTouchMode(true);
        setUpViewAndApplyFocusStates(/* windowFocused= */ false, /* viewFocused= */ false);

        assertThat(mView.hasFocus()).isFalse();

        sInstrumentation.setInTouchMode(false);
        waitForTouchMode(false);

        assertThat(mView.hasFocus()).isTrue();
    }

    @Test
    public void whenDispatchFakeFocus_focusDoesNotPersist() throws Exception {
        mView = new View(sContext);
        attachViewToWindow(mView);
        mView.clearFocus();

        assertThat(mView.hasWindowFocus()).isFalse();

        mViewRootImpl = mView.getViewRootImpl();

        mViewRootImpl.dispatchCompatFakeFocus();
        assertThat(mView.hasWindowFocus()).isFalse();
    }

    @Test
    public void whenViewIsAttachedToWindow_getHostToken() {
        mView = new View(sContext);
        attachViewToWindow(mView);

        mViewRootImpl = mView.getViewRootImpl();

        assertThat(mViewRootImpl.getInputTransferToken()).isNotEqualTo(null);
    }

    /**
     * When window doesn't have focus, keys should be dropped.
     */
    @Test
    public void whenWindowDoesNotHaveFocus_keysAreDropped() {
        checkKeyEvent(() -> {
            mViewRootImpl.windowFocusChanged(false /*hasFocus*/, View.FOCUS_UNDEFINED);
        }, false /*shouldReceiveKey*/);
    }

    /**
     * When window has focus, keys should be received
     */
    @Test
    public void whenWindowHasFocus_keysAreReceived() {
        checkKeyEvent(() -> {
            mViewRootImpl.windowFocusChanged(true /*hasFocus*/, View.FOCUS_UNDEFINED);
        }, true /*shouldReceiveKey*/);
    }

    @Test
    public void windowFocusChanged_withDirection_requestsFocusInDirection() {
        final View[] views = new View[2];
        LinearLayout layout = new LinearLayout(sContext);
        sInstrumentation.runOnMainSync(() -> {
            views[0] = new View(sContext);
            views[0].setFocusable(true);
            views[0].setFocusableInTouchMode(true);
            views[0].setLayoutParams(new LinearLayout.LayoutParams(100, 100));
            views[1] = new View(sContext);
            views[1].setFocusable(true);
            views[1].setFocusableInTouchMode(true);
            views[1].setLayoutParams(new LinearLayout.LayoutParams(100, 100));
            layout.addView(views[0]);
            layout.addView(views[1]);
        });
        attachViewToWindow(layout);
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl = layout.getViewRootImpl();
            layout.clearFocus();
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.windowFocusChanged(true, View.FOCUS_FORWARD);
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            assertThat(views[0].isFocused()).isTrue();
        });
    }

    @Test
    public void windowFocusChanged_withBackwardDirection_requestsFocusInDirection() {
        final View[] views = new View[2];
        LinearLayout layout = new LinearLayout(sContext);
        sInstrumentation.runOnMainSync(() -> {
            views[0] = new View(sContext);
            views[0].setFocusable(true);
            views[0].setFocusableInTouchMode(true);
            views[0].setLayoutParams(new LinearLayout.LayoutParams(100, 100));
            views[1] = new View(sContext);
            views[1].setFocusable(true);
            views[1].setFocusableInTouchMode(true);
            views[1].setLayoutParams(new LinearLayout.LayoutParams(100, 100));
            layout.addView(views[0]);
            layout.addView(views[1]);
        });
        attachViewToWindow(layout);
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl = layout.getViewRootImpl();
            layout.clearFocus();
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.windowFocusChanged(true, View.FOCUS_BACKWARD);
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            assertThat(views[1].isFocused()).isTrue();
        });
    }

    /**
     * When window is in ambient mode, keys should be dropped
     */
    @Test
    public void whenWindowIsInAmbientMode_keysAreDropped() {
        checkKeyEvent(() -> {
            mViewRootImpl.setIsAmbientMode(true /*ambient*/);
        }, false /*shouldReceiveKey*/);
    }

    /**
     * When window is paused for transition, keys should be dropped
     */
    @Test
    public void whenWindowIsPausedForTransition_keysAreDropped() {
        checkKeyEvent(() -> {
            mViewRootImpl.setPausedForTransition(true /*paused*/);
        }, false /*shouldReceiveKey*/);
    }

    @Test
    public void relayoutOnWindowSizeChange() throws Throwable {
        mView = new View(sContext);
        attachViewToWindow(mView);

        final Configuration config = mView.getResources().getConfiguration();
        final MergedConfiguration mergedConfiguration = new MergedConfiguration(config, config);
        final ClientWindowFrames frames = new ClientWindowFrames();
        frames.frame.set(config.windowConfiguration.getBounds());
        frames.frame.scale(0.5f);
        frames.seq = SequenceUtils.getInitSeq() + 10;
        final Field fieldWindow = ViewRootImpl.class.getDeclaredField("mWindow");
        fieldWindow.setAccessible(true);
        final Field fieldRelayoutSeq = ViewRootImpl.class.getDeclaredField("mRelayoutSeq");
        fieldRelayoutSeq.setAccessible(true);
        final int initRelayoutSeq = fieldRelayoutSeq.getInt(mView.getViewRootImpl());
        final IWindow iWindow = (IWindow) fieldWindow.get(mView.getViewRootImpl());
        final WindowRelayoutResult layout = new WindowRelayoutResult(frames, mergedConfiguration,
                new InsetsState(), null /* insetControls */);
        iWindow.resized(layout, true /* reportDraw */, false /* forceLayout */,
                mView.getDisplay().getDisplayId(), false /* syncWithBuffers */,
                false /* dragResizing */);
        final int[] resizedRelayoutSeq = new int[1];
        runAfterDraw(() -> {
            try {
                resizedRelayoutSeq[0] = fieldRelayoutSeq.getInt(mView.getViewRootImpl());
            } catch (IllegalAccessException e) {
                resizedRelayoutSeq[0] = -1;
            }
        });
        waitForAfterDraw();

        assertWithMessage("Window size change must invoke relayoutWindow")
                .that(resizedRelayoutSeq[0]).isGreaterThan(initRelayoutSeq);
    }

    @UiThreadTest
    @Test
    public void playSoundEffect_wrongEffectId_throwException() {
        ViewRootImpl viewRootImpl = new ViewRootImpl(sContext,
                sContext.getDisplayNoVerify());
        View view = new View(sContext);
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(
                TYPE_APPLICATION_OVERLAY);
        layoutParams.token = new Binder();
        view.setLayoutParams(layoutParams);
        viewRootImpl.setView(view, layoutParams, /* panelParentView= */ null);

        assertThrows(IllegalArgumentException.class,
                () -> viewRootImpl.playSoundEffect(/* effectId= */ -1));
    }

    @UiThreadTest
    @Test
    public void playSoundEffect_wrongEffectId_touchFeedbackDisabled_doNothing() {
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.flags = Display.FLAG_TOUCH_FEEDBACK_DISABLED;
        Display display = new Display(DisplayManagerGlobal.getInstance(), /* displayId= */
                0, displayInfo, new DisplayAdjustments());
        ViewRootImpl viewRootImpl = new ViewRootImpl(sContext, display);
        View view = new View(sContext);
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(
                TYPE_APPLICATION_OVERLAY);
        layoutParams.token = new Binder();
        view.setLayoutParams(layoutParams);
        viewRootImpl.setView(view, layoutParams, /* panelParentView= */ null);

        viewRootImpl.playSoundEffect(/* effectId= */ -1);
    }

    @UiThreadTest
    @Test
    public void performHapticFeedback_touchFeedbackDisabled_doNothing() {
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.flags = Display.FLAG_TOUCH_FEEDBACK_DISABLED;
        Display display = new Display(DisplayManagerGlobal.getInstance(), /* displayId= */
                0, displayInfo, new DisplayAdjustments());
        ViewRootImpl viewRootImpl = new ViewRootImpl(sContext, display);

        boolean result = viewRootImpl.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK,
                VibrationAttributes.USAGE_UNKNOWN, FLAG_IGNORE_GLOBAL_SETTING, 0 /* privFlags */);

        assertThat(result).isFalse();
    }

    @UiThreadTest
    @Test
    public void performHapticFeedbackForInputDevice_touchFeedbackDisabled_doNothing() {
        DisplayInfo displayInfo = new DisplayInfo();
        displayInfo.flags = Display.FLAG_TOUCH_FEEDBACK_DISABLED;
        Display display = new Display(DisplayManagerGlobal.getInstance(), /* displayId= */
                0, displayInfo, new DisplayAdjustments());
        ViewRootImpl viewRootImpl = new ViewRootImpl(sContext, display);

        viewRootImpl.performHapticFeedbackForInputDevice(HapticFeedbackConstants.CONTEXT_CLICK,
                1 /* inputDeviceId */,  SOURCE_ROTARY_ENCODER /* inputSource */,
                FLAG_IGNORE_GLOBAL_SETTING, 0 /* privFlags */);
    }

    /**
     * Test the default values are properly set
     */
    @UiThreadTest
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_getDefaultValues() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        ViewRootImpl viewRootImpl = new ViewRootImpl(sContext,
                sContext.getDisplayNoVerify());
        assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                viewRootImpl.getLastPreferredFrameRateCategory());
        assertEquals(0, viewRootImpl.getLastPreferredFrameRate(), 0.1);
    }

    /**
     * Test the value of the frame rate cateogry based on the visibility of a view
     * Invsible: FRAME_RATE_CATEGORY_NO_PREFERENCE
     * Visible: FRAME_RATE_CATEGORY_NORMAL
     * Also, mIsFrameRateBoosting should be true when the visibility becomes visible
     */
    @Test
    @RequiresFlagsEnabled({FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY,
            FLAG_TOOLKIT_FRAME_RATE_BY_SIZE_READ_ONLY})
    public void votePreferredFrameRate_voteFrameRateCategory_visibility_bySize() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        ViewTreeObserver.OnDrawListener failIfDrawn = () -> fail("Should not draw invisible views");
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.INVISIBLE);
            mView.invalidate();
            mView.getViewTreeObserver().addOnDrawListener(failIfDrawn);
        });
        sInstrumentation.waitForIdleSync();
        mView.getViewTreeObserver().removeOnDrawListener(failIfDrawn);
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_HIGH;

        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.VISIBLE);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            assertTrue(mViewRootImpl.getIsFrameRateBoosting());
        });
    }

    /**
     * Test the value of the frame rate cateogry based on the size of a view.
     * The current threshold value is 7% of the screen size
     * <7%: FRAME_RATE_CATEGORY_LOW
     */
    @Test
    @RequiresFlagsEnabled({FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY,
            FLAG_TOOLKIT_FRAME_RATE_BY_SIZE_READ_ONLY})
    public void votePreferredFrameRate_voteFrameRateCategory_smallSize_bySize() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        wmlp.width = 1;
        wmlp.height = 1;

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_LOW;

        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test the value of the frame rate cateogry based on the size of a view.
     * The current threshold value is 7% of the screen size
     * >=7% : FRAME_RATE_CATEGORY_NORMAL
     */
    @Test
    @RequiresFlagsEnabled({FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY,
            FLAG_TOOLKIT_FRAME_RATE_BY_SIZE_READ_ONLY})
    public void votePreferredFrameRate_voteFrameRateCategory_normalSize_bySize() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            Display display = wm.getDefaultDisplay();
            DisplayMetrics metrics = new DisplayMetrics();
            display.getMetrics(metrics);
            wmlp.width = (int) (metrics.widthPixels * 0.9);
            wmlp.height = (int) (metrics.heightPixels * 0.9);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test the value of the frame rate cateogry based on the visibility of a view
     * Invsible: FRAME_RATE_CATEGORY_NO_PREFERENCE
     * Visible: FRAME_RATE_CATEGORY_HIGH
     * Also, mIsFrameRateBoosting should be true when the visibility becomes visible
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateCategory_visibility_defaultHigh()
            throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            DisplayMetrics metrics = sContext.getResources().getDisplayMetrics();
            wmlp.width = metrics.widthPixels / 2;
            wmlp.height = metrics.heightPixels / 2;
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();
        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        ViewTreeObserver.OnDrawListener failIfDrawn = () -> fail("Draw was not expected!");
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.INVISIBLE);
            mView.invalidate();
            mView.getViewTreeObserver().addOnDrawListener(failIfDrawn);
        });
        sInstrumentation.waitForIdleSync();
        sInstrumentation.runOnMainSync(
                () -> mView.getViewTreeObserver().removeOnDrawListener(failIfDrawn));

        int expectedHigh = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_HIGH;
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.VISIBLE);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expectedHigh,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            assertTrue(mViewRootImpl.getIsFrameRateBoosting());
        });

        waitForFrameRateCategoryToSettle(mView);

        int expectedNormal = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.VISIBLE);
            mView.invalidate();
            int expected = FRAME_RATE_CATEGORY_NORMAL;
            runAfterDraw(() -> assertEquals(expectedNormal,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test the value of the frame rate cateogry based on the size of a view.
     * The current threshold value is 7% of the screen size
     * <7%: FRAME_RATE_CATEGORY_NORMAL
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateCategory_smallSize_defaultHigh()
            throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        wmlp.width = 1;
        wmlp.height = 1;

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            int expected = hasNoArrSupport()
                    ? FRAME_RATE_CATEGORY_DEFAULT
                    : FRAME_RATE_CATEGORY_NORMAL;
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test the value of the frame rate cateogry based on the size of a view.
     * The current threshold value is 7% of the screen size
     * >=7% : FRAME_RATE_CATEGORY_HIGH
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateCategory_normalSize_defaultHigh()
            throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            Display display = wm.getDefaultDisplay();
            DisplayMetrics metrics = new DisplayMetrics();
            display.getMetrics(metrics);
            wmlp.width = (int) (metrics.widthPixels * 0.9);
            wmlp.height = (int) (metrics.heightPixels * 0.9);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test how values of the frame rate category are aggregated.
     * It should take the max value among all of the voted categories per frame.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateCategory_aggregate() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        sInstrumentation.runOnMainSync(() -> {
            assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                    mViewRootImpl.getPreferredFrameRateCategory());
        });

        // reset the frame rate category counts
        for (int i = 0; i < 5; i++) {
            sInstrumentation.runOnMainSync(() -> {
                mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
                mView.invalidate();
            });
            sInstrumentation.waitForIdleSync();
        }

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_LOW, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_LOW, mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_NORMAL, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_NORMAL, mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_HIGH_HINT, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_HIGH_HINT,
                    mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_HIGH, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_HIGH, mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_HIGH_HINT, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_HIGH, mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_NORMAL, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_HIGH, mViewRootImpl.getPreferredFrameRateCategory());
            mViewRootImpl.votePreferredFrameRateCategory(FRAME_RATE_CATEGORY_LOW, 0, null);
            assertEquals(FRAME_RATE_CATEGORY_HIGH, mViewRootImpl.getPreferredFrameRateCategory());
        });
    }

    /**
     * Test the accurate aggregation of frame rate values as follows:
     * 1. When values exceed 60Hz, select the maximum value.
     * 2. If frame rates are less than 60Hz and multiple frame rates are voted,
     * prioritize 60Hz..
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRate_aggregate() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        sInstrumentation.runOnMainSync(() -> {
            assertEquals(0, mViewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(mViewRootImpl.getFrameRateCompatibility(),
                    FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            assertFalse(mViewRootImpl.isFrameRateConflicted());
            mViewRootImpl.votePreferredFrameRate(24, FRAME_RATE_COMPATIBILITY_AT_LEAST);
            assertEquals(24, mViewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_AT_LEAST,
                    mViewRootImpl.getFrameRateCompatibility());
            assertFalse(mViewRootImpl.isFrameRateConflicted());

            mViewRootImpl.votePreferredFrameRate(30, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            assertEquals(30, mViewRootImpl.getPreferredFrameRate(), 0.1);
            // If there is a conflict, then set compatibility to
            // FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    mViewRootImpl.getFrameRateCompatibility());

            // Should be true since there is a conflict between 24 and 30.
            assertTrue(mViewRootImpl.isFrameRateConflicted());

            mView.invalidate();
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            assertFalse(mViewRootImpl.isFrameRateConflicted());
            mViewRootImpl.votePreferredFrameRate(60, FRAME_RATE_COMPATIBILITY_AT_LEAST);
            assertEquals(60, mViewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_AT_LEAST,
                    mViewRootImpl.getFrameRateCompatibility());

            assertFalse(mViewRootImpl.isFrameRateConflicted());
            mViewRootImpl.votePreferredFrameRate(120, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            assertEquals(120, mViewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    mViewRootImpl.getFrameRateCompatibility());
            // Should be false since 60 is a divisor of 120.
            assertFalse(mViewRootImpl.isFrameRateConflicted());
            mViewRootImpl.votePreferredFrameRate(60, FRAME_RATE_COMPATIBILITY_AT_LEAST);
            assertEquals(120, mViewRootImpl.getPreferredFrameRate(), 0.1);
            // compatibility should be remained the same (FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            // since the frame rate 60 is smaller than 120.
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    mViewRootImpl.getFrameRateCompatibility());
            // Should be false since 60 is a divisor of 120.
            assertFalse(mViewRootImpl.isFrameRateConflicted());
        });
    }

    /**
     * Override the frame rate category value with setRequestedFrameRate method.
     * This function can replace the existing frameRateCategory value and
     * submit your preferred choice to the ViewRootImpl.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRate_category() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        sInstrumentation.runOnMainSync(() -> {
            assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                    mViewRootImpl.getPreferredFrameRateCategory());
        });

        // reset the frame rate category counts
        for (int i = 0; i < 5; i++) {
            sInstrumentation.runOnMainSync(() -> {
                mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
                mView.invalidate();
            });
            sInstrumentation.waitForIdleSync();
        }

        waitForFrameRateCategoryToSettle(mView);

        int expectedLow = hasNoArrSupport()
                    ? FRAME_RATE_CATEGORY_DEFAULT
                    : FRAME_RATE_CATEGORY_LOW;
        sInstrumentation.runOnMainSync(() -> {
            mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_LOW);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expectedLow,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
        int expectedNormal = hasNoArrSupport()
                    ? FRAME_RATE_CATEGORY_DEFAULT
                    : FRAME_RATE_CATEGORY_NORMAL;
        sInstrumentation.runOnMainSync(() -> {
            mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NORMAL);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expectedNormal,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
        int expectedHigh = hasNoArrSupport()
                    ? FRAME_RATE_CATEGORY_DEFAULT
                    : FRAME_RATE_CATEGORY_HIGH;
        sInstrumentation.runOnMainSync(() -> {
            mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expectedHigh,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * When velocity of a View is not equal to 0, we call setFrameRateCategory with HIGH.
     * Also, we shouldn't call setFrameRate.
     */
    @Test
    @RequiresFlagsEnabled({FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY,
            FLAG_VIEW_VELOCITY_API})
    public void votePreferredFrameRate_voteFrameRateCategory_velocityToHigh() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        wmlp.width = 1;
        wmlp.height = 1;

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);

        sInstrumentation.runOnMainSync(() -> {
            assertEquals(0, mViewRootImpl.getPreferredFrameRate(), 0.1);
            mView.setFrameContentVelocity(100);
            mView.invalidate();
            runAfterDraw(() -> {
                int expected = hasNoArrSupport()
                        ? FRAME_RATE_CATEGORY_DEFAULT
                        : FRAME_RATE_CATEGORY_NORMAL;
                assertEquals(expected, mViewRootImpl.getLastPreferredFrameRateCategory());
                float expectedFrameRate = hasNoArrSupport() ? 0f : 60f;
                assertTrue(mViewRootImpl.getLastPreferredFrameRate() >= expectedFrameRate);
            });
        });
        waitForAfterDraw();
        sInstrumentation.waitForIdleSync();
    }

    /**
     * We should boost the frame rate if the value of mInsetsAnimationRunning is true.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_insetsAnimation() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            Display display = wm.getDefaultDisplay();
            DisplayMetrics metrics = new DisplayMetrics();
            display.getMetrics(metrics);
            wmlp.width = (int) (metrics.widthPixels * 0.9);
            wmlp.height = (int) (metrics.heightPixels * 0.9);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        ViewRootImpl viewRootImpl = mView.getViewRootImpl();
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            viewRootImpl.updateAnimatingTypes(Type.systemBars(), null /* statsToken */);
            mView.invalidate();
        });
        sInstrumentation.waitForIdleSync();

        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_HIGH;
        sInstrumentation.runOnMainSync(() -> {
            assertEquals(expected, viewRootImpl.getLastPreferredFrameRateCategory());
        });
    }


    /**
     * Test FrameRateBoostOnTouchEnabled API
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_frameRateBoostOnTouch() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();

        ViewRootImpl viewRootImpl = mView.getViewRootImpl();
        final WindowManager.LayoutParams attrs = viewRootImpl.mWindowAttributes;
        assertTrue(attrs.getFrameRateBoostOnTouchEnabled());
        assertEquals(attrs.getFrameRateBoostOnTouchEnabled(),
                viewRootImpl.getFrameRateBoostOnTouchEnabled());

        sInstrumentation.runOnMainSync(() -> {
            attrs.setFrameRateBoostOnTouchEnabled(false);
            viewRootImpl.setLayoutParams(attrs, false);
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            final WindowManager.LayoutParams newAttrs = viewRootImpl.mWindowAttributes;
            assertFalse(newAttrs.getFrameRateBoostOnTouchEnabled());
            assertEquals(newAttrs.getFrameRateBoostOnTouchEnabled(),
                    viewRootImpl.getFrameRateBoostOnTouchEnabled());
        });
    }

    /**
     * Test votePreferredFrameRate_voteFrameRateTimeOut
     * If no frame rate is voted in 100 milliseconds, the value of
     * mPreferredFrameRate should be set to 0.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateTimeOut() throws InterruptedException {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        final long delay = 200L;

        mView = new View(sContext);
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();
        ViewRootImpl viewRootImpl = mView.getViewRootImpl();

        sInstrumentation.runOnMainSync(() -> {
            assertEquals(0, viewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    viewRootImpl.getFrameRateCompatibility());
            assertFalse(viewRootImpl.isFrameRateConflicted());
            viewRootImpl.votePreferredFrameRate(24, FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            assertEquals(24, viewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    viewRootImpl.getFrameRateCompatibility());
            assertFalse(viewRootImpl.isFrameRateConflicted());
            mView.invalidate();
            assertEquals(24, viewRootImpl.getPreferredFrameRate(), 0.1);
            assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    viewRootImpl.getFrameRateCompatibility());
            assertFalse(viewRootImpl.isFrameRateConflicted());
        });

        Thread.sleep(delay);
        assertEquals(0, viewRootImpl.getPreferredFrameRate(), 0.1);
        assertEquals(FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                viewRootImpl.getFrameRateCompatibility());
        assertFalse(viewRootImpl.isFrameRateConflicted());
    }

    /**
     * A View should either vote a frame rate or a frame rate category instead of both.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_voteFrameRateOnly() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        float frameRate = 20;
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);
        int expectedNormal = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;

        sInstrumentation.runOnMainSync(() -> {
            assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                    mViewRootImpl.getPreferredFrameRateCategory());

            mView.setRequestedFrameRate(frameRate);
            mView.invalidate();
            runAfterDraw(() -> {
                assertEquals(expectedNormal, mViewRootImpl.getLastPreferredFrameRateCategory());
                float expectedFrameRate = hasNoArrSupport() ? 0f : frameRate;
                assertEquals(expectedFrameRate, mViewRootImpl.getLastPreferredFrameRate(), 0.1);
            });
        });
        waitForAfterDraw();

        // reset the frame rate category counts
        for (int i = 0; i < 5; i++) {
            sInstrumentation.runOnMainSync(() -> {
                mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
                mView.invalidate();
            });
            sInstrumentation.waitForIdleSync();
        }

        int expectedLow = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_LOW;
        sInstrumentation.runOnMainSync(() -> {
            mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_LOW);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expectedLow,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    /**
     * Test the logic of infrequent layer:
     * - NORMAL for infrequent update: FT2-FT1 > 100 && FT3-FT2 > 100.
     * - HIGH/NORMAL based on size for frequent update: (FT3-FT2) + (FT2 - FT1) < 100.
     * - otherwise, use the previous category value.
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_infrequentLayer_defaultHigh() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        final long delay = 200L;

        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            Display display = wm.getDefaultDisplay();
            DisplayMetrics metrics = new DisplayMetrics();
            display.getMetrics(metrics);
            wmlp.width = (int) (metrics.widthPixels * 0.9);
            wmlp.height = (int) (metrics.heightPixels * 0.9);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);

        // In transition from frequent update to infrequent update
        Thread.sleep(delay);
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // In transition from frequent update to infrequent update
        Thread.sleep(delay);
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });

        // Infrequent update
        Thread.sleep(delay);

        // The expected category is normal for intermittent.
        int intermittentExpected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;

        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(intermittentExpected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // When the View vote, it's still considered as intermittent update state
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(intermittentExpected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // Becomes frequent update state
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
    }

    @Test
    @RequiresFlagsEnabled({FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY,
            FLAG_TOOLKIT_FRAME_RATE_BY_SIZE_READ_ONLY})
    public void votePreferredFrameRate_infrequentLayer_smallView_voteForLow() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        final long delay = 200L;

        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        wmlp.width = 1;
        wmlp.height = 1;

        // The view is a small view, and it should vote for category low only.
        int expected = FRAME_RATE_CATEGORY_LOW;

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);

        // In transition from frequent update to infrequent update
        Thread.sleep(delay);
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // In transition from frequent update to infrequent update
        Thread.sleep(delay);
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });

        // Infrequent update
        Thread.sleep(delay);

        // The view is small, the expected category is still low for intermittent.
        int intermittentExpected = FRAME_RATE_CATEGORY_LOW;

        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(intermittentExpected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // When the View vote, it's still considered as intermittent update state
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(intermittentExpected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();

        // Becomes frequent update state
        sInstrumentation.runOnMainSync(() -> {
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
    }

    /**
     * Test the IsFrameRatePowerSavingsBalanced values are properly set
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_isFrameRatePowerSavingsBalanced() {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();

        ViewRootImpl viewRoot = mView.getViewRootImpl();
        final WindowManager.LayoutParams attrs = viewRoot.mWindowAttributes;
        assertTrue(attrs.isFrameRatePowerSavingsBalanced());
        assertEquals(attrs.isFrameRatePowerSavingsBalanced(),
                viewRoot.isFrameRatePowerSavingsBalanced());

        sInstrumentation.runOnMainSync(() -> {
            attrs.setFrameRatePowerSavingsBalanced(false);
            viewRoot.setLayoutParams(attrs, false);
        });
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            final WindowManager.LayoutParams newAttrs = viewRoot.mWindowAttributes;
            assertFalse(newAttrs.isFrameRatePowerSavingsBalanced());
            assertEquals(newAttrs.isFrameRatePowerSavingsBalanced(),
                    viewRoot.isFrameRatePowerSavingsBalanced());
        });
    }

    /**
     * Test the TextureView heuristic:
     * 1. Store the last 3 invalidates time - FT1, FT2, FT3.
     * 2. If FT2-FT1 > 15ms && FT3-FT2 > 15ms -> vote for NORMAL category
     */
    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_applyTextureViewHeuristic() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        final long delay = 30L;

        mView = new TextureView(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            Display display = wm.getDefaultDisplay();
            DisplayMetrics metrics = new DisplayMetrics();
            display.getMetrics(metrics);
            wmlp.width = (int) (metrics.widthPixels * 0.9);
            wmlp.height = (int) (metrics.heightPixels * 0.9);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();

        waitForFrameRateCategoryToSettle(mView);

        // reset the frame rate category counts
        for (int i = 0; i < 5; i++) {
            Thread.sleep(delay);
            sInstrumentation.runOnMainSync(() -> {
                mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
                mView.invalidate();
            });
            sInstrumentation.waitForIdleSync();
        }

        Thread.sleep(delay);
        int expected = hasNoArrSupport()
                ? FRAME_RATE_CATEGORY_DEFAULT
                : FRAME_RATE_CATEGORY_NORMAL;
        sInstrumentation.runOnMainSync(() -> {
            mView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
            mView.invalidate();
            runAfterDraw(() -> assertEquals(expected,
                    mViewRootImpl.getLastPreferredFrameRateCategory()));
        });
        waitForAfterDraw();
    }

    @Test
    @RequiresFlagsEnabled(FLAG_TOOLKIT_SET_FRAME_RATE_READ_ONLY)
    public void votePreferredFrameRate_resetWhenDestroyingSurface()
            throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(mView, wmlp);
        });
        sInstrumentation.waitForIdleSync();

        mViewRootImpl = mView.getViewRootImpl();

        waitForFrameRateCategoryToSettle(mView);

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.getView().setVisibility(View.INVISIBLE);
            mViewRootImpl.mSurface.release();
            mView.invalidate();
        });
        sInstrumentation.waitForIdleSync();

        assertEquals(false, mViewRootImpl.mSurface.isValid());
        assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                mViewRootImpl.getLastPreferredFrameRateCategory());
        assertEquals(FRAME_RATE_CATEGORY_DEFAULT,
                mViewRootImpl.getPreferredFrameRateCategory());
        assertEquals(0, mViewRootImpl.getLastPreferredFrameRate(), 0.1);
        assertEquals(0, mViewRootImpl.getPreferredFrameRate(), 0.1);
    }

    @Test
    public void votePreferredFrameRate_reset() throws Throwable {
        if (!ViewProperties.vrr_enabled().orElse(true)) {
            return;
        }
        mView = new View(sContext);
        double delta = 0.1;
        float pixelsPerSecond = 1000_000;
        attachViewToWindow(mView);
        sInstrumentation.waitForIdleSync();
        ViewRootImpl viewRoot = mView.getViewRootImpl();
        waitForFrameRateCategoryToSettle(mView);

        sInstrumentation.runOnMainSync(() -> {
            mView.setFrameContentVelocity(pixelsPerSecond);
            mView.invalidate();
            assertEquals(0, viewRoot.getPreferredFrameRate(), delta);
            assertEquals(0, viewRoot.getLastPreferredFrameRate(), delta);
            runAfterDraw(() -> {
                float expectedFrameRate = hasNoArrSupport() ? 0f : 120f;
                assertEquals(expectedFrameRate, viewRoot.getPreferredFrameRate(), delta);
                assertEquals(expectedFrameRate, viewRoot.getLastPreferredFrameRate(), delta);
            });
        });
        waitForAfterDraw();
    }

    @Test
    public void determineForceDarkType_systemLightMode_returnsNone() throws Exception {
        waitForSystemNightModeActivated(false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));

    }

    @Test
    public void determineForceDarkType_systemNightModeAndDisableForceInvertColor_returnsNone()
            throws Exception {
        waitForSystemNightModeActivated(true);

        enableForceInvertColor(false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));
    }

    @Test
    public void determineForceDarkType_isLightTheme_returnsForceInvertColorDark() throws Exception {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(true);

        setUpViewAttributes(/* isLightTheme= */ true, /* isForceDarkAllowed= */ false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType()
                        == ForceDarkType.FORCE_INVERT_COLOR_DARK));
    }

    @Test
    public void determineForceDarkType_isOverrideDefault_lightTheme_forceInverted()
            throws Exception {
        TestableContext testableContext = new TestableContext(sContext);
        final UiModeManager mockUiModeManager = mock(UiModeManager.class);
        when(mockUiModeManager.getForceInvertOverrideState()).thenReturn(
                UiModeManager.FORCE_INVERT_PACKAGE_ALLOWED);
        testableContext.addMockSystemService(Context.UI_MODE_SERVICE, mockUiModeManager);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(testableContext, testableContext.getDisplayNoVerify()));

        when(mockUiModeManager.getForceInvertState()).thenReturn(FORCE_INVERT_TYPE_DARK);
        when(mockUiModeManager.getNightMode()).thenReturn(MODE_NIGHT_YES);

        waitForSystemNightModeActivated(testableContext, true);

        setUpViewAttributes(testableContext, /* isLightTheme= */ true, /* isForceDarkAllowed= */
                false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType()
                        == ForceDarkType.FORCE_INVERT_COLOR_DARK));
    }

    @Test
    public void determineForceDarkType_isOverrideEnabled_lightTheme_forceInverted()
            throws Exception {
        TestableContext testableContext = new TestableContext(sContext);
        final UiModeManager mockUiModeManager = mock(UiModeManager.class);
        when(mockUiModeManager.getForceInvertOverrideState()).thenReturn(
                UiModeManager.FORCE_INVERT_PACKAGE_ALWAYS_ENABLE);
        testableContext.addMockSystemService(Context.UI_MODE_SERVICE, mockUiModeManager);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(testableContext, testableContext.getDisplayNoVerify()));

        when(mockUiModeManager.getForceInvertState()).thenReturn(FORCE_INVERT_TYPE_DARK);
        when(mockUiModeManager.getNightMode()).thenReturn(MODE_NIGHT_YES);

        waitForSystemNightModeActivated(testableContext, true);

        setUpViewAttributes(testableContext, /* isLightTheme= */ true, /* isForceDarkAllowed= */
                false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType()
                        == ForceDarkType.FORCE_INVERT_COLOR_DARK));
    }

    @Test
    public void determineForceDarkType_isOverrideEnabled_darkTheme_forceInverted()
            throws Exception {
        TestableContext testableContext = new TestableContext(sContext);
        final UiModeManager mockUiModeManager = mock(UiModeManager.class);
        when(mockUiModeManager.getForceInvertOverrideState()).thenReturn(
                UiModeManager.FORCE_INVERT_PACKAGE_ALWAYS_ENABLE);
        testableContext.addMockSystemService(Context.UI_MODE_SERVICE, mockUiModeManager);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(testableContext, testableContext.getDisplayNoVerify()));

        when(mockUiModeManager.getForceInvertState()).thenReturn(FORCE_INVERT_TYPE_DARK);
        when(mockUiModeManager.getNightMode()).thenReturn(MODE_NIGHT_YES);

        waitForSystemNightModeActivated(testableContext, true);

        setUpViewAttributes(testableContext, /* isLightTheme= */ false, /* isForceDarkAllowed= */
                false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType()
                        == ForceDarkType.FORCE_INVERT_COLOR_DARK));
    }

    @Test
    public void determineForceDarkType_isOverrideDisabled_lightTheme_returnsNone()
            throws Exception {
        TestableContext testableContext = new TestableContext(sContext);
        final UiModeManager mockUiModeManager = mock(UiModeManager.class);
        when(mockUiModeManager.getForceInvertOverrideState()).thenReturn(
                UiModeManager.FORCE_INVERT_PACKAGE_ALWAYS_DISABLE);
        testableContext.addMockSystemService(Context.UI_MODE_SERVICE, mockUiModeManager);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(testableContext, testableContext.getDisplayNoVerify()));

        when(mockUiModeManager.getForceInvertState()).thenReturn(FORCE_INVERT_TYPE_DARK);
        when(mockUiModeManager.getNightMode()).thenReturn(MODE_NIGHT_YES);

        waitForSystemNightModeActivated(testableContext, true);

        setUpViewAttributes(testableContext, /* isLightTheme= */ true, /* isForceDarkAllowed= */
                false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));
    }

    @Test
    public void determineForceDarkType_isOverrideDisabled_darkTheme_returnsNone()
            throws Exception {
        TestableContext testableContext = new TestableContext(sContext);
        final UiModeManager mockUiModeManager = mock(UiModeManager.class);
        when(mockUiModeManager.getForceInvertOverrideState()).thenReturn(
                UiModeManager.FORCE_INVERT_PACKAGE_ALWAYS_DISABLE);
        testableContext.addMockSystemService(Context.UI_MODE_SERVICE, mockUiModeManager);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(testableContext, testableContext.getDisplayNoVerify()));

        when(mockUiModeManager.getForceInvertState()).thenReturn(FORCE_INVERT_TYPE_DARK);
        when(mockUiModeManager.getNightMode()).thenReturn(MODE_NIGHT_YES);

        waitForSystemNightModeActivated(testableContext, true);

        setUpViewAttributes(testableContext, /* isLightTheme= */ false, /* isForceDarkAllowed= */
                false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));
    }

    @Test
    public void determineForceDarkType_notLightTheme_returnsNone() throws Exception {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(true);

        setUpViewAttributes(/* isLightTheme= */ false, /* isForceDarkAllowed= */ false);

        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));
    }

    @Test
    public void determineForceDarkType_forceInvertNotAllowed_returnsNone() throws Exception {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(true);
        setUpViewAttributes(/* isLightTheme= */ true, /* isForceDarkAllowed= */ false);

        // Make sure all other properties are set up to allow force invert dark
        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType()
                        == ForceDarkType.FORCE_INVERT_COLOR_DARK));

        // Explicitly disallow force invert dark
        mViewRootImpl.setForceInvertAllowed(false);

        // Ensure that the force dark type is now NONE
        TestUtils.waitUntil("Waiting for ForceDarkType to be ready",
                () -> (mViewRootImpl.determineForceDarkType() == ForceDarkType.NONE));
    }

    @Test
    public void forceInvertOffForceDarkOff_forceDarkModeDisabled() {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(false);

        // Set up view attributes
        setUpViewAttributes(
                /* isLightTheme= */ false,
                /* isForceDarkAllowed= */ false);

        assertThat(mViewRootImpl.determineForceDarkType()).isEqualTo(ForceDarkType.NONE);
    }

    @Test
    public void forceInvertOffForceDarkOn_forceDarkModeEnabled() {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(false);

        // Set up view attributes
        setUpViewAttributes(
                /* isLightTheme= */ true,
                /* isForceDarkAllowed= */ true);

        assertThat(mViewRootImpl.determineForceDarkType()).isEqualTo(ForceDarkType.FORCE_DARK);
    }

    @Test
    public void forceInvertOnForceDarkOn_forceDarkModeEnabled() {
        // Set up configurations for force invert color
        waitForSystemNightModeActivated(true);
        enableForceInvertColor(true);

        // Setup view attributes
        setUpViewAttributes(
                /* isLightTheme= */ true,
                /* isForceDarkAllowed= */ true);

        assertThat(mViewRootImpl.determineForceDarkType()).isEqualTo(ForceDarkType.FORCE_DARK);
    }

    @Test
    public void testASurfaceControl_createFromWindow() throws Throwable {
        mView = new View(sContext);
        attachViewToWindow(mView);
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.VISIBLE);
            mView.invalidate();
            runAfterDraw(()->{});
        });
        waitForAfterDraw();
        mViewRootImpl = mView.getViewRootImpl();
        Log.d(TAG, "mViewRootImpl.mSurface=" + mViewRootImpl.mSurface);
        assertTrue("Could not create ASurfaceControl from VRI surface",
                nativeCreateASurfaceControlFromSurface(mViewRootImpl.mSurface));
    }

    @Test
    public void testHandleInsetsControlChanged() {
        mView = new View(sContext);
        attachViewToWindow(mView);

        mViewRootImpl = mView.getViewRootImpl();
        final InsetsController controller = mViewRootImpl.getInsetsController();

        final InsetsState state0 = new InsetsState();
        final InsetsState state1 = new InsetsState();
        state0.setDisplayFrame(new Rect(0, 0, 500, 1000));
        state0.setSeq(getInitSeq() + 10000);
        state1.setDisplayFrame(new Rect(0, 0, 1500, 2000));
        state1.setSeq(getInitSeq() + 10001);
        final InsetsSourceControl.Array array = new InsetsSourceControl.Array();

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.handleInsetsControlChanged(state0, array);
            assertEquals(state0, controller.getLastDispatchedState());

            mViewRootImpl.handleInsetsControlChanged(state1, array);
            assertEquals(state1, controller.getLastDispatchedState());

            // Skip the stale value.
            mViewRootImpl.handleInsetsControlChanged(state0, array);
            assertEquals(state1, controller.getLastDispatchedState());
            assertNotEquals(state0, controller.getLastDispatchedState());
        });
    }

    @Test
    public void testAdjustAccessibilityFocusedBounds_largeEnoughBoundsAreUnchanged() {
        final int strokeWidth = sContext.getSystemService(AccessibilityManager.class)
                .getAccessibilityFocusStrokeWidth();
        final int left, top, width, height;
        left = top = 100;
        width = height = strokeWidth * 2;
        final Rect bounds = new Rect(left, top, left + width, top + height);
        final Rect originalBounds = new Rect(bounds);

        mViewRootImpl.adjustAccessibilityFocusedRectBoundsIfNeeded(bounds);

        assertThat(bounds).isEqualTo(originalBounds);
    }

    @Test
    public void testAdjustAccessibilityFocusedBounds_smallBoundsAreExpanded() {
        final int strokeWidth = sContext.getSystemService(AccessibilityManager.class)
                .getAccessibilityFocusStrokeWidth();
        final int left, top, width, height;
        left = top = 100;
        width = height = strokeWidth;
        final Rect bounds = new Rect(left, top, left + width, top + height);
        final Rect originalBounds = new Rect(bounds);

        mViewRootImpl.adjustAccessibilityFocusedRectBoundsIfNeeded(bounds);

        // Bounds should be centered on the same point, but expanded to at least strokeWidth * 2
        assertThat(bounds.centerX()).isEqualTo(originalBounds.centerX());
        assertThat(bounds.centerY()).isEqualTo(originalBounds.centerY());
        assertThat(bounds.width()).isAtLeast(strokeWidth * 2);
        assertThat(bounds.height()).isAtLeast(strokeWidth * 2);
    }

    @Test
    public void testOffThreadRendererViewsAccess() throws Throwable {
        mView = new View(sContext);
        attachViewToWindow(mView);
        AtomicInteger threadRunning = new AtomicInteger(1);
        View[] views = new View[10];
        for (int i = 0; i < 10; i++) {
            views[i] = new View(sContext);
        }
        Thread offThread = new Thread(() -> {
            while (threadRunning.get() > 0) {
                for (int i = 0; i < 10; i++) {
                    mViewRootImpl.addThreadedRendererView(views[i]);
                }
                for (int i = 0; i < 10; i++) {
                    mViewRootImpl.removeThreadedRendererView(views[i]);
                }
            }
        });
        offThread.start();
        try {
            for (int i = 0; i < 1000; i++) {
                sInstrumentation.runOnMainSync(() -> {
                    mView.invalidate();
                    runAfterDraw(() -> {
                    });
                });
                waitForAfterDraw();
            }
        } finally {
            threadRunning.set(0);
        }
    }

    @Test
    public void imeDispatchesBack_eventGoesToTopBackCallback() throws Exception {
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        final CountDownLatch latch = new CountDownLatch(1);
        mViewRootImpl.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, latch::countDown);

        KeyEvent downEvent = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl.dispatchKeyFromIme(downEvent));
        KeyEvent upEvent = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl.dispatchKeyFromIme(upEvent));

        assertTrue("OnBackInvokedCallback not called for IME back key event",
                latch.await(5, TimeUnit.SECONDS));
    }

    @Test
    @EnableFlags(Flags.FLAG_BACK_KEY_EVENT_TRACK_DOWN)
    public void backKey_upWithoutDown_doesNotInvokeTopBackCallback() throws Exception {
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        final CountDownLatch latch = new CountDownLatch(1);
        mViewRootImpl.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, latch::countDown);

        KeyEvent upEvent = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        sInstrumentation.runOnMainSync(() -> mViewRootImpl.dispatchKeyFromIme(upEvent));
        sInstrumentation.waitForIdleSync();

        assertEquals("OnBackInvokedCallback should not be called for orphaned UP event",
                1, latch.getCount());
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testSyncedAnimation_clearsCachedInsetsOnEnd() {
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        WindowInsetsAnimation anim = new WindowInsetsAnimation(Type.ime(), null, 0);
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.getInsetsController().onFrameChanged(new Rect(0, 0, 1000, 2000));
            mViewRootImpl.dispatchWindowInsetsAnimationPrepare(anim,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);

            WindowInsetsAnimation.Bounds bounds = new WindowInsetsAnimation.Bounds(
                    Insets.NONE, Insets.of(0, 0, 0, 800));
            mViewRootImpl.dispatchWindowInsetsAnimationStart(anim,
                    bounds,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);

            // 1. Dispatch progress with a stale intermediate value of 800
            WindowInsets mockProgressInsets = new WindowInsets.Builder()
                    .setInsets(Type.ime(), Insets.of(0, 0, 0, 800))
                    .build();
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    mockProgressInsets,
                    new InsetsState(),
                    List.of(anim),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);

            // 2. Simulate the server updating the true InsetsState to 1000 during the animation
            InsetsState state = new InsetsState();
            state.getOrCreateSource(InsetsSource.ID_IME, Type.ime())
                    .setVisible(true)
                    .setFrame(0, 1000, 1000, 2000); // 1000 pixels tall at the bottom
            mViewRootImpl.getInsetsController().onStateChanged(state);

            // 3. End the animation in the same block so no traversal happens yet
            mViewRootImpl.dispatchWindowInsetsAnimationEnd(anim,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);
        });

        // 4. Wait for the traversal
        sInstrumentation.waitForIdleSync();

        sInstrumentation.runOnMainSync(() -> {
            WindowInsets insets = mView.getRootWindowInsets();
            assertNotNull(insets);

            // 5. If the cache was cleared, we should get the true state (1000).
            // If the bug is present, we will get the stale progress state (800).
            assertEquals("View should receive the true insets state after animation ends",
                    Insets.of(0, 0, 0, 1000), insets.getInsets(Type.ime()));
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testSyncedWindowInsetsAnimationCount_cancellation() {
        final JankTracker mockJankTracker = mock(JankTracker.class);
        mView = new View(sContext) {
            @Override
            public JankTracker getJankTracker() {
                return mockJankTracker;
            }
        };
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        WindowInsetsAnimation anim = new WindowInsetsAnimation(Type.ime(), null, 0);

        sInstrumentation.runOnMainSync(() -> {
            // 1. Prepare the synced animation.
            mViewRootImpl.dispatchWindowInsetsAnimationPrepare(anim,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);

            // Verify that JankTracker was notified that animation started.
            verify(mockJankTracker).updateUiState(
                    eq(AppJankStats.WIDGET_CATEGORY_KEYBOARD),
                    anyString(),
                    eq(AppJankStats.WIDGET_STATE_NONE),
                    eq(AppJankStats.WIDGET_STATE_ANIMATING));

            // 2. End the animation before starting it (simulating cancellation).
            mViewRootImpl.dispatchWindowInsetsAnimationEnd(anim,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);

            // Verify that JankTracker was notified that animation ended.
            verify(mockJankTracker).updateUiState(
                    eq(AppJankStats.WIDGET_CATEGORY_KEYBOARD),
                    anyString(),
                    eq(AppJankStats.WIDGET_STATE_ANIMATING),
                    eq(AppJankStats.WIDGET_STATE_NONE));
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testWindowInsetsProgress_emptyListNotDispatched() {
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();

        final AtomicBoolean progressDispatched = new AtomicBoolean(false);
        mView.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP) {
            @Override
            public WindowInsets onProgress(WindowInsets insets,
                    List<WindowInsetsAnimation> runningAnimations) {
                progressDispatched.set(true);
                return insets;
            }
        });

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationPrepare(
                    new WindowInsetsAnimation(Type.statusBars(), null, 0),
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    true /* hasAnimationCallback */);

            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    new WindowInsets.Builder().build(),
                    new InsetsState(),
                    Collections.emptyList(),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    true /* hasAnimationCallback */,
                    0 /* hidingTypes */);
        });

        assertFalse("Progress should not be dispatched if runningAnimations is empty",
                progressDispatched.get());
    }

    @Test
    @EnableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testDispatchesApplyInsetsDuringAnimationProgress_conditions() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());

        // 1. Setup ViewRootImpl and InsetsController
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        // 1. All conditions met (no ongoing user animation etc)
        assertTrue(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());

        // 2. User animation ongoing
        WindowInsetsAnimation anim = new WindowInsetsAnimation(Type.statusBars(), null, 0);
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationPrepare(anim,
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);
            mViewRootImpl.dispatchWindowInsetsAnimationStart(anim,
                    new WindowInsetsAnimation.Bounds(Insets.NONE, Insets.NONE),
                    false /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    new WindowInsets.Builder().build(),
                    new InsetsState(),
                    List.of(anim),
                    true /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);
        });
        assertFalse(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());

        // End existing animation to clear the latch
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationEnd(anim,
                    true /* isUserAnimation */,
                    false /* isResizeAnimation */,
                    false /* hasAnimationCallback */);
        });

        // Predictive back user animation ongoing (but does not count as such) -> should still
        // dispatch synced insets
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    new WindowInsets.Builder().build(),
                    new InsetsState(),
                    List.of(anim),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);
        });
        assertTrue(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());

        // 3. usesSyncedInsetsAnimationByDefault is false
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(false);
        assertFalse(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());
    }

    @Test
    @EnableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    @DisableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testDispatchesApplyInsetsDuringAnimationProgress_flagDisabled() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());
        assertFalse(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());
    }

    @Test
    @DisableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    public void testDispatchesApplyInsetsDuringAnimationProgress_compatChangeRuleDisabled() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());
        assertFalse(mViewRootImpl.dispatchesApplyInsetsDuringAnimationProgress());
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    @EnableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    public void testWindowInsetsDispatch_duringAnimation() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        final WindowInsets animatingInsets = new WindowInsets.Builder()
                .setSystemWindowInsets(Insets.of(0, 0, 0, 50))
                .build();

        AtomicReference<WindowInsets> actualInsets = new AtomicReference<>();
        mView.setOnApplyWindowInsetsListener((v, insets) -> {
            actualInsets.set(insets);
            return insets;
        });

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    animatingInsets,
                    new InsetsState(),
                    Collections.emptyList(),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);
            mViewRootImpl.dispatchApplyInsets(mView);
        });

        assertNotNull(actualInsets.get());
        assertEquals(animatingInsets, actualInsets.get());
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    @EnableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    public void testVisibleInsets_duringAnimation() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());

        final Insets expectedVisibleInsets = Insets.of(10, 20, 30, 40);

        // 1. Setup ViewRootImpl and InsetsController
        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        // 2. Mock the InsetsState object passed to the method
        // InsetsController.calculateVisibleInsets delegates to state.calculateVisibleInsets
        final InsetsState state = mock(InsetsState.class);
        doReturn(expectedVisibleInsets).when(state).calculateVisibleInsets(
                any(), any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());

        Rect before = new Rect();
        mView.getWindowVisibleDisplayFrame(before);

        // 3. Trigger dispatchWindowInsetsAnimationProgress with the mocked state
        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    new WindowInsets.Builder().build(),
                    state,
                    Collections.emptyList(),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);
        });

        Rect after = new Rect();
        mView.getWindowVisibleDisplayFrame(after);

        // 4. Verify mAttachInfo.mVisibleInsets was updated correctly
        Rect visibleInsets = new Rect(
                after.left - before.left,
                after.top - before.top,
                before.right - after.right,
                before.bottom - after.bottom
        );
        assertEquals(expectedVisibleInsets.toRect(), visibleInsets);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYNCED_INSETS_ANIMATION)
    @EnableCompatChanges({ActivityInfo.ENABLE_SYNCHRONIZED_INSETS_ANIMATION})
    public void testPredictiveBackInsetsDispatch_duringAnimation() {
        assumeTrue("Synced Insets Animation is not supported on this device",
                ActivityManager.isHighEndGfx());

        mView = new View(sContext);
        attachViewToWindow(mView);
        mViewRootImpl = mView.getViewRootImpl();
        mViewRootImpl.setUsesSyncedInsetsAnimationByDefault(true);

        final WindowInsets animatingInsets = new WindowInsets.Builder()
                .setSystemWindowInsets(Insets.of(0, 0, 0, 50))
                .build();

        AtomicReference<WindowInsets> actualInsets = new AtomicReference<>();
        mView.setOnApplyWindowInsetsListener((v, insets) -> {
            actualInsets.set(insets);
            return insets;
        });

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.dispatchWindowInsetsAnimationProgress(
                    animatingInsets,
                    new InsetsState(),
                    Collections.emptyList(),
                    false /* hasUserAnimation */,
                    false /* hasResizeAnimation */,
                    false /* hasAnimationCallback */,
                    0 /* hidingTypes */);
            mViewRootImpl.dispatchApplyInsets(mView);
        });

        assertNotNull(actualInsets.get());
        assertEquals(animatingInsets, actualInsets.get());
    }

    @Test
    @UiThreadTest
    public void dieFromSCVH_callsImeFocusControllerOnWindowDismissed() throws Exception {
        final ImeFocusController.InputMethodManagerDelegate mockDelegate =
                mock(ImeFocusController.InputMethodManagerDelegate.class);

        final SurfaceControlViewHost scv =
                new SurfaceControlViewHost(sContext, sContext.getDisplayNoVerify(), new Binder());
        final ViewRootImpl viewRootImpl = scv.getViewRoot();
        viewRootImpl.getImeFocusController().setImmDelegate(mockDelegate);

        scv.release();

        verify(mockDelegate).onWindowDismissed(viewRootImpl);
    }

    private void setUpViewAndApplyFocusStates(boolean windowFocused, boolean viewFocused)
            throws Throwable {
        mView = new View(sContext);
        mView.setFocusableInTouchMode(true);
        mView.setFocusable(true);
        attachViewToWindow(mView);
        sInstrumentation.runOnMainSync(() -> {
            mView.setVisibility(View.VISIBLE);
            mView.layout(0, 0, 100, 100);
            mView.invalidate();
            runAfterDraw(() -> {
            });
        });
        waitForAfterDraw();
        mViewRootImpl = mView.getViewRootImpl();

        waitForWindowFocus(true);

        sInstrumentation.runOnMainSync(() -> {
            mViewRootImpl.windowFocusChanged(windowFocused, View.FOCUS_UNDEFINED);
        });
        waitForWindowFocus(windowFocused);

        sInstrumentation.runOnMainSync(() -> {
            if (viewFocused) {
                mView.requestFocus();
            } else {
                mView.clearFocusInternal(null, true, false);
            }
        });
        sInstrumentation.runOnMainSync(() -> {});
    }

    static class InputView extends View {
        private final BlockingQueue<InputEvent> mEvents = new LinkedBlockingQueue<>();
        private final BlockingQueueEventVerifier mVerifier =
                new BlockingQueueEventVerifier(mEvents);

        InputView(Context context) {
            super(context);
        }

        @Override
        public boolean dispatchKeyEventPreIme(KeyEvent event) {
            mEvents.add(event.copy());
            return true /*handled*/;
        }

        public void assertReceivedKey(Matcher<KeyEvent> matcher) {
            mVerifier.assertReceivedKey(matcher);
        }

        public void assertNoEvents() {
            mVerifier.assertNoEvents();
        }
    }

    /**
     * Create a new view, and add it to window manager.
     * Run the precondition 'setup'.
     * Next, inject an event into this view, and check whether it is received.
     */
    private void checkKeyEvent(Runnable setup, boolean shouldReceiveKey) {
        final InputView view = new InputView(sContext);
        mView = view;

        attachViewToWindow(view);

        mViewRootImpl = view.getViewRootImpl();
        sInstrumentation.runOnMainSync(setup);
        sInstrumentation.waitForIdleSync();

        // Inject a key event, and wait for it to be processed
        sInstrumentation.runOnMainSync(() -> {
            KeyEvent event = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A);
            mViewRootImpl.dispatchInputEvent(event);
        });
        sInstrumentation.waitForIdleSync();
        if (shouldReceiveKey) {
            view.assertReceivedKey(withKeyCode(KeyEvent.KEYCODE_A));
        } else {
            view.assertNoEvents();
        }
    }

    private void attachViewToWindow(View view) {
        WindowManager.LayoutParams wmlp = new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
        wmlp.token = new Binder(); // Set a fake token to bypass 'is your activity running' check
        wmlp.setCanChangeGlobalTouchMode(true);

        sInstrumentation.runOnMainSync(() -> {
            WindowManager wm = sContext.getSystemService(WindowManager.class);
            wm.addView(view, wmlp);
        });
        sInstrumentation.waitForIdleSync();
    }

    private void runAfterDraw(@NonNull Runnable runnable) {
        mAfterDrawLatch = new CountDownLatch(1);
        ViewTreeObserver.OnDrawListener listener = new ViewTreeObserver.OnDrawListener() {
            @Override
            public void onDraw() {
                mView.getHandler().postAtFrontOfQueue(() -> {
                    mView.getViewTreeObserver().removeOnDrawListener(this);
                    try {
                        runnable.run();
                    } catch (Throwable t) {
                        mAfterDrawThrowable = t;
                    }
                    mAfterDrawLatch.countDown();
                });
            }
        };
        mView.getViewTreeObserver().addOnDrawListener(listener);
    }

    private void waitForAfterDraw() throws Throwable {
        assertTrue(mAfterDrawLatch.await(1, TimeUnit.SECONDS));
        if (mAfterDrawThrowable != null) {
            throw mAfterDrawThrowable;
        }
    }
    private void waitForTouchMode(boolean expected) throws Throwable {
        final AtomicReference<Boolean> result = new AtomicReference<>();
        PollingCheck.waitFor(2000, () -> {
            sInstrumentation.runOnMainSync(() -> {
                result.set(mView.isInTouchMode() == expected);
            });
            return result.get();
        });
    }
    private void waitForWindowFocus(boolean expected) throws Throwable {
        final AtomicReference<Boolean> result = new AtomicReference<>();
        PollingCheck.waitFor(2000, () -> {
            sInstrumentation.runOnMainSync(() -> {
                result.set(mView.hasWindowFocus() == expected);
            });
            return result.get();
        });
    }



    private void waitForFrameRateCategoryToSettle(View view) throws Throwable {
        for (int i = 0; i < 5 || mViewRootImpl.getIsFrameRateBoosting(); i++) {
            final CountDownLatch drawLatch = new CountDownLatch(1);

            // Now that it is small, any invalidation should have a normal category
            ViewTreeObserver.OnDrawListener listener = drawLatch::countDown;

            sInstrumentation.runOnMainSync(() -> {
                view.invalidate();
                view.getViewTreeObserver().addOnDrawListener(listener);
            });

            assertTrue(drawLatch.await(1, TimeUnit.SECONDS));
            sInstrumentation.runOnMainSync(
                    () -> view.getViewTreeObserver().removeOnDrawListener(listener));
        }
    }

    private void waitForSystemNightModeActivated(boolean active) {
        waitForSystemNightModeActivated(sContext, active);
    }

    private void waitForSystemNightModeActivated(Context context, boolean active) {
        ShellIdentityUtils.invokeWithShellPermissions(() ->
                sInstrumentation.runOnMainSync(() -> {
                    var uiModeManager = context.getSystemService(UiModeManager.class);
                    uiModeManager.setNightModeActivated(active);
                }));
        sInstrumentation.waitForIdleSync();
    }

    private void enableForceInvertColor(boolean enabled) {
        enableForceInvertColor(sContext, enabled);
    }

    private void enableForceInvertColor(Context context, boolean enabled) {
        ShellIdentityUtils.invokeWithShellPermissions(() -> {
            Settings.Secure.putInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_FORCE_INVERT_COLOR_ENABLED,
                    enabled ? 1 : 0
            );
        });
    }

    private void setUpViewAttributes(boolean isLightTheme, boolean isForceDarkAllowed) {
        setUpViewAttributes(sContext, isLightTheme, isForceDarkAllowed);
    }

    private boolean hasNoArrSupport() {
        return toolkitDisableCategoryOnMrr() && !mViewRootImpl.getHasArrSupport();
    }

    private void setUpViewAttributes(Context context, boolean isLightTheme,
            boolean isForceDarkAllowed) {
        ShellIdentityUtils.invokeWithShellPermissions(() -> {
            int themeId;
            if (isForceDarkAllowed) {
                if (isLightTheme) {
                    themeId = R.style.ForceDarkAllowed_Light;
                } else {
                    themeId = R.style.ForceDarkAllowed_Dark;
                }
            } else {
                if (isLightTheme) {
                    themeId = R.style.ForceDarkAllowedFalse_Light;
                } else {
                    themeId = R.style.ForceDarkAllowedFalse_Dark;
                }
            }
            context.setTheme(themeId);
        });

        sInstrumentation.runOnMainSync(() -> {
            View view = new View(context);
            WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(
                    TYPE_APPLICATION_OVERLAY);
            layoutParams.token = new Binder();
            view.setLayoutParams(layoutParams);
            mViewRootImpl.setView(view, layoutParams, /* panelParentView= */ null);
            mViewRootImpl.updateConfiguration(context.getDisplayNoVerify().getDisplayId());
        });
    }

    /**
     * Tests that the checkThreadCompat method proceeds on the wrong thread when the {@link
     * ViewRootImpl#ENFORCE_THREAD_CHECKS_ON_VIEW_ROOT_IMPL_APIS} ChangeId is disabled.
     */
    @Test
    @DisableCompatChanges(ENFORCE_THREAD_CHECKS_ON_VIEW_ROOT_IMPL_APIS)
    public void
            checkThreadCompat_whenCalledFromWrongThread_andChangeIsDisabled_doesNotThrow()
                    throws Exception {
        checkThreadCompat(false);
    }

    /**
     * Tests that the checkThreadCompat method throws an exception when the
     * {@link ViewRootImpl#ENFORCE_THREAD_CHECKS_ON_VIEW_ROOT_IMPL_APIS} ChangeId is enabled.
     */
    @Test
    @EnableCompatChanges(ENFORCE_THREAD_CHECKS_ON_VIEW_ROOT_IMPL_APIS)
    public void checkThreadCompat_whenCalledFromWrongThread_andChangeIsEnabled_throwsException()
            throws Exception {
        checkThreadCompat(true);
    }

    private void checkThreadCompat(boolean expectException) throws Exception {
        final AtomicReference<ViewRootImpl> viewRootRef = new AtomicReference<>();
        sInstrumentation.runOnMainSync(() -> {
            Display display = sContext.getSystemService(DisplayManager.class).getDisplay(
                    Display.DEFAULT_DISPLAY);
            viewRootRef.set(new ViewRootImpl(sContext, display));
        });
        ViewRootImpl viewRootImpl = viewRootRef.get();

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Throwable> thrown = new AtomicReference<>();

        new Thread(() -> {
            try {
                // setActivityConfigCallback calls checkThreadCompat but does not call checkThread,
                // so it allows us to test the checkThreadCompat behavior in isolation.
                viewRootImpl.setActivityConfigCallback(null);
            } catch (Throwable e) {
                thrown.set(e);
            } finally {
                latch.countDown();
            }
        }).start();

        assertTrue(latch.await(5, TimeUnit.SECONDS));

        if (expectException) {
            assertThat(thrown.get())
                    .isInstanceOf(ViewRootImpl.CalledFromWrongThreadException.class);
        } else {
            assertThat(thrown.get()).isNull();
        }
    }

    @Test
    public void isContentCaptureReallyEnabled_version1Disabled_returnsFalse() {
        ContentCaptureOptions options = new ContentCaptureOptions(
                1, 0, 0, 0, 0, false, android.view.contentcapture.ContentCaptureSession.VERSION_2,
                new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());
        ContextWrapper contextWrapper = new ContextWrapper(sContext) {
            @Override
            public ContentCaptureOptions getContentCaptureOptions() {
                return options;
            }
        };

        sInstrumentation.runOnMainSync(() -> mViewRootImpl =
                new ViewRootImpl(contextWrapper, sContext.getDisplayNoVerify()));

        assertThat(mViewRootImpl.isContentCaptureEnabled()).isFalse();
    }

    @UiThreadTest
    @Test
    @RequiresFlagsEnabled(FLAG_CLEANUP_INITIAL_TOUCH_BOOST_ON_DETACH)
    public void initialTouchBoostClearedOnDetach() throws Exception {
        Field field = ViewRootImpl.class.getDeclaredField("MSG_INITIAL_TOUCH_BOOST_TIMEOUT");
        field.setAccessible(true);
        int msgId = field.getInt(null);

        // Access mHandler via reflection
        Field handlerField = ViewRootImpl.class.getDeclaredField("mHandler");
        handlerField.setAccessible(true);
        android.os.Handler handler = (android.os.Handler) handlerField.get(mViewRootImpl);

        try {
            handler.sendEmptyMessageDelayed(msgId, 10000);
            assertTrue(handler.hasMessages(msgId));

            // Invoke doDie() via reflection
            java.lang.reflect.Method doDieMethod = ViewRootImpl.class.getDeclaredMethod("doDie");
            doDieMethod.setAccessible(true);
            doDieMethod.invoke(mViewRootImpl);

            assertFalse(handler.hasMessages(msgId));
        } finally {
            // Explicit cleanup to ensure the message is cleared even if the test fails
            handler.removeMessages(msgId);
        }
    }

    @Test
    public void testTraversalBarrierStress() throws Exception {

        Field enforceField = ViewRootImpl.class.getDeclaredField("mEnforceThreadChecksCompat");
        enforceField.setAccessible(true);
        enforceField.set(mViewRootImpl, false);

        Method scheduleMethod = ViewRootImpl.class.getDeclaredMethod("scheduleTraversals");
        scheduleMethod.setAccessible(true);

        Method unscheduleMethod = ViewRootImpl.class.getDeclaredMethod("unscheduleTraversals");
        unscheduleMethod.setAccessible(true);

        Method doTraversalMethod = ViewRootImpl.class.getDeclaredMethod("doTraversal", long.class);
        doTraversalMethod.setAccessible(true);

        // Note: You can set a higher iteration count (e.g. 100,000) to make this stress test
        // more exhaustive for manual verification.
        final int iterations = 1000;
        final AtomicBoolean running = new AtomicBoolean(true);
        final CountDownLatch latch = new CountDownLatch(2);
        final AtomicInteger failures = new AtomicInteger(0);

        Thread schedulingThread = new Thread(() -> {
            try {
                for (int i = 0; i < iterations && running.get(); i++) {
                    scheduleMethod.invoke(mViewRootImpl);
                    Thread.yield();
                }
            } catch (Throwable e) {
                Log.e(TAG, "Error/Exception in scheduling thread", e);
                failures.incrementAndGet();
            } finally {
                latch.countDown();
            }
        });

        Thread traversalThread = new Thread(() -> {
            try {
                for (int i = 0; i < iterations && running.get(); i++) {
                    doTraversalMethod.invoke(mViewRootImpl, 0L);
                    if (i % 2 == 0) {
                        unscheduleMethod.invoke(mViewRootImpl);
                    }
                    Thread.yield();
                }
            } catch (Throwable e) {
                Log.e(TAG, "Error/Exception in traversal thread", e);
                failures.incrementAndGet();
            } finally {
                latch.countDown();
            }
        });

        schedulingThread.start();
        traversalThread.start();

        boolean finished = latch.await(30, TimeUnit.SECONDS);
        running.set(false);

        schedulingThread.join();
        traversalThread.join();

        assertTrue("Threads did not finish in time", finished);
        assertEquals("Exceptions occurred during test", 0, failures.get());

        {
            Field stateField = ViewRootImpl.class.getDeclaredField("mTraversalState");
            stateField.setAccessible(true);

            unscheduleMethod.invoke(mViewRootImpl);

            long stateVal = ((AtomicLong) stateField.get(mViewRootImpl)).get();

            Method isUnsetMethod = ViewRootImpl.class.getDeclaredMethod("isUnset", long.class);
            isUnsetMethod.setAccessible(true);
            boolean isUnset = (boolean) isUnsetMethod.invoke(null, stateVal);

            assertTrue("State machine is stuck in non-unset state: " + stateVal, isUnset);
        }
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_PREVENT_LOCALLY_MANAGED_WINDOW_CONFIG_LEAK)
    public void testPerformConfigurationChange_locallyManaged_doesNotTriggerCallbacks() {
        boolean[] callbackTriggered = new boolean[1];
        ViewRootImpl.ConfigChangedCallback callback = globalConfig -> callbackTriggered[0] = true;

        ViewRootImpl[] viewRoot = new ViewRootImpl[1];

        sInstrumentation.runOnMainSync(() -> {
            ViewRootImpl.addConfigCallback(callback);
            // Create a ViewRootImpl with a WindowlessWindowLayout
            viewRoot[0] = new ViewRootImpl(sContext, sContext.getDisplayNoVerify(),
                    WindowManagerGlobal.getWindowSession(), new WindowlessWindowLayout());
        });

        try {
            // Force a configuration change with a newer sequence number to bypass seq checks
            Configuration newConfig = new Configuration();
            newConfig.setToDefaults();
            newConfig.fontScale = 2.0f;
            newConfig.seq = 99999;

            sInstrumentation.runOnMainSync(() -> viewRoot[0].requestUpdateConfiguration(newConfig));

            // Wait for the handler to process the message
            sInstrumentation.waitForIdleSync();

            assertFalse(
                    "Callback should not be triggered for locally managed windows!",
                    callbackTriggered[0]);
        } finally {
            sInstrumentation.runOnMainSync(() -> ViewRootImpl.removeConfigCallback(callback));
        }
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_HW_ROTARY_NAVIGATION)
    public void testRotaryFocusNavigation_exitsTouchModeFirst() throws Throwable {
        final Context context = sContext;
        ViewConfiguration mockConfig = mock(ViewConfiguration.class);
        when(mockConfig.isFocusNavigationEnabled(anyInt(), anyInt(), anyInt())).thenReturn(true);
        // Set accumulation threshold to "1".
        when(mockConfig.getFocusTraversalThreshold(anyInt(), anyInt(), anyInt())).thenReturn(1);
        ViewConfiguration.setInstanceForTesting(context, mockConfig);
        try {
            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            final View view1 = new View(context);
            view1.setFocusable(true);
            final View view2 = new View(context);
            view2.setFocusable(true);
            layout.addView(view1, new LinearLayout.LayoutParams(100, 100));
            layout.addView(view2, new LinearLayout.LayoutParams(100, 100));

            mView = layout;
            attachViewToWindow(layout);
            waitForWindowFocus(true);
            final ViewRootImpl vri = layout.getViewRootImpl();
            // Start with touch mode.
            sInstrumentation.setInTouchMode(true);
            waitForTouchMode(true);

            sInstrumentation.runOnMainSync(() -> {
                view1.setFocusableInTouchMode(true);
                view2.setFocusableInTouchMode(true);
                vri.windowFocusChanged(true);
                view1.requestFocus();
                layout.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
                layout.layout(0, 0, 200, 200);
            });
            sInstrumentation.waitForIdleSync();
            assertTrue("view1 should be focused", view1.isFocused());
            assertTrue("Should start in touch mode", view1.isInTouchMode());

            // First event: should exit touch mode but NOT navigate focus.
            final MotionEvent event1 = createRotaryEvent(-1.0f);
            sInstrumentation.runOnMainSync(() -> {
                vri.dispatchInputEvent(event1);
            });
            waitForTouchMode(false);
            assertFalse("Should exit touch mode", view1.isInTouchMode());
            assertTrue("view1 should still be focused", view1.isFocused());

            // Second event: should now navigate focus since we are already in non-touch mode.
            final MotionEvent event2 = createRotaryEvent(-1.0f);
            sInstrumentation.runOnMainSync(() -> {
                vri.dispatchInputEvent(event2);
            });
            sInstrumentation.waitForIdleSync();

            sInstrumentation.runOnMainSync(() -> {
                assertTrue("view2 should be focused after second event", view2.isFocused());
            });
        } finally {
            ViewConfiguration.resetCacheForTesting();
        }
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_HW_ROTARY_NAVIGATION)
    public void testRotaryFocusNavigation_directNavigationWhenNotInTouchMode() throws Throwable {
        final Context context = sContext;
        ViewConfiguration mockConfig = mock(ViewConfiguration.class);
        when(mockConfig.isFocusNavigationEnabled(anyInt(), anyInt(), anyInt())).thenReturn(true);
        // Set accumulation threshold to "1".
        when(mockConfig.getFocusTraversalThreshold(anyInt(), anyInt(), anyInt())).thenReturn(1);
        ViewConfiguration.setInstanceForTesting(context, mockConfig);
        try {
            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            final View view1 = new View(context);
            view1.setFocusable(true);
            final View view2 = new View(context);
            view2.setFocusable(true);
            layout.addView(view1, new LinearLayout.LayoutParams(100, 100));
            layout.addView(view2, new LinearLayout.LayoutParams(100, 100));

            mView = layout;
            attachViewToWindow(layout);
            waitForWindowFocus(true);
            final ViewRootImpl vri = layout.getViewRootImpl();

            sInstrumentation.runOnMainSync(() -> {
                view1.setFocusableInTouchMode(true);
                view2.setFocusableInTouchMode(true);
                vri.windowFocusChanged(true);
                view1.requestFocus();
                layout.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
                layout.layout(0, 0, 200, 200);
            });
            sInstrumentation.waitForIdleSync();
            // Start with non touch mode.
            sInstrumentation.setInTouchMode(false);
            waitForTouchMode(false);

            assertTrue("view1 should be focused", view1.isFocused());
            assertFalse("Should start in non-touch mode", view1.isInTouchMode());

            // First event: should navigate immediately because we are already in non-touch mode.
            final MotionEvent event = createRotaryEvent(-1.0f);
            sInstrumentation.runOnMainSync(() -> {
                vri.dispatchInputEvent(event);
            });
            sInstrumentation.waitForIdleSync();

            sInstrumentation.runOnMainSync(() -> {
                // make sure focus check is on main thread because mPrivateFlags is non-volatile,
                // so its value update on testing thread is flaky.
                assertTrue("view2 should be focused immediately", view2.isFocused());
            });
        } finally {
            ViewConfiguration.resetCacheForTesting();
        }
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_HW_ROTARY_NAVIGATION)
    public void testRotaryFocusNavigation_whenHwNavDisabled_doesNotNavigate() throws Throwable {
        final Context context = sContext;
        ViewConfiguration mockConfig = mock(ViewConfiguration.class);
        // Disable HW Nav.
        when(mockConfig.isFocusNavigationEnabled(anyInt(), anyInt(), anyInt())).thenReturn(false);
        when(mockConfig.getFocusTraversalThreshold(anyInt(), anyInt(), anyInt())).thenReturn(1);
        ViewConfiguration.setInstanceForTesting(context, mockConfig);
        try {
            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);
            final View view1 = new View(context);
            view1.setFocusable(true);
            final View view2 = new View(context);
            view2.setFocusable(true);
            layout.addView(view1, new LinearLayout.LayoutParams(100, 100));
            layout.addView(view2, new LinearLayout.LayoutParams(100, 100));

            mView = layout;
            attachViewToWindow(layout);
            waitForWindowFocus(true);
            final ViewRootImpl vri = layout.getViewRootImpl();

            sInstrumentation.runOnMainSync(() -> {
                view1.setFocusableInTouchMode(true);
                view2.setFocusableInTouchMode(true);
                vri.windowFocusChanged(true);
                view1.requestFocus();
                layout.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
                layout.layout(0, 0, 200, 200);
            });
            sInstrumentation.waitForIdleSync();
            sInstrumentation.setInTouchMode(false);
            waitForTouchMode(false);

            assertTrue("view1 should be focused", view1.isFocused());

            // Dispatch a rotary event when isFocusNavigationEnabled is false.
            final MotionEvent event = createRotaryEvent(-1.0f);
            sInstrumentation.runOnMainSync(() -> {
                vri.dispatchInputEvent(event);
            });
            sInstrumentation.waitForIdleSync();

            assertTrue("view1 should still be focused", view1.isFocused());
            assertFalse("view2 should not be focused", view2.isFocused());
        } finally {
            ViewConfiguration.resetCacheForTesting();
        }
    }

    private MotionEvent createRotaryEvent(float scrollValue) {
        final long eventTime = SystemClock.uptimeMillis();
        final MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].setAxisValue(MotionEvent.AXIS_SCROLL, scrollValue);

        return MotionEvent.obtain(0 /* downTime */, eventTime, MotionEvent.ACTION_SCROLL,
                1 /* pointerCount */, props, coords, 0 /* metaState */, 0 /* buttonState */,
                0f /* xPrecision */, 0f /* yPrecision */, 0 /* deviceId */,
                0 /* edgeFlags */, InputDevice.SOURCE_ROTARY_ENCODER, 0 /* flags */);
    }

    @Test
    public void testRequestTransparencyVerification() {
        sInstrumentation.runOnMainSync(() -> {
            try {
                ViewRootImpl viewRootImpl =
                        new ViewRootImpl(
                                sContext, sContext.getDisplayNoVerify());
                SurfaceView surfaceView = new SurfaceView(sContext);

                Field requestsField = ViewRootImpl.class.getDeclaredField(
                        "mTransparencyVerificationRequests");
                requestsField.setAccessible(true);
                Field changedField = ViewRootImpl.class.getDeclaredField(
                        "mTransparencyRequestsChanged");
                changedField.setAccessible(true);

                assertFalse((boolean) changedField.get(viewRootImpl));

                // Requesting verification sets flag and tracks request
                viewRootImpl.requestTransparencyVerification(surfaceView, true, true);
                assertTrue((boolean) changedField.get(viewRootImpl));
                ArrayMap<SurfaceView, Boolean> requests =
                        (ArrayMap<SurfaceView, Boolean>) requestsField.get(viewRootImpl);
                assertEquals(1, requests.size());
                assertTrue(requests.get(surfaceView));

                // Requesting with identical parameters deduplicates
                changedField.set(viewRootImpl, false);
                viewRootImpl.requestTransparencyVerification(surfaceView, true, true);
                assertFalse((boolean) changedField.get(viewRootImpl));

                // Updating dispatchInput sets flag
                viewRootImpl.requestTransparencyVerification(surfaceView, true, false);
                assertTrue((boolean) changedField.get(viewRootImpl));
                assertFalse(requests.get(surfaceView));

                // Removing sets flag and clears request
                changedField.set(viewRootImpl, false);
                viewRootImpl.requestTransparencyVerification(surfaceView, false, false);
                assertTrue((boolean) changedField.get(viewRootImpl));
                assertTrue(requests.isEmpty());

                // Exercise SurfaceView ISurfaceControlViewHostParent implementation
                Field scvhParentField = SurfaceView.class.getDeclaredField(
                        "mSurfaceControlViewHostParent");
                scvhParentField.setAccessible(true);
                ISurfaceControlViewHostParent scvhParent =
                        (ISurfaceControlViewHostParent) scvhParentField.get(surfaceView);
                assertNotNull(scvhParent);
                scvhParent.setTransparencyVerificationRequired(true, true);
                scvhParent.setTransparencyVerificationRequired(false, false);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void testSetVerifiedRegionInputDispatchEnabled() {
        sInstrumentation.runOnMainSync(() -> {
            try {
                ViewRootImpl viewRootImpl =
                        new ViewRootImpl(
                                sContext, sContext.getDisplayNoVerify());
                assertFalse(viewRootImpl.isVerifiedRegionInputDispatchEnabled());

                viewRootImpl.setVerifiedRegionInputDispatchEnabled(true);
                assertTrue(viewRootImpl.isVerifiedRegionInputDispatchEnabled());

                viewRootImpl.setVerifiedRegionInputDispatchEnabled(false);
                assertFalse(viewRootImpl.isVerifiedRegionInputDispatchEnabled());

                // Test with WindowlessWindowManager session
                WindowlessWindowManager mockWwm = mock(WindowlessWindowManager.class);
                Field sessionField = ViewRootImpl.class.getDeclaredField("mWindowSession");
                sessionField.setAccessible(true);
                sessionField.set(viewRootImpl, mockWwm);

                Field windowField = ViewRootImpl.class.getDeclaredField("mWindow");
                windowField.setAccessible(true);
                IWindow window = (IWindow) windowField.get(viewRootImpl);

                viewRootImpl.setVerifiedRegionInputDispatchEnabled(true);
                verify(mockWwm).setVerifiedRegionInputDispatchEnabled(
                        eq(window), eq(true));

                viewRootImpl.setVerifiedRegionInputDispatchEnabled(false);
                verify(mockWwm).setVerifiedRegionInputDispatchEnabled(
                        eq(window), eq(false));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
