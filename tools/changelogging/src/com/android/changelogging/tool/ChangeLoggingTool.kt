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

import com.android.tools.lint.UastEnvironment
import java.io.File
import kotlin.system.exitProcess

object ChangeLoggingTool {
    @JvmStatic
    fun main(args: Array<String>) {
        val cli = Cli()
        try {
            run(args)
        } catch (e: InvalidCliArgsException) {
            System.err.println(e.message)
            cli.printUsage()
            exitProcess(1)
        } catch (e: Exception) {
            e.printStackTrace()
            exitProcess(1)
        }
    }

    fun run(args: Array<String>) {
        val cliArgs = Cli().parseArgs(args)

        var uastEnv: UastEnvironment? = null
        try {
            InputFilesReader(cliArgs.inputFiles).use { reader ->
                SrcJarWriter(cliArgs.outputSrcJar).use { writer ->
                    if (cliArgs.noop) {
                        runNoopPipeline(reader, writer)
                    } else {
                        val filesOnDisk = reader.files.map { it.fileOnDisk }
                        val javaHome = System.getenv("JAVA_HOME")?.let { File(it) }
                        uastEnv =
                            PsiUtils.createEnvironment(
                                filesOnDisk,
                                cliArgs.classpathFiles,
                                javaHome,
                            )
                        runPipeline(
                            reader,
                            writer,
                            requireNotNull(uastEnv),
                            cliArgs.packages,
                            cliArgs.emitCompanionClasses,
                        )
                    }
                }
            }
        } finally {
            uastEnv?.dispose()
        }
    }

    private fun runNoopPipeline(reader: InputFilesReader, writer: SrcJarWriter) {
        reader.files.forEach { file -> writer.write(file.path.path, file.fileOnDisk.readBytes()) }
    }

    private fun runPipeline(
        reader: InputFilesReader,
        writer: SrcJarWriter,
        uastEnv: UastEnvironment,
        allowedPackages: List<String> = emptyList(),
        emitCompanionClasses: Boolean = false,
    ) {
        val allowList = PackageAllowList(allowedPackages)
        val (filesToInstrument, passthroughFiles) =
            reader.files.partition { allowList.check(it.fileOnDisk) }

        // Find tracked fields/types
        val internalFinder = InternalRawTypeFinder()
        val externalFinder = ExternalRawTypeFinder(uastEnv.ideaProject)
        val internalTypes = mutableListOf<RawType>()
        filesToInstrument
            .asSequence()
            .map { javaFile -> PsiUtils.getPsiFile(uastEnv, javaFile.fileOnDisk) }
            .forEach { psiFile ->
                val types = internalFinder.find(psiFile)
                internalTypes.addAll(types)
            }
        val externalTypes = externalFinder.find(internalTypes)
        val allTypes = internalTypes + externalTypes

        // Build graph
        val graph = TrackedGraph(allTypes, Config.NON_INSTRUMENTABLE_TYPES)
        PolymorphismAnalyzer().analyze(graph)
        validateFieldProtos(graph)
        ImmutabilityAnalyzer().analyze(graph)
        DirtyBitAssigner().assign(graph)

        // Process Java files to instrument: inject declarations, instrument tracked field mutations
        val declarationsInjector = DeclarationsInjector(graph)
        val mutationInstrumentor = MutationInstrumentor(graph)
        val companionClassGenerator = CompanionClassGenerator(graph)
        filesToInstrument.forEach { javaFile ->
            val psiFile = PsiUtils.getPsiFile(uastEnv, javaFile.fileOnDisk)

            // Process instrumentable types: inject declarations, instrument tracked field
            // mutations
            val codeChanges =
                declarationsInjector.inject(psiFile) + mutationInstrumentor.instrument(psiFile)
            val originalCode = javaFile.fileOnDisk.readText()
            val transformedCode = CodeTransformer().transform(originalCode, codeChanges)
            writer.write(javaFile.path, transformedCode)
        }

        if (emitCompanionClasses) {
            companionClassGenerator.generate().forEach { newFile ->
                writer.write(newFile.path, newFile.content)
            }
        }

        // Process passthrough files: leave them as they are
        passthroughFiles.forEach { file ->
            writer.write(file.path.path, file.fileOnDisk.readBytes())
        }
    }

    private fun validateFieldProtos(graph: TrackedGraph) {
        graph.types.forEach { type ->
            type.fields.forEach { field ->
                require(
                    field.proto.path.isNotEmpty() ||
                        field.proto is TrackedGraph.Proto.Inlined ||
                        field.isPolymorphic
                ) {
                    "Invalid field ${field.toUserFacingString()}: field must specify a proto path, or be inlined, or be polymorphic."
                }
            }
        }
    }
}
