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

package android.tracing.changelogging

import android.util.proto.ProtoInputStream
import android.util.proto.ProtoOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ChangeLoggingWriterTest {

    @Test
    fun testEmpty() {
        val writer = ChangeLoggingWriter()
        writer.startPatch()

        assertEquals(0, writer.proto.bytes.size)
    }

    @Test
    fun testUnmaterializedMessages() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startMessage(FIELD_ID_MESSAGE_1)
        writer.startMessage(FIELD_ID_MESSAGE_2)
        writer.endMessage()
        writer.endMessage()

        assertEquals(0, writer.proto.bytes.size)
    }

    @Test
    fun testUnmaterializedElement() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startElement(FIELD_ID_MESSAGE_1, FIELD_ID_INT_3, 1234)
        writer.endElement()

        assertEquals(0, writer.proto.bytes.size)
    }

    @Test
    fun testWrittenMessage() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startMessage(FIELD_ID_MESSAGE_1)
        writer.writeField(FIELD_ID_INT_3, 42)
        writer.endMessage()

        val inputStream = ProtoInputStream(writer.proto.bytes)

        assertEquals(1, inputStream.nextField())
        val token = inputStream.start(FIELD_ID_MESSAGE_1)
        assertEquals(3, inputStream.nextField())
        assertEquals(42, inputStream.readInt(FIELD_ID_INT_3))
        assertEquals(ProtoInputStream.NO_MORE_FIELDS, inputStream.nextField())
        inputStream.end(token)
        assertEquals(ProtoInputStream.NO_MORE_FIELDS, inputStream.nextField())
    }

    @Test
    fun testWrittenElement() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startElement(FIELD_ID_MESSAGE_1, FIELD_ID_INT_3, 10)
        writer.writeField(FIELD_ID_INT_4, 20)
        writer.endElement()

        val inputStream = ProtoInputStream(writer.proto.bytes)

        assertEquals(1, inputStream.nextField())
        val token = inputStream.start(FIELD_ID_MESSAGE_1)
        assertEquals(3, inputStream.nextField())
        assertEquals(10, inputStream.readInt(FIELD_ID_INT_3)) // identity hash
        assertEquals(4, inputStream.nextField())
        assertEquals(20, inputStream.readInt(FIELD_ID_INT_4))
        assertEquals(ProtoInputStream.NO_MORE_FIELDS, inputStream.nextField())
        inputStream.end(token)
        assertEquals(ProtoInputStream.NO_MORE_FIELDS, inputStream.nextField())
    }

    @Test
    fun testUnbalancedStartEndCallsWhenElementIsClosedThrows() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startElement(FIELD_ID_MESSAGE_1, FIELD_ID_INT_3, 10)
        writer.startMessage(FIELD_ID_MESSAGE_2)

        assertThrows(IllegalStateException::class.java) { writer.endElement() }
    }

    @Test
    fun testUnbalancedStartEndCallsWhenProtoIsAccessedThrows() {
        val writer = ChangeLoggingWriter()

        writer.startPatch()
        writer.startMessage(FIELD_ID_MESSAGE_1)

        assertThrows(IllegalStateException::class.java) { writer.proto }
    }

    companion object {
        private const val FIELD_ID_MESSAGE_1 =
            ProtoOutputStream.FIELD_COUNT_SINGLE or ProtoOutputStream.FIELD_TYPE_MESSAGE or 1L
        private const val FIELD_ID_MESSAGE_2 =
            ProtoOutputStream.FIELD_COUNT_SINGLE or ProtoOutputStream.FIELD_TYPE_MESSAGE or 2L
        private const val FIELD_ID_INT_3 =
            ProtoOutputStream.FIELD_COUNT_SINGLE or ProtoOutputStream.FIELD_TYPE_INT32 or 3L
        private const val FIELD_ID_INT_4 =
            ProtoOutputStream.FIELD_COUNT_SINGLE or ProtoOutputStream.FIELD_TYPE_INT32 or 4L
    }
}
