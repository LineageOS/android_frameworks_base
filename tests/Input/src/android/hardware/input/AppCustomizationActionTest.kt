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

package android.hardware.input

import android.content.ComponentName
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppCustomizationActionTest {

    @Test
    fun testBuilder_validInputs_createsAppCustomizationAction() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val action = "android.intent.action.VIEW"
        val data = Uri.parse("https://www.google.com")

        val appAction = AppCustomizationAction.Builder(component, action).setData(data).build()

        assertEquals(component, appAction.component)
        assertEquals(action, appAction.intentAction)
        assertEquals(data, appAction.data)
    }

    @Test
    fun testBuilder_optionalInputs_createsAppCustomizationAction() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val action = "android.intent.action.MAIN"

        val appAction = AppCustomizationAction.Builder(component, action).build()

        assertEquals(component, appAction.component)
        assertEquals(action, appAction.intentAction)
        assertNull(appAction.data)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testBuilder_invalidAction_throwsException() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        AppCustomizationAction.Builder(component, "android.intent.action.SEND").build()
    }

    @Test
    fun testConstructor_validAidlObject_performsDefensiveCopy() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val aidlAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.VIEW"
            }

        val appAction = AppCustomizationAction(aidlAction)

        // Mutate the original AIDL object
        aidlAction.action = "android.intent.action.SEND"

        // Verify that the constructed AppCustomizationAction is unaffected (TOCTOU protection)
        assertEquals("android.intent.action.VIEW", appAction.intentAction)
    }

    @Test(expected = IllegalArgumentException::class)
    fun testConstructor_invalidActionInAidlObject_throwsException() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val aidlAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.SEND" // Unsupported action
            }

        AppCustomizationAction(aidlAction) // Should throw IllegalArgumentException
    }

    @Test(expected = NullPointerException::class)
    fun testConstructor_nullActionInAidlObject_throwsException() {
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val aidlAction =
            AidlAppAction().apply {
                this.component = component
                this.action = null
            }

        AppCustomizationAction(aidlAction) // Should throw NullPointerException
    }

    @Test
    @android.platform.test.annotations.EnableFlags(
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION
    )
    fun testAppCustomizationActionAidlConversion() {
        val component = ComponentName("com.test", "com.test.Activity")
        val originalAction =
            AppCustomizationAction.Builder(component, android.content.Intent.ACTION_MAIN).build()

        // Marshall to AIDL
        val aidlAction = originalAction.aidl

        // Unmarshall back from AIDL
        val rebuiltAction = AppCustomizationAction(aidlAction)

        assertEquals(originalAction.component, rebuiltAction.component)
        assertEquals(originalAction.intentAction, rebuiltAction.intentAction)
        assertNull(rebuiltAction.data)
    }
}
