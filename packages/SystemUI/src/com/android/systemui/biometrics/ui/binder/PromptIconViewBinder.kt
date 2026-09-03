/*
 * Copyright (C) 2023 The Android Open Source Project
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
 *
 */

package com.android.systemui.biometrics.ui.binder

import android.content.res.Resources
import android.hardware.biometrics.Flags.embeddedBpApi
import android.util.Log
import android.view.View
import androidx.lifecycle.Lifecycle
import com.airbnb.lottie.LottieAnimationView
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.settingslib.widget.LottieColorUtils
import com.android.systemui.biometrics.BiometricAuthIconAssets
import com.android.systemui.biometrics.ui.viewmodel.BiometricAuthIconViewModel
import com.android.systemui.biometrics.ui.viewmodel.PromptIconViewModel
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

private const val TAG = "PromptIconViewBinder"

/** Sub-binder for [BiometricPromptLayout.iconView]. */
object PromptIconViewBinder {
    /** Binds [BiometricPromptLayout.iconView] to [PromptIconViewModel]. */
    @JvmStatic
    fun bind(iconView: LottieAnimationView, promptViewModel: PromptViewModel) {
        val viewModel = promptViewModel.iconViewModel
        iconView.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var currentTargetRotation = 0f
                val updateRotation = {
                    if (embeddedBpApi() && promptViewModel.isEmbeddedPrompt.value) {
                        val display =
                            iconView.display
                                ?: iconView.rootView.display
                                ?: (iconView.parent as? View)?.display
                                ?: iconView.context.display
                        display?.let { viewModel.onDisplayRotationChanged(it.rotation) }
                    }
                }
                updateRotation()
                val layoutListener = View.OnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
                    val w = r - l
                    val h = b - t
                    if (w > 0 && h > 0) {
                        v.pivotX = w / 2f
                        v.pivotY = h / 2f
                        if (v.rotation != currentTargetRotation) {
                            v.rotation = currentTargetRotation
                        }
                    }
                    updateRotation()
                }
                iconView.addOnLayoutChangeListener(layoutListener)
                viewModel.onConfigurationChanged(iconView.context.resources.configuration)

                try {
                    launch {
                        viewModel.iconState.collect { state ->
                            currentTargetRotation = state.rotation
                            if (state.asset != -1) {
                                iconView.updateAsset(
                                    "iconAsset",
                                    state.asset,
                                    state.shouldAnimate,
                                    state.shouldLoop,
                                    state.activeBiometricAuthType,
                                )
                            }

                            if (state.contentDescriptionId != -1) {
                                iconView.contentDescription =
                                    iconView.context.getString(state.contentDescriptionId)
                            }

                            iconView.rotation = state.rotation

                            viewModel.setPreviousIconWasError(state.showingError)
                        }
                    }
                    awaitCancellation()
                } finally {
                    iconView.removeOnLayoutChangeListener(layoutListener)
                }
            }
        }
    }
}

fun LottieAnimationView.updateAsset(
    type: String,
    asset: Int,
    shouldAnimateIconView: Boolean,
    shouldLoopIconView: Boolean,
    activeBiometricAuthType: BiometricAuthIconViewModel.BiometricAuthModalities,
) {
    setFailureListener(type, asset, activeBiometricAuthType)
    pauseAnimation()
    setAnimation(asset)
    val animatingFromSfpsAuthenticating =
        BiometricAuthIconAssets.animatingFromSfpsAuthenticating(asset)
    if (animatingFromSfpsAuthenticating) {
        // Skipping to error / success / unlock segment of animation
        setMinFrame(158)
    } else {
        frame = 0
    }
    if (shouldAnimateIconView) {
        loop(shouldLoopIconView)
        playAnimation()
    }
    LottieColorUtils.applyDynamicColors(context, this)
    LottieColorUtils.applyMaterialColor(context, this)
    LottieColorUtils.applyIlloColors(context, this)
}

private fun LottieAnimationView.setFailureListener(
    type: String,
    asset: Int,
    activeBiometricAuthType: BiometricAuthIconViewModel.BiometricAuthModalities,
) {
    val assetName =
        try {
            context.resources.getResourceEntryName(asset)
        } catch (e: Resources.NotFoundException) {
            "Asset $asset not found"
        }

    setFailureListener { result: Throwable? ->
        Log.d(
            TAG,
            "Collecting $type: activeBiometricAuthType = $activeBiometricAuthType, invalid " +
                "resource id: $asset, name $assetName",
            result,
        )
    }
}
