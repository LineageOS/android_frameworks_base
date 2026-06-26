/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.media.dialog

import android.content.Context
import android.media.session.MediaSession
import android.os.UserHandle
import android.view.View
import com.android.internal.jank.InteractionJankMonitor
import com.android.internal.logging.InstanceIdSequence
import com.android.media.flags.Flags
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.media.dialog.ui.MediaOutputSwitcherDialogDelegate
import com.android.systemui.statusbar.phone.SystemUIDialog
import javax.inject.Inject

/** Manager to create and show a [SystemUIDialog] for Media Output. */
open class MediaOutputDialogManager
@Inject
constructor(
    private val applicationContext: Context,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    private val mediaSwitchingControllerFactory: MediaSwitchingController.Factory,
    private val mediaOutputDialogDelegateFactory: MediaOutputDialogDelegate.Factory,
    private val mediaOutputSwitcherDialogDelegateFactory:
        MediaOutputSwitcherDialogDelegate.Factory? =
        null,
) {
    /** Secondary constructor for backward compatibility (e.g., TvSystemUI). */
    constructor(
        applicationContext: Context,
        dialogTransitionAnimator: DialogTransitionAnimator,
        mediaSwitchingControllerFactory: MediaSwitchingController.Factory,
        mediaOutputDialogDelegateFactory: MediaOutputDialogDelegate.Factory,
    ) : this(
        applicationContext,
        dialogTransitionAnimator,
        mediaSwitchingControllerFactory,
        mediaOutputDialogDelegateFactory,
        mediaOutputSwitcherDialogDelegateFactory = null,
    )

    companion object {
        const val INTERACTION_JANK_TAG = "media_output"
        private const val INSTANCE_ID_MAX = 1 shl 20
    }

    var mediaOutputSwitcherDialogDelegate: MediaOutputSwitcherDialogDelegate? = null
    var mediaOutputDialogDelegate: MediaOutputDialogDelegate? = null

    /**
     * Creates a [SystemUIDialog] for the given package.
     *
     * @param dialogContext the [Context] used to display the dialog, which may be a specific
     *   display context if the dialog should be shown on a secondary screen. If null, the
     *   application context is used.
     */
    open fun createAndShow(
        userHandle: UserHandle,
        packageName: String,
        aboveStatusBar: Boolean,
        dialogContext: Context? = null,
        view: View? = null,
        token: MediaSession.Token? = null,
        useSystemColors: Boolean = false,
    ) {
        createAndShowWithController(
            userHandle,
            packageName,
            aboveStatusBar,
            controller =
                view?.let {
                    DialogTransitionAnimator.Controller.fromView(
                        it,
                        DialogCuj(
                            InteractionJankMonitor.CUJ_SHADE_DIALOG_OPEN,
                            INTERACTION_JANK_TAG,
                        ),
                    )
                },
            dialogContext = dialogContext,
            token = token,
            useSystemColors = useSystemColors,
        )
    }

    /**
     * Creates a [SystemUIDialog] for the given package.
     *
     * @param dialogContext the [Context] used to display the dialog, which may be a specific
     *   display context if the dialog should be shown on a secondary screen. If null, the
     *   application context is used.
     */
    open fun createAndShowWithController(
        userHandle: UserHandle,
        packageName: String,
        aboveStatusBar: Boolean,
        controller: DialogTransitionAnimator.Controller?,
        dialogContext: Context? = null,
        token: MediaSession.Token? = null,
        onDialogEventListener: MediaOutputDialogDelegate.OnDialogEventListener? = null,
        mediaSwitchingType: MediaSwitchingType? = null,
        useSystemColors: Boolean = false,
    ) {
        createAndShow(
            userHandle,
            packageName,
            aboveStatusBar,
            dialogTransitionAnimatorController = controller,
            dialogContext = dialogContext,
            includePlaybackAndAppMetadata = true,
            token = token,
            onDialogEventListener = onDialogEventListener,
            mediaSwitchingType = mediaSwitchingType,
            useSystemColors = useSystemColors,
        )
    }

    /**
     * Creates a [SystemUIDialog] for system routing.
     *
     * @param dialogContext the [Context] used to display the dialog, which may be a specific
     *   display context if the dialog should be shown on a secondary screen. If null, the
     *   application context is used.
     */
    open fun createAndShowForSystemRouting(
        userHandle: UserHandle,
        dialogContext: Context? = null,
        controller: DialogTransitionAnimator.Controller? = null,
        onDialogEventListener: MediaOutputDialogDelegate.OnDialogEventListener? = null,
        mediaSwitchingType: MediaSwitchingType? = null,
    ) {
        createAndShow(
            userHandle,
            packageName = null,
            aboveStatusBar = false,
            dialogTransitionAnimatorController = controller,
            dialogContext = dialogContext,
            includePlaybackAndAppMetadata = false,
            onDialogEventListener = onDialogEventListener,
            mediaSwitchingType = mediaSwitchingType,
            useSystemColors = true,
        )
    }

    private fun createAndShow(
        userHandle: UserHandle,
        packageName: String?,
        aboveStatusBar: Boolean,
        dialogTransitionAnimatorController: DialogTransitionAnimator.Controller?,
        dialogContext: Context?,
        includePlaybackAndAppMetadata: Boolean = true,
        token: MediaSession.Token? = null,
        onDialogEventListener: MediaOutputDialogDelegate.OnDialogEventListener? = null,
        mediaSwitchingType: MediaSwitchingType? = null,
        useSystemColors: Boolean = false,
    ) {
        mediaOutputSwitcherDialogDelegate?.dismiss()
        mediaOutputDialogDelegate?.dismiss()

        val targetContext = dialogContext ?: applicationContext

        val analyticsInstanceId = InstanceIdSequence(INSTANCE_ID_MAX).newInstanceId()

        val newDialog: SystemUIDialog =
            if (
                Flags.enableOutputSwitcherCompose() &&
                    mediaOutputSwitcherDialogDelegateFactory != null
            ) {
                val delegate =
                    mediaOutputSwitcherDialogDelegateFactory.create(
                        targetContext,
                        onDialogEventListener,
                        analyticsInstanceId,
                        packageName,
                        token,
                        userHandle,
                        mediaSwitchingType,
                        useSystemColors,
                        aboveStatusBar,
                    )
                val dialog = delegate.createDialog()
                mediaOutputSwitcherDialogDelegate = delegate
                dialog
            } else {
                val controller =
                    mediaSwitchingControllerFactory.create(
                        targetContext,
                        userHandle,
                        packageName,
                        token,
                        mediaSwitchingType,
                        analyticsInstanceId,
                    )

                val delegate =
                    mediaOutputDialogDelegateFactory.create(
                        targetContext,
                        aboveStatusBar,
                        controller,
                        includePlaybackAndAppMetadata,
                        onDialogEventListener,
                        useSystemColors,
                        analyticsInstanceId,
                    )
                mediaOutputDialogDelegate = delegate
                val dialog = delegate.createDialog()
                dialog
            }

        if (dialogTransitionAnimatorController != null) {
            dialogTransitionAnimator.show(newDialog, dialogTransitionAnimatorController)
        } else {
            newDialog.show()
        }
    }

    /** dismiss dialog if it exists. */
    open fun dismiss() {
        mediaOutputSwitcherDialogDelegate?.dismiss()
        mediaOutputSwitcherDialogDelegate = null
        mediaOutputDialogDelegate?.dismiss()
        mediaOutputDialogDelegate = null
    }
}
