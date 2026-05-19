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

import android.content.Context
import android.view.Display
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.RippleDefaults.InsetFocusRingRippleThemeConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.android.compose.PlatformButton
import com.android.compose.PlatformTextButton
import com.android.compose.dialog.AlertDialogContent
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ui.compose.LoadingIcon
import com.android.systemui.screencapture.common.ui.compose.loadIcon
import com.android.systemui.screencapture.common.ui.viewmodel.DrawableLoaderViewModel
import com.android.systemui.screencapture.record.domain.interactor.ScreenCaptureRecordFeaturesInteractor
import com.android.systemui.statusbar.phone.DialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.phone.SystemUIDialog.DIALOG_WINDOW_TYPE
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.android.systemui.statusbar.phone.create
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class ConfirmDeletionDialogsFactory
@Inject
constructor(
    private val dialogFactory: SystemUIDialogFactory,
    private val featuresInteractor: ScreenCaptureRecordFeaturesInteractor,
) {
    /** Shows a confirmation dialog for screenshot deletion. */
    suspend fun confirmScreenshotDelete(context: Context, display: Display? = null): Boolean =
        confirmDeletionInternal(
            context = context,
            display = display,
            title = context.getString(R.string.screenshot_delete_dialog_title),
            content = context.getString(R.string.screenshot_delete_dialog_content),
        )

    /** Shows a confirmation dialog for screen recording deletion. */
    suspend fun confirmRecordingDelete(
        context: Context,
        viewModel: DrawableLoaderViewModel,
        display: Display? = null,
    ): Boolean =
        confirmDeletionInternal(
            context = context,
            viewModel = viewModel,
            display = display,
            title = context.getString(R.string.screen_record_delete_dialog_title),
            content = context.getString(R.string.screen_record_delete_dialog_content),
        )

    /** Shows a confirmation dialog for deletion and suspends until the user confirms or cancels. */
    private suspend fun confirmDeletionInternal(
        context: Context,
        viewModel: DrawableLoaderViewModel? = null,
        display: Display? = null,
        title: String,
        content: String,
    ): Boolean = suspendCancellableCoroutine { continuation ->
        val dialogContext: Context =
            if (display != null) {
                context.createWindowContext(display, DIALOG_WINDOW_TYPE, null)
            } else {
                context
            }
        val isLargeScreen = featuresInteractor.isLargeScreenScreencaptureEnabled
        val dialog =
            dialogFactory.create(
                context = dialogContext,
                dialogDelegate =
                    object : DialogDelegate<SystemUIDialog> {
                        override fun shouldStashTaskbar(dialog: SystemUIDialog): Boolean =
                            !isLargeScreen
                    },
            ) { dialog ->
                LaunchedEffect(dialog) {
                    dialog.setOnDismissListener {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                ConfirmDeletionDialogContent(
                    onConfirm = {
                        if (continuation.isActive) continuation.resume(true)
                        dialog.dismiss()
                    },
                    onDismiss = { dialog.dismiss() },
                    icon = {
                        LoadingIcon(
                            viewModel?.let {
                                loadIcon(
                                        viewModel = it,
                                        resId = R.drawable.ic_screenshot_delete,
                                        contentDescription = null,
                                    )
                                    .value
                            } ?: Icon.Resource(R.drawable.ic_screenshot_delete, null)
                        )
                    },
                    title = title,
                    content = content,
                )
            }
        dialog.window?.setType(DIALOG_WINDOW_TYPE)
        dialog.show()
        continuation.invokeOnCancellation { dialog.dismiss() }
    }
}

/** Reusable Composable content for the body of the confirm deletion dialog. */
@Composable
private fun ConfirmDeletionDialogContent(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: (@Composable () -> Unit)? = null,
    title: String,
    content: String,
) {
    // TODO(b/507561771): The M3 focus ring config will be removed after the flag is enabled.
    CompositionLocalProvider(
        LocalRippleThemeConfiguration provides InsetFocusRingRippleThemeConfiguration
    ) {
        AlertDialogContent(
            title = { Text(title) },
            content = { Text(content) },
            icon = icon,
            positiveButton = {
                PlatformButton(onClick = onConfirm) { Text(stringResource(id = R.string.delete)) }
            },
            negativeButton = {
                PlatformTextButton(onClick = onDismiss) {
                    Text(stringResource(id = R.string.cancel))
                }
            },
        )
    }
}
