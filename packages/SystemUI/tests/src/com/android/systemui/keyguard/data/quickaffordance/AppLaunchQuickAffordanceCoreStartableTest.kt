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

package com.android.systemui.keyguard.data.quickaffordance

import android.content.Intent
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.broadcast.broadcastDispatcher
import com.android.systemui.keyguard.domain.interactor.AppLaunchQuickAffordanceInteractor
import com.android.systemui.kosmos.testScope
import com.android.systemui.shared.Flags
import com.android.systemui.testKosmos
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppLaunchQuickAffordanceCoreStartableTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val fakeBroadcastDispatcher = kosmos.broadcastDispatcher
    private val interactor: AppLaunchQuickAffordanceInteractor = mock()

    private lateinit var underTest: AppLaunchQuickAffordanceCoreStartable

    @Before
    fun setUp() {
        underTest =
            AppLaunchQuickAffordanceCoreStartable(
                broadcastDispatcher = fakeBroadcastDispatcher,
                appLaunchQuickAffordanceInteractor = { interactor },
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LAUNCH_QUICK_AFFORDANCES)
    fun start_registersBroadcastReceiver_andHandlesDeleteAction() = testScope.runTest {
        underTest.start()

        val intent =
            Intent(AppLaunchQuickAffordanceConfig.ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE).apply {
                putExtra(AppLaunchQuickAffordanceConfig.DELETE_PENDING_INTENT_EXTRA_KEY, "test_key")
            }
        fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(context, intent)

        verify(interactor).stageShortcutDeletion("test_key")
    }

    @Test
    @DisableFlags(Flags.FLAG_APP_LAUNCH_QUICK_AFFORDANCES)
    fun start_flagDisabled_doesNotRegisterBroadcastReceiver() = testScope.runTest {
        underTest.start()

        val intent =
            Intent(AppLaunchQuickAffordanceConfig.ACTION_DELETE_APP_LAUNCH_QUICK_AFFORDANCE).apply {
                putExtra(AppLaunchQuickAffordanceConfig.DELETE_PENDING_INTENT_EXTRA_KEY, "test_key")
            }
        fakeBroadcastDispatcher.sendIntentToMatchingReceiversOnly(context, intent)

        verifyNoMoreInteractions(interactor)
    }
}
