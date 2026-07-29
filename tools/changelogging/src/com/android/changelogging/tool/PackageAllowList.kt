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

package com.android.changelogging.tool

import java.io.File

class PackageAllowList(private val allowedPackages: List<String>) {

    // Returns true if it is a Java file in an allowed package, false otherwise.
    // Throws if a disallowed file contains changelogging annotations as a guardrail against
    // misconfiguration: sources containing annotations should be processed by the tool.
    fun check(file: File): Boolean {
        if (!file.name.endsWith(".java")) return false

        val pkg = readPackageDeclaration(file)
        if (isPackageAllowed(pkg)) return true

        require(!containsChangeLoggingAnnotations(file)) {
            "File ${file.path} contains changelogging annotations, but package $pkg is not in the allow list (CLI argument)."
        }
        return false
    }

    private fun readPackageDeclaration(file: File): String {
        file.useLines { lines ->
            lines.forEach {
                val trimmed = it.trim()
                if (trimmed.startsWith("package ")) {
                    return trimmed.removePrefix("package ").removeSuffix(";").trim()
                }
            }
        }
        throw IllegalArgumentException("File ${file.path} doesn't contain a package declaration")
    }

    private fun isPackageAllowed(pkg: String): Boolean {
        if (allowedPackages.isEmpty()) return true
        return allowedPackages.any { pkg == it || pkg.startsWith("$it.") }
    }

    private fun containsChangeLoggingAnnotations(file: File): Boolean {
        file.useLines { lines ->
            for (line in lines) {
                if (line.contains("@TrackedType") || line.contains("@TrackedField")) {
                    return true
                }
            }
        }
        return false
    }
}
