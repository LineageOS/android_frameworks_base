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
package com.android.wm.shell.shared.bubbles

class FakeBubbleFeatureConfig : BubbleFeatureConfig {

    /** Override if app bubbles are supported. */
    var areAppBubblesSupported = true

    /** Override if bubbles are pinned by default. */
    var isPinningEnabled = false

    /** Override if the scrim is enabled across any display. */
    var isScrimEnabled = false

    /** Override if focus outline is enabled. */
    var isFocusOutlineEnabled = false

    override fun areAppBubblesSupported(): Boolean {
        return areAppBubblesSupported
    }

    override fun isPinningEnabled(displayId: Int): Boolean {
        return isPinningEnabled
    }

    override fun isScrimEnabled(displayId: Int): Boolean {
        return isScrimEnabled
    }

    override fun isFocusOutlineEnabled(displayId: Int): Boolean {
        return isFocusOutlineEnabled
    }
}
