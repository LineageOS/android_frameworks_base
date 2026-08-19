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
package com.android.wm.shell.common.split

import android.annotation.IntDef
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup
import java.io.PrintWriter

class DividerViewInteractivityHelper {
    /** A bitmask of all reasons to make the divider not interactive. */
    private var reasonsToDisableDivider: Int = 0

    /**
     * A bitmask of all reasons to make the divider not interactive AND its handle hidden. This
     * should always be a submask of [reasonsToDisableDivider].
     */
    private var reasonsToDisableDividerAndHideHandle: Int = 0

    @Retention(AnnotationRetention.SOURCE)
    @IntDef(
        flag = true,
        prefix = ["REASON_"],
        value = [REASON_SPLIT_LAYOUT_RESIZE, REASON_IME_SHOWING, REASON_FORCE_INITIALIZE],
    )
    annotation class DividerInteractivityStateRequestReason

    /**
     * Adds a request for the divider's interactivity state and returns the new interactivity and
     * handle visibility using this and previous requests.
     *
     * @param interactive should the divider be interactive.
     * @param hideHandle should the divider handle be hidden, works only when [interactive] is
     *   false.
     * @param reason reason associated with the request defined in [DividerViewInteractivityHelper].
     * @return a data class representing the final interactivity and handle visibility state.
     */
    fun addInteractivityStateRequest(
        interactive: Boolean,
        hideHandle: Boolean,
        @DividerInteractivityStateRequestReason reason: Int,
    ): InteractivityState {
        ProtoLog.d(
            ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
            "DividerViewInteractivityHelper#addInteractivityStateRequest(interactive=%b," +
                " hideHandle=%b, reason=%d)",
            interactive,
            hideHandle,
            reason,
        )

        if (interactive && hideHandle) {
            ProtoLog.w(
                ShellProtoLogGroup.WM_SHELL_SPLIT_SCREEN,
                "DividerViewInteractivityHelper#addInteractivityStateRequest was called with" +
                    " interactive=true and hideHandle=true. Changing hideHandle to false.",
            )
            return addInteractivityStateRequest(interactive, false, reason)
        }

        if (isReasonForceful(reason)) {
            reasonsToDisableDivider = 0
            reasonsToDisableDividerAndHideHandle = 0
            return InteractivityState(interactive, hideHandle)
        }

        if (interactive) {
            reasonsToDisableDivider = reasonsToDisableDivider and reason.inv()
        } else {
            reasonsToDisableDivider = reasonsToDisableDivider or reason
        }

        if (!interactive && hideHandle) {
            reasonsToDisableDividerAndHideHandle = reasonsToDisableDividerAndHideHandle or reason
        } else {
            reasonsToDisableDividerAndHideHandle =
                reasonsToDisableDividerAndHideHandle and reason.inv()
        }

        return InteractivityState(
            interactive = reasonsToDisableDivider == 0,
            hideHandle = reasonsToDisableDividerAndHideHandle != 0,
        )
    }

    /** Dumps the state of this divider view interactivity helper. */
    fun dump(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix\t"
        pw.println("$prefix$TAG:")
        pw.println("${innerPrefix}reasonsToDisableDivider=$reasonsToDisableDivider")
        pw.println(
            "${innerPrefix}reasonsToDisableDividerAndHideHandle=$reasonsToDisableDividerAndHideHandle"
        )
    }

    private fun isReasonForceful(@DividerInteractivityStateRequestReason reason: Int): Boolean =
        (reason and REASONS_FORCEFUL) != 0

    data class InteractivityState(
        @JvmField val interactive: Boolean,
        @JvmField val hideHandle: Boolean,
    )

    companion object {
        /**
         * Divider should be made temporarily disabled due to split layout resizing animation taking
         * place.
         */
        const val REASON_SPLIT_LAYOUT_RESIZE: Int = 1 shl 0

        /**
         * Divider should be made temporarily disabled due to the input method editor being shown or
         * its showing/hiding animation taking place.
         */
        const val REASON_IME_SHOWING: Int = 1 shl 1

        /**
         * Divider should be forcefully made enabled or disabled and all previous reasons should be
         * forgotten.
         */
        const val REASON_FORCE_INITIALIZE: Int = 1 shl 16

        /**
         * A bitmask capturing all atomic reasons that should forcefully set the interactivity
         * state. Any combination of reasons that includes a forceful atomic reason is considered a
         * forceful reason.
         */
        private const val REASONS_FORCEFUL: Int = 0xffff0000.toInt()

        private const val TAG: String = "DVInteractivityHelper"
    }
}
