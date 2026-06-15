/*
 * Copyright (C) 2019 The Android Open Source Project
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

import com.android.internal.protolog.common.InvalidFormatStringException
import com.android.internal.protolog.common.LogDataType
import com.android.internal.protolog.common.LogLevel
import com.android.protolog.tool.CodeUtils.getSanitizedFileName
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiImportStatement
import com.intellij.psi.PsiImportStaticStatement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiRecursiveElementVisitor
import kotlin.math.max
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile

class SourceTransformer(
    private val generatedProtoLogImplClass: String,
    private val injector: ProtoLogTool.Injector,
) {

    data class Edit(val startOffset: Int, val endOffset: Int, val replacement: String)

    fun processFile(
        psiFile: PsiElement,
        fileContent: String,
        filePath: String,
    ): Pair<String, List<ProtoLogTool.LogCall>> {

        val edits = mutableListOf<Edit>()
        val logCalls = mutableListOf<ProtoLogTool.LogCall>()

        val lineStarts = computeLineStarts(fileContent)
        val processedNodes = mutableSetOf<PsiElement>()

        val importState = getImportState(psiFile)

        val isKotlin = filePath.endsWith(".kt")
        val sanitizedName = getSanitizedFileName(filePath)
        val typeCheckerPrefix = "ProtoLogTypeChecker_$sanitizedName"
        val callParser = if (isKotlin) KotlinProtoLogCallParser() else JavaProtoLogCallParser()
        val stringResolver =
            if (isKotlin) KotlinStaticStringResolver() else JavaStaticStringResolver()
        val callBuilder =
            if (isKotlin) KotlinCompiledProtoLogCallBuilder(typeCheckerPrefix)
            else JavaCompiledProtoLogCallBuilder()

        psiFile.accept(
            object : PsiRecursiveElementVisitor() {
                override fun visitElement(element: PsiElement) {
                    super.visitElement(element)

                    if (element is PsiMethodCallExpression || element is KtCallExpression) {
                        val parsedCall = callParser.parseLogCall(element, importState)
                        if (parsedCall != null && processedNodes.add(element)) {
                            val methodName =
                                when (element) {
                                    is PsiMethodCallExpression ->
                                        element.methodExpression.referenceName
                                    is KtCallExpression -> element.calleeExpression?.text
                                    else -> null
                                } ?: return

                            val result =
                                try {
                                    handleLogCall(
                                        parsedCall = parsedCall,
                                        methodName = methodName,
                                        fileContent = fileContent,
                                        filePath = filePath,
                                        lineStarts = lineStarts,
                                        stringResolver = stringResolver,
                                        callBuilder = callBuilder,
                                        psiFile = psiFile,
                                    )
                                } catch (e: InvalidProtoLogCallException) {
                                    injector.reportProcessingError(e)
                                    null
                                }
                            if (result != null) {
                                edits.add(result.first)
                                result.second?.let { logCalls.add(it) }
                            }
                        }
                    }
                }
            }
        )

        val typeCheckerCode = callBuilder.buildHelperCode()

        if (edits.isEmpty()) {
            return Pair(fileContent, logCalls)
        }

        val editedContent = applyEdits(fileContent, edits)
        val finalContent =
            if (typeCheckerCode.isNotEmpty()) {
                editedContent + "\n" + typeCheckerCode
            } else {
                editedContent
            }
        return Pair(finalContent, logCalls)
    }

    private fun getImportState(psiFile: PsiElement): ProtoLogImportState {
        val state = ProtoLogImportState()

        if (psiFile is PsiJavaFile) {
            psiFile.importList?.allImportStatements?.forEach { stmt ->
                if (stmt is PsiImportStatement) {
                    if (
                        stmt.qualifiedName == "com.android.internal.protolog.ProtoLog" ||
                            (stmt.isOnDemand &&
                                stmt.qualifiedName == "com.android.internal.protolog")
                    ) {
                        state.hasProtoLogImport = true
                    }
                } else if (stmt is PsiImportStaticStatement) {
                    val qName = stmt.importReference?.qualifiedName ?: ""
                    if (
                        qName == "com.android.internal.protolog.ProtoLog" ||
                            qName.startsWith("com.android.internal.protolog.ProtoLog.")
                    ) {
                        if (stmt.isOnDemand) {
                            state.staticallyImportedMethods.addAll(
                                ProtoLogCallParser.TARGET_METHODS
                            )
                        } else {
                            stmt.referenceName?.let { state.staticallyImportedMethods.add(it) }
                        }
                    }
                }
            }
        } else if (psiFile is KtFile) {
            psiFile.importDirectives.forEach { directive ->
                val fqName =
                    directive.importedFqName?.asString()?.replace(".Companion", "")
                        ?: return@forEach

                if (
                    fqName == "com.android.internal.protolog.ProtoLog" ||
                        (directive.isAllUnder && fqName == "com.android.internal.protolog")
                ) {
                    state.hasProtoLogImport = true
                    val aliasName = directive.importedName?.asString()
                    if (aliasName != null && aliasName != "ProtoLog") {
                        state.kotlinClassAlias = aliasName
                    }
                    if (
                        directive.isAllUnder && fqName == "com.android.internal.protolog.ProtoLog"
                    ) {
                        state.staticallyImportedMethods.addAll(ProtoLogCallParser.TARGET_METHODS)
                    }
                } else if (fqName.startsWith("com.android.internal.protolog.ProtoLog.")) {
                    if (directive.isAllUnder) {
                        state.staticallyImportedMethods.addAll(ProtoLogCallParser.TARGET_METHODS)
                    } else {
                        directive.importedName?.asString()?.let {
                            state.staticallyImportedMethods.add(it)
                        }
                    }
                }
            }
        }
        return state
    }

    private fun parseArgTypes(formatString: String, parsingContext: ParsingContext): List<Int>? {
        return try {
            LogDataType.parseFormatString(formatString)
        } catch (e: InvalidFormatStringException) {
            injector.reportProcessingError(
                CodeProcessingException(e.message ?: "Invalid format string", parsingContext, e)
            )
            null
        }
    }

    private fun validateArgsCount(
        expectedSize: Int,
        actualSize: Int,
        callText: String,
        parsingContext: ParsingContext,
    ) {
        if (expectedSize != actualSize) {
            throw InvalidProtoLogCallException(
                "Number of arguments ($actualSize) does not match format specifiers " +
                    "($expectedSize) in: $callText",
                parsingContext,
            )
        }
    }

    private fun buildCompiledCall(
        throwableExpr: String?,
        level: LogLevel,
        groupSource: String,
        messageHash: Long,
        paramMask: Long,
        argTypes: List<Int>,
        varArgs: List<PsiElement>,
    ): CompiledCall {
        return CompiledCall(
            implClass = generatedProtoLogImplClass,
            throwableExpression = throwableExpr,
            level = level,
            groupExpression = groupSource,
            messageHash = messageHash,
            paramMask = paramMask,
            args =
                argTypes.mapIndexed { idx, typeInt ->
                    val typeEnum =
                        when (typeInt) {
                            LogDataType.STRING -> LogArgumentType.STRING
                            LogDataType.LONG -> LogArgumentType.LONG
                            LogDataType.DOUBLE -> LogArgumentType.DOUBLE
                            LogDataType.BOOLEAN -> LogArgumentType.BOOLEAN
                            else -> throw IllegalStateException("Unknown type: $typeInt")
                        }
                    Argument(typeEnum, varArgs[idx].text)
                },
        )
    }

    private fun buildEdit(
        targetElement: PsiElement,
        replacementString: String,
        fileContent: String,
    ): Edit {
        val textRange = targetElement.textRange
        val originalText = fileContent.substring(textRange.startOffset, textRange.endOffset)
        val originalLinesCount = originalText.count { it == '\n' } + 1
        val padding = "\n".repeat(max(0, originalLinesCount - 1))
        return Edit(textRange.startOffset, textRange.endOffset, replacementString + padding)
    }

    private fun handleLogCall(
        parsedCall: ParsedProtoLogCall,
        methodName: String,
        fileContent: String,
        filePath: String,
        lineStarts: IntArray,
        stringResolver: StaticStringResolver,
        callBuilder: CompiledProtoLogCallBuilder,
        psiFile: PsiElement,
    ): Pair<Edit, ProtoLogTool.LogCall?>? {
        val documentManager = PsiDocumentManager.getInstance(psiFile.project)
        val document = documentManager.getDocument(psiFile.containingFile)
        val lineNum =
            if (document != null) {
                document.getLineNumber(parsedCall.callElement.textOffset) + 1
            } else {
                getLineNumber(parsedCall.callElement.textOffset, lineStarts)
            }

        val lineStart = document?.getLineStartOffset(lineNum - 1) ?: lineStarts[lineNum - 1]
        val lineEnd =
            document?.getLineEndOffset(lineNum - 1)
                ?: if (lineNum < lineStarts.size) {
                    lineStarts[lineNum] - 1
                } else {
                    fileContent.length
                }
        val lineText = fileContent.substring(lineStart, lineEnd)

        val prevLineText =
            if (lineNum > 1) {
                val prevLineStart =
                    document?.getLineStartOffset(lineNum - 2) ?: lineStarts[lineNum - 2]
                val prevLineEnd =
                    document?.getLineEndOffset(lineNum - 2) ?: (lineStarts[lineNum - 1] - 1)
                fileContent.substring(prevLineStart, prevLineEnd)
            } else ""

        if (shouldSkipTransform(lineText, prevLineText)) {
            return null
        }

        val args = parsedCall.arguments
        val callElement = parsedCall.callElement
        val parsingContext = ParsingContext(filePath, lineNum)

        if (!parsedCall.isValid) {
            throw InvalidProtoLogCallException(
                parsedCall.errorMessage ?: "Invalid ProtoLog call",
                parsingContext,
            )
        }

        if (args.size < 2) {
            throw InvalidProtoLogCallException(
                "ProtoLog call must have at least 2 arguments",
                parsingContext,
            )
        }

        // TODO: b/524201404 - Refactor Throwable argument detection
        val formatAndIndex = resolveFormatStringAndIndex(args, stringResolver, parsingContext)

        if (formatAndIndex == null) {
            val expectedFormatArgIndex = if (args.size >= 3) 2 else 1
            val argText =
                if (args.size > expectedFormatArgIndex) args[expectedFormatArgIndex].text
                else "missing"
            throw InvalidProtoLogCallException(
                "ProtoLog format string must be a compile-time constant. " +
                    "Expected at index $expectedFormatArgIndex, but found '$argText'. " +
                    "Ensure the message is a String literal.",
                parsingContext,
            )
        }

        val level = getLogLevel(methodName)
        val (formatString, formatIndex) = formatAndIndex
        val throwableExpr = if (formatIndex == 2) args[0].text else null
        val groupSource = if (formatIndex == 2) args[1].text else args[0].text
        val varArgs = if (formatIndex == 2) args.drop(3) else args.drop(2)

        val logCall =
            ProtoLogTool.LogCall(
                formatString,
                level,
                CodeUtils.resolveGroupName(groupSource),
                filePath,
                lineNum,
            )

        val argTypes = parseArgTypes(formatString, parsingContext) ?: return null

        validateArgsCount(argTypes.size, varArgs.size, callElement.text, parsingContext)

        val messageHash = logCall.hash
        val paramMask = LogDataType.logDataTypesToBitMask(argTypes)

        val callData =
            buildCompiledCall(
                throwableExpr,
                level,
                groupSource,
                messageHash,
                paramMask,
                argTypes,
                varArgs,
            )
        val replacementString = callBuilder.buildReplacement(callData)

        val edit = buildEdit(parsedCall.targetElement, replacementString, fileContent)

        return Pair(edit, logCall)
    }

    private fun getLogLevel(methodName: String): LogLevel {
        return when (methodName) {
            "v" -> LogLevel.VERBOSE
            "d" -> LogLevel.DEBUG
            "i" -> LogLevel.INFO
            "w" -> LogLevel.WARN
            "e" -> LogLevel.ERROR
            "wtf" -> LogLevel.WTF
            else -> throw IllegalStateException("Unknown log level method: $methodName")
        }
    }

    private fun shouldSkipTransform(lineText: String, prevLineText: String): Boolean {
        return lineText.contains("// protolog:skip-transform") ||
            lineText.contains("//protolog:skip-transform") ||
            prevLineText.contains("// protolog:skip-transform") ||
            prevLineText.contains("//protolog:skip-transform")
    }

    private fun applyEdits(fileContent: String, edits: List<Edit>): String {
        val sortedEdits = edits.sortedByDescending { it.startOffset }
        val sb = StringBuilder(fileContent)
        for (edit in sortedEdits) {
            sb.replace(edit.startOffset, edit.endOffset, edit.replacement)
        }
        return sb.toString()
    }

    private fun computeLineStarts(text: String): IntArray {
        val starts = mutableListOf(0)
        var pos = 0
        while (pos < text.length) {
            if (text[pos] == '\n') {
                starts.add(pos + 1)
            }
            pos++
        }
        return starts.toIntArray()
    }

    private fun getLineNumber(offset: Int, lineStarts: IntArray): Int {
        val idx = lineStarts.binarySearch(offset)
        return if (idx >= 0) idx + 1 else -idx - 1
    }

    private fun resolveFormatStringAndIndex(
        args: List<PsiElement>,
        stringResolver: StaticStringResolver,
        parsingContext: ParsingContext,
    ): Pair<String, Int>? {
        // Attempt Overload 1: ProtoLog.x(group, messageString, args...)
        try {
            val format = stringResolver.resolveValue(args[1], parsingContext)
            return Pair(format, 1)
        } catch (e: InvalidProtoLogCallException) {
            // args[1] is not a constant string. This is expected if it's Overload 2.
        }

        // Attempt Overload 2: ProtoLog.x(throwable, group, messageString, args...)
        if (args.size >= 3) {
            try {
                val format = stringResolver.resolveValue(args[2], parsingContext)
                return Pair(format, 2)
            } catch (e: InvalidProtoLogCallException) {
                // args[2] is not a constant string.
            }
        }
        return null
    }
}
