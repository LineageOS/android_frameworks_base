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

package com.android.systemui.notetask

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.rule.ActivityTestRule
import com.android.systemui.SysuiTestCase
import com.android.systemui.activity.SingleActivityFactory
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

/** atest SystemUITests:NoteTaskSetConsentActivityTest */
@RunWith(AndroidJUnit4::class)
@SmallTest
@TestableLooper.RunWithLooper
class NoteTaskSetConsentActivityTest : SysuiTestCase() {

    @get:Rule val mockito: MockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var lockscreenNoteTakingAvailability: LockscreenNoteTakingAvailability
    @Mock private lateinit var eventLogger: NoteTaskEventLogger

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    @Rule
    @JvmField
    val activityRule =
        ActivityTestRule(
            /* activityFactory= */ SingleActivityFactory {
                NoteTaskSetConsentActivity(lockscreenNoteTakingAvailability, eventLogger, testScope)
            },
            /* initialTouchMode= */ false,
            /* launchActivity= */ false,
        )

    @Before
    fun setUp() {
        val componentName = ComponentName(context, NoteTaskSetConsentActivity::class.java)
        context.packageManager.setComponentEnabledSetting(
            componentName,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    @After
    fun tearDown() {
        activityRule.finishActivity()
    }

    @Test
    fun onCreate_withAcceptedIntent_shouldSetConsentAndFinish() = runTest {
        val intent =
            Intent().apply {
                putExtra(
                    NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT,
                    NoteTaskSetConsentActivity.ConsentResult.ACCEPTED.name,
                )
            }
        activityRule.launchActivity(intent)

        verify(eventLogger).logConsentAccepted()
        verify(lockscreenNoteTakingAvailability).setLockscreenNoteTakingAccepted(true)
    }

    @Test
    fun onCreate_withCanceledIntent_shouldLogCanceledAndFinish() = runTest {
        val intent =
            Intent().apply {
                putExtra(
                    NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT,
                    NoteTaskSetConsentActivity.ConsentResult.CANCELED.name,
                )
            }
        activityRule.launchActivity(intent)

        verify(eventLogger).logConsentCanceled()
        verify(lockscreenNoteTakingAvailability, never()).setLockscreenNoteTakingAccepted(any())
    }

    @Test
    fun onCreate_withNullConsentResult_shouldNotLogOrSetConsentAndFinish() = runTest {
        val intent = Intent()
        activityRule.launchActivity(intent)

        verify(eventLogger, never()).logConsentAccepted()
        verify(eventLogger, never()).logConsentCanceled()
        verify(lockscreenNoteTakingAvailability, never()).setLockscreenNoteTakingAccepted(any())
    }
}
