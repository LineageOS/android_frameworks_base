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

package com.android.wm.shell.bubbles.logging

import android.content.Context
import androidx.core.util.Consumer
import com.android.wm.shell.shared.bubbles.logging.BubbleLog
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.io.PrintWriter
import java.nio.file.Files
import java.time.LocalDateTime

/**
 * Dumps bubbles state to a file before an exception is thrown.
 *
 * The contents of the dump file will be added later when taking a bug report, which would reflect
 * the state of bubbles before the crash happened.
 *
 * This class does IO operations on the main thread but is only enabled on dev builds for the dev
 * team.
 */
class PreCrashDumpLogger(private val context: Context) {

    private val fileName = "pre_crash_dump.txt"

    fun dump(write: Consumer<PrintWriter>) {
        val file = getOrCreateFile() ?: return
        try {
            FileWriter(file).use { fw ->
                PrintWriter(fw).use { pw ->
                    val timestamp = LocalDateTime.now()
                    pw.println("=========== Bubbles pre-crash dump Start ($timestamp) ===========")
                    write.accept(pw)
                    pw.println("=========== Bubbles pre-crash dump End ===========")
                    pw.flush()
                }
            }
        } catch (e: IOException) {
            BubbleLog.w("PreCrashDumpLogger failed while dumping to file %s", e.message ?: "")
        }
    }

    fun readDumpFileContent(): String? {
        val file = File(context.filesDir, fileName)
        if (!file.exists()) return null
        return try {
            String(Files.readAllBytes(file.toPath()))
        } catch (e: IOException) {
            BubbleLog.w("PreCrashDumpLogger failed while reading dump file %s", e.message ?: "")
            null
        }
    }

    private fun getOrCreateFile(): File? {
        val file = File(context.filesDir, fileName)
        if (file.exists()) return file

        try {
            if (file.createNewFile()) {
                return file
            } else {
                BubbleLog.w("PreCrashDumpLogger could not create dump file")
            }
        } catch (e: IOException) {
            BubbleLog.w("PreCrashDumpLogger failed to create dump file %s", e.message ?: "")
        }
        return null
    }
}
