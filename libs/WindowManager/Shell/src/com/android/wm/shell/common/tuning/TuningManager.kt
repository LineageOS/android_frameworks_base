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
import dagger.Lazy
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * A utility to allow UX designers and developers to tune animation or feature parameters at runtime
 * via adb.
 *
 * This acts as a Decorator over [DynamicConfigManager] for debug builds.
 */
@WMSingleton
class TuningManager
@Inject
constructor(
    shellInit: ShellInit,
    private val shellCommandHandler: ShellCommandHandler,
    private val baseConfig: DynamicConfigManager,
    private val commandHandler: Lazy<TuningCommandHandler>,
) : ConfigProvider, ShellCommandHandler.ShellCommandActionHandler {

    private val adbOverrides = ConcurrentHashMap<String, Any>()
    private val mRegisteredKeys = ConcurrentHashMap<String, String>()
    private val mRegisteredOptions = ConcurrentHashMap<String, List<String>>()
    private val mRegisteredDefaults = ConcurrentHashMap<String, () -> Any>()

    // Expose state for the handler
    internal val registeredKeys: Map<String, String>
        get() = mRegisteredKeys

    internal val registeredOptions: Map<String, List<String>>
        get() = mRegisteredOptions

    internal val registeredDefaults: Map<String, () -> Any>
        get() = mRegisteredDefaults

    internal val overrides: Map<String, Any>
        get() = adbOverrides

    init {
        if (Build.IS_DEBUGGABLE) {
            shellInit.addInitCallback({ onInit() }, this)
        }
    }

    private fun onInit() {
        shellCommandHandler.addCommandCallback("tuning", this, this)
    }

    private fun registerKey(key: String, type: String, defaultProvider: () -> Any) {
        mRegisteredKeys.putIfAbsent(key, type)
        mRegisteredDefaults.putIfAbsent(key, defaultProvider)
    }

    override fun getInt(key: String, defaultValueProvider: () -> Int): Int {
        registerKey(key, "Int", defaultValueProvider)
        val override = adbOverrides[key]
        return if (override is Int) override else baseConfig.getInt(key, defaultValueProvider)
    }

    override fun getFloat(key: String, defaultValueProvider: () -> Float): Float {
        registerKey(key, "Float", defaultValueProvider)
        val override = adbOverrides[key]
        return when (override) {
            is Float -> override
            is Int -> override.toFloat()
            else -> baseConfig.getFloat(key, defaultValueProvider)
        }
    }

    override fun getBoolean(key: String, defaultValueProvider: () -> Boolean): Boolean {
        registerKey(key, "Boolean", defaultValueProvider)
        val override = adbOverrides[key]
        return if (override is Boolean) override
        else baseConfig.getBoolean(key, defaultValueProvider)
    }

    override fun getString(
        key: String,
        options: List<String>,
        defaultValueProvider: () -> String,
    ): String {
        registerKey(key, "String", defaultValueProvider)
        if (options.isNotEmpty()) {
            mRegisteredOptions[key] = options
        }
        val override = adbOverrides[key]
        return if (override is String) override
        else baseConfig.getString(key, options, defaultValueProvider)
    }

    // Mutations exposed for the handler
    fun setOverride(key: String, valueStr: String): Any {
        val parsedValue = parseValue(valueStr)
        adbOverrides[key] = parsedValue
        baseConfig.invalidateCache(key)
        showFeedback("Set $key = $parsedValue (${parsedValue.javaClass.simpleName})")
        return parsedValue
    }

    fun clearOverride(key: String): Boolean {
        if (adbOverrides.containsKey(key)) {
            adbOverrides.remove(key)
            baseConfig.invalidateCache(key)
            showFeedback("Tuning value for '$key' reset.")
            return true
        }
        return false
    }

    fun clearAllOverrides() {
        val keysToInvalidate = adbOverrides.keys().toList()
        adbOverrides.clear()
        keysToInvalidate.forEach { baseConfig.invalidateCache(it) }
        showFeedback("All tuning values reset.")
    }

    // Delegation to TuningCommandHandler
    override fun onShellCommand(args: Array<out String>?, pw: PrintWriter?): Boolean {
        if (!Build.IS_DEBUGGABLE) {
            return false
        }
        return commandHandler.get().onShellCommand(args, pw)
    }

    override fun printShellCommandHelp(pw: PrintWriter, prefix: String) {
        if (!Build.IS_DEBUGGABLE) return
        commandHandler.get().printShellCommandHelp(pw, prefix)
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

    companion object {
        private const val TAG = "TuningManager"
    }
}
