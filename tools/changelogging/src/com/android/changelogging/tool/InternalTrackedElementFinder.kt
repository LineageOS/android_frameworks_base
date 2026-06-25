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

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiFile
import com.intellij.psi.SyntaxTraverser

class InternalTrackedElementFinder : AbstractTrackedElementFinder() {
    fun find(psiFile: PsiFile): Pair<List<TrackedField>, List<TrackedType>> {
        val trackedTypes = mutableListOf<TrackedType>()
        val trackedFields = mutableListOf<TrackedField>()

        SyntaxTraverser.psiTraverser(psiFile).filter(PsiClass::class.java).forEach { clazz ->
            val fieldsAndType = parseClass(clazz) ?: return@forEach
            trackedFields.addAll(fieldsAndType.first)
            trackedTypes.add(fieldsAndType.second)
        }

        return Pair(trackedFields, trackedTypes)
    }
}
