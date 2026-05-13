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

package com.android.systemui.statusbar.pipeline.shared.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.headline.shared.HeadlineUmo
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@EnableFlags(StatusBarHeadline.FLAG_NAME)
class HeadlineItemsAdapterImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val Kosmos.underTest: HeadlineItemsAdapterImpl
        get() = headlineItemsAdapterImpl

    @Before
    fun setUp() {
        kosmos.setDeviceEntered(true)
    }

    @Test
    @EnableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_hasMedia_hasMediaChip() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)

            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            assertThat(latest).hasSize(1)
            val actualModel = latest!![0]
            assertThat(actualModel.key.key).isEqualTo(fakeActiveMediaData.instanceId)
            assertThat(actualModel.startContents).hasSize(1)
        }

    @Test
    @DisableFlags(HeadlineUmo.FLAG_NAME)
    fun chips_hasMedia_flagDisabled_empty() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)

            setFakeCurrentMediaData(listOf(fakeActiveMediaData))

            assertThat(latest).isEmpty()
        }
}
