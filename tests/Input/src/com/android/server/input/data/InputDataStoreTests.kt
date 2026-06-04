/*
 * Copyright 2024 The Android Open Source Project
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

package com.android.server.input.data

import android.app.role.RoleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.input.AppLaunchData
import android.hardware.input.CustomizationAction
import android.hardware.input.CustomizationTrigger
import android.hardware.input.InputDeviceIdentifier
import android.hardware.input.InputGestureData
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.KeyGestureEvent
import android.hardware.input.SimpleCustomizationAction
import android.platform.test.annotations.Presubmit
import android.util.ArrayMap
import android.util.Xml
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.android.modules.utils.TypedXmlPullParser
import com.android.modules.utils.TypedXmlSerializer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.nio.charset.StandardCharsets
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

/**
 * Tests for {@link InputDataStore}.
 *
 * Build/Install/Run: atest InputTests:InputDataStoreTests
 */
@Presubmit
class InputDataStoreTests {

    companion object {
        const val USER_ID = 1
    }

    private lateinit var context: Context
    private lateinit var inputDataStore: InputDataStore
    private lateinit var tempFile: File

    @Before
    fun setup() {
        context = Mockito.spy(ContextWrapper(ApplicationProvider.getApplicationContext()))
        setupInputDataStore()
    }

    private fun setupInputDataStore() {
        tempFile = File.createTempFile("input_gestures", ".xml")
        inputDataStore = TestDataStore().getDataStore()
    }

    private fun getPrintableInputGestureXml(inputGestures: List<InputGestureData>): String {
        val outputStream = ByteArrayOutputStream()
        inputDataStore.writeData(outputStream, true, inputGestures, InputGestureData::class.java)
        return outputStream.toString(StandardCharsets.UTF_8).trimIndent()
    }

    private fun createPeripheralCustomizationRecord(
        vendorId: Int,
        productId: Int,
    ): PeripheralCustomizationRecord {
        val keyRemappingMap = ArrayMap<CustomizationTrigger, CustomizationAction>()
        keyRemappingMap[KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)] =
            SimpleCustomizationAction(SimpleCustomizationAction.TYPE_SHOW_DESKTOP)
        keyRemappingMap[KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2)] =
            SimpleCustomizationAction(SimpleCustomizationAction.TYPE_BACK)
        return PeripheralCustomizationRecord(
            vendorId,
            productId,
            "customization.test.app",
            keyRemappingMap,
        )
    }

    @Test
    fun saveToDiskKeyGesturesOnly() {
        val inputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_H, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
            )

        inputDataStore.saveData(USER_ID, inputGestures, InputGestureData::class.java)
        assertEquals(
            inputGestures,
            inputDataStore.loadData(USER_ID, InputGestureData::class.java),
            getPrintableInputGestureXml(inputGestures),
        )
    }

    @Test
    fun saveToDiskTouchpadGestures() {
        val inputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build()
            )

        inputDataStore.saveData(USER_ID, inputGestures, InputGestureData::class.java)
        assertEquals(
            inputGestures,
            inputDataStore.loadData(USER_ID, InputGestureData::class.java),
            getPrintableInputGestureXml(inputGestures),
        )
    }

    @Test
    fun saveToDiskAppLaunchGestures() {
        val inputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_APPLICATION)
                    .setAppLaunchData(
                        AppLaunchData.createLaunchDataForRole(RoleManager.ROLE_BROWSER)!!
                    )
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_APPLICATION)
                    .setAppLaunchData(
                        AppLaunchData.createLaunchDataForCategory(Intent.CATEGORY_APP_CONTACTS)
                    )
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_1, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_APPLICATION)
                    .setAppLaunchData(
                        AppLaunchData.createLaunchDataForComponent(
                            "com.test",
                            "com.test.BookmarkTest",
                        )
                    )
                    .build(),
            )

        inputDataStore.saveData(USER_ID, inputGestures, InputGestureData::class.java)
        assertEquals(
            inputGestures,
            inputDataStore.loadData(USER_ID, InputGestureData::class.java),
            getPrintableInputGestureXml(inputGestures),
        )
    }

    @Test
    fun saveToDiskCombinedGestures() {
        val inputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_9, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_LAUNCH_APPLICATION)
                    .setAppLaunchData(
                        AppLaunchData.createLaunchDataForCategory(Intent.CATEGORY_APP_CONTACTS)
                    )
                    .build(),
            )

        inputDataStore.saveData(USER_ID, inputGestures, InputGestureData::class.java)
        assertEquals(
            inputGestures,
            inputDataStore.loadData(USER_ID, InputGestureData::class.java),
            getPrintableInputGestureXml(inputGestures),
        )
    }

    @Test
    fun validXmlParse() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <input_gesture_list>
                    <input_gesture key_gesture_type="3">
                        <key_trigger keycode="8" modifiers="69632" />
                    </input_gesture>
                    <input_gesture key_gesture_type="21">
                        <key_trigger keycode="9" modifiers="65536" />
                    </input_gesture>
                    <input_gesture key_gesture_type="1">
                        <touchpad_trigger touchpad_gesture_type="1" />
                    </input_gesture>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val validInputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build(),
            )
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            validInputGestures,
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun missingTriggerData() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <input_gesture_list>
                    <input_gesture key_gesture_type="3">
                    </input_gesture>
                    <input_gesture key_gesture_type="21">
                        <key_trigger keycode="9" modifiers="65536" />
                    </input_gesture>
                    <input_gesture key_gesture_type="1">
                        <touchpad_trigger touchpad_gesture_type="1" />
                    </input_gesture>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val validInputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build(),
            )
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            validInputGestures,
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun invalidKeycode() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <input_gesture_list>
                    <input_gesture key_gesture_type="3">
                        <key_trigger keycode="8" modifiers="69632" />
                    </input_gesture>
                    <input_gesture key_gesture_type="21">
                        <key_trigger keycode="9999999" modifiers="65536" />
                    </input_gesture>
                    <input_gesture key_gesture_type="1">
                        <touchpad_trigger touchpad_gesture_type="1" />
                    </input_gesture>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val validInputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createTouchpadTrigger(
                            InputGestureData.TOUCHPAD_GESTURE_TYPE_THREE_FINGER_TAP
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_HOME)
                    .build(),
            )
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            validInputGestures,
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun invalidTriggerName() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
                <root>
                <input_gesture_list>
                    <input_gesture key_gesture_type="3">
                        <key_trigger keycode="8" modifiers="69632" />
                    </input_gesture>
                    <input_gesture key_gesture_type="21">
                        <key_trigger keycode="9" modifiers="65536" />
                    </input_gesture>
                    <input_gesture key_gesture_type="1">
                        <invalid_trigger_name touchpad_gesture_type="1" />
                    </input_gesture>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val validInputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
            )
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            validInputGestures,
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun invalidTouchpadGestureType() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <input_gesture_list>
                    <input_gesture key_gesture_type="3">
                        <key_trigger keycode="8" modifiers="69632" />
                    </input_gesture>
                    <input_gesture key_gesture_type="21">
                    <key_trigger keycode="9" modifiers="65536" />
                    </input_gesture>
                    <input_gesture key_gesture_type="1">
                        <touchpad_trigger touchpad_gesture_type="9999" />
                    </input_gesture>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val validInputGestures =
            listOf(
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(
                            KeyEvent.KEYCODE_1,
                            KeyEvent.META_META_ON or KeyEvent.META_CTRL_ON,
                        )
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_BACK)
                    .build(),
                InputGestureData.Builder()
                    .setTrigger(
                        InputGestureData.createKeyTrigger(KeyEvent.KEYCODE_2, KeyEvent.META_META_ON)
                    )
                    .setKeyGestureType(KeyGestureEvent.KEY_GESTURE_TYPE_ALL_APPS)
                    .build(),
            )
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            validInputGestures,
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun emptyInputGestureList() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <input_gesture_list>
                </input_gesture_list>
            </root>
            """
                .trimIndent()
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            listOf(),
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun invalidTag() {
        val xmlData =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <root>
                <invalid_tag_name>
                </invalid_tag_name>
            </root>
            """
                .trimIndent()
        val inputStream = ByteArrayInputStream(xmlData.toByteArray(Charsets.UTF_8))
        assertEquals(
            listOf(),
            inputDataStore.readData(inputStream, true, InputGestureData::class.java),
        )
    }

    @Test
    fun saveData_deviceRemappings_reloadsCorrectly() {
        val remappings =
            listOf(
                InputDeviceRemappingData(
                    InputDeviceIdentifier("descriptor1", 1, 2),
                    /* buttonRemappingMap= */ mapOf(10 to 20, 11 to 21),
                    /* buttonToAxisRemappingMap= */ mapOf(30 to 40),
                    /* axisRemappingMap= */ mapOf(50 to 60, 51 to 61),
                ),
                InputDeviceRemappingData(
                    InputDeviceIdentifier("descriptor2", 3, 4),
                    /* buttonRemappingMap= */ emptyMap(),
                    /* buttonToAxisRemappingMap= */ mapOf(70 to 80, 55 to 17),
                    /* axisRemappingMap= */ emptyMap(),
                ),
            )

        inputDataStore.saveData(USER_ID, remappings, InputDeviceRemappingData::class.java)

        val loadedRemappings =
            inputDataStore.loadData(USER_ID, InputDeviceRemappingData::class.java)

        assertEquals(loadedRemappings, remappings)
    }

    @Test
    fun saveAndLoadData_withPersistedDataInstance() {
        val vendorId = 0x1234
        val productId = 0x5678
        val record = createPeripheralCustomizationRecord(vendorId, productId)
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)
        inputDataStore.saveData(USER_ID, listOf(record), persistedData)

        val loadedData = inputDataStore.loadData(USER_ID, persistedData)
        assertEquals(1, loadedData.size)
        assertEquals(record, loadedData[0])
    }

    @Test
    fun peripheralCustomizationPersistedData_writeListToXml() {
        val vendorId = 0xabcd
        val productId = 0xef01
        val record = createPeripheralCustomizationRecord(vendorId, productId)
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)

        val outputStream = ByteArrayOutputStream()
        val serializer: TypedXmlSerializer = Xml.newFastSerializer()
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name())
        persistedData.writeListToXml(serializer, listOf(record))
        serializer.flush()

        val actualXml = outputStream.toString(StandardCharsets.UTF_8.name())
        assertTrue(actualXml.contains("keycode=\"${KeyEvent.KEYCODE_F1}\""))
        assertTrue(actualXml.contains("keycode=\"${KeyEvent.KEYCODE_F2}\""))
        assertTrue(actualXml.contains("type=\"${SimpleCustomizationAction.TYPE_SHOW_DESKTOP}\""))
    }

    @Test
    fun peripheralCustomizationPersistedData_readListFromXml() {
        val vendorId = 0xabcd
        val productId = 0xef01
        val xmlData =
            """
            <peripheral-device-customizations>
              <version>1</version>
              <peripheral vendorId="$vendorId" productId="$productId">
                <customization>
                    <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                    <simple-action type="${SimpleCustomizationAction.TYPE_SHOW_DESKTOP}" />
                </customization>
              </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()

        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(StringReader(xmlData))
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)
        val loadedData = persistedData.readListFromXml(parser)

        assertEquals(1, loadedData.size)
        val mapping = loadedData[0].keyRemappingMap()
        val trigger = mapping.keys.first() as KeyCustomizationTrigger
        assertEquals(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1, trigger.keyCode)
    }

    @Test
    fun deleteDataFile_peripheralCustomization_removesFileSuccessfully() {
        val vendorId = 0x0123
        val productId = 0x0678
        val record = createPeripheralCustomizationRecord(vendorId, productId)
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)

        val testDataStoreHelper = TestDataStore()
        val inputDataStore = testDataStoreHelper.getDataStore()
        val targetFile = testDataStoreHelper.getDataStoreFile(USER_ID, persistedData)

        inputDataStore.saveData(USER_ID, listOf(record), persistedData)

        assertEquals(1, inputDataStore.loadData(USER_ID, persistedData).size)
        assertTrue(targetFile.exists())

        inputDataStore.deleteData(USER_ID, persistedData)

        assertTrue(inputDataStore.loadData(USER_ID, persistedData).isEmpty())
        assertFalse(targetFile.exists())
    }
}
