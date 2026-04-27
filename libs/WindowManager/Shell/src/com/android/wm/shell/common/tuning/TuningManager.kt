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

import android.os.Build
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * A utility to allow UX designers and developers to tune animation or feature parameters at runtime
 * via adb.
 *
 * This acts as a Decorator over [DynamicConfigManager] for debug builds.
 *
 * ### Usage:
 * ```
 * adb shell wm shell tuning set <key> <value>
 * adb shell wm shell tuning list
 * adb shell wm shell tuning keys
 * adb shell wm shell tuning reset
 * adb shell wm shell tuning dump
 * ```
 */
@WMSingleton
class TuningManager
@Inject
constructor(
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler,
    private val baseConfig: DynamicConfigManager,
) : ConfigProvider, ShellCommandHandler.ShellCommandActionHandler {

    private val adbOverrides = ConcurrentHashMap<String, Any>()
    private val mRegisteredKeys = ConcurrentHashMap<String, String>()
    private val mRegisteredOptions = ConcurrentHashMap<String, List<String>>()

    init {
        if (Build.IS_DEBUGGABLE) {
            shellInit.addInitCallback({ onInit() }, this)
        }
    }

    private fun onInit() {
        shellCommandHandler.addCommandCallback("tuning", this, this)
    }

    private fun registerKey(key: String, type: String) {
        mRegisteredKeys.putIfAbsent(key, type)
    }

    override fun getInt(key: String, defaultValueProvider: () -> Int): Int {
        registerKey(key, "Int")
        val override = adbOverrides[key]
        return if (override is Int) override else baseConfig.getInt(key, defaultValueProvider)
    }

    override fun getFloat(key: String, defaultValueProvider: () -> Float): Float {
        registerKey(key, "Float")
        val override = adbOverrides[key]
        return when (override) {
            is Float -> override
            is Int -> override.toFloat()
            else -> baseConfig.getFloat(key, defaultValueProvider)
        }
    }

    override fun getBoolean(key: String, defaultValueProvider: () -> Boolean): Boolean {
        registerKey(key, "Boolean")
        val override = adbOverrides[key]
        return if (override is Boolean) override
        else baseConfig.getBoolean(key, defaultValueProvider)
    }

    override fun getString(
        key: String,
        options: List<String>,
        defaultValueProvider: () -> String,
    ): String {
        registerKey(key, "String")
        if (options.isNotEmpty()) {
            mRegisteredOptions[key] = options
        }
        val override = adbOverrides[key]
        return if (override is String) override
        else baseConfig.getString(key, options, defaultValueProvider)
    }

    // Shell Command Handler Implementation
    override fun onShellCommand(args: Array<out String>?, pw: PrintWriter?): Boolean {
        if (!Build.IS_DEBUGGABLE || pw == null || args == null || args.isEmpty()) {
            return false
        }
        val action = args[0]
        return when (action) {
            "set" -> {
                if (args.size < 3) {
                    pw.println("Usage: set <key> <value>")
                    return true
                }
                val key = args[1]
                val valueStr = args[2]
                val parsedValue = parseValue(valueStr)
                adbOverrides[key] = parsedValue
                baseConfig.invalidateCache(key) // Invalidate cache in base
                val message = "Set $key = $parsedValue (${parsedValue.javaClass.simpleName})"
                pw.println(message)
                showFeedback(message)
                true
            }
            "list" -> {
                pw.println("ADB Overrides:")
                if (adbOverrides.isEmpty()) {
                    pw.println("  No active ADB overrides.")
                } else {
                    for ((key, value) in adbOverrides.toSortedMap()) {
                        pw.println("  $key = $value (${value.javaClass.simpleName})")
                    }
                }
                true
            }
            "keys" -> {
                if (mRegisteredKeys.isEmpty()) {
                    pw.println("No keys registered yet. (Use the feature first!)")
                } else {
                    pw.println("Available tuning keys (discovered):")
                    for ((key, type) in mRegisteredKeys.toSortedMap()) {
                        pw.println("  $key ($type)")
                    }
                }
                true
            }
            "reset" -> {
                val keysToInvalidate = adbOverrides.keys().toList()
                adbOverrides.clear()
                keysToInvalidate.forEach { baseConfig.invalidateCache(it) }
                val message = "Tuning values reset."
                pw.println(message)
                showFeedback(message)
                true
            }
            "options" -> {
                if (args.size < 2) {
                    pw.println("Usage: options <key>")
                    return true
                }
                val key = args[1]
                val options = mRegisteredOptions[key]
                if (options != null && options.isNotEmpty()) {
                    pw.println("Options for $key: $options")
                } else {
                    pw.println("No options registered for key: $key")
                }
                true
            }
            "dump" -> {
                if (mRegisteredKeys.isEmpty()) {
                    pw.println("No keys registered yet. (Use the feature first!)")
                } else {
                    pw.println("Current effective tuning values:")
                    for ((key, type) in mRegisteredKeys.toSortedMap()) {
                        val value = getCurrentValue(key, type)
                        pw.println("  $key = $value ($type)")
                    }
                }
                true
            }
            else -> {
                pw.println("Invalid command: $action")
                false
            }
        }
    }

    private fun getCurrentValue(key: String, type: String): Any {
        return when (type) {
            "Int" -> getInt(key) { 0 }
            "Float" -> getFloat(key) { 0f }
            "Boolean" -> getBoolean(key) { false }
            "String" -> getString(key, mRegisteredOptions[key] ?: emptyList()) { "" }
            else -> "Unknown Type"
        }
    }

    private fun showFeedback(message: String) {}

    private fun parseValue(value: String): Any {
        if ("true".equals(value, ignoreCase = true) || "false".equals(value, ignoreCase = true)) {
            return value.toBoolean()
        }
        return try {
            if (value.contains(".")) {
                value.toFloat()
            } else {
                value.toInt()
            }
        } catch (e: NumberFormatException) {
            value // Default to String
        }
    }

    override fun printShellCommandHelp(pw: PrintWriter, prefix: String) {
        pw.println(prefix + "tuning set <key> <value>")
        pw.println(
            prefix +
                "    Sets a tuning value (int, float, bool, or string), overriding the base config."
        )
        pw.println(prefix + "tuning list")
        pw.println(prefix + "    Lists all active ADB overrides.")
        pw.println(prefix + "tuning keys")
        pw.println(prefix + "    Lists all discovered tuning keys and their expected types.")
        pw.println(prefix + "tuning options <key>")
        pw.println(prefix + "    Lists the valid string options for a specific tuning key.")
        pw.println(prefix + "tuning reset")
        pw.println(prefix + "    Resets all ADB overrides.")
        pw.println(prefix + "tuning dump")
        pw.println(prefix + "    Dumps the current effective values of all registered keys.")
    }

    companion object {
        private const val TAG = "TuningManager"
    }
}
