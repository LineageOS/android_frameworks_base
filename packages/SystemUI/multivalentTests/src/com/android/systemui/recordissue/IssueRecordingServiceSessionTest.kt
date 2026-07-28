/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.recordissue

import android.app.IActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.projection.StopReason
import android.net.Uri
import android.os.BugreportParams
import android.os.Handler
import android.os.UserHandle
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.provider.Settings
import android.testing.TestableLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.dialogTransitionAnimator
import com.android.systemui.kosmos.testCase
import com.android.systemui.qs.pipeline.domain.interactor.PanelInteractor
import com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.settings.userFileManager
import com.android.systemui.settings.userTracker
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeGlobalSettings
import com.android.systemui.util.settings.fakeSettings
import com.android.traceur.TraceConfig
import com.google.common.truth.Truth
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class IssueRecordingServiceSessionTest : SysuiTestCase() {

    @Rule @JvmField val setFlagsRule = SetFlagsRule()

    private val kosmos = testKosmos().also { it.testCase = this }
    private val testDispatcher = StandardTestDispatcher()
    private val backgroundContext: CoroutineContext = testDispatcher
    private val testCoroutineScope: CoroutineScope = TestScope(testDispatcher)
    private val dialogTransitionAnimator: DialogTransitionAnimator = kosmos.dialogTransitionAnimator
    private lateinit var traceurConnection: TraceurConnection
    private val issueRecordingState =
        IssueRecordingState(
            kosmos.userTracker,
            kosmos.userFileManager,
            Handler.getMain(),
            mContext.contentResolver,
            kosmos.fakeGlobalSettings,
        )

    private val iActivityManager = mock<IActivityManager>()
    private val notificationManager = mock<NotificationManager>()
    private val panelInteractor = mock<PanelInteractor>()
    private val screenRecordingStartTimeStore = mock<ScreenRecordingStartTimeStore>()
    private val mockScreenRecordingServiceInteractor: ScreenRecordingServiceInteractor = mock()

    private lateinit var mockContext: Context
    private lateinit var mockResources: android.content.res.Resources
    private lateinit var mockPackageManager: android.content.pm.PackageManager
    private lateinit var mockUserContextProvider: UserContextProvider
    private lateinit var underTest: IssueRecordingServiceSession

    @Before
    fun setup() {
        mockContext = mock<Context>()
        mockResources = mock<android.content.res.Resources>()
        mockPackageManager = mock<android.content.pm.PackageManager>()
        whenever(mockContext.contentResolver).thenReturn(mContext.contentResolver)
        whenever(mockContext.resources).thenReturn(mockResources)
        whenever(mockContext.packageManager).thenReturn(mockPackageManager)
        whenever(mockContext.packageName).thenReturn("com.android.systemui")
        whenever(mockContext.userId).thenReturn(0)
        whenever(
                mockResources.getBoolean(com.android.internal.R.bool.config_bugReportHandlerEnabled)
            )
            .thenReturn(true)
        whenever(
                mockResources.getString(
                    com.android.internal.R.string.config_defaultBugReportHandlerApp
                )
            )
            .thenReturn("")

        kosmos.fakeSettings.putString(Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP, "")

        mockUserContextProvider = mock<UserContextProvider>()
        whenever(mockUserContextProvider.userContext).thenReturn(mockContext)

        traceurConnection = mock<TraceurConnection>()
        whenever(traceurConnection.shareTraces(any(), anyOrNull())).thenAnswer { invocation ->
            val uris = invocation.getArgument<List<Uri>>(0)
            val callback = invocation.getArgument<((List<Uri>) -> Unit)?>(1)
            callback?.invoke(uris)
            null
        }
        underTest =
            IssueRecordingServiceSession(
                testCoroutineScope,
                backgroundContext,
                dialogTransitionAnimator,
                panelInteractor,
                traceurConnection,
                issueRecordingState,
                iActivityManager,
                notificationManager,
                mockUserContextProvider,
                screenRecordingStartTimeStore,
                mockScreenRecordingServiceInteractor,
                kosmos.fakeSettings,
                kosmos.fakeGlobalSettings,
            )
    }

    @Test
    fun startsTracing_afterReceivingActionStartCommand() =
        runTest(testDispatcher.scheduler) {
            underTest.start(0)
            advanceUntilIdle()

            Truth.assertThat(issueRecordingState.isRecording).isTrue()
            verify(traceurConnection).startTracing(any<TraceConfig>())
        }

    @Test
    fun stopsTracing_afterReceivingStopTracingCommand() =
        runTest(testDispatcher.scheduler) {
            underTest.stop(StopReason.STOP_USER_SWITCH)
            advanceUntilIdle()

            Truth.assertThat(issueRecordingState.isRecording).isFalse()
            verify(traceurConnection).stopTracing()
        }

    @Test
    fun cancelsNotification_afterReceivingShareCommand() =
        runTest(testDispatcher.scheduler) {
            underTest.share(0, null)
            advanceUntilIdle()

            verify(notificationManager).cancelAsUser(isNull(), anyInt(), any<UserHandle>())
        }

    @Test
    fun requestBugreport_afterReceivingShareCommand_withTakeBugreportTrue() =
        runTest(testDispatcher.scheduler) {
            underTest.takeBugReport = true
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(mockContext)
                .grantUriPermission(
                    eq("com.android.shell"),
                    eq(uri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            verify(iActivityManager).requestBugReportWithExtraAttachments(any())
        }

    @Test
    @EnableFlags(android.tracing.Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun share_withTakeBugReportTrue_flagEnabled_customHandlerSet_sendsDeeplinkIntent() =
        runTest(testDispatcher.scheduler) {
            whenever(
                    mockResources.getString(
                        com.android.internal.R.string.config_defaultBugReportHandlerApp
                    )
                )
                .thenReturn("com.default.handler")
            kosmos.fakeSettings.putString(
                Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP,
                "com.custom.handler",
            )

            val resolveInfo =
                android.content.pm.ResolveInfo().apply {
                    activityInfo =
                        android.content.pm.ActivityInfo().apply {
                            packageName = "com.custom.handler"
                            name = "TestBugReportHandlerActivity"
                        }
                }
            whenever(mockPackageManager.queryIntentActivities(any(), eq(0)))
                .thenReturn(listOf(resolveInfo))

            underTest.takeBugReport = true
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(mockContext)
                .grantUriPermission(
                    eq("com.custom.handler"),
                    eq(uri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )

            val intentCaptor = argumentCaptor<Intent>()
            verify(mockContext).startActivity(intentCaptor.capture(), anyOrNull())
            verify(iActivityManager, never()).requestBugReportWithExtraAttachments(any())

            val intent = intentCaptor.firstValue
            Truth.assertThat(intent.action).isEqualTo(Intent.ACTION_SEND_MULTIPLE)
            Truth.assertThat(intent.`package`).isEqualTo("com.custom.handler")
            Truth.assertThat(intent.type).isEqualTo("application/vnd.android.bugreport")
            Truth.assertThat(intent.getBooleanExtra("EXTRA_DEEPLINK", false)).isTrue()
            Truth.assertThat(intent.getBooleanExtra("EXTRA_REQUIRE_BUGREPORT", false)).isTrue()
            Truth.assertThat(intent.getBooleanExtra("EXTRA_DELETE_ATTACHMENTS", false)).isTrue()
            Truth.assertThat(intent.getIntExtra("android.intent.extra.BUGREPORT_TYPE", -1))
                .isEqualTo(BugreportParams.BUGREPORT_MODE_INTERACTIVE)
            Truth.assertThat(
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                )
                .contains(uri)
        }

    @Test
    @EnableFlags(android.tracing.Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun share_withTakeBugReportTrue_includesTracesAndScreenRecordingInAttachments() =
        runTest(testDispatcher.scheduler) {
            kosmos.fakeSettings.putString(
                Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP,
                "com.custom.handler",
            )
            val screenRecordingUri = Uri.parse("content://media/external/video/media/123")
            val perfettoTraceUri = Uri.parse("content://traceur/perfetto.pbtxt")

            val resolveInfo =
                android.content.pm.ResolveInfo().apply {
                    activityInfo =
                        android.content.pm.ActivityInfo().apply {
                            packageName = "com.custom.handler"
                            name = "TestBugReportHandlerActivity"
                        }
                }
            whenever(mockPackageManager.queryIntentActivities(any(), eq(0)))
                .thenReturn(listOf(resolveInfo))

            whenever(traceurConnection.shareTraces(any(), anyOrNull())).thenAnswer { invocation ->
                val callback = invocation.getArgument<((List<Uri>) -> Unit)?>(1)
                callback?.invoke(listOf(perfettoTraceUri, screenRecordingUri))
                null
            }

            underTest.takeBugReport = true
            underTest.share(0, screenRecordingUri)
            advanceUntilIdle()

            val intentCaptor = argumentCaptor<Intent>()
            verify(mockContext).startActivity(intentCaptor.capture(), anyOrNull())
            val intent = intentCaptor.firstValue

            val attachments =
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            Truth.assertThat(attachments).containsExactly(perfettoTraceUri, screenRecordingUri)
            verify(mockContext)
                .grantUriPermission(
                    eq("com.custom.handler"),
                    eq(perfettoTraceUri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            verify(mockContext)
                .grantUriPermission(
                    eq("com.custom.handler"),
                    eq(screenRecordingUri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
        }

    @Test
    @EnableFlags(android.tracing.Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun share_withTakeBugReportTrue_flagEnabled_noCustomHandler_fallsBackToActivityManager() =
        runTest(testDispatcher.scheduler) {
            kosmos.fakeSettings.putString(
                Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP,
                "com.custom.handler",
            )
            whenever(mockPackageManager.queryIntentActivities(any(), eq(0))).thenReturn(emptyList())

            underTest.takeBugReport = true
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(mockContext)
                .grantUriPermission(
                    eq("com.android.shell"),
                    eq(uri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            verify(iActivityManager).requestBugReportWithExtraAttachments(any())
        }

    @Test
    @EnableFlags(android.tracing.Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun share_withTakeBugReportTrue_flagEnabled_customHandlerNotSet_fallsBackToActivityManager() =
        runTest(testDispatcher.scheduler) {
            underTest.takeBugReport = true
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(mockContext)
                .grantUriPermission(
                    eq("com.android.shell"),
                    eq(uri),
                    eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            verify(iActivityManager).requestBugReportWithExtraAttachments(any())
        }

    @Ignore("b/392753499")
    @Test
    fun sharesTracesDirectly_afterReceivingShareCommand_withTakeBugreportFalse() =
        runTest(testDispatcher.scheduler) {
            underTest.takeBugReport = false
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(traceurConnection).shareTraces(any())
        }

    @Test
    fun shareTracesOnly_passesEmptyListToTraceurConnection() =
        runTest(testDispatcher.scheduler) {
            underTest.shareTracesOnly(0)
            advanceUntilIdle()

            verify(traceurConnection).shareTraces(eq(emptyList()), any())
        }

    @Test
    fun closesShade_afterReceivingShareCommand() =
        runTest(testDispatcher.scheduler) {
            val uri = mock<Uri>()

            underTest.share(0, uri)
            advanceUntilIdle()

            verify(panelInteractor).collapsePanels()
        }
}
