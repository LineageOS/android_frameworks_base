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

package com.android.systemui.statusbar.pipeline.wifi.ui.view

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.platform.test.annotations.EnableFlags
import android.testing.ViewUtils
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.log.table.logcatTableLogBuffer
import com.android.systemui.res.R
import com.android.systemui.statusbar.StatusBarIconView.STATE_DOT
import com.android.systemui.statusbar.StatusBarIconView.STATE_HIDDEN
import com.android.systemui.statusbar.StatusBarIconView.STATE_ICON
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.phone.StatusBarLocation
import com.android.systemui.statusbar.pipeline.shared.ConnectivityConstants
import com.android.systemui.statusbar.pipeline.shared.data.repository.FakeConnectivityRepository
import com.android.systemui.statusbar.pipeline.shared.data.repository.connectivityRepository
import com.android.systemui.statusbar.pipeline.shared.data.repository.fake
import com.android.systemui.statusbar.pipeline.wifi.data.repository.FakeWifiRepository
import com.android.systemui.statusbar.pipeline.wifi.domain.interactor.WifiInteractor
import com.android.systemui.statusbar.pipeline.wifi.domain.interactor.WifiInteractorImpl
import com.android.systemui.statusbar.pipeline.wifi.shared.WifiConstants
import com.android.systemui.statusbar.pipeline.wifi.shared.model.WifiNetworkModel
import com.android.systemui.statusbar.pipeline.wifi.ui.viewmodel.LocationBasedWifiViewModel
import com.android.systemui.statusbar.pipeline.wifi.ui.viewmodel.LocationBasedWifiViewModel.Companion.viewModelForLocation
import com.android.systemui.statusbar.pipeline.wifi.ui.viewmodel.WifiViewModel
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@MediumTest
@RunWith(AndroidJUnit4::class)
class ModernStatusBarWifiViewTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private var view: ModernStatusBarWifiView? = null

    private val tableLogBuffer = logcatTableLogBuffer(kosmos, "ModernStatusBarWifiViewTest")
    @Mock private lateinit var connectivityConstants: ConnectivityConstants
    @Mock private lateinit var wifiConstants: WifiConstants
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private lateinit var wifiRepository: FakeWifiRepository
    private lateinit var interactor: WifiInteractor
    private lateinit var viewModel: LocationBasedWifiViewModel
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        // To ensure testable resources are being used.
        context.orCreateTestableResources

        connectivityRepository = kosmos.connectivityRepository.fake
        wifiRepository = FakeWifiRepository()
        wifiRepository.setIsWifiEnabled(true)
        scope = CoroutineScope(Dispatchers.Unconfined)
        interactor = WifiInteractorImpl(connectivityRepository, wifiRepository, scope)
        val viewModelCommon =
            WifiViewModel(
                connectivityConstants,
                context,
                tableLogBuffer,
                interactor,
                scope,
                wifiConstants,
            )
        viewModel = viewModelForLocation(viewModelCommon, StatusBarLocation.HOME)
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
    // [WifiViewModel] and test the interactions between the view, view-binder, and view-model.

    @Test
    fun setVisibleState_icon_iconShownDotHidden() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
            view!!.setVisibleState(STATE_ICON, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getIconGroupView().visibility).isEqualTo(View.VISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.GONE)
    }

    @Test
    fun setVisibleState_dot_iconHiddenDotShown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
            view!!.setVisibleState(STATE_DOT, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getIconGroupView().visibility).isEqualTo(View.INVISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun setVisibleState_hidden_iconAndDotHidden() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
            view!!.setVisibleState(STATE_HIDDEN, /* animate= */ false)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.getIconGroupView().visibility).isEqualTo(View.INVISIBLE)
        assertThat(view!!.getDotView().visibility).isEqualTo(View.INVISIBLE)
    }

    /* Regression test for b/296864006. When STATE_HIDDEN we need to ensure the wifi view width
     * would not break the StatusIconContainer translation calculation. */
    @Test
    fun setVisibleState_hidden_keepWidth() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
            view!!.setVisibleState(STATE_ICON, /* animate= */ false)
        }

        // get the view width when it's in visible state
        blockUntilAttached(view!!)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val lp = view!!.layoutParams
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            view!!.layoutParams = lp
        }
        waitForIdleSync()
        val currentWidth = view!!.width

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view!!.setVisibleState(STATE_HIDDEN, /* animate= */ false)
        }
        waitForIdleSync()

        // the view width when STATE_HIDDEN should be at least the width when STATE_ICON. Because
        // when STATE_HIDDEN the invisible dot view width might be larger than group view width,
        // then the wifi view width would be enlarged.
        assertThat(view!!.width).isAtLeast(currentWidth)
    }

    @Test
    fun isIconVisible_notEnabled_outputsFalse() {
        wifiRepository.setIsWifiEnabled(false)
        wifiRepository.setWifiNetwork(WifiNetworkModel.Active.of(level = 2))

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isFalse()
    }

    @Test
    fun isIconVisible_enabled_outputsTrue() {
        wifiRepository.setIsWifiEnabled(true)
        wifiRepository.setWifiNetwork(WifiNetworkModel.Active.of(level = 2))

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
        }

        blockUntilAttached(view!!)
        waitForIdleSync()

        assertThat(view!!.isIconVisible).isTrue()
    }

    @Test
    fun onDarkChanged_iconHasNewColor() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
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
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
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
    fun configChanged_dimensionsWithNewValues_flagEnabled_dimensionsUpdated() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = ModernStatusBarWifiView.constructAndBind(context, SLOT_NAME, viewModel)
        }
        val iconView = view!!.getIconView()
        val group = view!!.getIconGroupView()
        val initialHeight =
            context.resources.getDimensionPixelSize(R.dimen.status_bar_wifi_signal_height_updated)
        val initialMargin =
            context.resources.getDimensionPixelSize(
                R.dimen.status_bar_wifi_signal_horizontal_margin
            )

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            overrideResource(R.dimen.status_bar_wifi_signal_height_updated, initialHeight + 10)
            overrideResource(R.dimen.status_bar_wifi_signal_horizontal_margin, initialMargin + 10)
            view!!.onConfigurationChanged(Configuration())
        }

        assertThat(iconView.layoutParams.height).isEqualTo(initialHeight + 10)
        val newMarginLp = group.layoutParams as ViewGroup.MarginLayoutParams
        assertThat(newMarginLp.marginStart).isEqualTo(initialMargin + 10)
        assertThat(newMarginLp.marginEnd).isEqualTo(initialMargin + 10)
    }

    private fun View.getIconGroupView(): View {
        return this.requireViewById(R.id.wifi_group)
    }

    private fun View.getIconView(): ImageView {
        return this.requireViewById(R.id.wifi_signal)
    }

    private fun View.getDotView(): View {
        return this.requireViewById(R.id.status_bar_dot)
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
