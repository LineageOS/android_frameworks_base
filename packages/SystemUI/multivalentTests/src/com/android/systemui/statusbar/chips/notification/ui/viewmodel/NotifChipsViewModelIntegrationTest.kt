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

package com.android.systemui.statusbar.chips.notification.ui.viewmodel

import android.app.Flags.FLAG_METRIC_VALUE_ALTERNATIVE_STRINGS
import android.app.Notification
import android.app.Notification.Metric
import android.app.Notification.Metric.FixedDate
import android.app.Notification.Metric.FixedFloat
import android.app.Notification.Metric.FixedInt
import android.app.Notification.Metric.FixedText
import android.app.Notification.Metric.FixedTime
import android.app.Notification.Metric.MetricValue
import android.app.Notification.Metric.TimeDifference
import android.app.Notification.MetricStyle
import android.content.applicationContext
import android.content.testableContext
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModels
import com.android.systemui.statusbar.NotificationLockscreenUserManager.REDACTION_TYPE_NONE
import com.android.systemui.statusbar.chips.notification.domain.interactor.statusBarNotificationChipsInteractor
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.ColorsModel
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ChipIcon
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.ChipIcon.StatusBarNotificationIcon
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel.Content as ChipContent
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.buildPromotedOngoingEntry
import com.android.systemui.statusbar.notification.domain.interactor.renderNotificationListInteractor
import com.android.systemui.statusbar.notification.promoted.promotedNotificationContentExtractor
import com.android.systemui.statusbar.notification.row.RowImageInflater
import com.android.systemui.statusbar.notification.row.shared.HeadsUpStatusBarModel
import com.android.systemui.statusbar.notification.row.shared.NotificationContentModel
import com.android.systemui.testKosmosNew
import com.android.systemui.util.time.fakeSystemClock
import com.google.common.truth.Truth.assertThat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import org.junit.Before
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@EnableFlags(
    android.app.Flags.FLAG_API_METRIC_STYLE,
    android.app.Flags.FLAG_API_NOTIFICATION_SEMANTIC_STYLE,
    android.app.Flags.FLAG_METRIC_VALUE_ALTERNATIVE_STRINGS,
)
class NotifChipsViewModelIntegrationTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.rowImageInflater by Kosmos.Fixture {
        RowImageInflater.newInstance(previousIndex = null, reinflating = false)
    }
    private val Kosmos.imageModelProvider by Kosmos.Fixture {
        rowImageInflater.useForContentModel()
    }
    private var Kosmos.notificationWhen: Long by Kosmos.Fixture {
        fakeSystemClock.currentTimeMillis() + 7.minutes.inWholeMilliseconds
    }

    private val underTest by lazy { kosmos.notifChipsViewModel }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setUp() {
        kosmos.statusBarNotificationChipsInteractor.start()
    }

    @Test
    fun defaultNotification_isTimerToWhen() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(buildNotificationEntryWithChip {})

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipIsCountdownToWhen(chip)
    }

    @Test
    fun notificationWithHistoricalWhen_isTimerToWhen() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        // Set the notification time to 4 minutes ago, instead of 7 minutes in the future.
        notificationWhen = fakeSystemClock.currentTimeMillis() - 4.minutes.inWholeMilliseconds

        setNotifs(buildNotificationEntryWithChip {})

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipIsCountdownToWhen(chip)
    }

    @Test
    fun notificationWithShortCriticalText_isTextChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                // just set short critical text to a string
                setShortCriticalText("Hello!")
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) { assertThat(it.text).isEqualTo("Hello!") }
    }

    @Test
    fun notificationWithEmptyShortCriticalText_isIconOnlyChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                // just set short critical text to empty string -- should override the timer logic
                setShortCriticalText("")
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.IconOnly>(chip)
    }

    @Test
    fun notificationWithNullShortCriticalText_isTimerToWhen() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                // set short critical text to null -- should be ignored
                setShortCriticalText(null)
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipIsCountdownToWhen(chip)
    }

    @Test
    fun notificationWithMetricStyleFixedText_isTextChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip { withMetricStyle(FixedText("120 bpm"), "Heart Rate") }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) { assertThat(it.text).isEqualTo("120 bpm") }
    }

    @Test
    fun notificationWithMetricStyleEmptyFixedText_isIconOnlyChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(buildNotificationEntryWithChip { withMetricStyle(FixedText(""), "Label") })

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.IconOnly>(chip)
    }

    @Test
    fun notificationWithMetricStyleFixedInt_isTextChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(buildNotificationEntryWithChip { withMetricStyle(FixedInt(123456), "Steps") })

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.TextVariants>(chip) {
            assertThat(it.textVariants).containsExactly("123,456", "123K").inOrder()
        }
    }

    @Test
    fun notificationWithMetricStyleFixedDate_isTextChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(FixedDate(LocalDate.of(2025, 8, 13)), "Date")
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) { assertThat(it.text).isEqualTo("8/13/2025") }
    }

    @Test
    fun notificationWithMetricStyleFixedTime_isTextChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(FixedTime(LocalTime.of(14, 30)), "Time")
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) {
            assertThat(it.text).isEqualTo("2:30\u202fPM")
        }
    }

    @Test
    fun notificationWithMetricStyleFixedFloat_isTextVariantsChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip { withMetricStyle(FixedFloat(123456.78f), "Distance") }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.TextVariants>(chip) {
            assertThat(it.textVariants).containsExactly("123,456.78", "123K").inOrder()
        }
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_API_NOTIFICATION_CHIP)
    fun notificationWithMetricStyleSemanticStyle_chipApiDisabled_noSemanticColors() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        value = FixedText("120 bpm"),
                        label = "Heart Rate",
                        semanticStyle = Notification.SEMANTIC_STYLE_SAFE,
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertThat(chip.colors).isEqualTo(ColorsModel.SystemThemed)
        }

    @Test
    @EnableFlags(android.app.Flags.FLAG_API_NOTIFICATION_CHIP)
    fun notificationWithMetricStyleSemanticStyle_chipApiEnabled_hasDefaultColors() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        value = FixedText("120 bpm"),
                        label = "Heart Rate",
                        semanticStyle = Notification.SEMANTIC_STYLE_UNSPECIFIED,
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertThat(chip.colors).isEqualTo(ColorsModel.SystemThemed)
        }

    @Test
    @EnableFlags(android.app.Flags.FLAG_API_NOTIFICATION_CHIP)
    fun notificationWithMetricStyleSemanticStyle_usingChipApi_hasSemanticColor() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(
                    value = FixedText("120 bpm"),
                    label = "Heart Rate",
                    semanticStyle = Notification.SEMANTIC_STYLE_SAFE,
                )
                setCompactContent(
                    Notification.BasicCompactContent(Notification.CompactText.useStyleMetric(0))
                        .setSemanticStyle(Notification.SEMANTIC_STYLE_SAFE)
                )
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertIsInstance<ColorsModel.SystemThemedWithOverride>(chip.colors) { colors ->
            val expectedColorRes =
                Notification.semanticStyleToColorRes(Notification.SEMANTIC_STYLE_SAFE)
            assertThat(colors.textRes).isEqualTo(expectedColorRes)
        }
    }

    @Test
    fun notificationWithMetricStyleTimeDifferenceTimer_isTimerChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)
        val targetInstant =
            Instant.ofEpochMilli(
                fakeSystemClock.currentTimeMillis() + 10.minutes.inWholeMilliseconds
            )

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(
                    TimeDifference.forTimer(targetInstant, TimeDifference.FORMAT_ADAPTIVE),
                    "Timer",
                )
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Timer>(chip) { timer ->
            assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.ADAPTIVE)
            assertIsInstance<Chronometer.Running>(timer.value) { running ->
                assertThat(running.isCountdown).isTrue()
                assertThat(running.eventTime).isEqualTo(EventTime.ClockTime(targetInstant))
            }
        }
    }

    @Test
    fun notificationWithMetricStyleTimeDifferenceStopwatch_isStopwatchChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)
        val startInstant =
            Instant.ofEpochMilli(
                fakeSystemClock.currentTimeMillis() - 5.minutes.inWholeMilliseconds
            )

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(
                    TimeDifference.forStopwatch(startInstant, TimeDifference.FORMAT_CHRONOMETER),
                    "Stopwatch",
                )
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Timer>(chip) { timer ->
            assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.CHRONOMETER)
            assertIsInstance<Chronometer.Running>(timer.value) { running ->
                assertThat(running.isCountdown).isFalse()
                assertThat(running.eventTime).isEqualTo(EventTime.ClockTime(startInstant))
            }
        }
    }

    @Test
    fun notificationWithMetricStyleTimeDifferenceStopwatchElapsedRealtime_isElapsedRealtimeStopwatch() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)
            val startElapsedRealtime =
                fakeSystemClock.elapsedRealtime() - 5.minutes.inWholeMilliseconds

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        TimeDifference.forStopwatch(
                            startElapsedRealtime,
                            TimeDifference.FORMAT_CHRONOMETER,
                        ),
                        "Stopwatch",
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertChipContentIs<ChipContent.Timer>(chip) { timer ->
                assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.CHRONOMETER)
                assertIsInstance<Chronometer.Running>(timer.value) { running ->
                    assertThat(running.isCountdown).isFalse()
                    assertThat(running.eventTime)
                        .isEqualTo(EventTime.ElapsedRealtime(startElapsedRealtime))
                }
            }
        }

    @Test
    fun notificationWithMetricStyleTimeDifferenceStopwatchAdaptiveFormat_isAdaptiveFormat() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)
            val startInstant =
                Instant.ofEpochMilli(
                    fakeSystemClock.currentTimeMillis() - 5.minutes.inWholeMilliseconds
                )

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        TimeDifference.forStopwatch(startInstant, TimeDifference.FORMAT_ADAPTIVE),
                        "Stopwatch",
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertChipContentIs<ChipContent.Timer>(chip) { timer ->
                assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.ADAPTIVE)
                assertIsInstance<Chronometer.Running>(timer.value) { running ->
                    assertThat(running.isCountdown).isFalse()
                    assertThat(running.eventTime).isEqualTo(EventTime.ClockTime(startInstant))
                }
            }
        }

    @Test
    fun notificationWithMetricStyleTimeDifferencePausedTimer_isPausedTimerChip() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)
        val pausedDuration = Duration.ofMinutes(10)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(
                    TimeDifference.forPausedTimer(pausedDuration, TimeDifference.FORMAT_ADAPTIVE),
                    "Paused",
                )
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Timer>(chip) { timer ->
            assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.ADAPTIVE)
            assertIsInstance<Chronometer.Paused>(timer.value) { paused ->
                assertThat(paused.atDuration).isEqualTo(pausedDuration)
            }
        }
    }

    @Test
    fun notificationWithMetricStyleTimeDifferenceTimerElapsedRealtime_isElapsedRealtimeTimer() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)
            val targetElapsedRealtime =
                fakeSystemClock.elapsedRealtime() + 5.minutes.inWholeMilliseconds

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        TimeDifference.forTimer(
                            targetElapsedRealtime,
                            TimeDifference.FORMAT_ADAPTIVE,
                        ),
                        "Timer",
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertChipContentIs<ChipContent.Timer>(chip) { timer ->
                assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.ADAPTIVE)
                assertIsInstance<Chronometer.Running>(timer.value) { running ->
                    assertThat(running.isCountdown).isTrue()
                    assertThat(running.eventTime)
                        .isEqualTo(EventTime.ElapsedRealtime(targetElapsedRealtime))
                }
            }
        }

    @Test
    fun notificationWithMetricStyleTimeDifferenceTimerChronometerFormat_isChronometerFormat() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)
            val targetInstant =
                Instant.ofEpochMilli(
                    fakeSystemClock.currentTimeMillis() + 15.minutes.inWholeMilliseconds
                )

            setNotifs(
                buildNotificationEntryWithChip {
                    withMetricStyle(
                        TimeDifference.forTimer(targetInstant, TimeDifference.FORMAT_CHRONOMETER),
                        "Timer",
                    )
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertChipContentIs<ChipContent.Timer>(chip) { timer ->
                assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.CHRONOMETER)
                assertIsInstance<Chronometer.Running>(timer.value) { running ->
                    assertThat(running.isCountdown).isTrue()
                    assertThat(running.eventTime).isEqualTo(EventTime.ClockTime(targetInstant))
                }
            }
        }

    @Test
    fun notificationWithMetricStyleMultipleMetrics_usesFirstMetric() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(FixedText("First Metric"), "Label 1")
                    .addMetric(FixedText("Second Metric"), "Label 2")
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) {
            assertThat(it.text).isEqualTo("First Metric")
        }
    }

    @Test
    fun notificationWithMetricStyleCriticalMetricSet_usesCriticalMetric() = kosmos.runTest {
        val latest by collectLastValue(underTest.chips)

        setNotifs(
            buildNotificationEntryWithChip {
                withMetricStyle(FixedText("First Metric"), "Label 1")
                    .addMetric(FixedText("Critical Metric"), "Label 2")
                    .setCriticalMetric(1)
            }
        )

        val chip = assertSoleChip(latest)
        assertChipIconIs<StatusBarNotificationIcon>(chip)
        assertChipContentIs<ChipContent.Text>(chip) {
            assertThat(it.text).isEqualTo("Critical Metric")
        }
    }

    @Test
    fun notificationWithMetricStyleAndShortCriticalText_shortCriticalTextTakesPrecedence() =
        kosmos.runTest {
            val latest by collectLastValue(underTest.chips)

            setNotifs(
                buildNotificationEntryWithChip {
                    setShortCriticalText("Override Text")
                    withMetricStyle(FixedText("Metric Text"), "Label")
                }
            )

            val chip = assertSoleChip(latest)
            assertChipIconIs<StatusBarNotificationIcon>(chip)
            assertChipContentIs<ChipContent.Text>(chip) {
                assertThat(it.text).isEqualTo("Override Text")
            }
        }

    private fun Kosmos.setNotifs(vararg notifs: NotificationEntry) {
        renderNotificationListInteractor.setRenderedList(notifs.toList())
    }

    private fun Notification.Builder.withMetricStyle(
        value: MetricValue,
        label: CharSequence,
        semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    ): MetricStyle = MetricStyle().addMetric(value, label, semanticStyle).also { setStyle(it) }

    private fun MetricStyle.addMetric(
        value: MetricValue,
        label: CharSequence,
        semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    ): MetricStyle = addMetric(Metric(value, label, semanticStyle))

    private fun Kosmos.extractPromotedContent(
        entry: NotificationEntry
    ): PromotedNotificationContentModels? {
        val recoveredBuilder =
            Notification.Builder.recoverBuilder(applicationContext, entry.sbn.notification)
        return promotedNotificationContentExtractor.extractContent(
            entry = entry,
            recoveredBuilder = recoveredBuilder,
            redactionType = REDACTION_TYPE_NONE,
            imageModelProvider = imageModelProvider,
            packageContext = applicationContext,
            systemUiContext = testableContext,
        )
    }

    private fun Kosmos.buildNotificationEntryWithChip(
        entryBuilder: NotificationEntryBuilder.() -> Unit = {},
        notificationBuilder: Notification.Builder.() -> Unit,
    ): NotificationEntry {
        val entry: NotificationEntry = buildPromotedOngoingEntry {
            entryBuilder()
            modifyNotification(applicationContext).apply {
                setWhen(notificationWhen)
                notificationBuilder()
            }
        }
        // Set the promoted content
        entry.setContentModel(
            NotificationContentModel(
                headsUpStatusBarModel = HeadsUpStatusBarModel("private", "public"),
                promotedContent = extractPromotedContent(entry),
            )
        )
        return entry
    }

    private fun assertSoleChip(
        list: List<OngoingActivityChipModel.Active>?
    ): OngoingActivityChipModel.Active {
        assertThat(list).hasSize(1)
        return list!![0]
    }

    private inline fun <reified T> assertIsInstance(obj: Any?, also: (T) -> Unit = {}) {
        assertThat(obj).isInstanceOf(T::class.java)
        also(obj as T)
    }

    private inline fun <reified T : ChipIcon> assertChipIconIs(
        chip: OngoingActivityChipModel.Active,
        also: (T) -> Unit = {},
    ) = assertIsInstance<T>(chip.icon, also)

    private inline fun <reified T : ChipContent> assertChipContentIs(
        chip: OngoingActivityChipModel.Active,
        also: (T) -> Unit = {},
    ) = assertIsInstance(chip.content, also)

    private fun Kosmos.assertChipIsCountdownToWhen(chip: OngoingActivityChipModel.Active) {
        assertChipContentIs<ChipContent.Timer>(chip) { timer ->
            assertThat(timer.format).isEqualTo(ChipContent.Timer.Format.ADAPTIVE)
            assertIsInstance<Chronometer.Running>(timer.value) { running ->
                assertThat(running.isCountdown).isTrue()
                val whenInstant = Instant.ofEpochMilli(notificationWhen)
                assertThat(running.eventTime).isEqualTo(EventTime.ClockTime(whenInstant))
            }
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.progressionOf(
                StatusBarHeadline.FLAG_NAME,
                android.app.Flags.FLAG_API_NOTIFICATION_CHIP,
            )
        }
    }
}
