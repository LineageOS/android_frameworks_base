/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.collection.coordinator

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.statusbar.notification.OnboardingAffordanceManager
import com.android.systemui.statusbar.notification.collection.InternalNotificationsApi
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.Invalidator
import com.android.systemui.statusbar.notification.collection.provider.SectionHeaderVisibilityProvider
import com.android.systemui.util.mockito.withArgCaptor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

@OptIn(InternalNotificationsApi::class, ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class HighlightsCoordinatorTest : SysuiTestCase() {
    @Mock private lateinit var pipeline: NotifPipeline
    @Mock private lateinit var sectionHeaderVisProvider: SectionHeaderVisibilityProvider

    private val onboardingMgr by lazy {
        OnboardingAffordanceManager("test highlight onboarding", sectionHeaderVisProvider)
    }

    private lateinit var coordinator: HighlightsCoordinator

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        coordinator = HighlightsCoordinator(TestScope(UnconfinedTestDispatcher()), onboardingMgr)
    }

    @Test
    fun testAttach_registersInvalidator() {
        coordinator.attach(pipeline)

        val invalidator =
            withArgCaptor<Invalidator> { verify(pipeline).addPreRenderInvalidator(capture()) }

        assertThat(invalidator.name).isEqualTo("highlights onboarding")
    }

    @Test
    fun testSectioner_isInSection_whenImportanceMax() {
        val entry =
            NotificationEntryBuilder().setImportance(NotificationManager.IMPORTANCE_MAX).build()

        assertThat(coordinator.highlightsSectioner.isInSection(entry)).isTrue()
    }

    @Test
    fun testSectioner_isNotInSection_whenImportanceLower() {
        val entry =
            NotificationEntryBuilder().setImportance(NotificationManager.IMPORTANCE_HIGH).build()

        assertThat(coordinator.highlightsSectioner.isInSection(entry)).isFalse()
    }
}
