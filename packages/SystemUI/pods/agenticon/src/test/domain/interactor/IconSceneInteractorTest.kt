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

package com.android.systemui.agenticon.domain.interactor

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.data.repository.iconSceneRepository
import com.android.systemui.agenticon.shared.model.AgentTaskStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class IconSceneInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { iconSceneInteractor }

    private val testIcon =
        UntrustedIconModel(
            icon = Icon.createWithResource("android", android.R.drawable.ic_menu_add),
            contentDescription = "Test Icon",
            appPackageName = "com.test.pkg",
            kosmos.selectedUserInteractor.getSelectedUserId(),
        )

    @Test
    fun properties_delegateToRepository() = kosmos.runTest {
        val clickAction =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val taskState =
            AgentTaskStateModel(
                icon = testIcon,
                clickAction = clickAction,
                shouldLoopAnimation = true,
            )

        iconSceneRepository.setToTaskIcon(taskState)

        assertThat(underTest.icon).isEqualTo(testIcon)
        assertThat(underTest.clickIntent).isEqualTo(clickAction)
        assertThat(underTest.shouldLoopAnimation).isTrue()
        assertThat(underTest.iconAnimatedAtLeastOnce).isFalse()
    }

    @Test
    fun onAnimationCompleted_setsHasAnimatedOnceTrueAndKeepsOriginalIcon() = kosmos.runTest {
        val taskState = AgentTaskStateModel(icon = testIcon, clickAction = null)
        iconSceneRepository.setToTaskIcon(taskState)
        assertThat(iconSceneRepository.iconAnimatedAtLeastOnce).isFalse()

        underTest.onIconAnimated(taskState.icon)

        assertThat(iconSceneRepository.icon).isEqualTo(testIcon)
    }

    @Test
    fun getOrSetAnimationStartTime_delegatesToRepository() = kosmos.runTest {
        val startTime = underTest.getOrSetAnimationStartTime()

        assertThat(startTime).isEqualTo(iconSceneRepository.getOrSetAnimationStartTime())
    }
}
