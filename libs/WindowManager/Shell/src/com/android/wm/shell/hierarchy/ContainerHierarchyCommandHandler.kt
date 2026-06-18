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
package com.android.wm.shell.hierarchy

import com.android.wm.shell.Flags
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.PresentationState.EnterStateParams
import com.android.wm.shell.hierarchy.modes.PresentationState.ExitStateParams
import com.android.wm.shell.hierarchy.properties.RootContainerProperties
import com.android.wm.shell.hierarchy.utils.HierarchyDebugUtils
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter

/**
 * Implements shell commands related to the container hierarchy. Usage: adb shell wm shell hierarchy
 * <command>
 */
class ContainerHierarchyCommandHandler(
    private val hierarchy: ContainerHierarchy,
    private val formFactorCapabilities: FormFactorCapabilities,
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler,
) : ShellCommandHandler.ShellCommandActionHandler {

    init {
        if (Flags.enableShellModes()) {
            shellInit.addInitCallback(this::onInit, this)
        }
    }

    private fun onInit() {
        shellCommandHandler.addCommandCallback("hierarchy", this, this)
    }

    override fun printShellCommandHelp(rawPw: PrintWriter?, prefix: String?) {
        val pw = rawPw!!
        pw.println("${prefix}modes")
        pw.println("$prefix   Lists all available modes for the focused display")
        pw.println("${prefix}mode <mode id> <action> <args>...")
        pw.println("$prefix   Calls the given mode on the focused display with the given arguments")
        pw.println("${prefix}states")
        pw.println("$prefix   Lists all available states for the focused display")
        pw.println("${prefix}state <state id> <enter/exit>")
        pw.println(
            "$prefix   Calls the given state on the focused display with the given " + "arguments"
        )
        pw.println("${prefix}dump")
        pw.println("$prefix   Dumps the container hierarchy")
    }

    private fun printHelpWithHeader(pw: PrintWriter?): Boolean {
        pw!!.println("hierarchy commands:")
        printShellCommandHelp(pw, "\t")
        return true
    }

    override fun onShellCommand(rawArgs: Array<out String?>?, pw: PrintWriter?): Boolean {
        if (rawArgs!!.isEmpty()) {
            return printHelpWithHeader(pw)
        }
        val args = rawArgs.filterNotNull()
        return when (args[0]) {
            "help" -> printHelpWithHeader(pw)
            "modes" -> listModes(pw!!)
            "mode" -> callMode(args.drop(1).toMutableList(), pw!!)
            "states" -> listStates(pw!!)
            "state" -> callState(args.drop(1).toMutableList(), pw!!)
            "dump" -> dumpContainerHierarchy(pw!!)
            else -> false
        }
    }

    private fun listModes(pw: PrintWriter): Boolean {
        val rootProps = hierarchy.root.rootProps()
        val displayId = rootProps.focusState.globallyFocusedDisplayId
        val modes = formFactorCapabilities.getAvailableModesForDisplay(displayId)
        pw.println("Modes:")
        for (mode in modes) {
            pw.println("  ${mode.getId()}")
            mode.printShellCommandHelp(pw, "    ")
        }
        return true
    }

    private fun listStates(pw: PrintWriter): Boolean {
        val rootProps = hierarchy.root.rootProps()
        val displayId = rootProps.focusState.globallyFocusedDisplayId
        val states = formFactorCapabilities.getAvailableStatesForDisplay(displayId)
        pw.println("States:")
        for (state in states) {
            pw.println("  ${state.getId()}")
        }
        return true
    }

    private fun callMode(args: MutableList<String>, pw: PrintWriter): Boolean {
        if (args.isEmpty()) {
            pw.println("Not enough args, need <mode id> [<action> <args>]")
            return false
        }
        val modeId = args.removeFirst()
        val rootProps = hierarchy.root.rootProps()
        val displayId = rootProps.focusState.globallyFocusedDisplayId
        val modes = formFactorCapabilities.getAvailableModesForDisplay(displayId)
        val mode = modes.firstOrNull { mode -> mode.getId() == modeId }
        if (mode == null) {
            pw.println("No available mode on disp=$displayId with id=$modeId")
            return false
        }
        if (args.isEmpty()) {
            // No action, just print the help for this mode
            pw.println(mode.getId())
            mode.printShellCommandHelp(pw, "  ")
            return true
        }
        mode.onShellCommand(displayId, args, pw)
        return true
    }

    private fun callState(args: MutableList<String>, pw: PrintWriter): Boolean {
        if (args.isEmpty()) {
            pw.println("Not enough args, need <state id> [<enter> <exit>]")
            return false
        }
        val stateId = args.removeFirst()
        val rootProps = hierarchy.root.rootProps()
        val displayId = rootProps.focusState.globallyFocusedDisplayId
        val states = formFactorCapabilities.getAvailableStatesForDisplay(displayId)
        val state = states.firstOrNull { states -> states.getId() == stateId }
        if (state == null) {
            pw.println("No available state on disp=$displayId with id=$stateId")
            return false
        }
        if (args.isEmpty()) {
            // No action, just print the help for this state
            pw.println(state.getId())
            pw.println("  enter")
            pw.println("  exit")
            return true
        }
        val action = args.removeFirst().lowercase()
        when (action.lowercase()) {
            "enter" -> {
                val rootProps = hierarchy.root.props<RootContainerProperties>()
                val taskId = rootProps.focusState.globallyFocusedTaskId
                val task = hierarchy.getTask(taskId)
                if (task == null) {
                    pw.println("No task with id=$taskId")
                    return false
                }
                pw.println("Entering ${state.getId()}")
                val params = EnterStateParams(displayId = displayId, tasks = listOf(task))
                formFactorCapabilities.enterState(state, params)
            }
            "exit" -> {
                pw.println("Exiting ${state.getId()}")
                val params = ExitStateParams(displayId = displayId)
                formFactorCapabilities.exitState(state, params)
            }
            else -> {
                pw.println("Unhandled state action: $action")
            }
        }
        return true
    }

    private fun dumpContainerHierarchy(pw: PrintWriter): Boolean {
        pw.println(HierarchyDebugUtils.getHierarchyDump(hierarchy))
        return true
    }
}
