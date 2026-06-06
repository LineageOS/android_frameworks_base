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

package com.android.protolog.tool

import com.intellij.psi.PsiElement

data class ParsedProtoLogCall(
    val callElement: PsiElement,
    val arguments: List<PsiElement>,
    val targetElement: PsiElement,
    val isValid: Boolean = true,
    val errorMessage: String? = null,
)

data class ProtoLogImportState(
    var hasProtoLogImport: Boolean = false,
    val staticallyImportedMethods: MutableSet<String> = mutableSetOf(),
    var kotlinClassAlias: String? = null,
)

interface ProtoLogCallParser {
    fun parseLogCall(element: PsiElement, importState: ProtoLogImportState): ParsedProtoLogCall?

    companion object {
        val TARGET_METHODS = setOf("v", "d", "i", "w", "e", "wtf")
    }
}
