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

package android.inputmethodservice

import android.app.StatusBarManager.NAVBAR_BACK_DISMISS_IME
import android.app.StatusBarManager.NAVBAR_IME_SWITCHER_BUTTON_VISIBLE
import android.app.StatusBarManager.NAVBAR_IME_VISIBLE
import android.content.Context
import android.graphics.Insets
import android.inputmethodservice.navigationbar.NavigationBarFrame
import android.inputmethodservice.navigationbar.NavigationBarView
import android.platform.test.annotations.DisabledOnRavenwood
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import java.util.function.Predicate
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.inputmethod.InputMethodNavButtonFlags.IME_DRAWS_IME_NAV_BAR
import com.android.internal.inputmethod.InputMethodNavButtonFlags.IME_SWITCHER_BUTTON_ENABLED
import com.android.internal.inputmethod.InputMethodNavButtonFlags.SHOW_IME_SWITCHER_BUTTON
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for {@link NavigationBarController}.
 */
@DisabledOnRavenwood(blockedBy = arrayOf(NavigationBarController::class))
@SmallTest
@RunWith(AndroidJUnit4::class)
class NavigationBarControllerTest {

    private lateinit var context: Context
    private lateinit var delegate: NavigationBarController.Delegate
    private lateinit var controller: NavigationBarController
    private lateinit var navigationBarFrame: NavigationBarFrame
    private lateinit var navigationBarView: NavigationBarView
    private lateinit var mockWindow: Window
    private lateinit var mockDecorView: ViewGroup
    private lateinit var mockInsetsController: WindowInsetsController

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        context = instrumentation.targetContext
        val displayContext = context.createDisplayContext(
            context.getSystemService(android.hardware.display.DisplayManager::class.java)!!
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)
        )

        val systemInsets = Insets.of(0, 0, 0, 100)

        val mockWindowInsets = mock<WindowInsets> {
            on { getInsets(anyInt()) } doReturn systemInsets
            on { getInsetsIgnoringVisibility(anyInt()) } doReturn systemInsets
        }

        mockInsetsController = mock<WindowInsetsController>()
        mockDecorView = mock<ViewGroup> {
            on { windowInsetsController } doReturn mockInsetsController
            on { rootWindowInsets } doReturn mockWindowInsets
        }

        mockWindow = mock<Window> {
            on { decorView } doReturn mockDecorView
            on { getSystemBarAppearance() } doReturn 0
        }

        delegate = mock<NavigationBarController.Delegate> {
            on { getContext() } doReturn displayContext
            on { getResources() } doReturn displayContext.resources
            on { getWindow() } doReturn mockWindow
        }

        // Mock both the frame and the view to ensure we have full control over their identity.
        navigationBarView = mock<NavigationBarView>()
        navigationBarFrame = mock<NavigationBarFrame> {
            on { parent } doReturn mockDecorView
            on {
                findViewByPredicate<NavigationBarView>(
                    argThat<Predicate<View>> { p -> p?.test(navigationBarView) == true }
                )
            } doReturn navigationBarView
        }

        // Discovery stubbing: DecorView finds the Frame.
        whenever(
            mockDecorView.findViewByPredicate<NavigationBarFrame>(
                argThat<Predicate<View>> { p -> p?.test(navigationBarFrame) == true }
            )
        ).thenReturn(navigationBarFrame)

        controller = NavigationBarController(delegate).apply {
            setNavigationBarFrameForTesting(navigationBarFrame)
        }
    }

    private fun runOnMainSync(runnable: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(runnable)
    }

    @Test
    fun testOnSystemBarAppearanceChanged_firstTime_skipsAnimation() {
        runOnMainSync {
            // Initial appearance is 0 (set in setUp). Change appearance to light navigation bars.
            controller.onSystemBarAppearanceChanged(APPEARANCE_LIGHT_NAVIGATION_BARS)
        }

        // Verify setDarkIntensity is called exactly once with 1.0f (direct call, no animation).
        verify(navigationBarView, times(1)).setDarkIntensity(1.0f)

        // Wait for any potential animator to run (there shouldn't be any).
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        verify(navigationBarView, times(1)).setDarkIntensity(any())
    }

    @Test
    fun testOnSystemBarAppearanceChanged_overrideTintAnimation() {
        runOnMainSync {
            // 1. Initial appearance is 0. Change appearance to light navigation bars.
            controller.onSystemBarAppearanceChanged(APPEARANCE_LIGHT_NAVIGATION_BARS)
        }
        clearInvocations(navigationBarView)

        runOnMainSync {
            // 2. Change appearance back to 0.
            controller.onSystemBarAppearanceChanged(0)
        }

        // ... mTintAnimator is now running ...

        runOnMainSync {
            // 3. Change appearance to Light again. This should override the previous animation.
            controller.onSystemBarAppearanceChanged(APPEARANCE_LIGHT_NAVIGATION_BARS)
        }

        // setDarkIntensity(1.0f) should be called twice, once when the animator starts in step 2,
        // and once explicitly in step 3.
        verify(navigationBarView, times(2)).setDarkIntensity(1.0f)

        InstrumentationRegistry.getInstrumentation().waitForIdleSync()

        // If the animator from step 2 was NOT cancelled, it would eventually call
        // setDarkIntensity(0.0f). Verify that 0.0f was NOT called after the last update.
        verify(navigationBarView, times(0)).setDarkIntensity(0.0f)
    }

    @Test
    fun testOnNavButtonFlagsChanged_drawsImeNavBar() {
        val flags = IME_DRAWS_IME_NAV_BAR
        runOnMainSync {
            // Ensure the frame is NOT yet installed.
            controller.setNavigationBarFrameForTesting(null)
            // Ensure the decorView doesn't find it either, forcing the controller to create one.
            whenever(
                mockDecorView.findViewByPredicate<NavigationBarFrame>(
                    argThat<Predicate<View>> { p -> p?.test(navigationBarFrame) == true }
                )
            ).thenReturn(null)

            controller.onNavButtonFlagsChanged(flags)
        }
        // Verify that addView was called on the decorView, which happens during installation.
        verify(mockDecorView).addView(any(), any<ViewGroup.LayoutParams>())
    }

    @Test
    fun testOnNavButtonFlagsChanged_noImeNavBar() {
        val flags = 0
        runOnMainSync {
            controller.onNavButtonFlagsChanged(flags)
            // Verify that the frame is uninstalled (set to null in controller)
            verify(mockDecorView).removeView(navigationBarFrame)
            verify(navigationBarFrame).setOnApplyWindowInsetsListener(null)
        }
    }

    @Test
    fun testOnNavButtonFlagsChanged_customSwitcherVisible_whenImeNavBarNotVisible() {
        val flags = FLAGS_SWITCHER_IN_NAV_BAR
        runOnMainSync {
            whenever(navigationBarFrame.visibility).thenReturn(View.GONE)
            controller.onNavButtonFlagsChanged(flags)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(true)
    }

    @Test
    fun testOnNavButtonFlagsChanged_switcherShownInNavBar() {
        runOnMainSync {
            // Start without switcher.
            controller.onNavButtonFlagsChanged(IME_DRAWS_IME_NAV_BAR)
            whenever(navigationBarFrame.visibility).thenReturn(View.VISIBLE)

            // Now enable switcher.
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_NAV_BAR)
        }

        val expectedFlags = NAVBAR_BACK_DISMISS_IME or
                NAVBAR_IME_VISIBLE or
                NAVBAR_IME_SWITCHER_BUTTON_VISIBLE

        verify(navigationBarView).setNavbarFlags(expectedFlags)
    }

    @Test
    fun testOnNavButtonFlagsChanged_transitionToNavBar_hidesCustomSwitcher() {
        runOnMainSync {
            whenever(navigationBarFrame.visibility).thenReturn(View.GONE)
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_NAV_BAR)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(true)

        clearInvocations(delegate)
        runOnMainSync {
            whenever(navigationBarFrame.visibility).thenReturn(View.VISIBLE)
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_NAV_BAR)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(false)
    }

    @Test
    fun testOnNavButtonFlagsChanged_toggleNavBarFlag_showsAndHidesCustomSwitcher() {
        runOnMainSync {
            whenever(navigationBarFrame.visibility).thenReturn(View.VISIBLE)
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_IME)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(true)

        clearInvocations(delegate)
        runOnMainSync {
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_NAV_BAR)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(false)

        clearInvocations(delegate)
        runOnMainSync {
            controller.onNavButtonFlagsChanged(FLAGS_SWITCHER_IN_IME)
        }
        verify(delegate).onCustomImeSwitcherButtonRequestedVisible(true)
    }

    companion object {
        private const val FLAGS_SWITCHER_IN_NAV_BAR =
            IME_DRAWS_IME_NAV_BAR or SHOW_IME_SWITCHER_BUTTON or IME_SWITCHER_BUTTON_ENABLED
        private const val FLAGS_SWITCHER_IN_IME =
            IME_DRAWS_IME_NAV_BAR or SHOW_IME_SWITCHER_BUTTON
    }
}
