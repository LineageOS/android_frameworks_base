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

package com.android.systemui.qs.tiles

import android.app.admin.DevicePolicyManager
import android.app.admin.DevicePolicyResources
import android.app.admin.DevicePolicyResourcesManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.TestStubDrawable
import android.os.Handler
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.MetricsLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl.DrawableIconWithRes
import com.android.systemui.res.R
import com.android.systemui.shared.Flags
import com.android.systemui.statusbar.phone.ManagedProfileController
import com.google.common.truth.Truth.assertThat
import java.util.function.Supplier
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@SmallTest
class WorkModeTileTest : SysuiTestCase() {

    private val qsLogger = mock<QSLogger>()
    private val qsHost = mock<QSHost>()
    private val metricsLogger = mock<MetricsLogger>()
    private val statusBarStateController = mock<StatusBarStateController>()
    private val activityStarter = mock<ActivityStarter>()
    private val managedProfileController = mock<ManagedProfileController>()
    private val uiEventLogger = mock<QsEventLogger>()
    private val devicePolicyManager = mock<DevicePolicyManager>()
    private val devicePolicyResourcesManager = mock<DevicePolicyResourcesManager>()

    private val falsingManager = FalsingManagerFake()
    private lateinit var testableLooper: TestableLooper
    private lateinit var tile: WorkModeTile

    @Before
    fun setUp() {
        testableLooper = TestableLooper.get(this)

        mContext.addMockSystemService(DevicePolicyManager::class.java, devicePolicyManager)
        whenever(devicePolicyManager.resources).thenReturn(devicePolicyResourcesManager)
        whenever(
                devicePolicyResourcesManager.getString(
                    eq(DevicePolicyResources.Strings.SystemUi.QS_WORK_PROFILE_LABEL),
                    any(),
                )
            )
            .thenAnswer { invocation ->
                val supplier = invocation.getArgument<Supplier<CharSequence>?>(1)
                supplier?.get()
            }
        whenever(devicePolicyResourcesManager.getDrawable(any(), any(), any())).thenAnswer {
            invocation ->
            val supplier = invocation.getArgument<Supplier<*>?>(2)
            supplier?.get() as? Drawable
        }

        whenever(qsHost.context).thenReturn(mContext)
        whenever(managedProfileController.hasActiveProfile()).thenReturn(true)

        tile =
            WorkModeTile(
                qsHost,
                uiEventLogger,
                testableLooper.looper,
                Handler(testableLooper.looper),
                falsingManager,
                metricsLogger,
                statusBarStateController,
                activityStarter,
                qsLogger,
                managedProfileController,
                devicePolicyManager,
            )
    }

    @After
    fun tearDown() {
        tile.destroy()
        testableLooper.processAllMessages()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun testIcon_flagDisabled_workModeEnabled() {
        whenever(managedProfileController.isWorkModeEnabled).thenReturn(true)
        val state = QSTile.BooleanState()

        tile.handleUpdateState(state, /* arg= */ null)

        assertThat(state.icon)
            .isEqualTo(
                DrawableIconWithRes(
                    mContext.getDrawable(R.drawable.qs_work_mode_icon_on),
                    R.drawable.qs_work_mode_icon_on,
                )
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun testIcon_flagDisabled_workModeDisabled() {
        whenever(managedProfileController.isWorkModeEnabled).thenReturn(false)
        val state = QSTile.BooleanState()

        tile.handleUpdateState(state, /* arg= */ null)

        assertThat(state.icon)
            .isEqualTo(
                DrawableIconWithRes(
                    mContext.getDrawable(R.drawable.qs_work_mode_icon_off),
                    R.drawable.qs_work_mode_icon_off,
                )
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun testIcon_flagEnabled_queriesDpmIcon() {
        whenever(managedProfileController.isWorkModeEnabled).thenReturn(true)
        val dpmDrawable = TestStubDrawable()
        whenever(
                devicePolicyResourcesManager.getDrawable(
                    eq(DevicePolicyResources.Drawables.WORK_PROFILE_ICON),
                    eq(DevicePolicyResources.Drawables.Style.SOLID_COLORED),
                    any(),
                )
            )
            .thenReturn(dpmDrawable)

        val state = QSTile.BooleanState()
        tile.handleUpdateState(state, /* arg= */ null)

        assertThat(state.icon)
            .isEqualTo(DrawableIconWithRes(dpmDrawable, R.drawable.qs_work_mode_icon_on))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun testIcon_flagEnabled_queriesDpmOffIcon() {
        whenever(managedProfileController.isWorkModeEnabled).thenReturn(false)
        val dpmDrawable = TestStubDrawable()
        whenever(
                devicePolicyResourcesManager.getDrawable(
                    eq(DevicePolicyResources.Drawables.WORK_PROFILE_OFF_QS_TILE_ICON),
                    eq(DevicePolicyResources.Drawables.Style.SOLID_COLORED),
                    any(),
                )
            )
            .thenReturn(dpmDrawable)

        val state = QSTile.BooleanState()
        tile.handleUpdateState(state, /* arg= */ null)

        assertThat(state.icon)
            .isEqualTo(DrawableIconWithRes(dpmDrawable, R.drawable.qs_work_mode_icon_off))
    }
}
