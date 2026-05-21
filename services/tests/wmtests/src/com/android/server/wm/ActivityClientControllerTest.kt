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

package com.android.server.wm

import android.Manifest
import android.app.Activity.FULLSCREEN_MODE_REQUEST_ENTER
import android.app.ActivityManagerInternal
import android.app.FullscreenRequestHandler.REMOTE_CALLBACK_RESULT_KEY
import android.app.FullscreenRequestHandler.RESULT_FAILED_PERMISSION_DENIED
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager.PERMISSION_DENIED
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.res.Resources
import android.os.Bundle
import android.os.IBinder
import android.os.IRemoteCallback
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.Presubmit
import com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn
import com.android.window.flags.Flags
import androidx.test.filters.SmallTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations

/**
 * Tests for the [ActivityClientController] class.
 *
 * Build/Install/Run:
 *  atest WmTests:ActivityClientControllerTest
 */
@Presubmit
@SmallTest
@RunWith(WindowTestRunner::class)
class ActivityClientControllerTest : WindowTestsBase() {

    private val amInternal = mock<ActivityManagerInternal>()
    private val context = mock<Context>()

    @Before
    fun setUp() {
        mAtm.mAmInternal = amInternal

        val field = ActivityClientController::class.java.getDeclaredField("mContext")
        field.isAccessible = true
        field.set(mAtm.mActivityClientController, context)

        val mockResources = mock<Resources> {
            on {
                getBoolean(com.android.internal.R.bool.config_fullscreenRequestSupported)
            } doReturn true
        }
        context.stub { on { resources } doReturn mockResources }
    }

    @Test
    fun testSetRequestedOrientation_noChange_abortsTransition() {
        registerTestTransitionPlayer()
        val transitionController = mRootWindowContainer.mTransitionController
        spyOn(transitionController)
        val activity = ActivityBuilder(mAtm).setCreateTask(true).build()
        doReturn(false).whenever(activity).handlesOrientationChangeFromDescendant(anyInt())
        doNothing().whenever(activity).setRequestedOrientation(anyInt())
        clearInvocations(activity)

        mAtm.mActivityClientController.setRequestedOrientation(
            activity.token,
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        )

        verify(activity).handlesOrientationChangeFromDescendant(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        )
        verify(transitionController).createTransition(anyInt())
        assertFalse(transitionController.isCollecting)
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_FULLSCREEN_API_PERMISSION)
    fun testRequestMultiwindowFullscreen_permissionGranted_proceeds() {
        val callback = mock<IRemoteCallback>()
        context.stub {
            on {
                checkCallingPermission(eq(Manifest.permission.REQUEST_FULLSCREEN_MODE))
            } doReturn PERMISSION_GRANTED
        }

        val activity = createActivityRecord(mDisplayContent)
        mAtm.mActivityClientController.requestMultiwindowFullscreen(
            activity.token, FULLSCREEN_MODE_REQUEST_ENTER, callback
        )

        assertNotEquals(RESULT_FAILED_PERMISSION_DENIED, captureCallbackRequestResult(callback))
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_FULLSCREEN_API_PERMISSION)
    fun testRequestMultiwindowFullscreen_permissionDenied_sendsResult() {
        val callback = mock<IRemoteCallback>()
        context.stub {
            on {
                checkCallingPermission(eq(Manifest.permission.REQUEST_FULLSCREEN_MODE))
            } doReturn PERMISSION_DENIED
        }

        mAtm.mActivityClientController.requestMultiwindowFullscreen(
            mock<IBinder>(), FULLSCREEN_MODE_REQUEST_ENTER, callback
        )

        assertEquals(RESULT_FAILED_PERMISSION_DENIED, captureCallbackRequestResult(callback))
    }

    @Test
    @DisableFlags(Flags.FLAG_REQUEST_FULLSCREEN_API_PERMISSION)
    fun testRequestMultiwindowFullscreen_flagDisabled_permissionDenied_proceeds() {
        val callback = mock<IRemoteCallback>()
        context.stub {
            on {
                checkCallingPermission(eq(Manifest.permission.REQUEST_FULLSCREEN_MODE))
            } doReturn PERMISSION_DENIED
        }

        val activity = createActivityRecord(mDisplayContent)
        mAtm.mActivityClientController.requestMultiwindowFullscreen(
            activity.token, FULLSCREEN_MODE_REQUEST_ENTER, callback
        )

        assertNotEquals(RESULT_FAILED_PERMISSION_DENIED, captureCallbackRequestResult(callback))
    }

    private fun captureCallbackRequestResult(callback: IRemoteCallback): Int {
        val bundleCaptor = argumentCaptor<Bundle>()
        verify(callback).sendResult(bundleCaptor.capture())
        return bundleCaptor.firstValue.getInt(REMOTE_CALLBACK_RESULT_KEY)
    }
}
