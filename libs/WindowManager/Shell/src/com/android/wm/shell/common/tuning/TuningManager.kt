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
import android.util.Log
import com.android.wm.shell.dagger.WMSingleton
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * A utility to allow UX designers and developers to tune animation or feature parameters at
 * runtime via adb.
 *
 * Usage:
 * `adb shell wm shell tuning set <key> <value>`
 * `adb shell wm shell tuning list`
 * `adb shell wm shell tuning keys`
 * `adb shell wm shell tuning reset`
 */
 @WMSingleton
 class TuningManager @Inject constructor(
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler
 ) : ShellCommandHandler.ShellCommandActionHandler {

    private val mTuningValues = ConcurrentHashMap<String, Any>()
    private val mRegisteredKeys = ConcurrentHashMap<String, String>()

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

    /**
     * Gets an integer tuning value.
     */
    fun getInt(key: String, defaultValue: Int): Int {
        registerKey(key, "Int")
        val value = mTuningValues[key]
        if (value is Int) {
            return value
        }
        return defaultValue
    }

    /**
     * Gets a float tuning value.
     */
    fun getFloat(key: String, defaultValue: Float): Float {
        registerKey(key, "Float")
        val value = mTuningValues[key]
        return when (value) {
            is Float -> value
            is Int -> value.toFloat()
            else -> defaultValue
        }
    }

    /**
     * Gets a boolean tuning value.
     */
    fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        registerKey(key, "Boolean")
        val value = mTuningValues[key]
        if (value is Boolean) {
            return value
        }
        return defaultValue
    }

    /**
     * Gets a string tuning value.
     */
    fun getString(key: String, defaultValue: String?): String? {
        registerKey(key, "String")
        val value = mTuningValues[key]
        if (value is String) {
            return value
        }
        return defaultValue
    }

    override fun onShellCommand(args: Array<out String>?, pw: PrintWriter?): Boolean {
        if (pw == null || args == null || args.isEmpty()) {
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
                mTuningValues[key] = parsedValue
                val message = "Set $key = $parsedValue (${parsedValue.javaClass.simpleName})"
                pw.println(message)
                showFeedback(message)
                true
            }
            "list" -> {
                if (mTuningValues.isEmpty()) {
                    pw.println("No tuning values set.")
                } else {
                    pw.println("Current tuning values:")
                    for ((key, value) in mTuningValues.toSortedMap()) {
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
                mTuningValues.clear()
                val message = "Tuning values reset."
                pw.println(message)
                showFeedback(message)
                true
            }
            else -> {
                pw.println("Invalid command: $action")
                false
            }
        }
    }

    private fun showFeedback(message: String) {
        Log.d(TAG, message)
    }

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
        pw.println(prefix + "    Sets a tuning value (int, float, bool, or string).")
        pw.println(prefix + "tuning list")
        pw.println(prefix + "    Lists all current tuning values.")
        pw.println(prefix + "tuning keys")
        pw.println(prefix + "    Lists all discovered tuning keys and their expected types.")
        pw.println(prefix + "tuning reset")
        pw.println(prefix + "    Resets all tuning values.")
    }

    companion object {
        private const val TAG = "TuningManager"
    }
}
