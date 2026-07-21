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

import android.app.ActivityManagerInternal
import android.content.Intent
import android.content.pm.ActivityInfo
import android.platform.test.annotations.Presubmit
import androidx.test.filters.SmallTest
import com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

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
    fun testSetRequestedOrientation_activityLevel_collectsParent() {
        mDisplayContent.ignoreOrientationRequest = true
        registerTestTransitionPlayer()
        val activity = ActivityBuilder(mAtm).setCreateTask(true)
            .setComponent(getUniqueComponentName(mContext.packageName))
            .setResizeMode(ActivityInfo.RESIZE_MODE_UNRESIZEABLE)
            .setScreenOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT).build()
        doReturn(false).whenever(activity).handlesOrientationChangeFromDescendant(anyInt())

        mAtm.mActivityClientController.setRequestedOrientation(
            activity.token,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        )

        val transition: Transition = activity.mTransitionController.collectingTransition!!
        assertNotNull(transition)
        assertTrue(transition.hasChanged(activity))
        assertTrue(transition.hasChanged(activity.parent))
    }

    @Test
    fun testNavigateUpTo_addsCreatorTokens() {
        val activity = ActivityBuilder(mAtm).setCreateTask(true).build()
        val destIntent = Intent()
        val resultData = Intent()

        // Replace stubOnly mAmInternal to verify the calls.
        val originalAmInternal = mAtm.mAmInternal
        val mockAmInternal = mock(ActivityManagerInternal::class.java)
        mAtm.mAmInternal = mockAmInternal
        try {
            mAtm.mActivityClientController.navigateUpTo(
                activity.token,
                destIntent,
                null /* resolvedType */,
                0 /* resultCode */,
                resultData
            )

            verify(mockAmInternal).addCreatorToken(destIntent, activity.packageName)
            verify(mockAmInternal).addCreatorToken(resultData, activity.packageName)
        } finally {
            mAtm.mAmInternal = originalAmInternal
        }
    }
}
