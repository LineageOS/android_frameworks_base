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

class CodeTransformer {
    fun transform(originalCode: String, changes: List<CodeChange>): String {
        val sb = StringBuilder(originalCode)
        val sortedChanges = changes.sortedBy { it.startOffset }

        // Check there are no overlaps
        for (i in 0 until sortedChanges.size - 1) {
            require(sortedChanges[i].endOffset <= sortedChanges[i + 1].startOffset) {
                "Unexpected overlapping changes: ${sortedChanges[i]} and ${sortedChanges[i + 1]}"
            }
        }

        // Apply changes in reverse order to avoid invalidating remaining offsets
        for (change in sortedChanges.reversed()) {
            val originalText = originalCode.substring(change.startOffset, change.endOffset)
            val newlineCount = originalText.count { it == '\n' }
            val newText =
                change.newText.replace('\n', ' ').replace('\r', ' ') + "\n".repeat(newlineCount)
            sb.replace(change.startOffset, change.endOffset, newText)
        }

        return sb.toString()
    }
}
