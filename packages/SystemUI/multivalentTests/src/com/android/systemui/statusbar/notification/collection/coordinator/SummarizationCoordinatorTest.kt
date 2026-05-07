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

import android.app.Notification.EXTRA_SUMMARIZED_CONTENT
import android.content.applicationContext
import android.graphics.drawable.AnimatedVectorDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.statusbar.RankingBuilder
import com.android.systemui.statusbar.notification.NmSummarizationAllFlag
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.collection.coordinator.shared.NotificationSummarizationAllowAnimation
import com.android.systemui.statusbar.notification.collection.makeEntryOfPeopleType
import com.android.systemui.statusbar.notification.collection.mockNotifPipeline
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.data.repository.summarizationAnimationRepository
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.withArgCaptor
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations.initMocks
import org.mockito.kotlin.any
import org.mockito.kotlin.isNull
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class SummarizationCoordinatorTest : SysuiTestCase() {
    private lateinit var notifCollectionListener: NotifCollectionListener
    private val Kosmos.underTest by Kosmos.Fixture { summarizationCoordinator }

    private val kosmos = testKosmos()

    @Before
    fun setUp() {
        initMocks(this)

        val summDecorator = SummarizationDecorator(kosmos.applicationContext)
        val mockSummarizationDecorator = spy(summDecorator)
        whenever(mockSummarizationDecorator.getIconRes()).thenAnswer { _ ->
            AnimatedVectorDrawable() // be sure to construct a new AVD each time
        }
        kosmos.summarizationDecorator = mockSummarizationDecorator
        kosmos.summarizationCoordinator.attach(kosmos.mockNotifPipeline)
        notifCollectionListener = withArgCaptor {
            verify(kosmos.mockNotifPipeline).addCollectionListener(capture())
        }
    }

    @Test
    @EnableFlags(NmSummarizationAllFlag.FLAG_NAME)
    @DisableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleWithSummarization() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())

            notifCollectionListener.onEntryAdded(entry)

            val processedSummary =
                entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT)
            assertThat(processedSummary.toString()).isEqualTo("   $summarization")

            val checkSpans = SpannableStringBuilder(processedSummary)
            assertThat(
                    checkSpans.getSpans(
                        /* queryStart = */ 0,
                        /* queryEnd = */ 2,
                        /* kind = */ ImageSpan::class.java,
                    )
                )
                .isNotNull()

            // When animation flag is off, we should not populate repository
            assertThat(summarizationAnimationRepository.drawables[entry.key]).isNull()
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleWithSummarizationAnimatable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())

            notifCollectionListener.onEntryAdded(entry)

            val processedSummary =
                entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT)
            assertThat(processedSummary.toString()).isEqualTo("   $summarization")

            val checkSpans = SpannableStringBuilder(processedSummary)
            val drawable =
                checkSpans
                    .getSpans(
                        /* queryStart= */ 0,
                        /* queryEnd= */ 2,
                        /* kind= */ ImageSpan::class.java,
                    )
                    .get(0)
                    .drawable
            // The drawable that the span is decorated with is the same object
            // as the drawable stored in the repository.
            assertEquals(drawable, summarizationAnimationRepository.drawables[entry.key])
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleWithSummarizationAnimatable_updateReusesDrawable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())

            notifCollectionListener.onEntryAdded(entry)
            verify(kosmos.summarizationDecorator).decorateSummarization(any(), isNull())

            val processedSummary =
                entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT)
            assertThat(processedSummary.toString()).isEqualTo("   $summarization")

            val originalDrawable =
                SpannableStringBuilder(processedSummary)
                    .getSpans(
                        /* queryStart= */ 0,
                        /* queryEnd= */ 2,
                        /* kind= */ ImageSpan::class.java,
                    )
                    .get(0)
                    .drawable

            notifCollectionListener.onEntryUpdated(entry)

            val newDrawable =
                SpannableStringBuilder(processedSummary)
                    .getSpans(
                        /* queryStart= */ 0,
                        /* queryEnd= */ 2,
                        /* kind= */ ImageSpan::class.java,
                    )
                    .get(0)
                    .drawable

            assertNotNull(originalDrawable)
            assertEquals(originalDrawable, newDrawable)
        }

    @Test
    @EnableFlags(NmSummarizationAllFlag.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleUpdateSummarizationToNull() =
        kosmos.runTest {
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization("hello").build())
            notifCollectionListener.onEntryAdded(entry)
            assertThat(entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT))
                .isNotNull()

            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(null).build())
            notifCollectionListener.onEntryUpdated(entry)
            assertThat(entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT))
                .isNull()
        }

    @Test
    @EnableFlags(NmSummarizationAllFlag.FLAG_NAME)
    fun onBeforeRenderList_noStyle_appProvidedSummarization() =
        kosmos.runTest {
            val summarization = "hello"
            val entry =
                kosmos.buildNotificationEntry {
                    modifyNotification(context).setSummarizedContent(summarization)
                }

            notifCollectionListener.onEntryAdded(entry)

            val processedSummary =
                entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT)
            assertThat(processedSummary.toString()).isEqualTo("   $summarization")
            val checkSpans = SpannableStringBuilder(processedSummary)
            assertThat(
                    checkSpans.getSpans(
                        /* queryStart = */ 0,
                        /* queryEnd = */ 2,
                        /* kind = */ ImageSpan::class.java,
                    )
                )
                .isNotNull()
        }

    @Test
    @EnableFlags(NmSummarizationAllFlag.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleWithoutSummarization() =
        kosmos.runTest {
            val entry = kosmos.makeEntryOfPeopleType()
            notifCollectionListener.onEntryAdded(entry)

            assertThat(entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT))
                .isNull()
        }

    @Test
    @EnableFlags(NmSummarizationAllFlag.FLAG_NAME)
    fun onBeforeRenderList_messagingStyleWithSummarization_summarizationAddedAfterPost() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()

            notifCollectionListener.onEntryAdded(entry)
            assertThat(entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT))
                .isNull()

            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())

            whenever(kosmos.mockNotifPipeline.allNotifs).thenReturn(listOf(entry))

            notifCollectionListener.onRankingApplied()

            val processedSummary =
                entry.sbn.notification.extras.getCharSequence(EXTRA_SUMMARIZED_CONTENT)
            assertThat(processedSummary.toString()).isEqualTo("   $summarization")

            val checkSpans = SpannableStringBuilder(processedSummary)
            assertThat(
                    checkSpans.getSpans(
                        /* queryStart = */ 0,
                        /* queryEnd = */ 2,
                        /* kind = */ ImageSpan::class.java,
                    )
                )
                .isNotNull()
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onBeforeRenderList_cleanupSummarizationAnimatable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())

            notifCollectionListener.onEntryAdded(entry)
            assertNotNull(summarizationAnimationRepository.drawables[entry.key])
            notifCollectionListener.onEntryCleanUp(entry)
            assertNull(summarizationAnimationRepository.drawables[entry.key])
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onUiModeChanged_regeneratesDrawable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())
            notifCollectionListener.onEntryAdded(entry)
            val originalDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(originalDrawable)
            whenever(kosmos.mockNotifPipeline.allNotifs).thenReturn(listOf(entry))
            (kosmos.underTest as ConfigurationController.ConfigurationListener).onUiModeChanged()
            val newDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(newDrawable)
            assertThat(newDrawable).isNotEqualTo(originalDrawable)
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onThemeChanged_regeneratesDrawable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())
            notifCollectionListener.onEntryAdded(entry)
            val originalDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(originalDrawable)
            whenever(kosmos.mockNotifPipeline.allNotifs).thenReturn(listOf(entry))
            (kosmos.underTest as ConfigurationController.ConfigurationListener).onThemeChanged()
            val newDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(newDrawable)
            assertThat(newDrawable).isNotEqualTo(originalDrawable)
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onDensityOrFontScaleChanged_regeneratesDrawable() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())
            notifCollectionListener.onEntryAdded(entry)
            val originalDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(originalDrawable)
            whenever(kosmos.mockNotifPipeline.allNotifs).thenReturn(listOf(entry))
            (kosmos.underTest as ConfigurationController.ConfigurationListener)
                .onDensityOrFontScaleChanged()
            val newDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(newDrawable)
            assertThat(newDrawable).isNotEqualTo(originalDrawable)
        }

    @Test
    @EnableFlags(NotificationSummarizationAllowAnimation.FLAG_NAME)
    fun onUiModeChanged_alreadyPlayed_preservesState() =
        kosmos.runTest {
            val summarization = "hello"
            val entry = kosmos.makeEntryOfPeopleType()
            entry.setRanking(RankingBuilder(entry.ranking).setSummarization(summarization).build())
            notifCollectionListener.onEntryAdded(entry)
            summarizationAnimationRepository.animationHistory[entry.key] =
                com.android.systemui.statusbar.notification.data.repository.AnimationState
                    .HAS_ANIMATED
            val originalDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(originalDrawable)
            whenever(kosmos.mockNotifPipeline.allNotifs).thenReturn(listOf(entry))
            (kosmos.underTest as ConfigurationController.ConfigurationListener).onUiModeChanged()
            val newDrawable = summarizationAnimationRepository.drawables[entry.key]
            assertNotNull(newDrawable)
            assertThat(newDrawable).isNotEqualTo(originalDrawable)
            assertEquals(
                com.android.systemui.statusbar.notification.data.repository.AnimationState
                    .HAS_ANIMATED,
                summarizationAnimationRepository.animationHistory[entry.key],
            )
        }
}
