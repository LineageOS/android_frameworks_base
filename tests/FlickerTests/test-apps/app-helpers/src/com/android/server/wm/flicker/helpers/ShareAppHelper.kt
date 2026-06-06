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

package com.android.server.wm.flicker.helpers

import android.app.Instrumentation
import android.tools.device.apphelpers.StandardAppHelper
import android.tools.helpers.FIND_TIMEOUT
import android.tools.traces.component.ComponentNameMatcher
import android.tools.traces.parsers.toFlickerComponent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.android.server.wm.flicker.testapp.ActivityOptions

class ShareAppHelper
@JvmOverloads
constructor(
    instr: Instrumentation,
    launcherName: String = ActivityOptions.Share.LABEL,
    component: ComponentNameMatcher = ActivityOptions.Share.COMPONENT.toFlickerComponent()
) : StandardAppHelper(instr, launcherName, component) {

    fun clickShareText(device: UiDevice) {
        val button = device.wait(Until.findObject(By.res(packageName, "share_text_button")),
            FIND_TIMEOUT
        )
        requireNotNull(button) { "Share Text button not found" }
        button.click()
    }

    fun clickShareLink(device: UiDevice) {
        val button = device.wait(Until.findObject(By.res(packageName, "share_link_button")),
            FIND_TIMEOUT
        )
        requireNotNull(button) { "Share Link button not found" }
        button.click()
    }
}
