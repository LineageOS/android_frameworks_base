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

package com.android.test.graphics.hagcdemo.common


import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

object HdrHagcSerializationUtil {
  /** Writes the values in Big endian format to the input stream. */
   fun writeU16BE(stream: ByteArrayOutputStream, value: Int) {
    stream.write((value ushr 8) and 0xFF)
    stream.write(value and 0xFF)
  }

  fun floatToUint16(v: Float, min: Int, max: Int, offset: Int, scale: Float): Int {
    val converted = ((v * scale).roundToInt() + offset)
    return converted.coerceIn(min, max)
  }

  fun uint16ToFloat(v: Int, clampMin: Int, clampMax: Int, offset: Int, scale: Float): Float {
    return (v.coerceIn(clampMin, clampMax) - offset) / scale
  }

  class BitfieldWriter(val stream: ByteArrayOutputStream) {
    var fBits: Int = 0
    var fBitsWritten: Int = 0

    fun writeBits(value: Int, bits: Int) {
      require(bits <= 8) { "Cannot write more than 8 bits at a time" }
      fBits = (fBits shl bits) or (value and ((1 shl bits) - 1))
      fBitsWritten += bits
    }

    fun writeBool(value: Boolean, numBits: Int = 1) {
      writeBits(if (value) 1 else 0, numBits)
    }

    fun padAndWriteToStream() {
      require(fBitsWritten <= 8) { "Bits written exceeds 8: $fBitsWritten" }
      if (fBitsWritten > 0) {
        fBits = fBits shl (8 - fBitsWritten)
        stream.write(fBits)
        fBits = 0
        fBitsWritten = 0
      }
    }

    fun flush() {
      if (fBitsWritten > 0) {
        padAndWriteToStream()
      }
    }
  }

  class BitfieldReader(private val byte: UByte) {
    private var bits: Int = byte.toInt()
    private var bitsRead: Int = 0

    fun readBits(numBits: Int): UByte {
      require(numBits <= 8) { "Cannot read more than 8 bits at a time" }
      require(bitsRead + numBits <= 8) { "Not enough bits remaining" }

      val result = (bits ushr (8 - numBits)).toUByte()
      bits = (bits shl numBits) and 0xFF
      bitsRead += numBits
      return result
    }

    fun readBool(): Boolean {
      return readBits(1) == 1u.toUByte()
    }
  }
}
