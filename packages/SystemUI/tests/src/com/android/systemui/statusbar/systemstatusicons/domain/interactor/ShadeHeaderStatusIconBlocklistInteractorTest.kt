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

package com.android.systemui.statusbar.systemstatusicons.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testScope
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.fakeMobileIconsInteractor
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShadeHeaderStatusIconBlocklistInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val fakeShadeModeInteractor = kosmos.fakeShadeModeInteractor
    private val mobileIconsInteractor = kosmos.fakeMobileIconsInteractor

    private val underTest by lazy { kosmos.collapsedShadeHeaderStatusIconBlocklistInteractor }

    @Test
    fun collapsed_isSplitShade_blocksMobileSlotsRegardlessOfSingleCarrier() = testScope.runTest {
        val blockedSlots by collectLastValue(underTest.blockedIconSlots)

        fakeShadeModeInteractor.shadeMode = ShadeMode.Split
        mobileIconsInteractor.isSingleCarrier.value = true
        runCurrent()

        val mobileSlots =
            setOf(
                context.getString(R.string.status_bar_mobile),
                context.getString(R.string.status_bar_stacked_mobile),
            )

        assertThat(blockedSlots).containsExactlyElementsIn(mobileSlots)
    }

    @Test
    fun collapsed_notSplitShade_doesNotBlockMobileSlots() = testScope.runTest {
        val blockedSlots by collectLastValue(underTest.blockedIconSlots)

        fakeShadeModeInteractor.shadeMode = ShadeMode.Single
        mobileIconsInteractor.isSingleCarrier.value = true
        runCurrent()

        assertThat(blockedSlots).isEmpty()
    }
}
