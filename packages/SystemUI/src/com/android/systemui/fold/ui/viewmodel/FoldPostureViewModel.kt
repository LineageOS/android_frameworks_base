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

package com.android.systemui.fold.ui.viewmodel

import androidx.window.layout.FoldingFeature
import com.android.app.displaylib.PerDisplayRepository
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.fold.domain.interactor.FoldPostureInteractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/**
 * Provides UI state and handles UI events related to the folding posture of the device as it
 * relates to a single display.
 */
class FoldPostureViewModel
@AssistedInject
constructor(
    perDisplayRepository: PerDisplayRepository<SystemUIDisplaySubcomponent>,
    @Assisted displayId: Int,
) {

    private val interactor: FoldPostureInteractor? =
        perDisplayRepository[displayId]?.foldPostureInteractor

    val foldPosture: FoldPosture
        get() {
            val layoutInfo = interactor?.layoutInfo ?: return FoldPosture.Folded

            val foldingFeature =
                layoutInfo.displayFeatures.firstNotNullOfOrNull { it as? FoldingFeature }
                    ?: return FoldPosture.Folded

            return when (foldingFeature.state) {
                FoldingFeature.State.HALF_OPENED -> foldingFeature.orientation.toHalfwayPosture()
                FoldingFeature.State.FLAT ->
                    if (foldingFeature.isSeparating) {
                        // Dual screen device.
                        foldingFeature.orientation.toHalfwayPosture()
                    } else {
                        FoldPosture.FullyUnfolded
                    }
                else -> error("Unsupported state \"${foldingFeature.state}\"")
            }
        }

    private fun FoldingFeature.Orientation.toHalfwayPosture(): FoldPosture {
        return when (this) {
            FoldingFeature.Orientation.HORIZONTAL -> FoldPosture.Tabletop
            FoldingFeature.Orientation.VERTICAL -> FoldPosture.Book
            else -> error("Unsupported orientation \"$this\"")
        }
    }

    sealed interface FoldPosture {
        /**
         * A foldable device that's fully closed/folded or a device that doesn't support folding.
         */
        data object Folded : FoldPosture

        /** A foldable that's halfway open with the hinge held vertically. */
        data object Book : FoldPosture

        /** A foldable that's halfway open with the hinge held horizontally. */
        data object Tabletop : FoldPosture

        /** A foldable that's fully unfolded / flat. */
        data object FullyUnfolded : FoldPosture
    }

    @AssistedFactory
    interface Factory {
        /**
         * Returns a new instance of [com.android.systemui.fold.ui.viewmodel.FoldPostureViewModel]
         * that's bound to the display with the given [displayId].
         */
        fun create(displayId: Int): FoldPostureViewModel
    }
}
