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
 */

package com.android.systemui.biometrics.ui.binder

import android.animation.Animator
import android.annotation.SuppressLint
import android.content.Context
import android.hardware.biometrics.BiometricAuthenticator
import android.hardware.biometrics.BiometricConstants
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.hardware.face.FaceManager
import android.view.MotionEvent
import android.view.View
import android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
import android.view.ViewStub
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieCompositionFactory
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.compose.theme.PlatformTheme
import com.android.systemui.biometrics.BiometricAuthIconAssets
import com.android.systemui.biometrics.Utils.ellipsize
import com.android.systemui.biometrics.shared.model.BiometricModalities
import com.android.systemui.biometrics.shared.model.BiometricModality
import com.android.systemui.biometrics.shared.model.asBiometricModality
import com.android.systemui.biometrics.ui.NegativeButtonState
import com.android.systemui.biometrics.ui.PositiveButtonState
import com.android.systemui.biometrics.ui.view.BiometricPromptFallbackView
import com.android.systemui.biometrics.ui.viewmodel.FingerprintStartMode
import com.android.systemui.biometrics.ui.viewmodel.PromptFallbackViewModel
import com.android.systemui.biometrics.ui.viewmodel.PromptMessage
import com.android.systemui.biometrics.ui.viewmodel.PromptViewModel
import com.android.systemui.common.ui.view.onTouchListener
import com.android.systemui.deviceentry.ui.binder.UdfpsAccessibilityOverlayBinder
import com.android.systemui.deviceentry.ui.view.UdfpsAccessibilityOverlay
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.res.R
import com.android.systemui.statusbar.VibratorHelper
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import com.android.systemui.utils.lifecycle.sysuiLifecycleScope
import com.google.android.msdl.domain.MSDLPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val TAG = "BiometricViewBinder"

/** Top-most view binder for BiometricPrompt views. */
object BiometricViewBinder {
    const val MAX_LOGO_DESCRIPTION_CHARACTER_NUMBER = 30

    /** Binds a Biometric Prompt View to a [PromptViewModel]. */
    @SuppressLint("ClickableViewAccessibility")
    @JvmStatic
    fun bind(
        view: View,
        viewModel: PromptViewModel,
        jankListener: BiometricJankListener,
        backgroundView: View,
        legacyCallback: Spaghetti.Callback,
        applicationScope: CoroutineScope,
        vibratorHelper: VibratorHelper,
        msdlPlayer: MSDLPlayer,
        promptFallbackViewModelFactory: PromptFallbackViewModel.Factory,
    ): Spaghetti {
        val accessibilityManager = view.context.getSystemService(AccessibilityManager::class.java)!!

        val textColorError =
            view.resources.getColor(
                com.android.internal.R.color.materialColorError,
                view.context.theme,
            )

        val attributes =
            view.context.obtainStyledAttributes(
                R.style.TextAppearance_AuthCredential_Indicator,
                intArrayOf(android.R.attr.textColor),
            )
        val textColorHint = attributes.getColor(0, 0)
        attributes.recycle()

        val logoView = view.requireViewById<ImageView>(R.id.logo)
        val logoDescriptionView = view.requireViewById<TextView>(R.id.logo_description)
        val titleView = view.requireViewById<TextView>(R.id.title)
        val subtitleView = view.requireViewById<TextView>(R.id.subtitle)
        val descriptionView = view.requireViewById<TextView>(R.id.description)
        val customizedViewContainer =
            view.requireViewById<LinearLayout>(R.id.customized_view_container)
        val scrollView = view.requireViewById<View>(R.id.scrollView)

        // set selected to enable marquee unless a screen reader is enabled
        titleView.isSelected =
            !accessibilityManager.isEnabled || !accessibilityManager.isTouchExplorationEnabled
        subtitleView.isSelected =
            !accessibilityManager.isEnabled || !accessibilityManager.isTouchExplorationEnabled

        val iconView = view.requireViewById<LottieAnimationView>(R.id.biometric_icon)
        val indicatorMessageView = view.requireViewById<TextView>(R.id.indicator)

        val closeButton = view.requireViewById<ImageButton>(R.id.close_button)

        // Negative-side (left) buttons
        val negativeButton = view.requireViewById<Button>(R.id.button_negative)
        val cancelButton = view.requireViewById<Button>(R.id.button_cancel)
        val credentialFallbackButton = view.requireViewById<Button>(R.id.button_use_credential)
        val fallbackButton = view.requireViewById<Button>(R.id.button_fallback)

        // Positive-side (right) buttons
        val confirmationButton = view.requireViewById<Button>(R.id.button_confirm)
        val retryButton = view.requireViewById<Button>(R.id.button_try_again)
        val delayedAuthenticationButton = view.requireViewById<Button>(R.id.button_delayed_auth)

        val moreOptionsScreen = view.requireViewById<ComposeView>(R.id.fallback_view)
        moreOptionsScreen.setContent {
            PlatformTheme { BiometricPromptFallbackView(viewModel, legacyCallback) }
        }

        // Handles custom "Cancel Authentication" talkback action
        val cancelDelegate: AccessibilityDelegateCompat =
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(
                        AccessibilityActionCompat(
                            AccessibilityNodeInfoCompat.ACTION_CLICK,
                            view.context.getString(R.string.biometric_dialog_cancel_authentication),
                        )
                    )
                }
            }
        ViewCompat.setAccessibilityDelegate(cancelButton, cancelDelegate)

        // TODO(b/330788871): temporary workaround for the unsafe callbacks & legacy controllers
        val adapter =
            Spaghetti(
                view = view,
                viewModel = viewModel,
                applicationContext = view.context.applicationContext,
                applicationScope = applicationScope,
            )

        var boundSize = false
        view.repeatWhenAttached {
            // these do not change and need to be set before any size transitions
            val modalities = viewModel.modalities.first()
            val authenticationPurpose = viewModel.authenticationPurpose.value

            val coexAssets = BiometricAuthIconAssets.getCoexAssetsList(hasSfps = true)
            val fingerprintAssets = BiometricAuthIconAssets.getFingerprintAssetsList(hasSfps = true)
            val faceAssets = BiometricAuthIconAssets.getFaceAssetsList()
            /**
             * Load the given [rawResources] immediately so they are cached for use in the
             * [context].
             */
            val rawResources =
                if (modalities.hasFaceAndFingerprint) {
                    coexAssets
                } else if (modalities.hasFingerprintOnly) {
                    fingerprintAssets
                } else if (modalities.hasFaceOnly) {
                    faceAssets
                } else {
                    listOf()
                }

            for (res in rawResources) {
                LottieCompositionFactory.fromRawRes(view.context, res)
            }

            val logoInfo = viewModel.logoInfo.first()
            logoView.setImageDrawable(logoInfo.first)
            logoView.visibility = if (logoInfo.first != null) View.VISIBLE else View.GONE
            // The ellipsize effect on xml happens only when the TextView does not have any free
            // space on the screen to show the text. So we need to manually truncate.
            val logoDesc = logoInfo.second?.ellipsize(MAX_LOGO_DESCRIPTION_CHARACTER_NUMBER)
            logoDescriptionView.text = logoDesc
            logoDescriptionView.visibility =
                if (!logoDesc.isNullOrBlank()) View.VISIBLE else View.GONE
            val titleText = viewModel.title.first()
            titleView.text = titleText
            titleView.visibility = if (titleText.isNotBlank()) View.VISIBLE else View.GONE
            val subtitleText = viewModel.subtitle.first()
            subtitleView.text = subtitleText
            subtitleView.visibility = if (subtitleText.isNotBlank()) View.VISIBLE else View.GONE
            val descriptionText = viewModel.description.first()
            descriptionView.text = descriptionText
            descriptionView.visibility =
                if (descriptionText.isNotBlank()) View.VISIBLE else View.GONE

            if (!viewModel.isEmbeddedPrompt.value && !viewModel.isAuthenticationDelayed.first()) {
                scrollView.visibility = View.VISIBLE
            }
            viewModel.showAuthenticating(
                modalities.asDefaultHelpMessage(view.context, authenticationPurpose)
            )

            if (modalities.hasUdfps) {
                val udfpsGuidanceViewStub =
                    view.findViewById<ViewStub>(R.id.biometric_prompt_udfps_accessibility_overlay)
                if (udfpsGuidanceViewStub != null) {
                    UdfpsAccessibilityOverlayBinder.bind(
                        udfpsGuidanceViewStub.inflate() as UdfpsAccessibilityOverlay,
                        viewModel.udfpsAccessibilityOverlayViewModel,
                    )
                }
            }

            BiometricCustomizedViewBinder.bind(
                customizedViewContainer,
                viewModel.contentView.first(),
                legacyCallback::onContentViewMoreOptionsButtonPressed,
            )

            // set button listeners
            closeButton.setOnClickListener { legacyCallback.onUserCanceled() }
            cancelButton.setOnClickListener { legacyCallback.onUserCanceled() }
            credentialFallbackButton.setOnClickListener {
                viewModel.onSwitchToCredential()
                legacyCallback.onUseDeviceCredential()
            }
            fallbackButton.setOnClickListener {
                viewModel.onSwitchToFallback()
                legacyCallback.onPauseAuthentication()
            }
            confirmationButton.setOnClickListener { viewModel.confirmAuthenticated() }
            retryButton.setOnClickListener {
                viewModel.showAuthenticating(isRetry = true)
                legacyCallback.onButtonTryAgain()
            }
            delayedAuthenticationButton.setOnClickListener {
                viewModel.resumeAuthentication()
                legacyCallback.onResumeAuthentication()
            }

            sysuiLifecycleScope.launch {
                viewModel.isEmbeddedPrompt.collect { isEmbedded ->
                    if (isEmbedded) {
                        backgroundView.setOnClickListener { legacyCallback.onTappedOutside() }
                    }
                }
            }

            adapter.attach(this, modalities, legacyCallback)

            if (!boundSize) {
                boundSize = true
                BiometricViewSizeBinder.bind(
                    view = view,
                    viewModel = viewModel,
                    viewsToHideWhenSmall =
                        listOf(
                            logoView,
                            logoDescriptionView,
                            titleView,
                            subtitleView,
                            descriptionView,
                            customizedViewContainer,
                            scrollView,
                        ),
                    jankListener = jankListener,
                )
            }

            sysuiLifecycleScope.launch {
                viewModel.hideSensorIcon.collect { showWithoutIcon ->
                    if (!showWithoutIcon) {
                        PromptIconViewBinder.bind(iconView, viewModel)
                    }
                }
            }

            // TODO(b/251476085): migrate legacy icon controllers and remove
            // The fingerprint sensor is started by the legacy
            // AuthContainerView#onDialogAnimatedIn in all cases but the implicit coex flow
            // (delayed mode). In that case, start it on the first transition to delayed
            // which will be triggered by any auth failure.
            sysuiLifecycleScope.launch {
                val oldMode = viewModel.fingerprintStartMode.first()
                viewModel.fingerprintStartMode.collect { newMode ->
                    // trigger sensor to start
                    if (
                        oldMode == FingerprintStartMode.Pending &&
                            newMode == FingerprintStartMode.Delayed
                    ) {
                        legacyCallback.onStartDelayedFingerprintSensor()
                    }
                }
            }

            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.isShadeInteracted.collect { isShadeInteracted ->
                        if (isShadeInteracted) {
                            legacyCallback.onUserCanceled()
                        }
                    }
                }

                // set messages
                launch {
                    viewModel.isIndicatorMessageVisible.collect { show ->
                        indicatorMessageView.visibility = show.asVisibleOrHidden()
                    }
                }

                launch {
                    viewModel.positiveButtonState.collect { state ->
                        when (state) {
                            is PositiveButtonState.Confirm -> {
                                confirmationButton.text = state.text
                                confirmationButton.visibility = View.VISIBLE
                                retryButton.visibility = View.GONE
                            }
                            is PositiveButtonState.TryAgain -> {
                                confirmationButton.visibility = View.GONE
                                retryButton.visibility = View.VISIBLE
                            }
                            is PositiveButtonState.Gone -> {
                                confirmationButton.visibility = View.GONE
                                retryButton.visibility = View.GONE
                            }
                        }
                    }
                }
                launch {
                    var previousDelayed: Boolean? = null
                    combine(
                            viewModel.negativeButtonState,
                            viewModel.isAuthenticationDelayed,
                            ::Pair,
                        )
                        .collect { (negState, isDelayed) ->
                            val animate = previousDelayed != null && previousDelayed != isDelayed
                            previousDelayed = isDelayed

                            if (isDelayed) {
                                val arrowDrawable =
                                    view.context.getDrawable(R.drawable.arrow_downward)
                                delayedAuthenticationButton.setCompoundDrawablesWithIntrinsicBounds(
                                    null,
                                    arrowDrawable,
                                    null,
                                    null,
                                )
                            } else {
                                delayedAuthenticationButton.setCompoundDrawablesWithIntrinsicBounds(
                                    null,
                                    null,
                                    null,
                                    null,
                                )
                            }

                            val activeNegativeButton =
                                when (negState) {
                                    is NegativeButtonState.Cancel -> {
                                        cancelButton.text = negState.text
                                        cancelButton
                                    }
                                    is NegativeButtonState.SetNegative -> {
                                        negativeButton.text = negState.text
                                        negativeButton.setOnClickListener {
                                            legacyCallback.onButtonNegative()
                                        }
                                        negativeButton
                                    }
                                    is NegativeButtonState.SingleFallback -> {
                                        negativeButton.text = negState.text
                                        negativeButton.setOnClickListener {
                                            legacyCallback.onFallbackOptionPressed(0)
                                        }
                                        negativeButton
                                    }
                                    is NegativeButtonState.UseCredential -> {
                                        credentialFallbackButton.text = negState.text
                                        credentialFallbackButton
                                    }
                                    is NegativeButtonState.FallbackOptions -> {
                                        fallbackButton.text = negState.text
                                        fallbackButton
                                    }
                                    is NegativeButtonState.Gone -> null
                                }

                            listOf(
                                    cancelButton,
                                    negativeButton,
                                    credentialFallbackButton,
                                    fallbackButton,
                                )
                                .filter { it != activeNegativeButton }
                                .forEach {
                                    it.animate().cancel()
                                    it.visibility = View.GONE
                                }

                            val duration = 350L
                            if (isDelayed) {
                                if (animate) {
                                    if (
                                        activeNegativeButton != null &&
                                            activeNegativeButton.visibility == View.VISIBLE
                                    ) {
                                        activeNegativeButton
                                            .animate()
                                            .alpha(0f)
                                            .setDuration(duration)
                                            .withEndAction {
                                                activeNegativeButton.visibility = View.GONE
                                                activeNegativeButton.alpha = 1f
                                            }
                                            .start()
                                    }
                                    delayedAuthenticationButton.visibility = View.VISIBLE
                                    delayedAuthenticationButton.alpha = 0f
                                    delayedAuthenticationButton
                                        .animate()
                                        .alpha(1f)
                                        .setDuration(duration)
                                        .start()
                                } else {
                                    activeNegativeButton?.visibility = View.GONE
                                    delayedAuthenticationButton.visibility = View.VISIBLE
                                    delayedAuthenticationButton.alpha = 1f
                                }
                            } else {
                                if (animate) {
                                    delayedAuthenticationButton
                                        .animate()
                                        .alpha(0f)
                                        .setDuration(duration)
                                        .withEndAction {
                                            delayedAuthenticationButton.visibility = View.GONE
                                            delayedAuthenticationButton.alpha = 1f
                                        }
                                        .start()
                                    if (activeNegativeButton != null) {
                                        activeNegativeButton.visibility = View.VISIBLE
                                        activeNegativeButton.alpha = 0f
                                        activeNegativeButton
                                            .animate()
                                            .alpha(1f)
                                            .setDuration(duration)
                                            .start()
                                    }
                                } else {
                                    delayedAuthenticationButton.visibility = View.GONE
                                    if (activeNegativeButton != null) {
                                        activeNegativeButton.visibility = View.VISIBLE
                                        activeNegativeButton.alpha = 1f
                                    }
                                }
                            }
                        }
                }

                // reuse the icon as a confirm button
                launch {
                    viewModel.isIconConfirmButton.collect { isButton ->
                        if (isButton && !accessibilityManager.isEnabled) {
                            iconView.onTouchListener { _: View, event: MotionEvent ->
                                viewModel.onOverlayTouch(event)
                            }
                        } else {
                            iconView.setOnTouchListener(null)
                        }
                    }
                }

                launch {
                    combine(viewModel.isIconConfirmButton, viewModel.isAuthenticated, ::Pair)
                        .collect { (isIconConfirmButton, authState) ->
                            // Only use the icon as a button for talkback when coex and pending
                            // confirmation
                            if (
                                accessibilityManager.isEnabled &&
                                    isIconConfirmButton &&
                                    authState.isAuthenticated
                            ) {
                                iconView.setOnClickListener { viewModel.confirmAuthenticated() }
                            }
                        }
                }

                // dismiss prompt when authenticated and confirmed
                launch {
                    viewModel.isAuthenticated.collect { authState ->
                        // Disable background view for cancelling authentication once authenticated,
                        // and remove from talkback
                        if (authState.isAuthenticated) {
                            // Prevents Talkback from speaking subtitle after already authenticated
                            subtitleView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                            backgroundView.setOnClickListener(null)
                            backgroundView.importantForAccessibility =
                                IMPORTANT_FOR_ACCESSIBILITY_NO
                        }
                        if (authState.isAuthenticatedAndConfirmed) {
                            launch {
                                delay(authState.delay)
                                if (authState.isAuthenticatedAndExplicitlyConfirmed) {
                                    legacyCallback.onAuthenticatedAndConfirmed()
                                } else {
                                    legacyCallback.onAuthenticated()
                                }
                            }
                        }
                    }
                }

                // show error & help messages
                launch {
                    viewModel.message.collect { promptMessage ->
                        val isError = promptMessage is PromptMessage.Error
                        indicatorMessageView.text = promptMessage.message
                        indicatorMessageView.setTextColor(
                            if (isError) textColorError else textColorHint
                        )

                        // select to enable marquee unless a screen reader is enabled
                        // TODO(wenhuiy): this may have recently changed per UX - verify and remove
                        indicatorMessageView.isSelected =
                            !accessibilityManager.isEnabled ||
                                !accessibilityManager.isTouchExplorationEnabled
                    }
                }

                // Play haptics
                launch {
                    viewModel.hapticsToPlay.collect { haptics ->
                        when (haptics) {
                            is PromptViewModel.HapticsToPlay.HapticConstant -> {
                                if (haptics.flag != null) {
                                    vibratorHelper.performHapticFeedback(
                                        view,
                                        haptics.constant,
                                        haptics.flag,
                                    )
                                } else {
                                    vibratorHelper.performHapticFeedback(view, haptics.constant)
                                }
                            }
                            is PromptViewModel.HapticsToPlay.MSDL -> {
                                msdlPlayer.playToken(haptics.token, haptics.properties)
                            }
                            is PromptViewModel.HapticsToPlay.None -> {}
                        }
                        viewModel.clearHaptics()
                    }
                }

                // Retry and confirmation when finger on sensor
                launch {
                    combine(viewModel.canTryAgainNow, viewModel.hasFingerOnSensor, ::Pair)
                        .collect { (canRetry, fingerAcquired) ->
                            if (canRetry && fingerAcquired) {
                                legacyCallback.onButtonTryAgain()
                            }
                        }
                }
            }
        }

        return adapter
    }
}

/**
 * Adapter for legacy events. Remove once legacy controller can be replaced by flagged code.
 *
 * These events can be dispatched when the view is being recreated so they need to be delivered to
 * the view model (which will be retained) via the application scope.
 *
 * Do not reference the [view] for anything other than [asView].
 */
@Deprecated("TODO(b/330788871): remove after replacing AuthContainerView")
class Spaghetti(
    private val view: View,
    private val viewModel: PromptViewModel,
    private val applicationContext: Context,
    private val applicationScope: CoroutineScope,
) {

    @Deprecated("TODO(b/330788871): remove after replacing AuthContainerView")
    interface Callback {
        fun onAuthenticated()

        fun onUserCanceled()

        fun onButtonNegative()

        fun onButtonTryAgain()

        fun onContentViewMoreOptionsButtonPressed()

        fun onError()

        fun onUseDeviceCredential()

        fun onPauseAuthentication()

        fun onResumeAuthentication()

        fun onStartDelayedFingerprintSensor()

        fun onAuthenticatedAndConfirmed()

        fun onFallbackOptionPressed(optionIndex: Int)

        fun onTappedOutside()
    }

    private var sysuiLifecycleScope: CoroutineScope? = null
    private var modalities: BiometricModalities = BiometricModalities()
    private var legacyCallback: Callback? = null

    // hacky way to suppress lockout errors
    private val lockoutErrorStrings =
        listOf(
                BiometricConstants.BIOMETRIC_ERROR_LOCKOUT,
                BiometricConstants.BIOMETRIC_ERROR_LOCKOUT_PERMANENT,
            )
            .map { FaceManager.getErrorString(applicationContext, it, 0 /* vendorCode */) }

    fun attach(
        lifecycleOwner: LifecycleOwner,
        activeModalities: BiometricModalities,
        callback: Callback,
    ) {
        modalities = activeModalities
        legacyCallback = callback

        lifecycleOwner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) {
                    sysuiLifecycleScope = owner.sysuiLifecycleScope
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    sysuiLifecycleScope = null
                }
            }
        )
    }

    fun onDialogAnimatedIn(fingerprintWasStarted: Boolean) {
        if (fingerprintWasStarted) {
            viewModel.ensureFingerprintHasStarted(isDelayed = false)
            viewModel.showAuthenticating(
                modalities.asDefaultHelpMessage(
                    applicationContext,
                    viewModel.authenticationPurpose.value,
                )
            )
        } else {
            viewModel.showAuthenticating()
        }
    }

    fun onAuthenticationSucceeded(@BiometricAuthenticator.Modality modality: Int) {
        applicationScope.launch {
            val authenticatedModality = modality.asBiometricModality()
            val msgId = getHelpForSuccessfulAuthentication(authenticatedModality)
            viewModel.showAuthenticated(
                modality = authenticatedModality,
                dismissAfterDelay = 500,
                helpMessage = if (msgId != null) applicationContext.getString(msgId) else "",
            )
        }
    }

    private fun getHelpForSuccessfulAuthentication(authenticatedModality: BiometricModality): Int? {
        // for coex, show a message when face succeeds after fingerprint has also started
        if (authenticatedModality != BiometricModality.Face) {
            return null
        }

        if (modalities.hasUdfps) {
            return R.string.biometric_dialog_tap_confirm_with_face_alt_1
        }
        if (modalities.hasSfps) {
            return R.string.biometric_dialog_tap_confirm_with_face_sfps
        }
        return null
    }

    fun onAuthenticationFailed(
        @BiometricAuthenticator.Modality modality: Int,
        failureReason: String,
    ) {
        val failedModality = modality.asBiometricModality()
        viewModel.ensureFingerprintHasStarted(isDelayed = true)

        applicationScope.launch {
            viewModel.showTemporaryError(
                failureReason,
                messageAfterError =
                    modalities.asDefaultHelpMessage(
                        applicationContext,
                        viewModel.authenticationPurpose.value,
                    ),
                authenticateAfterError = modalities.hasFingerprint,
                suppressIf = { currentMessage, history ->
                    modalities.hasFaceAndFingerprint &&
                        failedModality == BiometricModality.Face &&
                        (currentMessage.isError || history.faceFailed)
                },
                failedModality = failedModality,
            )
        }
    }

    fun onError(modality: Int, error: String) {
        val errorModality = modality.asBiometricModality()
        if (ignoreUnsuccessfulEventsFrom(errorModality, error)) {
            return
        }

        applicationScope.launch {
            viewModel.showTemporaryError(
                error,
                messageAfterError =
                    modalities.asDefaultHelpMessage(
                        applicationContext,
                        viewModel.authenticationPurpose.value,
                    ),
                authenticateAfterError = modalities.hasFingerprint,
            )
            delay(BiometricPrompt.HIDE_DIALOG_DELAY.toLong())
            legacyCallback?.onError()
        }
    }

    fun onHelp(modality: Int, help: String) {
        if (ignoreUnsuccessfulEventsFrom(modality.asBiometricModality(), "")) {
            return
        }

        applicationScope.launch {
            // help messages from the HAL should be displayed as temporary (i.e. soft) errors
            viewModel.showTemporaryError(
                help,
                messageAfterError =
                    modalities.asDefaultHelpMessage(
                        applicationContext,
                        viewModel.authenticationPurpose.value,
                    ),
                authenticateAfterError = modalities.hasFingerprint,
                hapticFeedback = false,
            )
        }
    }

    private fun ignoreUnsuccessfulEventsFrom(modality: BiometricModality, message: String) =
        when {
            modalities.hasFaceAndFingerprint ->
                (modality == BiometricModality.Face) &&
                    !(modalities.isFaceStrong && lockoutErrorStrings.contains(message))
            else -> false
        }

    fun startTransitionToCredentialUI(isError: Boolean) {
        viewModel.onSwitchToCredential()
        legacyCallback?.onUseDeviceCredential()
    }

    fun cancelAnimation() {
        view.animate()?.cancel()
    }

    fun isCoex() = modalities.hasFaceAndFingerprint

    fun isFaceOnly() = modalities.hasFaceOnly

    fun asView() = view

    fun isFingerprintPending() =
        viewModel.fingerprintStartMode.value == FingerprintStartMode.Pending
}

private fun BiometricModalities.asDefaultHelpMessage(
    context: Context,
    authenticationPurpose: Int,
): String =
    when {
        hasFingerprint -> {
            when (authenticationPurpose) {
                BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT ->
                    context.getString(R.string.fingerprint_dialog_touch_sensor_payment)
                BiometricManager.AUTHENTICATION_PURPOSE_LOGIN ->
                    context.getString(R.string.fingerprint_dialog_touch_sensor_login)
                else -> context.getString(R.string.fingerprint_dialog_touch_sensor)
            }
        }
        else -> ""
    }

private fun Boolean.asVisibleOrGone(): Int = if (this) View.VISIBLE else View.GONE

private fun Boolean.asVisibleOrHidden(): Int = if (this) View.VISIBLE else View.INVISIBLE

// TODO(b/251476085): proper type?
typealias BiometricJankListener = Animator.AnimatorListener
