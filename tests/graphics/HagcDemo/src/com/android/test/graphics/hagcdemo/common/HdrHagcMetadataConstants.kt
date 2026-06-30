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

object HdrHagcMetadataConstants {
  // Color space constants.
  const val GAIN_APPLICATION_SPACE_SRGB = 1

  const val GAIN_APPLICATION_SPACE_DCI_P3_D65 = 12
  const val GAIN_APPLICATION_SPACE_BT2020 = 9
  const val GAIN_APPLICATION_SPACE_XYZ_D50 = 1000

  const val MAX_NUM_ALTERNATE_IMAGES = 4
  const val MAX_CONTROL_POINTS = 32

  const val DEFAULT_HDR_REFERENCE_WHITE = 203.0f

  /** maxRGB */
  const val COMPONENT_MIX_TYPE_0 = 0
  /** Channel component only */
  const val COMPONENT_MIX_TYPE_1 = 1
  /** maxRGB + RGB */
  const val COMPONENT_MIX_TYPE_2 = 2
  /** Custom value for component mixing */
  const val COMPONENT_MIX_TYPE_3_CUSTOM = 3

  // Transfer function constants
  const val TRANSFER_PQ = 16
  const val TRANSFER_HLG = 18

  private val TRANSFER_TO_MAX_NITS = mapOf(TRANSFER_PQ to 10000f, TRANSFER_HLG to 1000f)

  fun getMaxNits(transferFunction: Int) = TRANSFER_TO_MAX_NITS[transferFunction] ?: 1.0f
}
