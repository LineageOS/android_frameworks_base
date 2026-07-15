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

package com.android.systemui.qs.tiles.impl.irecording.domain.interactor

import android.content.Context
import android.os.Handler
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.dialogTransitionAnimator
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.plugins.activityStarter
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.qs.pipeline.domain.interactor.panelInteractor
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.irecording.data.model.IssueRecordingModel
import com.android.systemui.recordissue.IssueRecordingServiceConnection
import com.android.systemui.recordissue.IssueRecordingState
import com.android.systemui.recordissue.RecordIssueDialogDelegate
import com.android.systemui.screenrecord.ScreenRecordUxController
import com.android.systemui.settings.UserContextProvider
import com.android.systemui.settings.userFileManager
import com.android.systemui.settings.userTracker
import com.android.systemui.statusbar.phone.KeyguardDismissUtil
import com.android.systemui.statusbar.policy.keyguardStateController
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeGlobalSettings
import com.google.common.truth.Truth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class IssueRecordingUserActionInteractorTest : SysuiTestCase() {

    @Mock private lateinit var screenRecordUxController: ScreenRecordUxController
    @Mock private lateinit var irsConnection: IssueRecordingServiceConnection
    @Mock private lateinit var irsConnProvider: IssueRecordingServiceConnection.Provider

    val user = UserHandle(1)
    val kosmos = testKosmos().also { it.testCase = this }

    private lateinit var userContextProvider: UserContextProvider
    private lateinit var underTest: IssueRecordingUserActionInteractor
    private lateinit var issueRecordingState: IssueRecordingState

    private var hasCreatedDialogDelegate: Boolean = false

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        hasCreatedDialogDelegate = false
        `when`(irsConnProvider.create()).thenReturn(irsConnection)

        with(kosmos) {
            val factory =
                object : RecordIssueDialogDelegate.Factory {
                    override fun create(
                        context: Context,
                        onStarted: Runnable,
                    ): RecordIssueDialogDelegate {
                        hasCreatedDialogDelegate = true

                        // Inside some tests in presubmit, createDialog throws an error because
                        // the test thread's looper hasn't been prepared, and Dialog.class
                        // internally is creating a new handler. For testing, we only care that the
                        // dialog is created, so using a mock is acceptable here.
                        return mock(RecordIssueDialogDelegate::class.java)
                    }
                }

            userContextProvider = userTracker
            issueRecordingState =
                IssueRecordingState(
                    userTracker,
                    userFileManager,
                    Handler.getMain(),
                    mContext.contentResolver,
                    kosmos.fakeGlobalSettings,
                )
            underTest =
                IssueRecordingUserActionInteractor(
                    testDispatcher,
                    backgroundScope,
                    issueRecordingState,
                    KeyguardDismissUtil(
                        keyguardStateController,
                        statusBarStateController,
                        activityStarter,
                    ),
                    keyguardStateController,
                    dialogTransitionAnimator,
                    panelInteractor,
                    userTracker,
                    factory,
                    screenRecordUxController,
                    irsConnProvider,
                )
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun handleInput_showsPromptToStartRecording_whenNotRecordingAlready_flagOn() {
        kosmos.testScope.runTest {
            underTest.handleInput(
                QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(false))
            )
            Truth.assertThat(hasCreatedDialogDelegate).isTrue()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun handleInput_attemptsToStopRecording_whenRecording_flagOn() {
        kosmos.testScope.runTest {
            val input = QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(true))
            try {
                underTest.handleInput(input)
            } catch (e: NullPointerException) {
                // As of 06/07/2024, PendingIntent.startService is not easily mockable and throws
                // an NPE inside IActivityManager. Catching that here and ignore it, then verify
                // mock interactions were done correctly
            }
            Truth.assertThat(hasCreatedDialogDelegate).isFalse()
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun showPrompt_bindsIrsConnection_flagOn() {
        kosmos.testScope.runTest {
            underTest.handleInput(
                QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(false))
            )
            verify(irsConnection).doBind()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @EnableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun issueRecordingStateFalse_unBindsIrsConnection_flagOn() {
        kosmos.testScope.runTest {
            issueRecordingState.isRecording = false
            advanceUntilIdle()
            verify(irsConnection).doUnBind()
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun handleInput_showsPromptToStartRecording_whenNotRecordingAlready_flagOff() {
        kosmos.testScope.runTest {
            underTest.handleInput(
                QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(false))
            )
            Truth.assertThat(hasCreatedDialogDelegate).isTrue()
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun handleInput_attemptsToStopRecording_whenRecording_flagOff() {
        kosmos.testScope.runTest {
            val input = QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(true))
            try {
                underTest.handleInput(input)
            } catch (e: NullPointerException) {
                // As of 06/07/2024, PendingIntent.startService is not easily mockable and throws
                // an NPE inside IActivityManager. Catching that here and ignore it, then verify
                // mock interactions were done correctly
            }
            Truth.assertThat(hasCreatedDialogDelegate).isFalse()
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun showPrompt_bindsIrsConnection_flagOff() {
        kosmos.testScope.runTest {
            underTest.handleInput(
                QSTileInput(user, QSTileUserAction.Click(null), IssueRecordingModel(false))
            )
            verify(irsConnection).doBind()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @DisableFlags(Flags.FLAG_ISSUE_RECORDING_USE_SCREEN_RECORDING_SERVICE)
    fun issueRecordingStateFalse_unBindsIrsConnection_flagOff() {
        kosmos.testScope.runTest {
            issueRecordingState.isRecording = false
            advanceUntilIdle()
            verify(irsConnection).doUnBind()
        }
    }
}
