/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.media.dialog

import android.content.Intent
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.session.MediaSession
import android.os.UserHandle
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.display.data.repository.DisplayRepository
import com.android.media.flags.Flags
import com.android.settingslib.media.MediaOutputConstants
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import com.android.systemui.settings.FakeUserTracker
import kotlinx.coroutines.flow.MutableStateFlow
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.spy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputDialogReceiverTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val mockMediaOutputDialogManager: MediaOutputDialogManager = mock()
    private val fakeUserTracker = FakeUserTracker(TEST_USER_ID)
    private val mockDisplayRepository: DisplayRepository = mock()
    private val mockFocusedDisplayRepository: FocusedDisplayRepository = mock()
    private val mockDisplay: Display = mock()
    private val mockDisplayContext: Context = mock()
    private val EXTRA_DISPLAY_ID = 2
    private val UID = 42
    private val MEDIA_SESSION_TOKEN = MediaSession.Token(UID, null)
    private val USER_HANDLE = UserHandle.getUserHandleForUid(UID)
    private val PACKAGE_NAME = "com.example.app"
    private lateinit var mediaOutputDialogReceiver: MediaOutputDialogReceiver

    @Before
    fun setup() {
        whenever(mockFocusedDisplayRepository.focusedDisplayId)
            .thenReturn(MutableStateFlow(Display.DEFAULT_DISPLAY))
        mediaOutputDialogReceiver =
            MediaOutputDialogReceiver(
                context,
                mockMediaOutputDialogManager,
                fakeUserTracker,
                mockFocusedDisplayRepository,
                mockDisplayRepository,
            )
    }

    @Test
    fun launchMediaOutputDialog_allExtrasPresent_launchesAppRoutingDialog() {
        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME, PACKAGE_NAME)
                putExtra(MediaOutputConstants.EXTRA_USER_HANDLE, USER_HANDLE)
                putExtra(MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN, MEDIA_SESSION_TOKEN)
            }

        mediaOutputDialogReceiver.onReceive(context, intent)

        verify(mockMediaOutputDialogManager)
            .createAndShow(
                userHandle = USER_HANDLE,
                packageName = PACKAGE_NAME,
                aboveStatusBar = false,
                dialogContext = null,
                token = MEDIA_SESSION_TOKEN,
                useSystemColors = true,
            )
    }

    @Test
    fun launchMediaOutputDialog_noUserHandle_launchesAppRoutingDialogWithUserFromUserTracker() {
        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME, PACKAGE_NAME)
                putExtra(MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN, MEDIA_SESSION_TOKEN)
            }

        mediaOutputDialogReceiver.onReceive(context, intent)

        verify(mockMediaOutputDialogManager)
            .createAndShow(
                userHandle = fakeUserTracker.userHandle,
                packageName = PACKAGE_NAME,
                aboveStatusBar = false,
                dialogContext = null,
                token = MEDIA_SESSION_TOKEN,
                useSystemColors = true,
            )
    }

    @Test
    fun launchMediaOutputDialog_noPackage_fails() {
        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_USER_HANDLE, USER_HANDLE)
                putExtra(MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN, MEDIA_SESSION_TOKEN)
            }

        mediaOutputDialogReceiver.onReceive(context, intent)

        verifyNoInteractions(mockMediaOutputDialogManager)
    }

    @Test
    fun launchSystemMediaOutputDialog_hasUser_launchesSystemRoutingDialog() {
        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_SYSTEM_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_USER_HANDLE, USER_HANDLE)
            }

        mediaOutputDialogReceiver.onReceive(context, intent)

        verify(mockMediaOutputDialogManager)
            .createAndShowForSystemRouting(userHandle = USER_HANDLE, dialogContext = null)
    }

    @Test
    fun launchSystemMediaOutputDialog_noUser_fails() {
        val intent = Intent(MediaOutputConstants.ACTION_LAUNCH_SYSTEM_MEDIA_OUTPUT_DIALOG)

        mediaOutputDialogReceiver.onReceive(context, intent)

        verifyNoInteractions(mockMediaOutputDialogManager)
    }

    @Test
    fun launchMediaOutputDialog_wrongExtraKey_dialogFactoryNotCalled() {
        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                putExtra("Wrong Package Name Key", context.packageName)
            }
        mediaOutputDialogReceiver.onReceive(context, intent)

        verifyNoInteractions(mockMediaOutputDialogManager)
    }

    @Test
    fun launchMediaOutputDialog_noExtra_dialogFactoryNotCalled() {
        val intent = Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG)
        mediaOutputDialogReceiver.onReceive(context, intent)

        verifyNoInteractions(mockMediaOutputDialogManager)
    }

    @Test
    fun unknownAction_extraPackageName_factoriesNotCalled() {
        val intent =
            Intent("Unknown Action").apply {
                putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME, context.packageName)
            }
        mediaOutputDialogReceiver.onReceive(context, intent)

        verifyNoInteractions(mockMediaOutputDialogManager)
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun launchMediaOutputDialog_resolvesFocusedDisplayContext() {
        whenever(mockFocusedDisplayRepository.focusedDisplayId)
            .thenReturn(MutableStateFlow(EXTRA_DISPLAY_ID))
        whenever(mockDisplayRepository.getDisplay(EXTRA_DISPLAY_ID)).thenReturn(mockDisplay)

        val contextSpy = spy(mContext)
        doReturn(mockDisplayContext).whenever(contextSpy).createDisplayContext(mockDisplay)

        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_PACKAGE_NAME, PACKAGE_NAME)
                putExtra(MediaOutputConstants.EXTRA_USER_HANDLE, USER_HANDLE)
                putExtra(MediaOutputConstants.KEY_MEDIA_SESSION_TOKEN, MEDIA_SESSION_TOKEN)
            }

        mediaOutputDialogReceiver.onReceive(contextSpy, intent)

        verify(mockMediaOutputDialogManager)
            .createAndShow(
                userHandle = USER_HANDLE,
                packageName = PACKAGE_NAME,
                aboveStatusBar = false,
                dialogContext = mockDisplayContext,
                token = MEDIA_SESSION_TOKEN,
                useSystemColors = true,
            )
    }

    @Test
    @EnableFlags(com.android.systemui.Flags.FLAG_MEDIA_OUTPUT_DIALOG_USE_DISPLAY_CONTEXT)
    fun launchSystemMediaOutputDialog_resolvesFocusedDisplayContext() {
        whenever(mockFocusedDisplayRepository.focusedDisplayId)
            .thenReturn(MutableStateFlow(EXTRA_DISPLAY_ID))
        whenever(mockDisplayRepository.getDisplay(EXTRA_DISPLAY_ID)).thenReturn(mockDisplay)

        val contextSpy = spy(mContext)
        doReturn(mockDisplayContext).whenever(contextSpy).createDisplayContext(mockDisplay)

        val intent =
            Intent(MediaOutputConstants.ACTION_LAUNCH_SYSTEM_MEDIA_OUTPUT_DIALOG).apply {
                putExtra(MediaOutputConstants.EXTRA_USER_HANDLE, USER_HANDLE)
            }

        mediaOutputDialogReceiver.onReceive(contextSpy, intent)

        verify(mockMediaOutputDialogManager)
            .createAndShowForSystemRouting(
                userHandle = USER_HANDLE,
                dialogContext = mockDisplayContext,
            )
    }

    companion object {
        const val TEST_USER_ID = 25
    }
}
