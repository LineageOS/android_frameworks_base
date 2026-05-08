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

package com.android.wm.shell.common.tuning

import com.android.wm.shell.sysui.ShellCommandHandler
import java.io.PrintWriter
import javax.inject.Inject

/**
 * Handles Shell commands for the Tuning Framework.
 *
 * Deploys commands to set, list, reset, and dump runtime tuning overrides.
 */
class TuningCommandHandler @Inject constructor(private val tuningManager: TuningManager) :
    ShellCommandHandler.ShellCommandActionHandler {

    override fun onShellCommand(args: Array<out String>?, pw: PrintWriter?): Boolean {
        if (pw == null || args == null || args.isEmpty()) {
            return false
        }
        val action = args[0]
        return when (action) {
            "set" -> handleSetCommand(args, pw)
            "list" -> handleListCommand(pw)
            "keys" -> handleKeysCommand(pw)
            "reset" -> handleResetCommand(args, pw)
            "options" -> handleOptionsCommand(args, pw)
            "dump" -> handleDumpCommand(pw)
            else -> {
                pw.println("Invalid command: $action")
                false
            }
        }
    }

    private fun handleSetCommand(args: Array<out String>, pw: PrintWriter): Boolean {
        if (args.size < 3) {
            pw.println("Usage: set <key> <value>")
            return false
        }
        val key = args[1]
        val valueStr = args[2]

        // Validation of string options.
        val keyType = tuningManager.registeredKeys[key]
        if (keyType == "String") {
            val allowedOptions = tuningManager.registeredOptions[key]
            if (!allowedOptions.isNullOrEmpty() && !allowedOptions.contains(valueStr)) {
                pw.println("Error: Invalid value '$valueStr' for key '$key'.")
                pw.println("Allowed options are: $allowedOptions")
                return true // Command handled, but value was invalid
            }
        }

        val parsedValue = tuningManager.setOverride(key, valueStr)
        pw.println("Set $key = $parsedValue (${parsedValue.javaClass.simpleName})")
        return true
    }

    private fun handleListCommand(pw: PrintWriter): Boolean {
        pw.println("ADB Overrides:")
        val overrides = tuningManager.overrides
        if (overrides.isEmpty()) {
            pw.println("  No active ADB overrides.")
        } else {
            for ((key, value) in overrides.toSortedMap()) {
                pw.println("  $key = $value (${value.javaClass.simpleName})")
            }
        }
        return true
    }

    private fun handleKeysCommand(pw: PrintWriter): Boolean {
        val registeredKeys = tuningManager.registeredKeys
        if (registeredKeys.isEmpty()) {
            pw.println("No keys registered yet. (Use the feature first!)")
        } else {
            pw.println("Available tuning keys (discovered):")
            for ((key, type) in registeredKeys.toSortedMap()) {
                pw.println("  $key ($type)")
            }
        }
        return true
    }

    private fun handleResetCommand(args: Array<out String>, pw: PrintWriter): Boolean {
        if (args.size == 1) {
            tuningManager.clearAllOverrides()
            pw.println("All tuning values reset.")
            return true
        } else if (args.size == 2) {
            val key = args[1]
            if (tuningManager.clearOverride(key)) {
                pw.println("Tuning value for '$key' reset.")
                return true
            } else {
                pw.println("No active override for key '$key' to reset.")
                return false
            }
        } else {
            pw.println("Usage: reset [key]")
            return false
        }
    }

    private fun handleOptionsCommand(args: Array<out String>, pw: PrintWriter): Boolean {
        if (args.size < 2) {
            pw.println("Usage: options <key>")
            return false
        }
        val key = args[1]
        val options = tuningManager.registeredOptions[key]
        if (options != null && options.isNotEmpty()) {
            pw.println("Options for $key: $options")
        } else {
            pw.println("No options registered for key: $key")
        }
        return true
    }

    private fun handleDumpCommand(pw: PrintWriter): Boolean {
        val registeredKeys = tuningManager.registeredKeys
        if (registeredKeys.isEmpty()) {
            pw.println("No keys registered yet. (Use the feature first!)")
        } else {
            pw.println("Current tuning values:")
            for ((key, type) in registeredKeys.toSortedMap()) {
                val override = tuningManager.overrides[key]
                val value: Any?
                val source: String
                if (override != null) {
                    value = override
                    source = "[ADB Override]"
                } else {
                    value = tuningManager.registeredDefaults[key]?.invoke()
                    source = "[Default]"
                }
                pw.println("  $key = $value ($type) $source")
            }
        }
        return true
    }

    override fun printShellCommandHelp(pw: PrintWriter, prefix: String) {
        pw.println(prefix + "tuning set <key> <value>")
        pw.println(
            prefix +
                "    Sets a tuning value (int, float, bool, or string), " +
                "overriding the base config."
        )
        pw.println(prefix + "tuning list")
        pw.println(prefix + "    Lists all active ADB overrides.")
        pw.println(prefix + "tuning keys")
        pw.println(prefix + "    Lists all discovered tuning keys and their expected types.")
        pw.println(prefix + "tuning options <key>")
        pw.println(prefix + "    Lists the valid string options for a specific " + "tuning key.")
        pw.println(prefix + "tuning reset [key]")
        pw.println(prefix + "    Resets a specific ADB override, or all if no " + "key is given.")
        pw.println(prefix + "tuning dump")
        pw.println(prefix + "    Dumps the current effective values of all " + "registered keys.")
    }
}
