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

import android.hardware.DisplayLuts
import android.hardware.LutProperties
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates DisplayLuts (1D and combination 1D + 3D LUTs) dynamically from HAGC metadata.
 * This is a sample implementation for demo purposes only.
 */
object HdrHagcLutGenerator {
  /** Generates a 1D DisplayLut entry dynamically from HAGC metadata. */
  @RequiresApi(36)
  @Suppress("GlobalCoroutineDispatchers")
  suspend fun generate1dDisplayLut(
    metadata: HdrHagcMetadataFromJson,
    targetHeadroomLinear: Float,
    transferFunction: Int = HdrHagcMetadataConstants.TRANSFER_PQ,
    samplingKey: Int = LutProperties.SAMPLING_KEY_MAX_RGB,
    lutSize: Int = 4096,
    debugLuts: Boolean = false,
  ): DisplayLuts? =
    withContext(Dispatchers.Default) {
      try {
        val adaptation = hagcAdapt(metadata, targetHeadroomLinear)
        val baseGrayFunc = getGrayFunction(metadata, adaptation, transferFunction)
        val grayFunc: (Float) -> Float =
          if (transferFunction == HdrHagcMetadataConstants.TRANSFER_HLG) {
            { sdrRelative ->
              val normalized = (sdrRelative * metadata.hdrReferenceWhite) / 1000f
              val afterOotf = max(0f, normalized).pow(1.2f)
              val afterOotfSdrRelative = (afterOotf * 1000f) / metadata.hdrReferenceWhite
              baseGrayFunc(afterOotfSdrRelative)
            }
          } else {
            baseGrayFunc
          }

        val gains =
          generate1dLutGains(
            metadata = metadata,
            toLut1d = grayFunc,
            lutSize = lutSize,
            transferFunction = transferFunction,
          )
        val entry = DisplayLuts.Entry(gains, LutProperties.ONE_DIMENSION, samplingKey)
        DisplayLuts()
          .apply { set(entry) }
          .also {
            Log.v(
              "HdrHagcLutGenerator",
              "Generated 1D DisplayLut for headroom $targetHeadroomLinear, " +
                "transferFunction $transferFunction, samplingKey $samplingKey, size $lutSize, " +
                "reference white ${metadata.hdrReferenceWhite}",
            )
            if (debugLuts) {
              debugLogLut(entry)
            }
          }
      } catch (e: Exception) {
        Log.e("HdrHagcLutGenerator", "Failed to generate 1D DisplayLut", e)
        null
      }
    }

  /**
   * Generates a combination DisplayLuts object (1D + 3D) dynamically from HAGC metadata.
   *
   * @param metadata The parsed HAGC metadata.
   * @param targetHeadroomLinear The target HDR headroom.
   * @param samplingKey1d The sampling key to use for the 1D LUT entry.
   * @param lut3dSize The size of the 3D LUT (e.g., 17x17x17).
   * @param contentPrimaries The content primaries of the media.
   * @return A DisplayLuts object containing both 1D and 3D entries, or null if generation fails.
   */
  @RequiresApi(36)
  @Suppress("GlobalCoroutineDispatchers")
  suspend fun generate1d3dCombinationLut(
    metadata: HdrHagcMetadataFromJson,
    targetHeadroomLinear: Float,
    transferFunction: Int = HdrHagcMetadataConstants.TRANSFER_PQ,
    samplingKey1d: Int = LutProperties.SAMPLING_KEY_MAX_RGB,
    lut1dSize: Int = 4096,
    lut3dSize: Int = 17,
    contentPrimaries: Int = HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020,
    debugLuts: Boolean = false,
  ): DisplayLuts? =
    withContext(Dispatchers.Default) {
      try {
        val adaptation = hagcAdapt(metadata, targetHeadroomLinear)
        val baseGrayAff = getGrayAffFunction(metadata, adaptation, transferFunction)
        val grayAff: (Float) -> Float =
          if (transferFunction == HdrHagcMetadataConstants.TRANSFER_HLG) {
            { sdrRelative ->
              val normalized = (sdrRelative * metadata.hdrReferenceWhite) / 1000f
              val afterOotf = max(0f, normalized).pow(1.2f)
              val afterOotfSdrRelative = (afterOotf * 1000f) / metadata.hdrReferenceWhite
              baseGrayAff(afterOotfSdrRelative)
            }
          } else {
            baseGrayAff
          }

        // 1D LUT Entry
        val gains =
          generate1dLutGains(
            metadata = metadata,
            toLut1d = grayAff,
            lutSize = lut1dSize,
            transferFunction = transferFunction,
          )
        val entry1d = DisplayLuts.Entry(gains, LutProperties.ONE_DIMENSION, samplingKey1d)

        val lut3dData =
          generate3dLutData(
            metadata = metadata,
            adaptation = adaptation,
            toLut1d = grayAff,
            samplingType = samplingKey1d,
            lut1dSize = lut1dSize,
            lut3dSize = lut3dSize,
            transferFunction = transferFunction,
            targetHeadroomLinear = targetHeadroomLinear,
            contentPrimaries = contentPrimaries,
          )
        val entry3d =
          DisplayLuts.Entry(
            lut3dData,
            LutProperties.THREE_DIMENSION,
            LutProperties.SAMPLING_KEY_RGB,
          )

        DisplayLuts()
          .apply { set(entry1d, entry3d) }
          .also {
            Log.v(
              "HdrHagcLutGenerator",
              "Generated combination DisplayLuts $it for headroom $targetHeadroomLinear, " +
                "transferFunction $transferFunction, samplingKey1d $samplingKey1d, 1dSize $lut1dSize, 3dSize (N for 3xNxNxN) $lut3dSize",
            )
            if (debugLuts) {
              debugLogLut(entry1d)
              debugLogLut(entry3d)
            }
          }
      } catch (e: Exception) {
        Log.e("HdrHagcLutGenerator", "Failed to generate combination DisplayLuts", e)
        null
      }
    }

  /** Generates linear gain multipliers for a 1D LUT based on the toLut1d function. */
  private fun generate1dLutGains(
    metadata: HdrHagcMetadataFromJson,
    toLut1d: (Float) -> Float,
    lutSize: Int,
    transferFunction: Int = HdrHagcMetadataConstants.TRANSFER_PQ,
  ): FloatArray {
    val sdrRelativeMax =
      HdrHagcMetadataConstants.getMaxNits(transferFunction) / metadata.hdrReferenceWhite

    val gains = FloatArray(lutSize)
    for (i in 0 until lutSize) {
      var input = 1.0f * i / (lutSize - 1)
      // Avoid division by zero at the start.
      if (input == 0f) {
        input = 1e-4f / (lutSize - 1)
      }
      val sdrRelativeInput = sdrRelativeMax * input
      val normalizedOutput = toLut1d(sdrRelativeInput)
      // gains[i] * input <= 1 for Android to not clip the output.
      gains[i] = normalizedOutput / input
      if (gains[i] * input > 1.04f) {
        Log.e(
          "HdrHagcLutGenerator",
          "Gain is too high for input $input, output $normalizedOutput, gain ${gains[i]}",
        )
        gains[i] = 1.0f / input
      }
    }
    return gains
  }

  /** Generates 3D LUT data as a planar FloatArray [R, R, R, ..., G, G, G, ..., B, B, B, ...]. */
  private fun generate3dLutData(
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
    toLut1d: (Float) -> Float,
    samplingType: Int,
    lut1dSize: Int,
    lut3dSize: Int,
    transferFunction: Int,
    targetHeadroomLinear: Float,
    contentPrimaries: Int,
  ): FloatArray {
    val sdrRelativeMax =
      HdrHagcMetadataConstants.getMaxNits(transferFunction) / metadata.hdrReferenceWhite

    val grayAdaptInv = generateInverseLut(toLut1d, lut1dSize * 2, sdrRelativeMax)

    val primaries = detectPrimaries(metadata)
    val lumaCoeffs =
      if (samplingType == LutProperties.SAMPLING_KEY_CIE_Y) {
        getLumaCoeffs(primaries)
      } else {
        null
      }

    val n = lut3dSize
    val nCubed = n * n * n
    val data = FloatArray(3 * nCubed)
    var redIdx = 0
    var greenIdx = nCubed
    var blueIdx = 2 * nCubed

    val lut1dOutValue = FloatArray(3)
    for (r in 0 until n) {
      for (g in 0 until n) {
        for (b in 0 until n) {
          lut1dOutValue[0] = r.toFloat() / (n - 1)
          lut1dOutValue[1] = g.toFloat() / (n - 1)
          lut1dOutValue[2] = b.toFloat() / (n - 1)

          val rgbSdrRelative =
            when (samplingType) {
                LutProperties.SAMPLING_KEY_MAX_RGB -> {
                  val mOut = max(max(lut1dOutValue[0], lut1dOutValue[1]), lut1dOutValue[2])
                  if (mOut == 0f) {
                    floatArrayOf(0f, 0f, 0f)
                  } else {
                    val mIn = inverseFunctionApprox(mOut, grayAdaptInv)
                    floatArrayOf(
                      (lut1dOutValue[0] * mIn) / mOut,
                      (lut1dOutValue[1] * mIn) / mOut,
                      (lut1dOutValue[2] * mIn) / mOut,
                    )
                  }
                }
                LutProperties.SAMPLING_KEY_CIE_Y -> {
                  val coeffs = lumaCoeffs!!
                  val yOut =
                    coeffs[0] * lut1dOutValue[0] +
                      coeffs[1] * lut1dOutValue[1] +
                      coeffs[2] * lut1dOutValue[2]
                  if (yOut == 0f) {
                    floatArrayOf(0f, 0f, 0f)
                  } else {
                    val yIn = inverseFunctionApprox(yOut, grayAdaptInv)
                    floatArrayOf(
                      (lut1dOutValue[0] * yIn) / yOut,
                      (lut1dOutValue[1] * yIn) / yOut,
                      (lut1dOutValue[2] * yIn) / yOut,
                    )
                  }
                }
                else -> { // SAMPLING_KEY_RGB or others default to RGB
                  floatArrayOf(
                    inverseFunctionApprox(lut1dOutValue[0], grayAdaptInv),
                    inverseFunctionApprox(lut1dOutValue[1], grayAdaptInv),
                    inverseFunctionApprox(lut1dOutValue[2], grayAdaptInv),
                  )
                }
              }
              .map { it * sdrRelativeMax }
              .toFloatArray()

          var tonemappingInput = rgbSdrRelative.toList()
          if (transferFunction == HdrHagcMetadataConstants.TRANSFER_HLG) {
            tonemappingInput = applyHlgOotf(tonemappingInput, primaries, metadata)
          }

          val tonemapped = hagcToneMap(tonemappingInput, contentPrimaries, metadata, adaptation)
          if (tonemapped.any { it > targetHeadroomLinear }) {
            // This is expected if the component mix in the metadata is not purely a maxRGB or RGB
            // only.
            Log.v(
              "HdrHagcLutGenerator",
              "Tonemapped value is too high for headroom $targetHeadroomLinear, " +
                "tonemapped: $tonemapped, tonemappingInput: $tonemappingInput",
            )
          }
          val tonemappedUnitized = tonemapped.map { it / targetHeadroomLinear }
          data[redIdx++] = tonemappedUnitized[0]
          data[greenIdx++] = tonemappedUnitized[1]
          data[blueIdx++] = tonemappedUnitized[2]
        }
      }
    }
    Log.v("HdrHagcLutGenerator", "generate3dLutData: data max: ${data.max()}, min: ${data.min()}")
    return data
  }

  /** Port of hagcToneMap reference implementation. */
  private fun hagcToneMap(
    sdrRelative: List<Float>,
    contentPrimaries: Int,
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
  ): List<Float> {
    val curveI = HagcCurve(adaptation.imageI.colorGainFunction.gainCurve.controlPoints)
    val curveJ = HagcCurve(adaptation.imageJ.colorGainFunction.gainCurve.controlPoints)

    val mixI = getComponentMixValue(sdrRelative, contentPrimaries, metadata, adaptation.imageI)
    val mixJ = getComponentMixValue(sdrRelative, contentPrimaries, metadata, adaptation.imageJ)

    val logGainsI = mixI.map { curveI.evaluate(it) }
    val logGainsJ = mixJ.map { curveJ.evaluate(it) }

    val logGains = logGainsI.mapIndexed { i, gI ->
      adaptation.weightI * gI + adaptation.weightJ * logGainsJ[i]
    }

    return sdrRelative.mapIndexed { i, c -> c * 2.0f.pow(logGains[i]) }
  }

  /** Port of getComponentMixValue reference implementation. */
  private fun getComponentMixValue(
    sdrRelative: List<Float>,
    contentPrimaries: Int,
    metadata: HdrHagcMetadataFromJson,
    alternateImage: AlternateImage,
  ): List<Float> {
    val mix = alternateImage.colorGainFunction.componentMix
    val primaries = detectPrimaries(metadata)
    val rgb = primariesConvert(sdrRelative, contentPrimaries, primaries)

    val weightSum = mix.red + mix.green + mix.blue + mix.max + mix.min + mix.component

    val maxC = max(max(rgb[0], rgb[1]), rgb[2])
    val minC = min(min(rgb[0], rgb[1]), rgb[2])
    val luma = mix.red * rgb[0] + mix.green * rgb[1] + mix.blue * rgb[2]

    val baseValue = mix.max * maxC + mix.min * minC + luma
    return rgb.map { (baseValue + mix.component * it) / weightSum }
  }

  /** Converts RGB values between color spaces. */
  private fun primariesConvert(rgb: List<Float>, src: Int, dst: Int): List<Float> {
    if (src == dst) return rgb
    val toXYZ = primariesToXYZD50(src)
    val fromXYZ = primariesFromXYZD50(dst)
    val combined = multiplyMat3(fromXYZ, toXYZ)
    return multiplyMat3Vec3(combined, rgb)
  }

  private fun primariesToXYZD50(primaries: Int): Array<FloatArray> {
    return when (primaries) {
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_SRGB ->
        arrayOf(
          floatArrayOf(0.43606567f, 0.38514709f, 0.14306641f),
          floatArrayOf(0.2224884f, 0.71687317f, 0.06060791f),
          floatArrayOf(0.01391602f, 0.09707642f, 0.71409607f),
        )
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020 ->
        arrayOf(
          floatArrayOf(0.673459f, 0.165661f, 0.1251f),
          floatArrayOf(0.279033f, 0.675338f, 0.0456288f),
          floatArrayOf(-0.00193139f, 0.0299794f, 0.797162f),
        )
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_DCI_P3_D65 ->
        arrayOf(
          floatArrayOf(0.515102f, 0.291965f, 0.157153f),
          floatArrayOf(0.241182f, 0.692236f, 0.0665819f),
          floatArrayOf(-0.00104941f, 0.0418818f, 0.784378f),
        )
      else -> Array(3) { FloatArray(3) }.also { for (i in 0..2) it[i][i] = 1.0f }
    }
  }

  private fun primariesFromXYZD50(primaries: Int): Array<FloatArray> {
    return when (primaries) {
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_SRGB ->
        arrayOf(
          floatArrayOf(3.13411215f, -1.61739246f, -0.4906334f),
          floatArrayOf(-0.97878729f, 1.91627959f, 0.03345471f),
          floatArrayOf(0.07198304f, -0.22898585f, 1.40538513f),
        )
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020 ->
        arrayOf(
          floatArrayOf(1.6472752f, -0.39360248f, -0.23598029f),
          floatArrayOf(-0.68261762f, 1.64761778f, 0.01281627f),
          floatArrayOf(0.02966273f, -0.06291669f, 1.25339643f),
        )
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_DCI_P3_D65 ->
        arrayOf(
          floatArrayOf(2.40404516f, -0.98989869f, -0.39763172f),
          floatArrayOf(-0.84222838f, 1.79885051f, 0.01604817f),
          floatArrayOf(0.04818706f, -0.09737385f, 1.27350664f),
        )
      else -> Array(3) { FloatArray(3) }.also { for (i in 0..2) it[i][i] = 1.0f }
    }
  }

  private fun multiplyMat3(a: Array<FloatArray>, b: Array<FloatArray>): Array<FloatArray> {
    val result = Array(3) { FloatArray(3) }
    for (i in 0..2) {
      for (j in 0..2) {
        for (k in 0..2) {
          result[i][j] += a[i][k] * b[k][j]
        }
      }
    }
    return result
  }

  private fun multiplyMat3Vec3(mat: Array<FloatArray>, vec: List<Float>): List<Float> {
    return listOf(
      mat[0][0] * vec[0] + mat[0][1] * vec[1] + mat[0][2] * vec[2],
      mat[1][0] * vec[0] + mat[1][1] * vec[1] + mat[1][2] * vec[2],
      mat[2][0] * vec[0] + mat[2][1] * vec[1] + mat[2][2] * vec[2],
    )
  }

  fun getLumaCoeffs(primaries: Int): FloatArray {
    return when (primaries) {
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_SRGB ->
        floatArrayOf(0.2126f, 0.7152f, 0.0722f)
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020 ->
        floatArrayOf(0.2627f, 0.678f, 0.0593f)
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_DCI_P3_D65 ->
        floatArrayOf(0.229f, 0.6917f, 0.0793f)
      else -> floatArrayOf(0.2627f, 0.678f, 0.0593f) // Default to Rec2020
    }
  }

  private fun detectPrimaries(metadata: HdrHagcMetadataFromJson): Int {
    val chrom = metadata.headroomAdaptiveToneMap.gainApplicationChromaticities
    return if (
      chrom.size >= 6 && abs(chrom[0] - 0.708f) < 1e-3f && abs(chrom[1] - 0.292f) < 1e-3f
    ) {
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020
    } else {
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_DCI_P3_D65
    }
  }

  data class Point(val x: Float, val y: Float)

  fun generateInverseLut(f: (Float) -> Float, lutSize: Int, lutInputMax: Float): List<Point> {
    val lut = mutableListOf<Point>()
    for (i in 0 until lutSize) {
      val xNormalized = i.toFloat() / (lutSize - 1)
      val x = xNormalized * lutInputMax
      val yNormalized = f(x)
      lut.add(Point(xNormalized, yNormalized))
    }
    lut.sortBy { it.y }
    return lut
  }

  fun inverseFunctionApprox(targetY: Float, table: List<Point>): Float {
    if (targetY <= table[0].y) return table[0].x
    if (targetY >= table.last().y) return table.last().x

    var low = 0
    var high = table.size - 2
    var i = 0
    while (low <= high) {
      val mid = (low + high) / 2
      if (table[mid].y < targetY) {
        i = mid
        low = mid + 1
      } else {
        high = mid - 1
      }
    }

    val y1 = table[i].y
    val x1 = table[i].x
    val y2 = table[i + 1].y
    val x2 = table[i + 1].x

    if (y2 == y1) return x1
    val ratio = (targetY - y1) / (y2 - y1)
    return x1 + (x2 - x1) * ratio
  }

  /** Adapts HAGC parameters based on target headroom. */
  fun hagcAdapt(metadata: HdrHagcMetadataFromJson, headroomLinear: Float): AgAdaptResult {
    val logHeadroom = log2(max(1f, headroomLinear))
    val sortedImages = getSortedAlternateImagesWithZeroGain(metadata)

    var imgMin = 0
    var imgMax = sortedImages.size - 1

    // Binary search for the bounding headroom entries.
    while (imgMax - imgMin > 1) {
      val imgMid = (imgMin + imgMax) / 2
      if (logHeadroom <= sortedImages[imgMid].hdrHeadroom) {
        imgMax = imgMid
      }
      if (logHeadroom >= sortedImages[imgMid].hdrHeadroom) {
        imgMin = imgMid
      }
    }

    var wMin = 1.0f
    var wMax = 0.0f
    val hMin = sortedImages[imgMin].hdrHeadroom
    val hMax = sortedImages[imgMax].hdrHeadroom

    if (hMax > hMin) {
      wMax = ((logHeadroom - hMin) / (hMax - hMin)).coerceIn(0.0f, 1.0f)
      wMin = 1.0f - wMax
    }

    return AgAdaptResult(
      imageI = sortedImages[imgMin],
      imageJ = sortedImages[imgMax],
      weightI = wMin,
      weightJ = wMax,
    )
  }

  /** Tone maps a grayscale value using the adapted curves. */
  fun grayAdaptation(
    sdrRelative: Float,
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
  ): Float {
    val gray = listOf(sdrRelative, sdrRelative, sdrRelative)
    // Assume the color is already in the gain application space.
    // For gray, color space conversion is a no-op.
    val primaries = detectPrimaries(metadata)
    val tonemapped = hagcToneMap(gray, primaries, metadata, adaptation)
    return tonemapped[0]
  }

  /**
   * Returns a function that implements normal grayscale tone mapping. The input is SDR relatve and
   * the output is normalized to be in the [0,1] range.
   */
  fun getGrayFunction(
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
    transferFunction: Int,
  ): (Float) -> Float {
    val lutInputMax =
      HdrHagcMetadataConstants.getMaxNits(transferFunction) / metadata.hdrReferenceWhite
    val maxOut = grayAdaptation(lutInputMax, metadata, adaptation)
    return { sdrRelative ->
      val out = grayAdaptation(sdrRelative, metadata, adaptation)
      if (maxOut > 1f) out / maxOut else out
    }
  }

  /**
   * Returns a function that implements grayscale affine adaptation. The input is SDR relative value
   * and theoutput is normalized to be in the [0,1] range.
   */
  fun getGrayAffFunction(
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
    transferFunction: Int,
  ): (Float) -> Float {
    val lutInputMax =
      HdrHagcMetadataConstants.getMaxNits(transferFunction) / metadata.hdrReferenceWhite
    val maxLinear = 2.0f.pow(metadata.headroomAdaptiveToneMap.baselineHdrHeadroom)
    val lut1dMax = grayAdaptation(maxLinear, metadata, adaptation)

    val minSlopeRatio = 0.5f // Empirical value.
    val minSlope = (lut1dMax / maxLinear) * minSlopeRatio

    val kneePoint = findKneePoint(maxLinear, metadata, adaptation, minSlope)
    val kneePointX = kneePoint?.x ?: Float.MAX_VALUE
    val kneePointY = kneePoint?.y ?: 0f
    val kneePointSlope = kneePoint?.m ?: 0f

    val maxOut =
      if (lutInputMax > kneePointX) {
        kneePointSlope * (lutInputMax - kneePointX) + kneePointY
      } else {
        grayAdaptation(lutInputMax, metadata, adaptation)
      }

    return { sdrRelative ->
      var out =
        if (sdrRelative > kneePointX) {
          kneePointSlope * (sdrRelative - kneePointX) + kneePointY
        } else {
          grayAdaptation(sdrRelative, metadata, adaptation)
        }
      if (out > maxOut && maxOut > 0f) {
        Log.e("HdrHagcLutGenerator", "out $out is greater than maxOut $maxOut")
        out = maxOut
      }
      if (maxOut > 1f) out / maxOut else out
    }
  }

  private fun findKneePoint(
    maxLinear: Float,
    metadata: HdrHagcMetadataFromJson,
    adaptation: AgAdaptResult,
    minSlope: Float,
  ): AltrCurvePoint? {
    val n = 100
    val startX = (1.0f / maxLinear * n).roundToInt()

    for (i in startX until n) {
      val x1 = (i.toFloat() / n) * maxLinear
      val x2 = x1 + 1e-3f
      val y1 = grayAdaptation(x1, metadata, adaptation)
      val y2 = grayAdaptation(x2, metadata, adaptation)
      val slope = (y2 - y1) / (x2 - x1)

      if (slope < minSlope) {
        return AltrCurvePoint(x = x1, y = y1, m = max(slope, minSlope / 2f))
      }
    }
    return null
  }

  private fun getSortedAlternateImagesWithZeroGain(
    metadata: HdrHagcMetadataFromJson
  ): List<AlternateImage> {
    val images = metadata.headroomAdaptiveToneMap.alternateImages.toMutableList()
    images.add(
      AlternateImage(
        hdrHeadroom = metadata.headroomAdaptiveToneMap.baselineHdrHeadroom,
        colorGainFunction =
          ColorGainFunction(
            componentMix =
              ComponentMix(red = 0f, green = 0f, blue = 0f, max = 0f, min = 0f, component = 1f),
            gainCurve = GainCurve(controlPoints = listOf(AltrCurvePoint(x = 64f, y = 0f, m = 0f))),
          ),
      )
    )
    return images.sortedBy { it.hdrHeadroom }
  }

  data class AgAdaptResult(
    val imageI: AlternateImage,
    val imageJ: AlternateImage,
    val weightI: Float,
    val weightJ: Float,
  )

  /** Implements an HAGC gain curve evaluator. */
  class HagcCurve(private val controlPoints: List<AltrCurvePoint>) {
    fun evaluate(x: Float): Float {
      val n = controlPoints.size
      if (x < controlPoints[0].x) {
        return controlPoints[0].y
      }
      if (x >= controlPoints[n - 1].x) {
        val cp = controlPoints[n - 1]
        // Linear extrapolation in log space.
        return cp.y + log2(cp.x / x)
      }

      for (i in 0 until n - 1) {
        if (x <= controlPoints[i + 1].x) {
          val p0 = controlPoints[i]
          val p1 = controlPoints[i + 1]

          val x0 = p0.x
          val x1 = p1.x
          val y0 = p0.y
          val y1 = p1.y
          val m0 = p0.m
          val m1 = p1.m

          // Normalize to the unit interval
          val h = x1 - x0
          val t = (x - x0) / h
          val m0Norm = m0 * h
          val m1Norm = m1 * h

          // Cubic coefficients
          val c3 = 2.0f * y0 + m0Norm - 2.0f * y1 + m1Norm
          val c2 = -3.0f * y0 + 3.0f * y1 - 2.0f * m0Norm - m1Norm
          val c1 = m0Norm
          val c0 = y0

          return c0 + t * (c1 + t * (c2 + t * c3))
        }
      }
      return Float.NaN
    }
  }

  /** Port of applyHlgOotf reference implementation. */
  private fun applyHlgOotf(
    sdrRelative: List<Float>,
    contentPrimaries: Int,
    metadata: HdrHagcMetadataFromJson,
  ): List<Float> {
    var rgbSdrRelative =
      primariesConvert(
        sdrRelative,
        contentPrimaries,
        HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020,
      )
    val normalized = rgbSdrRelative.map { (it * metadata.hdrReferenceWhite) / 1000f }
    val luma = 0.2627f * normalized[0] + 0.678f * normalized[1] + 0.0593f * normalized[2]
    val multiplier = max(0f, luma).pow(0.2f)
    val afterOotf = normalized.map { it * multiplier }
    rgbSdrRelative = afterOotf.map { (it * 1000f) / metadata.hdrReferenceWhite }
    return primariesConvert(
      rgbSdrRelative,
      HdrHagcMetadataConstants.GAIN_APPLICATION_SPACE_BT2020,
      contentPrimaries,
    )
  }

  private fun samplingKeyToString(key: Int): String {
    return when (key) {
      LutProperties.SAMPLING_KEY_RGB -> "RGB"
      LutProperties.SAMPLING_KEY_MAX_RGB -> "MAX_RGB"
      LutProperties.SAMPLING_KEY_CIE_Y -> "CIE_Y"
      else -> "Unknown($key)"
    }
  }

  /** Prints the LUT data to logcat. */
  private fun debugLogLut(entry: DisplayLuts.Entry) {
    if (Build.VERSION.SDK_INT < 36) return

    val samplingKeyStr = samplingKeyToString(entry.samplingKey)
    if (entry.dimension == LutProperties.ONE_DIMENSION) {
      Log.v(
        "HdrHagcLutGenerator",
        "1D LUT (size: ${entry.buffer.size}) (sampling key: $samplingKeyStr):",
      )
      val data = entry.buffer
      var sb = StringBuilder()
      for (i in data.indices) {
        sb.append(data[i]).append(" ")
        // Break lines every 10 values to avoid hitting Logcat length limits
        if ((i + 1) % 10 == 0) {
          Log.v("HdrHagcLutGenerator", sb.toString())
          sb = StringBuilder()
        }
      }
      if (sb.isNotEmpty()) {
        Log.v("HdrHagcLutGenerator", sb.toString())
      }
    } else if (entry.dimension == LutProperties.THREE_DIMENSION) {
      Log.v(
        "HdrHagcLutGenerator",
        "3D LUT (Interleaved) (size: ${entry.buffer.size}) (sampling key: $samplingKeyStr):",
      )
      val data = entry.buffer
      val nCubed = data.size / 3
      for (i in 0 until nCubed) {
        val r = data[i]
        val g = data[i + nCubed]
        val b = data[i + 2 * nCubed]
        // Print per line to ensure well formatting and line break after every triplet
        Log.v("HdrHagcLutGenerator", "$r $g $b ")
      }
    }
  }
}
