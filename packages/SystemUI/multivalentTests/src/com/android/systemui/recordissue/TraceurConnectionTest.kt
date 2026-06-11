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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import android.tracing.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.settings.UserContextProvider
import com.android.traceur.MessageConstants
import com.android.traceur.PresetTraceConfigs
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class TraceurConnectionTest : SysuiTestCase() {

    @Mock private lateinit var userContextProvider: UserContextProvider

    private lateinit var underTest: TraceurConnection

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        whenever(userContextProvider.userContext).thenReturn(mContext)
        underTest = TraceurConnection.Provider(userContextProvider, Looper.getMainLooper()).create()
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
        mContext.getOrCreateTestableResources().addOverride(
            com.android.internal.R.bool.config_bugReportHandlerEnabled,
            true
        )
        Settings.Secure.putString(
            mContext.contentResolver,
            Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP,
            "com.android.test.bugreporthandler"
        )

        val spiedContext = spy(mContext)
        val packageManager = mock(PackageManager::class.java)
        whenever(spiedContext.packageManager).thenReturn(packageManager)

        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.android.test.bugreporthandler"
                name = "TestBugReportHandlerActivity"
            }
        }
        whenever(packageManager.queryIntentActivities(any(), eq(0))).thenReturn(listOf(resolveInfo))

        whenever(userContextProvider.userContext).thenReturn(spiedContext)

        doNothing().whenever(spiedContext).startActivity(any())

        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(listOf(Uri.parse("content://test")))

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val replyMsg = Message.obtain().apply {
            what = MessageConstants.SHARE_WHAT
            data = Bundle().apply {
                putParcelable(MessageConstants.EXTRA_PERFETTO, Uri.parse("content://perfetto"))
                putParcelable(MessageConstants.EXTRA_WINSCOPE, Uri.parse("content://winscope"))
            }
        }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        val intentCaptor = ArgumentCaptor.forClass(Intent::class.java)
        verify(spiedContext).startActivity(intentCaptor.capture())

        val resultIntent = intentCaptor.value
        assertThat(resultIntent.getPackage()).isEqualTo("com.android.test.bugreporthandler")
    }

    @Test
    @EnableFlags(Flags.FLAG_BETTERBUG_SEAMLESS_INTEGRATION)
    fun shareTraces_withSeamlessIntegrationAndSystemShell_doesNotSetPackage() {
        mContext.getOrCreateTestableResources().addOverride(
            com.android.internal.R.bool.config_bugReportHandlerEnabled,
            true
        )
        Settings.Secure.putString(
            mContext.contentResolver,
            Settings.Secure.CUSTOM_BUGREPORT_HANDLER_APP,
            "com.android.shell"
        )

        val spiedContext = spy(mContext)
        whenever(userContextProvider.userContext).thenReturn(spiedContext)

        doNothing().whenever(spiedContext).startActivity(any())

        underTest.binder = mock(Messenger::class.java)
        underTest.shareTraces(listOf(Uri.parse("content://test")))

        val messageCaptor = ArgumentCaptor.forClass(Message::class.java)
        verify(underTest.binder)!!.send(messageCaptor.capture())

        val replyTo = messageCaptor.value.replyTo
        val replyMsg = Message.obtain().apply {
            what = MessageConstants.SHARE_WHAT
            data = Bundle().apply {
                putParcelable(MessageConstants.EXTRA_PERFETTO, Uri.parse("content://perfetto"))
                putParcelable(MessageConstants.EXTRA_WINSCOPE, Uri.parse("content://winscope"))
            }
        }
        replyTo.send(replyMsg)

        TestableLooper.get(this).processAllMessages()

        val intentCaptor = ArgumentCaptor.forClass(Intent::class.java)
        verify(spiedContext).startActivity(intentCaptor.capture())

        val resultIntent = intentCaptor.value
        assertThat(resultIntent.getPackage()).isNull()
    }
}
