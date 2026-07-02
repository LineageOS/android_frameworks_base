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

import com.android.internal.protolog.common.LogLevel

class KotlinCompiledProtoLogCallBuilder(private val typeCheckerPrefix: String) :
    CompiledProtoLogCallBuilder {
    override fun buildReplacement(call: CompiledCall): String {
        val sb = StringBuilder()
        val assignments = StringBuilder()
        val newArgsList = mutableListOf<String>()

        val groupName = CodeUtils.resolveGroupName(call.groupExpression)
        val cacheEnabledField = "${groupName}_enabled"
        val methodName = getMethodName(call.level)

        call.args.forEachIndexed { idx, arg ->
            val varName = "protoLogParam$idx"
            val typeStr =
                when (arg.type) {
                    LogArgumentType.STRING -> "String"
                    LogArgumentType.LONG -> "Long"
                    LogArgumentType.DOUBLE -> "Double"
                    LogArgumentType.BOOLEAN -> "Boolean"
                }
            val argExpr = arg.expression
            val rhs =
                when (arg.type) {
                    LogArgumentType.STRING -> "java.lang.String.valueOf($argExpr)"
                    LogArgumentType.LONG -> "${typeCheckerPrefix}_toLong($argExpr)"
                    LogArgumentType.DOUBLE -> "${typeCheckerPrefix}_toDouble($argExpr)"
                    LogArgumentType.BOOLEAN -> "${typeCheckerPrefix}_toBoolean($argExpr)"
                }
            assignments.append("val $varName: $typeStr = $rhs; ")
            newArgsList.add(varName)
        }

        sb.append("if (${call.implClass}.Cache.$cacheEnabledField[")
        sb.append("com.android.internal.protolog.common.LogLevel.${call.level.name}.ordinal]) { ")
        sb.append(assignments)
        sb.append("${call.implClass}.$methodName(")
        if (call.throwableExpression != null) {
            sb.append("${call.throwableExpression}, ")
        }
        sb.append("${call.groupExpression}, ${call.messageHash}L, ${call.paramMask}L")
        if (newArgsList.isNotEmpty()) {
            sb.append(", ${newArgsList.joinToString(", ")}")
        }
        sb.append(") }")
        return sb.toString()
    }

    private fun getMethodName(level: LogLevel): String {
        return when (level) {
            LogLevel.VERBOSE -> "v"
            LogLevel.DEBUG -> "d"
            LogLevel.INFO -> "i"
            LogLevel.WARN -> "w"
            LogLevel.ERROR -> "e"
            LogLevel.WTF -> "wtf"
        }
    }

    override fun buildHelperCode(): String {
        return """
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Int): Long = n.toLong()
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Long): Long = n
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Short): Long = n.toLong()
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Byte): Long = n.toLong()
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Char): Long = n.toLong()

            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Int?): Long = n?.toLong() ?: 0L
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Long?): Long = n ?: 0L
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Short?): Long = n?.toLong() ?: 0L
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Byte?): Long = n?.toLong() ?: 0L
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toLong(n: Char?): Long = n?.toLong() ?: 0L

            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toDouble(n: Float): Double = n.toDouble()
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toDouble(n: Double): Double = n

            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toDouble(n: Float?): Double = n?.toDouble() ?: 0.0
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toDouble(n: Double?): Double = n ?: 0.0

            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toBoolean(n: Boolean): Boolean = n
            @Suppress("NOTHING_TO_INLINE", "UNUSED")
            private inline fun ${typeCheckerPrefix}_toBoolean(n: Boolean?): Boolean = n ?: false
        """
            .trimIndent()
    }
}
