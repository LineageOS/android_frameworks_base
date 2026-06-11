/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.input.data

import android.hardware.input.AidlUriAction
import android.hardware.input.ButtonCustomizationTrigger
import android.hardware.input.CustomizationAction
import android.hardware.input.CustomizationTrigger
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.SimpleCustomizationAction
import android.hardware.input.UriCustomizationAction
import android.net.Uri
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.Presubmit
import android.platform.test.flag.junit.SetFlagsRule
import android.util.Xml
import android.view.KeyEvent
import com.android.modules.utils.TypedXmlPullParser
import com.android.modules.utils.TypedXmlSerializer
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import org.hamcrest.MatcherAssert
import org.hamcrest.Matchers.equalToIgnoringWhiteSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.xmlpull.v1.XmlPullParserException

/**
 * Tests for {@link PeripheralCustomizationPersistedData}.
 *
 * Build/Install/Run: atest InputTests:PeripheralCustomizationPersistedDataTest
 */
@Presubmit
@EnableFlags(com.android.hardware.input.Flags.FLAG_SUPPORT_POEM_INPUT_CUSTOMIZATION)
class PeripheralCustomizationPersistedDataTest {

    private lateinit var persistedData: PeripheralCustomizationPersistedData

    private companion object {
        const val TEST_VENDOR_ID = 0x1234
        const val TEST_PRODUCT_ID = 0xabcd
        const val TEST_PKG_NAME = "customization.test.app"
    }

    @JvmField @Rule val rule = SetFlagsRule()

    @Before
    fun setUp() {
        persistedData = PeripheralCustomizationPersistedData(TEST_VENDOR_ID, TEST_PRODUCT_ID)
    }

    @Test
    fun writeListToXml_writesCorrectXml() {
        val testUri = Uri.parse("https://www.google.com")
        val testOemPkg = "com.oem.peripheral"
        val testOemUid = 10123
        val aidlAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_URL
                uri = testUri
                oemPackageName = testOemPkg
                oemUid = testOemUid
            }
        val record =
            PeripheralCustomizationRecord(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                TEST_PKG_NAME,
                mapOf<CustomizationTrigger, CustomizationAction>(
                    KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_UP),
                    KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN),
                    ButtonCustomizationTrigger(
                        ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_BACK
                    ) to SimpleCustomizationAction(SimpleCustomizationAction.TYPE_BACK),
                    KeyCustomizationTrigger(KeyEvent.KEYCODE_F3) to
                        UriCustomizationAction(aidlAction),
                ),
            )

        val outputStream = ByteArrayOutputStream()
        val serializer: TypedXmlSerializer = Xml.newFastSerializer()
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name())

        persistedData.writeListToXml(serializer, listOf(record))

        val xmlString = outputStream.toString(StandardCharsets.UTF_8.name())

        val expectedXml =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <peripheral-device-customizations>
                <version>1</version>
                <peripheral vendorId="$TEST_VENDOR_ID" productId="$TEST_PRODUCT_ID" packageName="$TEST_PKG_NAME">
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_VOLUME_UP}" />
                    </customization>
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F2}" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_VOLUME_DOWN}" />
                    </customization>
                    <customization>
                        <button-trigger button="${ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_BACK}" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_BACK}" />
                    </customization>
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F3}" />
                        <uri-action type="${UriCustomizationAction.TYPE_OPEN_URL}"
                            uri="$testUri" oemPackage="$testOemPkg" oemUid="$testOemUid" />
                    </customization>
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()

        MatcherAssert.assertThat(xmlString, equalToIgnoringWhiteSpace(expectedXml))
    }

    @Test
    fun readListFromXml_readsCorrectXml() {
        val testUri = "content://com.android.externalstorage.documents/document/primary%3ADocuments"
        val testOemPkg = "com.oem.peripheral"
        val testOemUid = 10123
        val aidlAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_FOLDER
                uri = Uri.parse(testUri)
                oemPackageName = testOemPkg
                oemUid = testOemUid
            }
        val xmlString =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <peripheral-device-customizations>
                <version>1</version>
                <peripheral vendorId="$TEST_VENDOR_ID" productId="$TEST_PRODUCT_ID">
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_VOLUME_UP}" />
                    </customization>
                    <customization>
                        <button-trigger button="${ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD}" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_BACK}" />
                    </customization>
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F4}" />
                        <uri-action type="${UriCustomizationAction.TYPE_OPEN_FOLDER}"
                            uri="$testUri" oemPackage="$testOemPkg" oemUid="$testOemUid" />
                    </customization>
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()

        val inputStream = ByteArrayInputStream(xmlString.toByteArray(StandardCharsets.UTF_8))
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(inputStream, StandardCharsets.UTF_8.name())

        val result = persistedData.readListFromXml(parser)

        assertEquals(1, result.size)
        val record = result[0]
        assertEquals(TEST_VENDOR_ID, record.vendorId())
        assertEquals(TEST_PRODUCT_ID, record.productId())

        assertThat(record.keyRemappingMap())
            .containsExactly(
                KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1),
                SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_UP),
                ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD),
                SimpleCustomizationAction(SimpleCustomizationAction.TYPE_BACK),
                KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F4),
                UriCustomizationAction(aidlAction),
            )
    }

    @Test
    fun testFileName_isCorrect() {
        val expectedName = "vendor_1234_product_abcd_peripheral_customization"
        assertEquals(expectedName, persistedData.fileName)
    }

    @Test
    fun readListFromXml_ignoresUnknownTriggersAndActions() {
        val xmlString =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <peripheral-device-customizations>
                <version>1</version>
                <peripheral vendorId="$TEST_VENDOR_ID" productId="$TEST_PRODUCT_ID">
                    <customization>
                        <future-trigger type="42" />
                        <simple-action type="${SimpleCustomizationAction.TYPE_BACK}" />
                    </customization>
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                        <future-action id="99" />
                    </customization>
                    <customization>
                        <unknown-trigger />
                        <key-trigger keycode="${KeyEvent.KEYCODE_F2}" />
                        <unknown-action />
                        <simple-action type="${SimpleCustomizationAction.TYPE_VOLUME_DOWN}" />
                    </customization>
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()

        val inputStream = ByteArrayInputStream(xmlString.toByteArray(StandardCharsets.UTF_8))
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(inputStream, StandardCharsets.UTF_8.name())

        val result = persistedData.readListFromXml(parser)

        assertEquals(1, result.size)
        val record = result[0]

        assertThat(record.keyRemappingMap())
            .containsExactly(
                KeyCustomizationTrigger(KeyEvent.KEYCODE_F2),
                SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN),
            )
    }

    @Test
    fun roundTrip_serializationDeserialization_matchesOriginalRecord() {
        val originalRecord =
            PeripheralCustomizationRecord(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                TEST_PKG_NAME,
                mapOf<CustomizationTrigger, CustomizationAction>(
                    KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_UP),
                    KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN),
                    ButtonCustomizationTrigger(
                        ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY
                    ) to SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE),
                ),
            )

        val outputStream = ByteArrayOutputStream()
        val serializer: TypedXmlSerializer = Xml.newFastSerializer()
        serializer.setOutput(outputStream, StandardCharsets.UTF_8.name())

        persistedData.writeListToXml(serializer, listOf(originalRecord))

        val inputStream = ByteArrayInputStream(outputStream.toByteArray())
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(inputStream, StandardCharsets.UTF_8.name())

        val deserializedList = persistedData.readListFromXml(parser)

        assertEquals(1, deserializedList.size)
        val deserializedRecord = deserializedList[0]

        assertEquals(originalRecord.vendorId(), deserializedRecord.vendorId())
        assertEquals(originalRecord.productId(), deserializedRecord.productId())
        assertEquals(originalRecord.packageName(), deserializedRecord.packageName())
        assertThat(deserializedRecord.keyRemappingMap())
            .containsExactlyEntriesIn(originalRecord.keyRemappingMap())
    }

    @Test
    fun readListFromXml_handlesEmptyFile() {
        val xmlString =
            """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <peripheral-device-customizations>
                <version>1</version>
            </peripheral-device-customizations>
            """
                .trimIndent()

        val inputStream = ByteArrayInputStream(xmlString.toByteArray(StandardCharsets.UTF_8))
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(inputStream, StandardCharsets.UTF_8.name())

        val result = persistedData.readListFromXml(parser)
        assertEquals(0, result.size)
    }

    @Test
    fun readListFromXml_completelyEmptyFile_returnsEmptyList() {
        val inputStream = ByteArrayInputStream(ByteArray(0))
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(inputStream, StandardCharsets.UTF_8.name())

        val result = persistedData.readListFromXml(parser)
        assertThat(result).isEmpty()
    }

    @Test
    fun readListFromXml_unclosedTags_throwsException() {
        val xmlString = """<peripheral-device-customizations><peripheral vendorId="1""""
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(StringReader(xmlString))

        assertThrows(XmlPullParserException::class.java) { persistedData.readListFromXml(parser) }
    }

    @Test
    fun readListFromXml_missingRequiredAttributes_throwsException() {
        val xmlString =
            """
            <peripheral-device-customizations>
                <peripheral productId="$TEST_PRODUCT_ID">
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(StringReader(xmlString))

        assertThrows(XmlPullParserException::class.java) { persistedData.readListFromXml(parser) }
    }

    @Test
    fun readListFromXml_invalidComponentName_throwsException() {
        val xmlString =
            """
            <peripheral-device-customizations>
                <peripheral vendorId="$TEST_VENDOR_ID" productId="$TEST_PRODUCT_ID">
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                        <app-action component="invalid_component_format" />
                    </customization>
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(StringReader(xmlString))

        assertThrows(XmlPullParserException::class.java) { persistedData.readListFromXml(parser) }
    }

    @Test
    fun readListFromXml_incompleteCustomization_skipsEntry() {
        val xmlString =
            """
            <peripheral-device-customizations>
                <peripheral vendorId="$TEST_VENDOR_ID" productId="$TEST_PRODUCT_ID">
                    <customization>
                        <key-trigger keycode="${KeyEvent.KEYCODE_F1}" />
                    </customization>
                </peripheral>
            </peripheral-device-customizations>
            """
                .trimIndent()
        val parser: TypedXmlPullParser = Xml.newFastPullParser()
        parser.setInput(StringReader(xmlString))

        val result = persistedData.readListFromXml(parser)

        assertThat(result).hasSize(1)
        assertThat(result[0].keyRemappingMap()).isEmpty()
    }
}
