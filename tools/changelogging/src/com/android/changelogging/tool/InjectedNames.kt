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

object InjectedNames {
    const val WRITER_CLASS_FQN = "android.tracing.changelogging.ChangeLoggingWriter"
    const val WRITER_VARIABLE = "\$ChangeLog_writer"
    const val BITSET_VARIABLE = "\$ChangeLog_bitset"
    const val LOOP_VARIABLE = "\$ChangeLog_i"

    const val ENTRYPOINT_LOG_CHANGES_METHOD = "changeLoggingLogChanges"
    const val ENTRYPOINT_LOG_ALL_METHOD = "changeLoggingLogAll"
    const val ENTRYPOINT_IS_DIRTY_METHOD = "changeLoggingIsDirty"

    const val ANNOTATION_GENERATED = "@android.tracing.changelogging.Generated"
    const val ANNOTATION_HIDE = "@android.annotation.Hide"

    fun setDirtyMethod(classFqn: String) = "\$ChangeLog_${flatFqn(classFqn)}_setDirty"

    fun isDirtyMethod(classFqn: String) = "\$ChangeLog_${flatFqn(classFqn)}_isDirty"

    fun logChangesMethod(classFqn: String) = "\$ChangeLog_${flatFqn(classFqn)}_logChanges"

    fun logAllMethod(classFqn: String) = "\$ChangeLog_${flatFqn(classFqn)}_logAll"

    fun scopeVariable(counter: Int) = "\$ChangeLog_scope_$counter"

    fun backupVariable(counter: Int) = "\$ChangeLog_oldValue_$counter"

    fun returnVariable(counter: Int) = "\$ChangeLog_returnValue_$counter"

    fun conditionVariable(counter: Int) = "\$ChangeLog_condition_$counter"

    fun companionClassFqn(nonInstrumentableClassFqn: String): String {
        // Minimal viable implementation. For companion classes we currently don't need to support
        // special cases like generic types, inner classes, etc.
        val packageName = nonInstrumentableClassFqn.substringBeforeLast(".")
        val nonInstrumentableClassName = nonInstrumentableClassFqn.substringAfterLast(".")
        val companionClassName = nonInstrumentableClassName + "_ChangeLogCompanion"
        return "$packageName.$companionClassName"
    }

    fun companionClassIsDirtyMethod(nonInstrumentableClassFqn: String) =
        "${companionClassFqn(nonInstrumentableClassFqn)}.isDirty"

    fun companionClassSetDirtyMethod(nonInstrumentableClassFqn: String) =
        "${companionClassFqn(nonInstrumentableClassFqn)}.setDirty"

    private fun flatFqn(fqn: String) = fqn.substringBefore('<').replace('.', '$')
}
