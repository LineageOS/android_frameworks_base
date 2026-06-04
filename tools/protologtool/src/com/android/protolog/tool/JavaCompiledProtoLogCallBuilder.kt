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

class JavaCompiledProtoLogCallBuilder : CompiledProtoLogCallBuilder {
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
                    LogArgumentType.LONG -> "long"
                    LogArgumentType.DOUBLE -> "double"
                    LogArgumentType.BOOLEAN -> "boolean"
                }
            val argExpr = arg.expression
            val rhs =
                when (arg.type) {
                    LogArgumentType.STRING -> "String.valueOf($argExpr)"
                    LogArgumentType.LONG -> argExpr
                    LogArgumentType.DOUBLE -> argExpr
                    LogArgumentType.BOOLEAN -> argExpr
                }
            assignments.append("$typeStr $varName = $rhs; ")
            newArgsList.add(varName)
        }

        sb.append("if (${call.implClass}.Cache.$cacheEnabledField[")
        sb.append("com.android.internal.protolog.common.LogLevel.${call.level.name}.ordinal()")
        sb.append("]) { ")
        sb.append(assignments)
        val argsArrayString =
            if (newArgsList.isEmpty()) {
                "(Object[]) null"
            } else {
                "new Object[] { ${newArgsList.joinToString(", ")} }"
            }
        sb.append("${call.implClass}.$methodName(")
        if (call.throwableExpression != null) {
            sb.append("${call.throwableExpression}, ")
        }
        sb.append("${call.groupExpression}, ${call.messageHash}L, ")
        sb.append("${call.paramMask}L, $argsArrayString); }")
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
        return ""
    }
}
