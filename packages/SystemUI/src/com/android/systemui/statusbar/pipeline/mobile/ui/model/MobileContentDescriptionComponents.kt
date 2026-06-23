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

package com.android.systemui.statusbar.pipeline.mobile.ui.model

import com.android.systemui.kairos.util.Either
import com.android.systemui.res.R
import com.android.systemui.statusbar.pipeline.mobile.ui.model.MobileContentDescription.Cellular

/**
 * Box type for various components of mobile content description. These objects can be used to
 * construct content descriptions based on the needs of the UI. See [MobileContentDescription] for
 * the data classes to render this data.
 */
sealed interface MobileContentDescriptionComponents {

    fun toMobileContentDescription(): MobileContentDescription =
        when (this) {
            is Cellular -> {
                toCellularMobileContentDescription()
            }
            is CarrierBasedSatellite -> {
                MobileContentDescription.SatelliteContentDescription(resId = descriptionResId)
            }
        }

    fun toMobileContentDescriptionForStackedIcons(): MobileContentDescription =
        when (this) {
            is Cellular -> {
                toStackedCellularMobileContentDescription()
            }

            is CarrierBasedSatellite -> {
                MobileContentDescription.SatelliteContentDescription(resId = descriptionResId)
            }
        }

    data class Cellular(
        val carrierName: String,
        val isSingleCarrier: Boolean,
        val networkTypeRes: Int?,
        val signalLevelRes: Int,
        val roamingRes: Int?,
    ) : MobileContentDescriptionComponents {
        fun toCellularMobileContentDescription(): MobileContentDescription.Cellular {
            if (isSingleCarrier) {
                val elements = buildList {
                    // carrier name is always ignored in the single SIM case

                    if (networkTypeRes != null) {
                        add(Either.Second(networkTypeRes))
                    } else {
                        // We're not showing the carrier name or the network type, so add the
                        // disambiguation text here
                        add(
                            Either.Second(
                                MobileContentDescriptionComponents.Cellular
                                    .CellularDisambiguationText
                            )
                        )
                    }

                    roamingRes?.let { add(Either.Second(it)) }

                    add(Either.Second(signalLevelRes))
                }

                return MobileContentDescription.Cellular(elements)
            } else {
                val elements = buildList {
                    // carrier name added to disambiguate in multi SIM
                    add(Either.First(carrierName))

                    networkTypeRes?.let { add(Either.Second(it)) }

                    roamingRes?.let { add(Either.Second(it)) }

                    add(Either.Second(signalLevelRes))
                }

                return MobileContentDescription.Cellular(elements)
            }
        }

        fun toStackedCellularMobileContentDescription(): MobileContentDescription.Cellular {
            // Always show carrier name for stacked mobile icons to
            // disambiguate them
            val elements = buildList {
                add(Either.First(carrierName))
                networkTypeRes?.let { add(Either.Second(it)) }
                roamingRes?.let { add(Either.Second(it)) }

                add(Either.Second(signalLevelRes))
            }

            return Cellular(elements)
        }

        companion object {
            /**
             * The "cellular" text used in the content description when there is no other
             * information to disambiguate it from Wi-Fi (i.e., no network type text or carrier
             * name)
             */
            val CellularDisambiguationText = R.string.accessibility_cellular
        }
    }

    /**
     * Carrier based satellite has a much smaller set of options; all strings are defined as single
     * assets in strings.xml
     */
    data class CarrierBasedSatellite(val descriptionResId: Int) : MobileContentDescriptionComponents
}
