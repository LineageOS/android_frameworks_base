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

package com.android.systemui.qs.panels.domain.startable

import com.android.systemui.CoreStartable
import com.android.systemui.qs.panels.domain.interactor.QsShadeComponentsInteractor
import com.android.systemui.statusbar.commandline.Command
import com.android.systemui.statusbar.commandline.CommandRegistry
import java.io.PrintWriter
import javax.inject.Inject

class QSShadeComponentsCommand
@Inject
constructor(
    private val commandRegistry: CommandRegistry,
    private val qsShadeComponentsInteractor: QsShadeComponentsInteractor,
) : CoreStartable {
    override fun start() {
        commandRegistry.registerCommand(RestoreQsShadeComponentsCommand.COMMAND) {
            RestoreQsShadeComponentsCommand(qsShadeComponentsInteractor)
        }
    }
}

class RestoreQsShadeComponentsCommand(
    private val qsShadeComponentsInteractor: QsShadeComponentsInteractor
) : Command {
    override fun execute(pw: PrintWriter, args: List<String>) {
        pw.println("Restoring all QS shade components to default")
        qsShadeComponentsInteractor.resetAllToDefault()
    }

    override fun help(pw: PrintWriter) {
        pw.println("Usage: $COMMAND")
        pw.println("    Restore the default list of components for all shades")
    }

    companion object {
        const val COMMAND: String = "restore-qs-shade-components"
    }
}
