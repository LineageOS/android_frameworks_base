/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.ui

import android.content.Intent
import android.media.projection.IMediaProjection
import android.media.projection.IMediaProjectionManager.EXTRA_USER_REVIEW_GRANTED_CONSENT
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager.EXTRA_MEDIA_PROJECTION
import android.media.projection.MediaProjectionManager.EXTRA_MEDIA_PROJECTION_CONFIG
import android.os.Bundle
import android.os.UserHandle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.android.compose.theme.PlatformTheme
import com.android.systemui.mediaprojection.MediaProjectionMetricsLogger
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCaptureComponent
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureType
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureUiParameters
import com.android.systemui.screencapture.sharescreen.ScreenCaptureShareScreenUiComponent
import com.android.systemui.screencapture.sharescreen.domain.interactor.ShareScreenSessionManager
import com.android.systemui.screencapture.sharescreen.domain.interactor.ShareScreenUiInteractor
import com.android.systemui.screencapture.sharescreen.shared.model.ShareScreenEvent
import com.android.systemui.screencapture.ui.viewmodel.ScreenCaptureUiDialogVisibilityState
import com.android.systemui.utils.lifecycle.sysuiLifecycleScope
import javax.inject.Inject
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * A [CompositionLocal] providing the host [ShareScreenActivity] instance down the Compose tree.
 * Uses [staticCompositionLocalOf] as the activity reference remains constant during composition.
 */
val LocalShareScreenActivity = staticCompositionLocalOf<ShareScreenActivity?> { null }

/**
 * An activity that hosts the pre screen share UI, started from MediaProjectionPermissionActivity.
 */
class ShareScreenActivity
@Inject
constructor(
    private val builder: ScreenCaptureComponent.Builder,
    private val mediaProjectionMetricsLogger: MediaProjectionMetricsLogger,
    private val accessibilityManager: AccessibilityManager,
    private val sessionManager: ShareScreenSessionManager,
) : ComponentActivity() {

    // Controls the visibility and animation state of the Compose UI.
    private val visibleState =
        MutableTransitionState(ScreenCaptureUiDialogVisibilityState.invisible)
    private var interactor: ShareScreenUiInteractor? = null
    private var hasAnnouncedCancel = false
    private var sessionId: Long = -1
    // Optional key listener to handle global shortcuts from the active Compose content.
    private var keyListener: ActivityKeyListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sessionId = sessionManager.createSession()

        setupWindow()
        visibleState.targetState = visibleState.currentState.copy(shouldShowToolbar = true)

        val uid = intent.getIntExtra(EXTRA_HOST_APP_UID, -1)
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
        val hostTaskId = intent.getIntExtra(EXTRA_HOST_APP_TASK_ID, -1)
        val reviewGrantedConsentRequired =
            intent.getBooleanExtra(EXTRA_USER_REVIEW_GRANTED_CONSENT, false)
        val projectionBinder = intent.extras?.getBinder(EXTRA_MEDIA_PROJECTION)
        val hostUserHandle: UserHandle? =
            intent.getParcelableExtra(EXTRA_HOST_APP_USER_HANDLE, UserHandle::class.java)
        val config: MediaProjectionConfig? =
            intent.getParcelableExtra(
                EXTRA_MEDIA_PROJECTION_CONFIG,
                MediaProjectionConfig::class.java,
            )

        if (uid == -1 || hostUserHandle == null || packageName == null) {
            Log.d(
                TAG,
                "Invalid intent extras: uid=$uid, hostUserHandle=$hostUserHandle, packageName=$packageName",
            )
            finish()
            return
        }
        val projection = projectionBinder?.let { IMediaProjection.Stub.asInterface(it) }

        val parameters = ScreenCaptureUiParameters.ShareScreen(hostAppUserHandle = hostUserHandle)
        val component = builder.setScope(sysuiLifecycleScope).setParameters(parameters).build()

        setContent {
            CompositionLocalProvider(LocalShareScreenActivity provides this@ShareScreenActivity) {
                PlatformTheme {
                    val scope = rememberCoroutineScope()
                    val transition = rememberTransition(visibleState, label = "ShareScreenActivity")
                    val uiComponent: ScreenCaptureShareScreenUiComponent =
                        remember(scope, parameters) {
                            val ui =
                                (component
                                        .uiComponentBuilders()[ScreenCaptureType.SHARE_SCREEN]
                                        ?.setScope(scope)
                                        ?.setDisplay(display)
                                        ?.setWindow(window)
                                        ?.setVisibilityTransition(transition)
                                        ?.build() as ScreenCaptureShareScreenUiComponent)
                                    .apply {
                                        shareScreenUiInteractor.initialize(
                                            projection,
                                            reviewGrantedConsentRequired,
                                            hostUserHandle,
                                            uid,
                                            packageName,
                                            hostTaskId,
                                            display!!.displayId,
                                            config,
                                        )
                                    }
                            ui
                        }

                    val shareScreenUiInteractor = uiComponent.shareScreenUiInteractor
                    interactor = shareScreenUiInteractor
                    BackHandler {
                        shareScreenUiInteractor.onClose(
                            ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_BACK_NAVIGATION
                        )
                    }

                    LaunchedEffect(Unit) {
                        sessionManager.activeSessionId.collect { activeId ->
                            if (activeId != null && activeId != sessionId) {
                                Log.d(
                                    TAG,
                                    "Newer session ($activeId) started. Evicting ($sessionId).",
                                )
                                // Notify interactor to clean up MediaProjection tokens
                                shareScreenUiInteractor.onClose(
                                    ShareScreenEvent
                                        .LARGE_SCREEN_SHARING_CANCEL_BY_NEW_SESSION_START
                                )
                                // Trigger exit animation and finish
                                hide()
                            }
                        }
                    }

                    LaunchedEffect(shareScreenUiInteractor) {
                        shareScreenUiInteractor.sharingState
                            .onEach { state ->
                                when (state) {
                                    is ShareScreenUiInteractor.SharingState.Approved -> {
                                        setResult(RESULT_OK, createSuccessIntent(state.projection))
                                        setForceSendResultForMediaProjection()
                                        hide()
                                    }
                                    is ShareScreenUiInteractor.SharingState.Denied -> {
                                        setResult(RESULT_CANCELED)
                                        mediaProjectionMetricsLogger
                                            .notifyProjectionRequestCancelled(uid)
                                        announceCancellationIfNeeded()
                                        hide()
                                    }
                                    is ShareScreenUiInteractor.SharingState.NotStarted -> {
                                        // Do nothing
                                    }
                                }
                            }
                            .launchIn(this)
                    }

                    if (!visibleState.targetState.shouldShowToolbar && transition.isIdle) {
                        // Dismiss the activity only after the exit animation has completed.
                        SideEffect { finishAndRemoveTask() }
                    }

                    Box(modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                        uiComponent.screenCaptureContent.Content()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        sessionManager.endSession(sessionId)

        // With windowIsFloating = false in ShareScreenTranslucent, this activity behaves as a
        // standard task and persists in Overview. We only trigger cleanup if the activity is
        // actually finishing (e.g., swiped away from Recents or closed via the UI).
        if (isFinishing) {
            if (
                interactor?.sharingState?.value is ShareScreenUiInteractor.SharingState.Approved ||
                    interactor?.sharingState?.value is ShareScreenUiInteractor.SharingState.Denied
            ) {
                return
            }
            Log.d(TAG, "onDestroy: activity is finishing without approval/denial, logging cancel")
            interactor?.onClose(ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_ACTIVITY_FINISH)
            announceCancellationIfNeeded()
        }
    }

    private fun announceCancellationIfNeeded() {
        if (hasAnnouncedCancel || !accessibilityManager.isEnabled) {
            return
        }

        val announcement = getString(R.string.screen_share_cancel_announcement)
        val event =
            AccessibilityEvent(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED).apply {
                className = Toast::class.java.name
                packageName = this@ShareScreenActivity.packageName
                text.add(announcement)
            }
        accessibilityManager.sendAccessibilityEvent(event)

        hasAnnouncedCancel = true
    }

    private fun createSuccessIntent(projection: IMediaProjection): Intent {
        val extras = Bundle()
        extras.putBinder(EXTRA_MEDIA_PROJECTION, projection.asBinder())
        val intent = Intent()
        intent.putExtras(extras)
        return intent
    }

    private fun setupWindow() {
        window.attributes =
            window.attributes.apply {
                title = "ShareScreenActivity" // Not the same as Window#setTitle
            }
        window.addSystemFlags(
            WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS
        )

        window.attributes.privateFlags =
            window.attributes.privateFlags or
                WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS
        with(window) {
            addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            decorView.setFilterTouchesWhenObscured(true)
            // This is a regular activity and should not be a system overlay.
            // By not setting a type, it will remain a standard application window.
            setWindowAnimations(-1)
        }
    }

    /**
     * Registers a key listener to receive global window key events from the active Compose content.
     */
    fun setKeyListener(listener: ActivityKeyListener?) {
        this.keyListener = listener
    }

    /** Interface to listen to key events dispatch to the ShareScreenActivity window. */
    interface ActivityKeyListener {
        /**
         * Invoked when a key event is received by the activity. Return true if the event was
         * consumed, false otherwise.
         */
        fun onKeyEvent(event: KeyEvent): Boolean
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (keyListener?.onKeyEvent(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hide() {
        visibleState.targetState = visibleState.currentState.copy(shouldShowToolbar = false)
    }

    companion object {
        const val EXTRA_HOST_APP_UID = "launched_from_host_uid"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val EXTRA_HOST_APP_TASK_ID = "launched_from_host_task_id"
        const val EXTRA_HOST_APP_USER_HANDLE = "launched_from_user_handle"

        private const val TAG = "ShareScreenActivity"
    }
}

private val Transition<*>.isIdle: Boolean
    get() = (currentState == targetState) && !isRunning
