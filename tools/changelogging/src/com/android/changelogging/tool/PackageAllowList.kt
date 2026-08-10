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
    fun check(file: InputFilesReader.ExtractedFile): Boolean {
        if (!file.fileOnDisk.name.endsWith(".java")) return false

        val pkg = file.pkg
        if (isPackageAllowed(pkg)) return true

        require(!containsChangeLoggingAnnotations(file.fileOnDisk)) {
            "File ${file.fileOnDisk.path} contains changelogging annotations, but package $pkg is not in the allow list (CLI argument)."
        }
        return false
    }

    private fun isPackageAllowed(pkg: String): Boolean {
        if (allowedPackages.isEmpty()) return true
        return allowedPackages.any { pkg == it || pkg.startsWith("$it.") }
    }

    private fun containsChangeLoggingAnnotations(file: File): Boolean {
        file.useLines { lines ->
            for (line in lines) {
                if (line.contains(TYPE_ANNOTATION) || line.contains(FIELD_ANNOTATION)) {
                    return true
                }
            }
        }
        return false
    }

    companion object {
        private val FIELD_ANNOTATION = "@${Consts.FIELD_ANNOTATION_FQN.substringAfterLast(".")}"
        private val TYPE_ANNOTATION = "@${Consts.TYPE_ANNOTATION_FQN.substringAfterLast(".")}"
    }
}
