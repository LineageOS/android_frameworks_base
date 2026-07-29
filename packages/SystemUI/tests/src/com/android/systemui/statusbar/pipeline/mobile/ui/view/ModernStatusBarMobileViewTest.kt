/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.statusbar.pipeline.mobile.ui.view

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.platform.test.annotations.EnableFlags
import android.testing.ViewUtils
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.marginEnd
import androidx.core.view.marginStart
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.res.R
import com.android.systemui.statusbar.StatusBarIconView
import com.android.systemui.statusbar.connectivity.ui.mobileContextProvider
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.airplane.data.repository.AirplaneModeRepository
import com.android.systemui.statusbar.pipeline.airplane.data.repository.airplaneModeRepository
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.AirplaneModeInteractor
import com.android.systemui.statusbar.pipeline.airplane.domain.interactor.airplaneModeInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.FakeMobileIconInteractor
import com.android.systemui.statusbar.pipeline.mobile.ui.MobileViewLogger
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MobileIconViewModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.QsMobileIconViewModel
import com.android.systemui.statusbar.pipeline.shared.ConnectivityConstants
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.whenever
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@MediumTest
@RunWith(AndroidJUnit4::class)
class ModernStatusBarMobileViewTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private var view: ModernStatusBarMobileView? = null

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private val tableLogBuffer = logcatTableLogBuffer(kosmos, "ModernStatusBarMobileViewTest")
    private lateinit var interactor: FakeMobileIconInteractor
    private lateinit var airplaneModeRepository: AirplaneModeRepository
    private lateinit var airplaneModeInteractor: AirplaneModeInteractor
    @Mock private lateinit var constants: ConnectivityConstants
    @Mock private lateinit var viewLogger: MobileViewLogger

    private lateinit var viewModelCommon: MobileIconViewModel
    private lateinit var viewModel: QsMobileIconViewModel

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        // To ensure testable resources are being used.
        context.orCreateTestableResources

        interactor = FakeMobileIconInteractor(tableLogBuffer)
        airplaneModeRepository = kosmos.airplaneModeRepository
        airplaneModeInteractor = kosmos.airplaneModeInteractor
        whenever(constants.hasDataCapabilities).thenReturn(true)

        createViewModel()
    }

    @After
    fun tearDown() {
        view?.let {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                if (it.isAttachedToWindow) {
                    ViewUtils.detachView(it)
                }
            }
        }
    }

    // Note: The following tests are more like integration tests, since they stand up a full
    // [MobileIconViewModel] and test the interactions between the view, view-binder, and
    // view-model.

    @Test
    fun setVisibleState_icon_iconShownDotHidden() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
            view!!.setVisibleState(StatusBarIconView.STATE_ICON, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getGroupView().visibility).isEqualTo(View.VISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.GONE)
    }

    @Test
    fun setVisibleState_dot_iconHiddenDotShown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
            view!!.setVisibleState(StatusBarIconView.STATE_DOT, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getGroupView().visibility).isEqualTo(View.INVISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun setVisibleState_hidden_iconAndDotHidden() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
            view!!.setVisibleState(StatusBarIconView.STATE_HIDDEN, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getGroupView().visibility).isEqualTo(View.INVISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.INVISIBLE)
    }

    @Test
    fun isIconVisible_noData_outputsFalse() {
        whenever(constants.hasDataCapabilities).thenReturn(false)
        createViewModel()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isFalse()
    }

    @Test
    fun isIconVisible_hasData_outputsTrue() {
        whenever(constants.hasDataCapabilities).thenReturn(true)
        createViewModel()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isTrue()
    }

    @Test
    fun isIconVisible_notAirplaneMode_outputsTrue() = runTest {
        airplaneModeRepository.setIsAirplaneMode(false)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isTrue()
    }

    @Test
    fun isIconVisible_airplaneMode_outputsTrue() = runTest {
        airplaneModeRepository.setIsAirplaneMode(true)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isFalse()
    }

    @Test
    fun onDarkChanged_iconHasNewColor() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        val color = 0x12345678
        val contrast = 0x12344321

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view!!.onDarkChangedWithContrast(arrayListOf(), color, contrast)
        }
        waitForIdleSync()

        assertThat(view!!.getIconView().imageTintList).isEqualTo(ColorStateList.valueOf(color))
    }

    @Test
    fun setStaticDrawableColor_iconHasNewColor() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        val color = 0x23456789
        val contrast = 0x12344321

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view!!.setStaticDrawableColor(color, contrast)
        }
        waitForIdleSync()

        assertThat(view!!.getIconView().imageTintList).isEqualTo(ColorStateList.valueOf(color))
    }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun onConfigurationChanged_updatesTypeContainerHeight() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        val typeContainer = view!!.getNetTypeContainer()
        val initialHeight = typeContainer.layoutParams.height

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            overrideResource(R.dimen.status_bar_mobile_container_height_updated, initialHeight + 10)
            view!!.onConfigurationChanged(Configuration())
        }

        assertThat(typeContainer.layoutParams.height).isEqualTo(initialHeight + 10)
    }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun onConfigurationChanged_updatesTypeHeight() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        val type = view!!.getNetTypeView()
        val initialHeight = type.layoutParams.height

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            overrideResource(R.dimen.status_bar_mobile_type_size_updated, initialHeight + 10)
            view!!.onConfigurationChanged(Configuration())
        }

        assertThat(type.layoutParams.height).isEqualTo(initialHeight + 10)
    }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun onConfigurationChanged_updatesGroupMargins() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        val group = view!!.getGroupView()
        val initialMarginStart = group.marginStart
        val initialMarginEnd = group.marginEnd

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            overrideResource(
                R.dimen.status_bar_mobile_container_margin_start,
                initialMarginStart + 10,
            )
            overrideResource(R.dimen.status_bar_mobile_container_margin_end, initialMarginEnd + 10)
            view!!.onConfigurationChanged(Configuration())
        }

        assertThat(group.marginStart).isEqualTo(initialMarginStart + 10)
        assertThat(group.marginEnd).isEqualTo(initialMarginEnd + 10)
    }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun onConfigurationChanged_updatesSignalHeight() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        val signal = view!!.requireViewById<View>(R.id.mobile_signal)
        val initialHeight = signal.marginStart

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            overrideResource(R.dimen.status_bar_mobile_signal_size_updated, initialHeight + 10)
            view!!.onConfigurationChanged(Configuration())
        }

        assertThat(signal.layoutParams.height).isEqualTo(initialHeight + 10)
    }

    @Test
    fun colorChange_layersUpdateWithContrast() {
        // Allow the slice, and set it to visible. This cause us to use special color logic
        interactor.showSliceAttribution.value = true
        createViewModel()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view =
                ModernStatusBarMobileView.constructAndBind(
                    context,
                    viewLogger,
                    SLOT_NAME,
                    viewModel,
                )
        }
        blockUntilAttached(view!!)
        waitForIdleSync()

        val color = 0x23456789
        val contrast = 0x12344321

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view!!.setStaticDrawableColor(color, contrast)
        }
        waitForIdleSync()

        assertThat(view!!.getNetTypeContainer().backgroundTintList).isEqualTo(color.colorState())
        assertThat(view!!.getNetTypeView().imageTintList).isEqualTo(contrast.colorState())
    }

    private fun View.getGroupView(): View {
        return this.requireViewById(R.id.mobile_group)
    }

    private fun View.getIconView(): ImageView {
        return this.requireViewById(R.id.mobile_signal)
    }

    private fun View.getNetTypeContainer(): FrameLayout {
        return this.requireViewById(R.id.mobile_type_container)
    }

    private fun View.getNetTypeView(): ImageView {
        return this.requireViewById(R.id.mobile_type)
    }

    private fun View.getDotView(): View {
        return this.requireViewById(R.id.status_bar_dot)
    }

    private fun Int.colorState() = ColorStateList.valueOf(this)

    private fun createViewModel() {
        viewModelCommon =
            MobileIconViewModel(
                subscriptionId = 1,
                interactor,
                airplaneModeInteractor,
                constants,
                kosmos.mobileContextProvider,
                context,
                testScope.backgroundScope,
            )
        viewModel = QsMobileIconViewModel(viewModelCommon)
    }

    /**
     * Blocks the test thread until the view is attached.
     *
     * Because these tests run on the Instrumentation thread rather than the UI thread (no
     *
     * @RunWithLooper), we can safely block the test thread while the main looper processes the
     *   attach callbacks triggered by ViewUtils.attachView on the UI thread.
     *
     * This avoids deadlocking the virtual loopers/main thread on slow emulators. See b/513716197
     * and b/513688467.
     */
    private fun blockUntilAttached(view: View) {
        val latch = CountDownLatch(1)
        val listener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    latch.countDown()
                }

                override fun onViewDetachedFromWindow(v: View) {}
            }
        view.addOnAttachStateChangeListener(listener)

        InstrumentationRegistry.getInstrumentation().runOnMainSync { ViewUtils.attachView(view) }

        try {
            val attached = latch.await(15, TimeUnit.SECONDS)
            assertThat(attached).isTrue()
        } finally {
            view.removeOnAttachStateChangeListener(listener)
        }
    }
}

private const val SLOT_NAME = "TestSlotName"
