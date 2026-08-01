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

package com.android.systemui.screencapture.sharescreen.ui.viewmodel

import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig.PROJECTION_SOURCE_APP
import android.media.projection.MediaProjectionConfig.PROJECTION_SOURCE_APP_CONTENT
import android.media.projection.MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY
import android.os.UserHandle
import android.text.BidiFormatter
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.app.tracing.coroutines.launchTraced
import com.android.internal.logging.UiEventLogger
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.mediaprojection.MediaProjectionMetricsLogger
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.domain.interactor.ScreenCaptureAppContentInteractor
import com.android.systemui.screencapture.common.shared.model.ScreenCaptureTarget
import com.android.systemui.screencapture.common.ui.viewmodel.AppContentsViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.AudioSwitchViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.DisplaysViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import com.android.systemui.screencapture.common.ui.viewmodel.RecentTasksViewModel
import com.android.systemui.screencapture.sharescreen.domain.interactor.ShareScreenUiInteractor
import com.android.systemui.screencapture.sharescreen.shared.model.ShareScreenEvent
import com.android.systemui.statusbar.quickactions.sharescreen.domain.interactor.ShareScreenPrivacyIndicatorInteractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope

class ScreenCaptureShareScreenViewModel
@AssistedInject
constructor(
    private val packageManager: PackageManager,
    private val drawableLoaderViewModel: DrawableLoaderViewModel,
    private val shareScreenUiInteractor: ShareScreenUiInteractor,
    private val appContentInteractor: ScreenCaptureAppContentInteractor,
    private val mediaProjectionMetricsLogger: MediaProjectionMetricsLogger,
    @Assisted("thumbnailWidthPx") private val thumbnailWidthPx: Int,
    @Assisted("thumbnailHeightPx") private val thumbnailHeightPx: Int,
    @Assisted("iconSizePx") private val iconSizePx: Int,
    appContentsViewModelFactory: AppContentsViewModel.Factory,
    private val recentTasksViewModel: RecentTasksViewModel,
    private val displaysViewModel: DisplaysViewModel,
    private val accessibilityManager: AccessibilityManager,
    private val context: Context,
    private val shareScreenPrivacyIndicatorInteractor: ShareScreenPrivacyIndicatorInteractor,
    private val uiEventLogger: UiEventLogger,
) :
    HydratedActivatable(enableEnqueuedActivations = true),
    DrawableLoaderViewModel by drawableLoaderViewModel {
    private val appContentsViewModel =
        appContentsViewModelFactory.create(
            shareScreenUiInteractor.packageName,
            thumbnailWidthPx,
            thumbnailHeightPx,
            iconSizePx,
        )

    private val categories = listOf(appContentsViewModel, recentTasksViewModel, displaysViewModel)

    private val isAppContentServicePresent =
        appContentInteractor.isServicePresent(shareScreenUiInteractor.packageName)

    val isAppContentSharingEnabled: Boolean
        get() =
            (shareScreenUiInteractor.config?.isSourceEnabled(PROJECTION_SOURCE_APP_CONTENT)
                ?: true) && isAppContentServicePresent

    val isAppSharingEnabled: Boolean
        get() = shareScreenUiInteractor.config?.isSourceEnabled(PROJECTION_SOURCE_APP) ?: true

    val isEntireScreenSharingEnabled: Boolean
        get() = shareScreenUiInteractor.config?.isSourceEnabled(PROJECTION_SOURCE_DISPLAY) ?: true

    val isAudioRequested: Boolean
        get() = shareScreenUiInteractor.config?.isAudioRequested ?: false

    val requesterHint: String?
        get() = sanitize(shareScreenUiInteractor.config?.requesterHint)

    private val initialSource = shareScreenUiInteractor.config?.initiallySelectedSource ?: -1

    var currentCategoryViewModel by
        mutableStateOf(
            when {
                // Prioritize initialSource if it's enabled.
                initialSource == PROJECTION_SOURCE_APP_CONTENT && isAppContentSharingEnabled ->
                    appContentsViewModel
                initialSource == PROJECTION_SOURCE_APP && isAppSharingEnabled ->
                    recentTasksViewModel
                initialSource == PROJECTION_SOURCE_DISPLAY && isEntireScreenSharingEnabled ->
                    displaysViewModel
                // Fallback to the first available enabled source in order: AppContent, App, Display
                isAppContentSharingEnabled -> appContentsViewModel
                isAppSharingEnabled -> recentTasksViewModel
                isEntireScreenSharingEnabled -> displaysViewModel
                // Ultimate fallback if nothing is set.
                else -> appContentsViewModel
            }
        )
        private set

    var isUiVisible by mutableStateOf(true)
        private set

    val requestingAppName: String by lazy {
        val rawLabel =
            try {
                val appInfo =
                    packageManager.getApplicationInfoAsUser(
                        shareScreenUiInteractor.packageName,
                        /* flags= */ 0,
                        UserHandle.getUserId(shareScreenUiInteractor.uid),
                    )
                packageManager.getApplicationLabel(appInfo)
            } catch (e: PackageManager.NameNotFoundException) {
                Log.w(
                    TAG,
                    "Could not find app name for package ${shareScreenUiInteractor.packageName}",
                    e,
                )
                shareScreenUiInteractor.packageName
            }
        sanitize(rawLabel) ?: shareScreenUiInteractor.packageName
    }

    fun setCaptureCategoryViewModel(type: ScreenCaptureTarget) {
        // Clear selection on all categories to prevent stale/invalid states when switching tabs.
        categories.forEach { it.setSelectedItemViewModel(null) }

        currentCategoryViewModel =
            when (type) {
                is ScreenCaptureTarget.App -> {
                    uiEventLogger.log(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SELECTED)
                    mediaProjectionMetricsLogger.notifyAppSelectorDisplayed(
                        shareScreenUiInteractor.uid
                    )
                    recentTasksViewModel
                }
                is ScreenCaptureTarget.AppContent -> {
                    uiEventLogger.log(ShareScreenEvent.LARGE_SCREEN_SHARING_APP_CONTENT_SELECTED)
                    appContentsViewModel
                }
                is ScreenCaptureTarget.Fullscreen -> {
                    uiEventLogger.log(ShareScreenEvent.LARGE_SCREEN_SHARING_DISPLAY_SELECTED)
                    mediaProjectionMetricsLogger.notifyShareScreenDisplaySelected(
                        shareScreenUiInteractor.uid
                    )
                    displaysViewModel
                }
                else ->
                    throw IllegalArgumentException("Unsupported ScreenCaptureTarget type: $type")
            }
        // Reset the audio state on the newly selected view model.
        (currentCategoryViewModel as AudioSwitchViewModel).setCaptureAudio(false)
    }

    fun onShareClicked() {
        // Hide the UI immediately for responsive feedback.
        isUiVisible = false
        var announcement: String? = null
        var sharingLabel = ""
        var sharingType: ShareScreenPrivacyIndicatorInteractor.SharingType? = null

        when (val currentModel = currentCategoryViewModel) {
            is RecentTasksViewModel -> {
                currentModel.selectedItemViewModel.value?.let {
                    logShareApprovalEvent(
                        ShareScreenEvent.LARGE_SCREEN_SHARING_APP_SHARING_APPROVED
                    )
                    enqueueOnActivatedScope {
                        shareScreenUiInteractor.onAppSharingApproved(it.captureItem.taskId)
                    }
                    sharingLabel = it.label?.getOrNull()?.toString() ?: ""
                    sharingType = ShareScreenPrivacyIndicatorInteractor.SharingType.APP
                    announcement =
                        context.getString(R.string.screen_share_a11y_sharing_app, sharingLabel)
                }
            }
            is AppContentsViewModel -> {
                currentModel.selectedItemViewModel.value?.let {
                    if (currentModel.captureAudio.value) {
                        logShareApprovalEvent(
                            ShareScreenEvent
                                .LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITH_AUDIO
                        )
                    } else {
                        logShareApprovalEvent(
                            ShareScreenEvent
                                .LARGE_SCREEN_SHARING_APP_CONTENT_SHARING_APPROVED_WITHOUT_AUDIO
                        )
                    }
                    val callback = currentModel.projectionCallback.value?.get()
                    // The callback is retrieved from a [WeakReference] and may be null if it was
                    // garbage collected.
                    if (callback == null) {
                        Log.e(TAG, "Projection callback is not available")
                        return@let
                    }
                    shareScreenUiInteractor.onAppContentSharingApproved(
                        it.captureItem.contentId,
                        callback,
                        currentModel.captureAudio.value,
                    )
                    sharingLabel = it.label?.getOrNull()?.toString() ?: ""
                    sharingType = ShareScreenPrivacyIndicatorInteractor.SharingType.TAB
                    announcement =
                        context.getString(R.string.screen_share_a11y_sharing_tab, sharingLabel)
                }
            }
            is DisplaysViewModel -> {
                currentModel.selectedItemViewModel.value?.let {
                    logShareApprovalEvent(
                        ShareScreenEvent.LARGE_SCREEN_SHARING_DISPLAY_SHARING_APPROVED
                    )
                    shareScreenUiInteractor.onDisplaySharingApproved(it.captureItem.displayId)
                    sharingLabel = it.label?.getOrNull()?.toString() ?: ""
                    sharingType = ShareScreenPrivacyIndicatorInteractor.SharingType.DISPLAY
                    announcement =
                        context.getString(R.string.screen_share_a11y_sharing_display, sharingLabel)
                }
            }
            else ->
                throw IllegalStateException(
                    "Unsupported CaptureCategoryViewModel type: $currentModel"
                )
        }

        sharingType?.let { type ->
            shareScreenPrivacyIndicatorInteractor.assignSharingInfo(type, sharingLabel)
        }

        announcement?.let {
            if (accessibilityManager.isEnabled) {
                accessibilityManager.sendAccessibilityEvent(
                    AccessibilityEvent(AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED).apply {
                        packageName = context.packageName
                        className = Toast::class.java.name
                        text.add(it)
                    }
                )
            }
        }
    }

    fun onCloseClicked() {
        shareScreenUiInteractor.onClose(
            ShareScreenEvent.LARGE_SCREEN_SHARING_CANCEL_BY_CLOSE_BUTTON
        )
    }

    override suspend fun onActivated() {
        coroutineScope {
            launchTraced("AppContentsViewModel") { appContentsViewModel.activate() }
            launchTraced("RecentTasksViewModel") { recentTasksViewModel.activate() }
            launchTraced("DisplaysViewModel") { displaysViewModel.activate() }
        }
    }

    private fun logShareApprovalEvent(event: ShareScreenEvent) {
        uiEventLogger.log(event, shareScreenUiInteractor.uid, shareScreenUiInteractor.packageName)
    }

    private fun sanitize(input: CharSequence?): String? {
        if (input.isNullOrBlank()) return null

        return input
            .toString()
            .replace("(\\r?\\n|\\r)".toRegex(), " ") // Replace line breaks with space
            .filterNot { it.isISOControl() } // Remove all remaining control characters
            .replace("\\s+".toRegex(), " ") // Remove any duplicate whitespace
            .trim()
            .let { trimmed ->
                if (trimmed.length > MAX_LABEL_LENGTH) {
                    trimmed.take(MAX_LABEL_LENGTH - 3) + "…"
                } else {
                    trimmed
                }
            }
            .let { BidiFormatter.getInstance().unicodeWrap(it) }
    }

    @AssistedFactory
    interface Factory {
        fun create(
            @Assisted("thumbnailWidthPx") thumbnailWidthPx: Int,
            @Assisted("thumbnailHeightPx") thumbnailHeightPx: Int,
            @Assisted("iconSizePx") iconSizePx: Int,
        ): ScreenCaptureShareScreenViewModel
    }

    companion object {
        private const val TAG = "ScreenCaptureShareScreenViewModel"
        private const val MAX_LABEL_LENGTH = 100
    }
}
