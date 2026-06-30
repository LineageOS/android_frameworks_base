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

import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.COMPONENT_MIX_TYPE_3_CUSTOM
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.MAX_CONTROL_POINTS
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.MAX_NUM_ALTERNATE_IMAGES
import com.android.test.graphics.hagcdemo.common.HdrHagcSerializationUtil.writeU16BE

import android.util.Log
import com.google.gson.GsonBuilder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** This class holds the metadata in a spec complaint definition. */
data class HdrHagcSyntax(
  // Matches Skia's SkHdrAgtmParse
  // smpte_st_2094_50_application_info()
  var applicationVersion: Int = 0,
  var minimumApplicationVersion: Int = 0,

  // smpte_st_2094_50_color_volume_transform()
  var hasCustomHdrReferenceWhiteFlag: Boolean = false,
  var hasAdaptiveToneMapFlag: Boolean = false,
  var hdrReferenceWhite: Int = 0,

  // smpte_st_2094_50_adaptive_tone_map()
  var baselineHdrHeadroom: Int = 0,
  var useReferenceWhiteToneMappingFlag: Boolean = false,
  var numAlternateImages: Int = 0,
  var gainApplicationSpaceChromaticitiesFlag: Int = 0,
  var hasCommonComponentMixParamsFlag: Boolean = false,
  var hasCommonCurveParamsFlag: Boolean = false,
  val gainApplicationSpaceChromaticities: IntArray = IntArray(8),
  val alternateHdrHeadrooms: IntArray = IntArray(MAX_NUM_ALTERNATE_IMAGES),

  // smpte_st_2094_50_component_mixing()
  val componentMixingType: IntArray = IntArray(MAX_NUM_ALTERNATE_IMAGES),
  val hasComponentMixingCoefficientFlag: Array<BooleanArray> =
    Array(MAX_NUM_ALTERNATE_IMAGES) { BooleanArray(6) },
  val componentMixingCoefficient: Array<IntArray> = Array(MAX_NUM_ALTERNATE_IMAGES) { IntArray(6) },

  // smpte_st_2094_50_gain_curve()
  val gainCurveNumControlPointsMinus1: IntArray = IntArray(MAX_NUM_ALTERNATE_IMAGES),
  val gainCurveUsePchipSlopeFlag: BooleanArray = BooleanArray(MAX_NUM_ALTERNATE_IMAGES),
  val gainCurveControlPointsX: Array<IntArray> =
    Array(MAX_NUM_ALTERNATE_IMAGES) { IntArray(MAX_CONTROL_POINTS) },
  val gainCurveControlPointsY: Array<IntArray> =
    Array(MAX_NUM_ALTERNATE_IMAGES) { IntArray(MAX_CONTROL_POINTS) },
  val gainCurveControlPointsTheta: Array<IntArray> =
    Array(MAX_NUM_ALTERNATE_IMAGES) { IntArray(MAX_CONTROL_POINTS) },
) {

  fun toJson(): String {
    return GsonBuilder().setPrettyPrinting().create().toJson(this.toHdrHagcMetadataFromJson())
  }

  // Primarily debug code. allocating a large array to reduce copies.

  fun serialize(): ByteArray {
    val stream = ByteArrayOutputStream(2048)
    writeApplicationInfo(stream)
    return stream.toByteArray()
  }

  // Primarily debug code. allocating a large array to reduce copies.

  private fun writeApplicationInfo(stream: ByteArrayOutputStream) {
    val flags = HdrHagcSerializationUtil.BitfieldWriter(stream)
    flags.writeBits(applicationVersion, 3)
    flags.writeBits(minimumApplicationVersion, 3)
    // Bits 6-7 are reserved zero
    flags.flush()

    writeColorVolumeTransform(stream)
  }

  private fun writeColorVolumeTransform(stream: ByteArrayOutputStream) {
    val flags = HdrHagcSerializationUtil.BitfieldWriter(stream)
    flags.writeBool(hasCustomHdrReferenceWhiteFlag)
    flags.writeBool(hasAdaptiveToneMapFlag)
    // Bits 2-7 are reserved zero
    flags.flush()

    if (hasCustomHdrReferenceWhiteFlag) {
      writeU16BE(stream, hdrReferenceWhite)
    }

    if (hasAdaptiveToneMapFlag) {
      writeAdaptiveToneMap(stream)
    }
  }

  private fun writeAdaptiveToneMap(stream: ByteArrayOutputStream) {
    writeU16BE(stream, baselineHdrHeadroom)

    val flags = HdrHagcSerializationUtil.BitfieldWriter(stream)
    flags.writeBool(useReferenceWhiteToneMappingFlag)

    if (useReferenceWhiteToneMappingFlag) {
      // use_reference_white_tone_mapping_flag == true
      flags.flush()
      return
    }

    flags.writeBits(numAlternateImages, 3)
    flags.writeBits(gainApplicationSpaceChromaticitiesFlag, 2)
    flags.writeBool(hasCommonComponentMixParamsFlag)
    flags.writeBool(hasCommonCurveParamsFlag)
    flags.flush()

    if (gainApplicationSpaceChromaticitiesFlag == 3) {
      for (i in 0 until 8) {
        writeU16BE(stream, gainApplicationSpaceChromaticities[i])
      }
    }

    for (a in 0 until numAlternateImages) {
      writeU16BE(stream, alternateHdrHeadrooms[a])
      writeComponentMixing(stream, a)
      writeGainCurve(stream, a)
    }
  }

  private fun writeComponentMixing(stream: ByteArrayOutputStream, index: Int) {
    if (index == 0 || !hasCommonComponentMixParamsFlag) {
      val flags = HdrHagcSerializationUtil.BitfieldWriter(stream)
      val mixType = componentMixingType[index]
      flags.writeBits(mixType, 2)

      if (mixType == COMPONENT_MIX_TYPE_3_CUSTOM) {
        for (k in 0 until 6) {
          flags.writeBool(hasComponentMixingCoefficientFlag[index][k])
        }
        flags.flush()
        for (k in 0 until 6) {
          if (hasComponentMixingCoefficientFlag[index][k]) {
            writeU16BE(stream, componentMixingCoefficient[index][k])
          }
        }
      } else {
        flags.flush()
      }
    }
  }

  private fun writeGainCurve(stream: ByteArrayOutputStream, index: Int) {
    val numControlPoints = gainCurveNumControlPointsMinus1[index] + 1
    val usePchip = gainCurveUsePchipSlopeFlag[index]

    if (index == 0 || !hasCommonCurveParamsFlag) {
      val flags = HdrHagcSerializationUtil.BitfieldWriter(stream)
      flags.writeBits(gainCurveNumControlPointsMinus1[index], 5)
      flags.writeBool(usePchip)
      // Bits 6-7 reserved zero
      flags.flush()

      for (c in 0 until numControlPoints) {
        writeU16BE(stream, gainCurveControlPointsX[index][c])
      }
    }

    for (c in 0 until numControlPoints) {
      writeU16BE(stream, gainCurveControlPointsY[index][c])
    }

    if (!usePchip) {
      for (c in 0 until numControlPoints) {
        writeU16BE(stream, gainCurveControlPointsTheta[index][c])
      }
    }
  }

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is HdrHagcSyntax) return false

    if (hasCustomHdrReferenceWhiteFlag != other.hasCustomHdrReferenceWhiteFlag) return false
    if (hasAdaptiveToneMapFlag != other.hasAdaptiveToneMapFlag) return false
    if (useReferenceWhiteToneMappingFlag != other.useReferenceWhiteToneMappingFlag) return false
    if (hasCommonComponentMixParamsFlag != other.hasCommonComponentMixParamsFlag) return false
    if (hasCommonCurveParamsFlag != other.hasCommonCurveParamsFlag) return false
    if (applicationVersion != other.applicationVersion) return false
    if (minimumApplicationVersion != other.minimumApplicationVersion) return false
    if (hdrReferenceWhite != other.hdrReferenceWhite) return false
    if (baselineHdrHeadroom != other.baselineHdrHeadroom) return false
    if (numAlternateImages != other.numAlternateImages) return false
    if (gainApplicationSpaceChromaticitiesFlag != other.gainApplicationSpaceChromaticitiesFlag) {
      return false
    }
    if (
      !gainApplicationSpaceChromaticities.contentEquals(other.gainApplicationSpaceChromaticities)
    ) {
      return false
    }
    if (!alternateHdrHeadrooms.contentEquals(other.alternateHdrHeadrooms)) return false
    if (!componentMixingType.contentEquals(other.componentMixingType)) return false
    if (
      !hasComponentMixingCoefficientFlag.contentDeepEquals(other.hasComponentMixingCoefficientFlag)
    ) {
      return false
    }
    if (!componentMixingCoefficient.contentDeepEquals(other.componentMixingCoefficient)) {
      return false
    }
    if (!gainCurveNumControlPointsMinus1.contentEquals(other.gainCurveNumControlPointsMinus1)) {
      return false
    }
    if (!gainCurveUsePchipSlopeFlag.contentEquals(other.gainCurveUsePchipSlopeFlag)) return false
    if (!gainCurveControlPointsX.contentDeepEquals(other.gainCurveControlPointsX)) return false
    if (!gainCurveControlPointsY.contentDeepEquals(other.gainCurveControlPointsY)) return false
    if (!gainCurveControlPointsTheta.contentDeepEquals(other.gainCurveControlPointsTheta)) {
      return false
    }
    return true
  }

  override fun hashCode(): Int {
    var result = hasCustomHdrReferenceWhiteFlag.hashCode()
    result = 31 * result + hasAdaptiveToneMapFlag.hashCode()
    result = 31 * result + useReferenceWhiteToneMappingFlag.hashCode()
    result = 31 * result + hasCommonComponentMixParamsFlag.hashCode()
    result = 31 * result + hasCommonCurveParamsFlag.hashCode()
    result = 31 * result + applicationVersion.hashCode()
    result = 31 * result + minimumApplicationVersion.hashCode()
    result = 31 * result + hdrReferenceWhite.hashCode()
    result = 31 * result + baselineHdrHeadroom.hashCode()
    result = 31 * result + numAlternateImages.hashCode()
    result = 31 * result + gainApplicationSpaceChromaticitiesFlag.hashCode()
    result = 31 * result + gainApplicationSpaceChromaticities.contentHashCode()
    result = 31 * result + alternateHdrHeadrooms.contentHashCode()
    result = 31 * result + componentMixingType.contentHashCode()
    result = 31 * result + hasComponentMixingCoefficientFlag.contentDeepHashCode()
    result = 31 * result + componentMixingCoefficient.contentDeepHashCode()
    result = 31 * result + gainCurveNumControlPointsMinus1.contentHashCode()
    result = 31 * result + gainCurveUsePchipSlopeFlag.contentHashCode()
    result = 31 * result + gainCurveControlPointsX.contentDeepHashCode()
    result = 31 * result + gainCurveControlPointsY.contentDeepHashCode()
    result = 31 * result + gainCurveControlPointsTheta.contentDeepHashCode()
    return result
  }

  override fun toString(): String {
    return "HdrHagcSyntax(\n" +
      "  applicationVersion=$applicationVersion,\n" +
      "  minimumApplicationVersion=$minimumApplicationVersion,\n" +
      "  hasCustomHdrReferenceWhiteFlag=$hasCustomHdrReferenceWhiteFlag,\n" +
      "  hasAdaptiveToneMapFlag=$hasAdaptiveToneMapFlag,\n" +
      "  hdrReferenceWhite=$hdrReferenceWhite,\n" +
      "  baselineHdrHeadroom=$baselineHdrHeadroom,\n" +
      "  useReferenceWhiteToneMappingFlag=$useReferenceWhiteToneMappingFlag,\n" +
      "  numAlternateImages=$numAlternateImages,\n" +
      "  gainApplicationSpaceChromaticitiesFlag=$gainApplicationSpaceChromaticitiesFlag,\n" +
      "  hasCommonComponentMixParamsFlag=$hasCommonComponentMixParamsFlag,\n" +
      "  hasCommonCurveParamsFlag=$hasCommonCurveParamsFlag,\n" +
      "  gainApplicationSpaceChromaticities=${gainApplicationSpaceChromaticities.contentToString()},\n" +
      "  alternateHdrHeadrooms=${alternateHdrHeadrooms.contentToString()},\n" +
      "  componentMixingType=${componentMixingType.contentToString()},\n" +
      "  hasComponentMixingCoefficientFlag=${hasComponentMixingCoefficientFlag.contentDeepToString()},\n" +
      "  componentMixingCoefficient=${componentMixingCoefficient.contentDeepToString()},\n" +
      "  gainCurveNumControlPointsMinus1=${gainCurveNumControlPointsMinus1.contentToString()},\n" +
      "  gainCurveUsePchipSlopeFlag=${gainCurveUsePchipSlopeFlag.contentToString()},\n" +
      "  gainCurveControlPointsX=${gainCurveControlPointsX.contentDeepToString()},\n" +
      "  gainCurveControlPointsY=${gainCurveControlPointsY.contentDeepToString()},\n" +
      "  gainCurveControlPointsTheta=${gainCurveControlPointsTheta.contentDeepToString()}" +
      ")"
  }

  companion object {
    private const val TAG = "HdrHagcSyntax"

    fun deserialize(byteArray: ByteArray): HdrHagcSyntax? {
      val buffer = ByteBuffer.wrap(byteArray).order(ByteOrder.BIG_ENDIAN)
      val syntax = HdrHagcSyntax()
      try {
        if (!parseApplicationInfo(buffer, syntax)) {
          Log.d(TAG, "Failed to deserialize bytes to HagcSyntax")
          return null
        }
      } catch (e: Exception) {
        Log.d(TAG, "Error deserializing bytes into HdrHagcSyntax", e)
        return null
      }
      return syntax
    }

    private fun parseApplicationInfo(buffer: ByteBuffer, syntax: HdrHagcSyntax): Boolean {
      if (buffer.remaining() < 1) {
        Log.d(TAG, "Not enough bytes remaining")
        return false
      }
      val flags = HdrHagcSerializationUtil.BitfieldReader(buffer.get().toUByte())
      syntax.applicationVersion = flags.readBits(3).toInt()
      syntax.minimumApplicationVersion = flags.readBits(3).toInt()

      if (syntax.minimumApplicationVersion > 0) {
        Log.d(TAG, "Unsupported minimum application version: ${syntax.minimumApplicationVersion}")
        return false
      }

      val reserved = flags.readBits(2)
      if (reserved != 0u.toUByte()) {
        Log.d(TAG, "Reserved zero missing in application info, found $reserved")
        return false
      }

      return parseColorVolumeTransform(buffer, syntax)
    }

    private fun parseColorVolumeTransform(buffer: ByteBuffer, syntax: HdrHagcSyntax): Boolean {
      if (buffer.remaining() < 1) {
        Log.d(TAG, "Not enough bytes remaining")
        return false
      }
      val flags = HdrHagcSerializationUtil.BitfieldReader(buffer.get().toUByte())
      syntax.hasCustomHdrReferenceWhiteFlag = flags.readBool()
      syntax.hasAdaptiveToneMapFlag = flags.readBool()
      val padding = flags.readBits(6)
      if (padding != 0u.toUByte()) {
        Log.d(TAG, "Reserved zero missing when parsing color volume, found $padding")
        return false
      }

      if (syntax.hasCustomHdrReferenceWhiteFlag) {
        if (buffer.remaining() < 2) {
          Log.d(TAG, "Not enough bytes remaining")
          return false
        }
        syntax.hdrReferenceWhite = buffer.getShort().toUShort().toInt()
      }
      if (syntax.hasAdaptiveToneMapFlag) {
        return parseAdaptiveToneMap(buffer, syntax)
      }
      return true
    }

    private fun parseAdaptiveToneMap(buffer: ByteBuffer, syntax: HdrHagcSyntax): Boolean {
      if (buffer.remaining() < 2) {
        Log.d(TAG, "Not enough bytes remaining")
        return false
      }
      syntax.baselineHdrHeadroom = buffer.getShort().toUShort().toInt()

      if (buffer.remaining() < 1) {
        Log.d(TAG, "Not enough bytes remaining")
        return false
      }
      val flags = HdrHagcSerializationUtil.BitfieldReader(buffer.get().toUByte())
      syntax.useReferenceWhiteToneMappingFlag = flags.readBool()

      if (!syntax.useReferenceWhiteToneMappingFlag) {
        syntax.numAlternateImages = flags.readBits(3).toInt()
        syntax.gainApplicationSpaceChromaticitiesFlag = flags.readBits(2).toInt()
        syntax.hasCommonComponentMixParamsFlag = flags.readBool()
        syntax.hasCommonCurveParamsFlag = flags.readBool()

        if (syntax.gainApplicationSpaceChromaticitiesFlag == 3) {
          if (buffer.remaining() < 16) {
            Log.d(TAG, "Not enough bytes remaining")
            return false
          }
          for (i in 0 until 8) {
            syntax.gainApplicationSpaceChromaticities[i] = buffer.getShort().toUShort().toInt()
          }
        }

        val numImages = syntax.numAlternateImages.coerceAtMost(MAX_NUM_ALTERNATE_IMAGES)
        for (a in 0 until numImages) {
          if (buffer.remaining() < 2) {
            Log.d(TAG, "Not enough bytes remaining")
            return false
          }
          syntax.alternateHdrHeadrooms[a] = buffer.getShort().toUShort().toInt()
          if (!parseComponentMixing(buffer, syntax, a)) {
            Log.d(TAG, "Error parsing component mixing params")
            return false
          }
          if (!parseGainCurve(buffer, syntax, a)) {
            Log.d(TAG, "Error parsing gain curve")
            return false
          }
        }
      } else {
        if (flags.readBits(7) != 0u.toUByte()) {
          Log.d(TAG, "Missing reserved zero in the bitstream")
          return false
        }
      }
      return true
    }

    private fun parseComponentMixing(buffer: ByteBuffer, syntax: HdrHagcSyntax, a: Int): Boolean {
      if (a == 0 || !syntax.hasCommonComponentMixParamsFlag) {
        if (buffer.remaining() < 1) {
          Log.d(TAG, "Not enough bytes remaining")
          return false
        }
        val flags = HdrHagcSerializationUtil.BitfieldReader(buffer.get().toUByte())
        val mixType = flags.readBits(2).toInt()
        syntax.componentMixingType[a] = mixType

        if (mixType == COMPONENT_MIX_TYPE_3_CUSTOM) {
          for (k in 0 until 6) {
            syntax.hasComponentMixingCoefficientFlag[a][k] = flags.readBool()
          }
          for (k in 0 until 6) {
            if (syntax.hasComponentMixingCoefficientFlag[a][k]) {
              if (buffer.remaining() < 2) {
                Log.d(TAG, "Not enough bytes remaining")
                return false
              }
              syntax.componentMixingCoefficient[a][k] = buffer.getShort().toUShort().toInt()
            } else {
              syntax.componentMixingCoefficient[a][k] = 0
            }
          }
        } else {
          if (flags.readBits(6) != 0u.toUByte()) {
            Log.d(TAG, "Reserved zero missing")
            return false
          }
        }
      } else { // Common params
        syntax.componentMixingType[a] = syntax.componentMixingType[0]
        if (syntax.componentMixingType[a] == COMPONENT_MIX_TYPE_3_CUSTOM) {
          for (k in 0 until 6) {
            syntax.hasComponentMixingCoefficientFlag[a][k] =
              syntax.hasComponentMixingCoefficientFlag[0][k]
            syntax.componentMixingCoefficient[a][k] = syntax.componentMixingCoefficient[0][k]
          }
        }
      }
      return true
    }

    private fun parseGainCurve(
      buffer: ByteBuffer,
      syntax: HdrHagcSyntax,
      altImageIdx: Int,
    ): Boolean {
      val numControlPoints: Int
      if (altImageIdx == 0 || !syntax.hasCommonCurveParamsFlag) {
        if (buffer.remaining() < 1) {
          Log.d(TAG, "Not enough bytes remaining")
          return false
        }
        val flags = HdrHagcSerializationUtil.BitfieldReader(buffer.get().toUByte())
        syntax.gainCurveNumControlPointsMinus1[altImageIdx] = flags.readBits(5).toInt()
        syntax.gainCurveUsePchipSlopeFlag[altImageIdx] = flags.readBool()
        if (flags.readBits(2) != 0u.toUByte()) {
          Log.d(TAG, "Reserved zero missing in the bitstream")
          return false
        }

        numControlPoints = syntax.gainCurveNumControlPointsMinus1[altImageIdx] + 1
        if (buffer.remaining() < numControlPoints * 2) {
          Log.d(TAG, "Not enough bytes remaining")
          return false
        }
        for (c in 0 until numControlPoints) {
          syntax.gainCurveControlPointsX[altImageIdx][c] = buffer.getShort().toUShort().toInt()
        }
      } else {
        syntax.gainCurveNumControlPointsMinus1[altImageIdx] =
          syntax.gainCurveNumControlPointsMinus1[0]
        syntax.gainCurveUsePchipSlopeFlag[altImageIdx] = syntax.gainCurveUsePchipSlopeFlag[0]
        numControlPoints = syntax.gainCurveNumControlPointsMinus1[altImageIdx] + 1
        for (c in 0 until numControlPoints) {
          syntax.gainCurveControlPointsX[altImageIdx][c] = syntax.gainCurveControlPointsX[0][c]
        }
      }

      if (buffer.remaining() < numControlPoints * 2) {
        Log.d(TAG, "Not enough bytes remaining")
        return false
      }
      for (c in 0 until numControlPoints) {
        syntax.gainCurveControlPointsY[altImageIdx][c] = buffer.getShort().toUShort().toInt()
      }

      if (!syntax.gainCurveUsePchipSlopeFlag[altImageIdx]) {
        if (buffer.remaining() < numControlPoints * 2) {
          Log.d(TAG, "Not enough bytes remaining")
          return false
        }
        for (c in 0 until numControlPoints) {
          syntax.gainCurveControlPointsTheta[altImageIdx][c] = buffer.getShort().toUShort().toInt()
        }
      }
      return true
    }
  }
}
