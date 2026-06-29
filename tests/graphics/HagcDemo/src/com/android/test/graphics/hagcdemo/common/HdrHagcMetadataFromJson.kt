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

import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.COMPONENT_MIX_TYPE_0
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.COMPONENT_MIX_TYPE_1
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.COMPONENT_MIX_TYPE_2
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.COMPONENT_MIX_TYPE_3_CUSTOM
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.DEFAULT_HDR_REFERENCE_WHITE
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_DCI_P3_D65
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_SRGB
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.MAX_CONTROL_POINTS
import com.android.test.graphics.hagcdemo.common.HdrHagcMetadataConstants.MAX_NUM_ALTERNATE_IMAGES
import com.android.test.graphics.hagcdemo.common.HdrHagcSerializationUtil.floatToUint16
import com.android.test.graphics.hagcdemo.common.HdrHagcSerializationUtil.uint16ToFloat
import com.google.gson.annotations.SerializedName
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.tan

/**
 * Represents a single point on an ALTR tone reproduction curve.
 *
 * @property x The input value.
 * @property y The output value.
 * @property m The slope at this point.
 */
data class AltrCurvePoint(
  @SerializedName("x") val x: Float,
  @SerializedName("y") val y: Float,
  @SerializedName("m") val m: Float,
)

/** Data class representing the structure of the HAGC metadata from clip_42_av1_hdr10p.json */
data class HdrHagcMetadataFromJson(
  @SerializedName("hdrReferenceWhite") val hdrReferenceWhite: Float,
  @SerializedName("headroomAdaptiveToneMap") val headroomAdaptiveToneMap: HeadroomAdaptiveToneMap,
) {
  fun toHdrHagcSyntax(): HdrHagcSyntax = this.toHdrHagcSyntaxImpl()
}

data class HeadroomAdaptiveToneMap(
  @SerializedName("baselineHdrHeadroom") val baselineHdrHeadroom: Float,
  @SerializedName("gainApplicationChromaticities") val gainApplicationChromaticities: List<Float>,
  @SerializedName("alternateImages") val alternateImages: List<AlternateImage>,
)

data class AlternateImage(
  @SerializedName("hdrHeadroom") val hdrHeadroom: Float,
  @SerializedName("colorGainFunction") val colorGainFunction: ColorGainFunction,
)

data class ColorGainFunction(
  @SerializedName("componentMix") val componentMix: ComponentMix,
  @SerializedName("gainCurve") val gainCurve: GainCurve,
)

data class ComponentMix(
  @SerializedName("red") val red: Float,
  @SerializedName("green") val green: Float,
  @SerializedName("blue") val blue: Float,
  @SerializedName("max") val max: Float,
  @SerializedName("min") val min: Float,
  @SerializedName("component") val component: Float,
)

data class GainCurve(@SerializedName("controlPoints") val controlPoints: List<AltrCurvePoint>)

/**
 * Converts [HdrHagcMetadataFromJson] to an intermediate spec compliant [HdrHagcSyntax] which
 * can be serialized to pass down to the renderer.
 */
fun HdrHagcMetadataFromJson.toHdrHagcSyntaxImpl(): HdrHagcSyntax {
  val syntax = HdrHagcSyntax()

  syntax.applicationVersion = 0
  syntax.hasCustomHdrReferenceWhiteFlag = this.hdrReferenceWhite != DEFAULT_HDR_REFERENCE_WHITE
  if (syntax.hasCustomHdrReferenceWhiteFlag) {
    syntax.hdrReferenceWhite = floatToUint16(this.hdrReferenceWhite, 1, 50000, 0, 5.0f)
  }

  syntax.hasAdaptiveToneMapFlag = true
  syntax.baselineHdrHeadroom =
    floatToUint16(this.headroomAdaptiveToneMap.baselineHdrHeadroom, 0, 60000, 0, 10000.0f)
  syntax.useReferenceWhiteToneMappingFlag = false

  syntax.numAlternateImages =
    this.headroomAdaptiveToneMap.alternateImages.size.coerceAtMost(MAX_NUM_ALTERNATE_IMAGES)

  // Heuristic to detect BT2020 primaries as seen in the JSON example
  val chrom = this.headroomAdaptiveToneMap.gainApplicationChromaticities
  syntax.gainApplicationSpaceChromaticitiesFlag =
    if (chrom.size >= 6 && abs(chrom[0] - 0.708f) < 1e-3f && abs(chrom[1] - 0.292f) < 1e-3f) {
      2 // BT2020
    } else {
      3 // Custom
    }

  syntax.hasCommonComponentMixParamsFlag = false
  for (altIndex in 0 until syntax.numAlternateImages) {
    val altImage = this.headroomAdaptiveToneMap.alternateImages[altIndex]
    syntax.alternateHdrHeadrooms[altIndex] =
      floatToUint16(altImage.hdrHeadroom, 0, 60000, 0, 10000.0f)

    val sign =
      if (syntax.baselineHdrHeadroom < syntax.alternateHdrHeadrooms[altIndex]) 1.0f else -1.0f

    // Component Mixing
    val mix = altImage.colorGainFunction.componentMix
    val isMixType0 =
      mix.red == 0f &&
        mix.green == 0f &&
        mix.blue == 0f &&
        mix.max == 1f &&
        mix.min == 0f &&
        mix.component == 0f
    val isMixType1 =
      mix.red == 0f &&
        mix.green == 0f &&
        mix.blue == 0f &&
        mix.max == 0f &&
        mix.min == 0f &&
        mix.component == 1f
    val isMixType2 =
      abs(mix.red - 1f / 6f) < 1e-6 &&
        abs(mix.green - 1f / 6f) < 1e-6 &&
        abs(mix.blue - 1f / 6f) < 1e-6 &&
        abs(mix.max - 1f / 2f) < 1e-6 &&
        abs(mix.min - 0f) < 1e-6 &&
        abs(mix.component - 0f) < 1e-6

    val mixType =
      when {
        isMixType0 -> COMPONENT_MIX_TYPE_0
        isMixType1 -> COMPONENT_MIX_TYPE_1
        isMixType2 -> COMPONENT_MIX_TYPE_2
        else -> COMPONENT_MIX_TYPE_3_CUSTOM
      }
    syntax.componentMixingType[altIndex] = mixType

    if (mixType == COMPONENT_MIX_TYPE_3_CUSTOM) {
      val coeffs = floatArrayOf(mix.red, mix.green, mix.blue, mix.max, mix.min, mix.component)
      for (k in 0 until coeffs.size) {
        syntax.componentMixingCoefficient[altIndex][k] =
          floatToUint16(coeffs[k], 0, 50000, 0, 50000.0f)
        syntax.hasComponentMixingCoefficientFlag[altIndex][k] =
          syntax.componentMixingCoefficient[altIndex][k] != 0
      }
    }

    syntax.hasCommonCurveParamsFlag = false
    // Gain Curve
    val curve = altImage.colorGainFunction.gainCurve.controlPoints
    val numControlPoints = curve.size.coerceAtMost(MAX_CONTROL_POINTS)
    syntax.gainCurveNumControlPointsMinus1[altIndex] = numControlPoints - 1
    syntax.gainCurveUsePchipSlopeFlag[altIndex] = false // Slopes are provided

    for (c in 0 until numControlPoints) {
      syntax.gainCurveControlPointsX[altIndex][c] = floatToUint16(curve[c].x, 0, 64000, 0, 1000.0f)
      syntax.gainCurveControlPointsY[altIndex][c] =
        floatToUint16(curve[c].y * sign, 0, 60000, 0, 10000.0f)
      val theta = atan(curve[c].m)
      syntax.gainCurveControlPointsTheta[altIndex][c] =
        floatToUint16(theta, 1, 35999, 18000, 36000.0f / Math.PI.toFloat())
    }
  }
  return syntax
}

fun HdrHagcSyntax.toHdrHagcMetadataFromJson(): HdrHagcMetadataFromJson {
  val hdrReferenceWhite =
    if (this.hasCustomHdrReferenceWhiteFlag) {
      uint16ToFloat(this.hdrReferenceWhite, 1, 50000, 0, 5.0f)
    } else {
      DEFAULT_HDR_REFERENCE_WHITE
    }

  val baselineHdrHeadroom = uint16ToFloat(this.baselineHdrHeadroom, 0, 60000, 0, 10000.0f)

  val gainApplicationChromaticities =
    when (this.gainApplicationSpaceChromaticitiesFlag) {
      2 -> listOf(0.708f, 0.292f, 0.17f, 0.797f, 0.131f, 0.046f, 0.3127f, 0.329f) // BT2020
      3 ->
        this.gainApplicationSpaceChromaticities.map {
          uint16ToFloat(it, 0, 50000, 0, 50000.0f)
        } // Assumption on scale
      else -> emptyList()
    }

  val alternateImages = mutableListOf<AlternateImage>()
  for (i in 0 until this.numAlternateImages) {
    val hdrHeadroom = uint16ToFloat(this.alternateHdrHeadrooms[i], 0, 60000, 0, 10000.0f)

    val mixType = this.componentMixingType[i]
    val componentMix =
      when (mixType) {
        COMPONENT_MIX_TYPE_0 -> ComponentMix(0f, 0f, 0f, 1f, 0f, 0f)
        COMPONENT_MIX_TYPE_1 -> ComponentMix(0f, 0f, 0f, 0f, 0f, 1f)
        COMPONENT_MIX_TYPE_2 -> ComponentMix(1f / 6f, 1f / 6f, 1f / 6f, 1f / 2f, 0f, 0f)
        COMPONENT_MIX_TYPE_3_CUSTOM -> {
          val coeffs =
            this.componentMixingCoefficient[i].map { uint16ToFloat(it, 0, 50000, 0, 50000.0f) }
          ComponentMix(coeffs[0], coeffs[1], coeffs[2], coeffs[3], coeffs[4], coeffs[5])
        }
        else -> ComponentMix(0f, 0f, 0f, 0f, 0f, 0f)
      }

    val controlPoints = mutableListOf<AltrCurvePoint>()
    val numControlPoints = this.gainCurveNumControlPointsMinus1[i] + 1
    val sign = if (baselineHdrHeadroom < hdrHeadroom) 1.0f else -1.0f

    for (c in 0 until numControlPoints) {
      val x = uint16ToFloat(this.gainCurveControlPointsX[i][c], 0, 64000, 0, 1000.0f)
      val y = uint16ToFloat(this.gainCurveControlPointsY[i][c], 0, 60000, 0, 10000.0f) * sign
      val theta =
        uint16ToFloat(
          this.gainCurveControlPointsTheta[i][c],
          1,
          35999,
          18000,
          36000.0f / Math.PI.toFloat(),
        )
      val m = tan(theta)
      controlPoints.add(AltrCurvePoint(x, y, m))
    }

    alternateImages.add(
      AlternateImage(
        hdrHeadroom = hdrHeadroom,
        colorGainFunction =
          ColorGainFunction(componentMix = componentMix, gainCurve = GainCurve(controlPoints)),
      )
    )
  }

  return HdrHagcMetadataFromJson(
    hdrReferenceWhite = hdrReferenceWhite,
    headroomAdaptiveToneMap =
      HeadroomAdaptiveToneMap(
        baselineHdrHeadroom = baselineHdrHeadroom,
        gainApplicationChromaticities = gainApplicationChromaticities,
        alternateImages = alternateImages,
      ),
  )
}



