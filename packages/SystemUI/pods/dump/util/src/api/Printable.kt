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

package com.android.systemui.dump.util

import android.util.IndentingPrintWriter
import com.android.systemui.Dumpable
import java.util.concurrent.ConcurrentHashMap

/** A lightweight dumpable. */
fun interface Printable {
    /** Prints the current state of this [Printable] into the [IndentingPrintWriter]. */
    fun IndentingPrintWriter.print()
}

/** Prints this [Printable] using [ipw] to print output. */
fun Printable.printTo(ipw: IndentingPrintWriter) = ipw.print()

/** Prints [printable] into the [IndentingPrintWriter]. */
fun IndentingPrintWriter.printPrintable(printable: Printable) = printable.printTo(this)

/**
 * Wraps this [Printable] into a [Dumpable] that can be registered with
 * [com.android.systemui.dump.DumpManager].
 */
fun Printable.asDumpable() = Dumpable { pw, _ -> pw.asIndenting().print() }

/** Returns a [Printable] that, when dumped, invokes [block] and prints the result. */
fun StringPrintable(block: () -> String) = Printable { println(block()) }

/**
 * A [Printable] that can register / unregister child `Printables`. When [printed][Printable.print],
 * all children are printed in order.
 */
class PrintableRegistry private constructor(private val registry: MutableSet<Printable>) :
    Printable by CompositePrintable(registry) {
    constructor() : this(ConcurrentHashMap.newKeySet<Printable>())

    fun registerPrintable(printable: Printable) {
        check(!registry.contains(printable)) { "Printable $printable already registered" }
        registry.add(printable)
    }

    fun unregisterPrintable(printable: Printable) {
        registry.remove(printable)
    }
}

private class CompositePrintable(val printables: Collection<Printable>) : Printable {
    override fun IndentingPrintWriter.print() {
        for (printable in printables) {
            printPrintable(printable)
        }
    }
}

fun IndentingPrintWriter.printNested(tag: String, printable: Printable?) {
    if (printable != null) {
        append(tag).append(':').println()
        withIncreasedIndent { printPrintable(printable) }
    } else {
        println(tag, null)
    }
}
