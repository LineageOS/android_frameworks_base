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

package com.android.printspooler.model

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.print.PrintJobId
import android.print.PrintJobInfo
import android.print.flags.Flags.FLAG_ENABLE_PRINT_SPOOLER_AUTO_UNBIND
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.printspooler.R
import com.android.printspooler.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
class NotificationControllerTest {

    @get:Rule
    val setFlagsRule = SetFlagsRule()

    private lateinit var mockNotificationManager: NotificationManager
    private lateinit var mockPackageManager: PackageManager
    private lateinit var spiedContext: Context
    private lateinit var controller: NotificationController
    private lateinit var mockCustomIconCache: CustomPrinterIconCache

    @Before
    fun setup() {
        mockNotificationManager = mock<NotificationManager>()
        mockPackageManager = mock<PackageManager>()
        spiedContext = org.mockito.Mockito.spy(ApplicationProvider.getApplicationContext<Context>())

        doReturn(
            mockNotificationManager
        ).whenever(spiedContext).getSystemService(Context.NOTIFICATION_SERVICE)
        whenever(spiedContext.packageManager).thenReturn(mockPackageManager)
        whenever(mockPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false)

        // Stub all resource lookups on spiedContext
        doReturn(
            "Progress"
        ).whenever(spiedContext).getString(eq(R.string.notification_channel_progress))
        doReturn(
            "Failure"
        ).whenever(spiedContext).getString(eq(R.string.notification_channel_failure))
        doReturn("Cancel").whenever(spiedContext).getString(eq(R.string.cancel))
        doReturn("Restart").whenever(spiedContext).getString(eq(R.string.restart))
        doReturn(
            "Printing %s"
        ).whenever(spiedContext).getString(eq(R.string.printing_notification_title_template), any())
        doReturn(
            "Failed %s"
        ).whenever(spiedContext).getString(eq(R.string.failed_notification_title_template), any())
        doReturn(
            "Blocked %s"
        ).whenever(spiedContext).getString(eq(R.string.blocked_notification_title_template), any())
        doReturn(
            "Cancelling %s"
        ).whenever(
            spiedContext
        ).getString(eq(R.string.cancelling_notification_title_template), any())

        doReturn(0x111111).whenever(spiedContext).getColor(eq(R.color.print_status_queued))
        doReturn(0x222222).whenever(spiedContext).getColor(eq(R.color.print_status_printing))
        doReturn(0x333333).whenever(spiedContext).getColor(eq(R.color.print_status_blocked))
        doReturn(0x444444).whenever(spiedContext).getColor(eq(R.color.print_status_failed))
        doReturn(0xFF555555.toInt()).whenever(spiedContext)
                .getColor(eq(R.color.print_status_completed))

        doReturn(
            "Printed %s"
        ).whenever(
            spiedContext
        ).getString(eq(R.string.completed_notification_title_template), any())
        doReturn(
            "Print job completed"
        ).whenever(spiedContext).getString(eq(R.string.print_completed))
        doReturn(
            "Print canceled"
        ).whenever(spiedContext).getString(eq(R.string.print_canceled))

        mockCustomIconCache = mock<CustomPrinterIconCache>()
        controller = NotificationController(spiedContext, mockCustomIconCache)
    }

    private fun mockPrintJob(
        id: String,
        state: Int,
        progress: Float = -1f,
        status: String? = null,
        printerName: String = "Test Printer",
        label: String = "Test Document",
        isCancelling: Boolean = false
    ): PrintJobInfo {
        val printJob = mock<PrintJobInfo>()
        val printJobId = mock<PrintJobId>()
        whenever(printJobId.flattenToString()).thenReturn(id)
        whenever(printJob.id).thenReturn(printJobId)
        whenever(printJob.state).thenReturn(state)
        whenever(printJob.progress).thenReturn(progress)
        whenever(printJob.getStatus(any())).thenReturn(status)
        whenever(printJob.printerName).thenReturn(printerName)
        whenever(printJob.label).thenReturn(label)
        whenever(printJob.isCancelling).thenReturn(isCancelling)
        return printJob
    }

    private fun mockSaveAsPdfPrintJob(
        id: String,
        state: Int,
        progress: Float = -1f,
        status: String? = null,
        printerName: String = "Save as PDF",
        label: String = "Test Document",
        isCancelling: Boolean = false
    ): PrintJobInfo {
        val printJob = mockPrintJob(id, state, progress, status, printerName, label, isCancelling)
        val printerId = PrintSpoolerService.getPdfPrinterId(spiedContext)
        whenever(printJob.printerId).thenReturn(printerId)
        return printJob
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsDisabledNoRequestPromotedOngoingTest() {
        val job =
            mockPrintJob(
                "job1",
                PrintJobInfo.STATE_STARTED,
                0.5f,
                "Printing",
                "fake-printer-name",
                "Doc"
            )
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val notification = captor.value
        assertThat(notification.extras.getBoolean("android.requestPromotedOngoing")).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledPromotesOldestActiveJobOnlyTest() {
        val activeJob1 = mockPrintJob("job1", PrintJobInfo.STATE_STARTED, 0.5f)
        val activeJob2 = mockPrintJob("job2", PrintJobInfo.STATE_QUEUED)
        val inactiveJob = mockPrintJob("job3", PrintJobInfo.STATE_FAILED)

        // Queue order: activeJob1 (oldest), activeJob2, inactiveJob
        controller.onUpdateNotifications(listOf(activeJob1, activeJob2, inactiveJob))

        val captor1 = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor1.capture())
        assertThat(captor1.value.extras.getBoolean("android.requestPromotedOngoing")).isTrue()

        val captor2 = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job2"), eq(0), captor2.capture())
        assertThat(captor2.value.extras.getBoolean("android.requestPromotedOngoing")).isFalse()

        val captor3 = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job3"), eq(0), captor3.capture())
        assertThat(captor3.value.extras.getBoolean("android.requestPromotedOngoing")).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledTextLayoutTest() {
        val job =
            mockPrintJob(
                "job1",
                PrintJobInfo.STATE_STARTED,
                0.5f,
                "Page 2 of 10",
                "fake-printer-name",
                "MyPhotos.pdf"
            )
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val notification = captor.value
        val expectedTitle = spiedContext.getString(
            R.string.printing_notification_title_template,
            "MyPhotos.pdf"
        )
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        ).isEqualTo(expectedTitle)
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        ).isEqualTo("Page 2 of 10")
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString()
        ).isEqualTo("fake-printer-name")
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledTextLayoutNullStatusTest() {
        val job =
            mockPrintJob(
                "job1",
                PrintJobInfo.STATE_STARTED,
                0.5f,
                null,
                "fake-printer-name",
                "MyPhotos.pdf"
            )
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val notification = captor.value
        val expectedTitle = spiedContext.getString(
            R.string.printing_notification_title_template,
            "MyPhotos.pdf"
        )
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        ).isEqualTo(expectedTitle)
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        ).isEqualTo("fake-printer-name")
        assertThat(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun progressStyleQueuedStateTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_QUEUED, -1f, "Pending", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val extras = captor.value.extras
        assertThat(
            extras.getString(Notification.EXTRA_TEMPLATE)
        ).isEqualTo("android.app.Notification\$ProgressStyle")
        assertThat(extras.getBoolean("android.progressIndeterminate")).isTrue()

        val segments = extras.getParcelableArrayList("android.progressSegments", Bundle::class.java)
        assertThat(segments).isNotNull()
        assertThat(segments!!.size).isEqualTo(1)
        val expectedColor = spiedContext.getColor(R.color.print_status_queued)
        assertThat(segments[0].getInt("colorInt")).isEqualTo(expectedColor)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun progressStyleStartedStateWithProgressTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_STARTED, 0.45f, "Printing", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val extras = captor.value.extras
        assertThat(
            extras.getString(Notification.EXTRA_TEMPLATE)
        ).isEqualTo("android.app.Notification\$ProgressStyle")
        assertThat(extras.getBoolean("android.progressIndeterminate")).isFalse()
        assertThat(extras.getInt("android.progress")).isEqualTo(45)

        val segments = extras.getParcelableArrayList("android.progressSegments", Bundle::class.java)
        assertThat(segments).isNotNull()
        assertThat(segments!!.size).isEqualTo(1)
        val expectedColor = spiedContext.getColor(R.color.print_status_printing)
        assertThat(segments[0].getInt("colorInt")).isEqualTo(expectedColor)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun progressStyleStartedStateWithoutProgressFallbackTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_STARTED, -1f, "Printing", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val extras = captor.value.extras
        assertThat(
            extras.getString(Notification.EXTRA_TEMPLATE)
        ).isEqualTo("android.app.Notification\$ProgressStyle")
        assertThat(extras.getBoolean("android.progressIndeterminate")).isTrue()

        val segments = extras.getParcelableArrayList("android.progressSegments", Bundle::class.java)
        assertThat(segments).isNotNull()
        assertThat(segments!!.size).isEqualTo(1)
        val expectedColor = spiedContext.getColor(R.color.print_status_printing)
        assertThat(segments[0].getInt("colorInt")).isEqualTo(expectedColor)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun progressStyleBlockedStateTest() {
        val job =
            mockPrintJob(
                "job1",
                PrintJobInfo.STATE_BLOCKED,
                0.3f,
                "Out of Paper",
                "fake-printer-name"
            )
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val extras = captor.value.extras
        assertThat(
            extras.getString(Notification.EXTRA_TEMPLATE)
        ).isEqualTo("android.app.Notification\$ProgressStyle")
        assertThat(extras.getBoolean("android.progressIndeterminate")).isFalse()
        assertThat(extras.getInt("android.progress")).isEqualTo(30)

        val segments = extras.getParcelableArrayList("android.progressSegments", Bundle::class.java)
        assertThat(segments).isNotNull()
        assertThat(segments!!.size).isEqualTo(1)
        val expectedColor = spiedContext.getColor(R.color.print_status_blocked)
        assertThat(segments[0].getInt("colorInt")).isEqualTo(expectedColor)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun progressStyleFailedStateTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_FAILED, 0.8f, "Failed", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val extras = captor.value.extras
        assertThat(
            extras.getString(Notification.EXTRA_TEMPLATE)
        ).isEqualTo("android.app.Notification\$ProgressStyle")
        assertThat(extras.getBoolean("android.progressIndeterminate")).isFalse()
        assertThat(extras.getInt("android.progress")).isEqualTo(80)

        val segments = extras.getParcelableArrayList("android.progressSegments", Bundle::class.java)
        assertThat(segments).isNotNull()
        assertThat(segments!!.size).isEqualTo(1)
        val expectedColor = spiedContext.getColor(R.color.print_status_failed)
        assertThat(segments[0].getInt("colorInt")).isEqualTo(expectedColor)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun onlyAlertOnceFlagDisabledStartedJobTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_STARTED, 0.5f, "Printing", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        assertThat(captor.value.flags and Notification.FLAG_ONLY_ALERT_ONCE)
                .isEqualTo(Notification.FLAG_ONLY_ALERT_ONCE)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun onlyAlertOnceFlagDisabledFailedJobTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_FAILED, 0.8f, "Failed", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        assertThat(captor.value.flags and Notification.FLAG_ONLY_ALERT_ONCE)
                .isEqualTo(Notification.FLAG_ONLY_ALERT_ONCE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun onlyAlertOnceFlagEnabledStartedJobTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_STARTED, 0.5f, "Printing", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        assertThat(captor.value.flags and Notification.FLAG_ONLY_ALERT_ONCE)
                .isEqualTo(Notification.FLAG_ONLY_ALERT_ONCE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun onlyAlertOnceFlagEnabledFailedJobTest() {
        val job =
            mockPrintJob("job1", PrintJobInfo.STATE_FAILED, 0.8f, "Failed", "fake-printer-name")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        assertThat(captor.value.flags and Notification.FLAG_ONLY_ALERT_ONCE).isEqualTo(0)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledPrintJobCompletedNotificationPostedTest() {
        val job = mockPrintJob(
            id = "job1",
            state = PrintJobInfo.STATE_COMPLETED,
            printerName = "fake-printer-name",
            label = "MyPhotos.pdf"
        )
        controller.onPrintJobCompleted(job)

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val notification = captor.value
        val expectedTitle = spiedContext.getString(
            R.string.completed_notification_title_template,
            "MyPhotos.pdf"
        )
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        ).isEqualTo(expectedTitle)
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        ).isEqualTo("Print job completed")
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString()
        ).isEqualTo("fake-printer-name")
        assertThat(notification.flags and Notification.FLAG_ONGOING_EVENT).isEqualTo(0)
        assertThat(notification.color).isEqualTo(Notification.COLOR_DEFAULT)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledPrintJobCompletedRemovesNotificationTrackingTest() {
        val job = mockPrintJob(
            id = "job1",
            state = PrintJobInfo.STATE_STARTED,
            printerName = "fake-printer-name",
            label = "MyPhotos.pdf"
        )

        // 1. Start tracking the notification
        controller.onUpdateNotifications(listOf(job))

        // 2. Complete the print job
        controller.onPrintJobCompleted(job)

        // 3. Trigger notification update without this job
        controller.onUpdateNotifications(listOf())

        // 4. Verify the notification manager was never requested to cancel this job notification
        verify(mockNotificationManager, times(0)).cancel(eq("job1"), eq(0))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LIVE_UPDATE_NOTIFICATIONS)
    fun liveUpdateNotificationsEnabledPrintJobCanceledNotificationPostedTest() {
        val job = mockPrintJob(
            id = "job1",
            state = PrintJobInfo.STATE_CANCELED,
            printerName = "fake-printer-name",
            label = "MyPhotos.pdf"
        )

        controller.onPrintJobCanceled(job)

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        val notification = captor.value
        val expectedTitle = spiedContext.getString(
            R.string.printing_notification_title_template,
            "MyPhotos.pdf"
        )
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        ).isEqualTo(expectedTitle)
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        ).isEqualTo("Print canceled")
        assertThat(
            notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString()
        ).isEqualTo("fake-printer-name")
        assertThat(notification.flags and Notification.FLAG_ONGOING_EVENT).isEqualTo(0)
    }

    @Test
    fun saveToPdfJobsNoNotificationsPostedTest() {
        val failedJob = mockSaveAsPdfPrintJob("pdf_job_failed", PrintJobInfo.STATE_FAILED)
        controller.onUpdateNotifications(listOf(failedJob))

        val completedJob = mockSaveAsPdfPrintJob("pdf_job_completed", PrintJobInfo.STATE_COMPLETED)
        controller.onPrintJobCompleted(completedJob)

        val canceledJob = mockSaveAsPdfPrintJob("pdf_job_canceled", PrintJobInfo.STATE_CANCELED)
        controller.onPrintJobCanceled(canceledJob)

        verify(mockNotificationManager, times(0)).notify(any(), any(), any())
    }

    @Test
    @DisableFlags(FLAG_ENABLE_PRINT_SPOOLER_AUTO_UNBIND)
    fun deleteIntent_whenFlagDisabled_isNullForFailedJob() {
        val job = mockPrintJob("job1", PrintJobInfo.STATE_FAILED, 0.8f, "Failed", "fake-printer")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        // Verify delete intent is not present for failed jobs
        assertThat(captor.value.deleteIntent).isNull()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PRINT_SPOOLER_AUTO_UNBIND)
    fun deleteIntent_whenFlagEnabled_isAttachedToFailedJob() {
        val job = mockPrintJob("job1", PrintJobInfo.STATE_FAILED, 0.8f, "Failed", "fake-printer")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        // Verify delete intent is present for failed jobs
        assertThat(captor.value.deleteIntent).isNotNull()
    }

    @Test
    @EnableFlags(FLAG_ENABLE_PRINT_SPOOLER_AUTO_UNBIND)
    fun deleteIntent_whenFlagEnabled_NotAttachedToStartedJobTest() {
        val job = mockPrintJob("job1", PrintJobInfo.STATE_STARTED, 0.5f, "Printing", "fake-printer")
        controller.onUpdateNotifications(listOf(job))

        val captor = ArgumentCaptor.forClass(Notification::class.java)
        verify(mockNotificationManager).notify(eq("job1"), eq(0), captor.capture())

        // Verify delete intent is null for ongoing progress
        assertThat(captor.value.deleteIntent).isNull()
    }
}
