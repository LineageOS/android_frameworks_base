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

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.testing.TestableLooper
import android.tracing.Flags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.util.settings.FakeSettings
import com.android.traceur.MessageConstants
import com.android.traceur.PresetTraceConfigs
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class TraceurConnectionTest : SysuiTestCase() {

    @Mock private lateinit var userContextProvider: UserContextProvider

    private val fakeSettings = FakeSettings(UnconfinedTestDispatcher())
    private lateinit var underTest: TraceurConnection

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        whenever(userContextProvider.userContext).thenReturn(mContext)
        underTest =
            TraceurConnection.Provider(userContextProvider, fakeSettings, Looper.getMainLooper())
                .create()
    }

    private fun setupCustomBugReportHandler(
        wrapperContext: TestContextWrapper,
        packageName: String = "com.android.test.bugreporthandler",
    ) {
        mContext
            .getOrCreateTestableResources()
            .addOverride(com.android.internal.R.bool.config_bugReportHandlerEnabled, true)
        fakeSettings.putString(Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP, packageName)

        if (packageName != "com.android.shell") {
            val packageManager = mock(PackageManager::class.java)
            mContext.setMockPackageManager(packageManager)

            val resolveInfo =
                ResolveInfo().apply {
                    activityInfo =
                        ActivityInfo().apply {
                            this.packageName = packageName
                            name = "TestBugReportHandlerActivity"
                        }
                }
            whenever(packageManager.queryIntentActivities(any(), eq(0)))
                .thenReturn(listOf(resolveInfo))
        }

        whenever(userContextProvider.userContext).thenReturn(wrapperContext)
    }

    @Test
    fun onBoundRunnables_areRun_whenServiceIsBound() {
        val latch = CountDownLatch(1)
        underTest.onBound.add { latch.countDown() }

        underTest.onServiceConnected(
            InstrumentationRegistry.getInstrumentation().componentName,
            mock(IBinder::class.java),
        )

        latch.await()
    }

    @Test
    fun startTracing_sendsMsg_toStartTracing() {
        underTest.binder = mock(Messenger::class.java)

        underTest.startTracing(PresetTraceConfigs.getThermalConfig())

        verify(underTest.binder)!!.send(any())
    }

    @Test
    @EnableFlags(Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun shareTraces_withSeamlessIntegrationEnabled_targetsCorrectPackage() {
        val wrapperContext = TestContextWrapper(mContext)
        setupCustomBugReportHandler(wrapperContext)

        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(listOf(Uri.parse("content://test")))

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val replyMsg =
            Message.obtain().apply {
                what = MessageConstants.SHARE_WHAT
                data =
                    Bundle().apply {
                        putParcelable(
                            MessageConstants.EXTRA_PERFETTO,
                            Uri.parse("content://perfetto"),
                        )
                        putParcelable(
                            MessageConstants.EXTRA_WINSCOPE,
                            Uri.parse("content://winscope"),
                        )
                    }
            }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        assertThat(wrapperContext.startIntent).isNotNull()
        assertThat(wrapperContext.startIntent!!.getPackage())
            .isEqualTo("com.android.test.bugreporthandler")
        val attachments =
            wrapperContext.startIntent!!.getParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                Uri::class.java,
            )
        assertThat(attachments)
            .containsExactly(
                Uri.parse("content://perfetto"),
                Uri.parse("content://winscope"),
                Uri.parse("content://test"),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun shareTraces_withSeamlessIntegrationAndSystemShell_doesNotSetPackage() {
        val wrapperContext = TestContextWrapper(mContext)
        setupCustomBugReportHandler(wrapperContext, "com.android.shell")

        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(listOf(Uri.parse("content://test")))

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val replyMsg =
            Message.obtain().apply {
                what = MessageConstants.SHARE_WHAT
                data =
                    Bundle().apply {
                        putParcelable(
                            MessageConstants.EXTRA_PERFETTO,
                            Uri.parse("content://perfetto"),
                        )
                        putParcelable(
                            MessageConstants.EXTRA_WINSCOPE,
                            Uri.parse("content://winscope"),
                        )
                    }
            }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        assertThat(wrapperContext.startIntent).isNotNull()
        assertThat(wrapperContext.startIntent!!.getPackage()).isNull()
    }

    @Test
    fun shareTraces_withOnShareCallback_invokesCallbackWithAllTracesAndScreenRecording() {
        var callbackReceivedUris: List<Uri>? = null
        val screenRecordingUri = Uri.parse("content://test")

        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(
            listOf(screenRecordingUri),
            onShare = { uris -> callbackReceivedUris = uris },
        )

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val perfettoUri = Uri.parse("content://perfetto")
        val winscopeUri = Uri.parse("content://winscope")
        val replyMsg =
            Message.obtain().apply {
                what = MessageConstants.SHARE_WHAT
                data =
                    Bundle().apply {
                        putParcelable(MessageConstants.EXTRA_PERFETTO, perfettoUri)
                        putParcelable(MessageConstants.EXTRA_WINSCOPE, winscopeUri)
                    }
            }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        assertThat(callbackReceivedUris)
            .containsExactly(perfettoUri, winscopeUri, screenRecordingUri)
    }

    @Test
    @EnableFlags(Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun shareTraces_withSeamlessIntegrationEnabled_grantsUriReadPermissionsToCustomHandler() {
        val wrapperContext = TestContextWrapper(mContext)
        setupCustomBugReportHandler(wrapperContext)

        val testScreenRecordingUri = Uri.parse("content://test")
        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(listOf(testScreenRecordingUri))

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val replyMsg =
            Message.obtain().apply {
                what = MessageConstants.SHARE_WHAT
                data =
                    Bundle().apply {
                        putParcelable(
                            MessageConstants.EXTRA_PERFETTO,
                            Uri.parse("content://perfetto"),
                        )
                        putParcelable(
                            MessageConstants.EXTRA_WINSCOPE,
                            Uri.parse("content://winscope"),
                        )
                    }
            }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        assertThat(wrapperContext.startIntent).isNotNull()
        assertThat(wrapperContext.startIntent!!.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .isNotEqualTo(0)

        assertThat(wrapperContext.grantedPermissions)
            .contains(
                Triple(
                    "com.android.test.bugreporthandler",
                    testScreenRecordingUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            )
    }
}

private class TestContextWrapper(context: Context) : ContextWrapper(context) {
    var startIntent: Intent? = null
    val grantedPermissions = mutableListOf<Triple<String, Uri, Int>>()

    override fun startActivity(intent: Intent) {
        startIntent = intent
    }

    override fun grantUriPermission(toPackage: String, uri: Uri, modeFlags: Int) {
        grantedPermissions.add(Triple(toPackage, uri, modeFlags))
    }
}
