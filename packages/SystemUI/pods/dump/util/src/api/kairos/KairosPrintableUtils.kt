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

package com.android.systemui.dump.util.kairos

import android.util.IndentingPrintWriter
import com.android.systemui.dump.util.Printable
import com.android.systemui.dump.util.PrintableRegistry
import com.android.systemui.dump.util.printNested
import com.android.systemui.dump.util.println
import com.android.systemui.kairos.BuildScope
import com.android.systemui.kairos.State
import com.android.systemui.kairos.awaitClose
import com.android.systemui.kairos.launchEffect
import kotlinx.coroutines.Dispatchers

/**
 * Registers [state] with [registry] within this [BuildScope], such that the current value is
 * printed with the label [label] when registry is [printed][Printable.print]. It will be
 * unregistered when this scope is destroyed.
 */
fun BuildScope.registerPrintableState(
    state: State<Any?>,
    registry: PrintableRegistry,
    label: String,
) {
    val printable = StatePrintable(label)
    state.observe(Dispatchers.Unconfined) { printable.value = it }
    launchEffect {
        registry.registerPrintable(printable)
        awaitClose { registry.unregisterPrintable(printable) }
    }
}

/**
 * Registers [state] with [registry] within this [BuildScope], such that the current value is
 * printed with the label [label] when registry is [printed][Printable.print]. It will be
 * unregistered when this scope is destroyed.
 */
fun BuildScope.registerNestedPrintableState(
    state: State<Printable>,
    registry: PrintableRegistry,
    label: String,
) {
    val printable = NestedPrintable(label)
    state.observe(Dispatchers.Unconfined) { printable.value = it }
    launchEffect {
        registry.registerPrintable(printable)
        awaitClose { registry.unregisterPrintable(printable) }
    }
}

private class StatePrintable(val label: String) : Printable {
    var value: Any? = null

    override fun toString(): String = "StatePrintable(label=$label)"

    override fun IndentingPrintWriter.print() {
        println(label, value)
    }
}

private class NestedPrintable(val label: String, var value: Printable? = null) : Printable {
    override fun toString(): String = "NestedPrintable(label=$label)"

    override fun IndentingPrintWriter.print() {
        printNested(label, value)
    }
}
