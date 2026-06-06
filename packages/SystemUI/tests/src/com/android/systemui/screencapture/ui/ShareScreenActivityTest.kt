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

package com.android.systemui.screencapture.ui

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShareScreenActivityTest : SysuiTestCase() {

    @Test
    fun shareScreenActivity_manifest_finishOnCloseSystemDialogsIsFalse() {
        val componentName = ComponentName(context, ShareScreenActivity::class.java)
        val activityInfo = context.packageManager.getActivityInfo(componentName, 0)

        // Check if the FLAG_FINISH_ON_CLOSE_SYSTEM_DIALOGS (0x100) is present in the flags.
        // This flag corresponds to the android:finishOnCloseSystemDialogs manifest attribute.
        val hasFinishOnCloseFlag =
            (activityInfo.flags and ActivityInfo.FLAG_FINISH_ON_CLOSE_SYSTEM_DIALOGS) != 0

        assertWithMessage(
                "ShareScreenActivity must have finishOnCloseSystemDialogs set to false " +
                    "to prevent dismissal when interacting with the taskbar."
            )
            .that(hasFinishOnCloseFlag)
            .isFalse()
    }
}
