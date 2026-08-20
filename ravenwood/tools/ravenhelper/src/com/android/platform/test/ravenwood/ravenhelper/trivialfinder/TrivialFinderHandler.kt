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

/**
 * Main command handler for "ravenhelper trivial-finder".
 *
 * Orchestrates module/JAR resolution, bytecode dependency inspection, tier classification,
 * reporting, and generation of Ravenwood policy file snippets.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.GeneralUserErrorException
import com.android.hoststubgen.HostStubGenErrors
import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.asm.zipEntryNameToClassName
import com.android.hoststubgen.log
import com.android.hoststubgen.utils.ConcurrentZipProcessor
import com.android.platform.test.ravenwood.ravenhelper.SubcommandHandler
import com.google.gson.GsonBuilder
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class TrivialFinderHandler : SubcommandHandler {

    override fun handle(args: List<String>, errors: HostStubGenErrors) {
        val options = TrivialFinderOptions().apply { parseArgs(args) }
        log.i("Running trivial-finder with options: $options")

        val inputJars = mutableListOf<String>()

        // 1. Resolve Soong modules if specified
        if (options.soongModules.isNotEmpty()) {
            val depsJsonFile = SoongDepsResolver.findDefaultDepsJson(options.soongDepsJson.get)
            log.i("Using Soong dependency file: ${depsJsonFile.path}")
            val resolver = SoongDepsResolver(depsJsonFile)
            val resolvedJars = resolver.resolveModuleJars(options.soongModules)
            log.i("Resolved Soong modules ${options.soongModules} to ${resolvedJars.size} JAR(s):")
            resolvedJars.forEach { jar ->
                log.i("  - ${jar.path}")
                inputJars.add(jar.path)
            }
        }

        // 2. Add direct input JARs
        inputJars.addAll(options.inJars)

        if (inputJars.isEmpty()) {
            throw GeneralUserErrorException("No input JAR files found to analyze.")
        }

        // Validate input paths
        for (jarPath in inputJars) {
            val lower = jarPath.lowercase()
            if (lower.contains("/turbine/") || lower.contains("/turbine-combined/") || lower.contains("-headers/")) {
                throw GeneralUserErrorException(
                    "Input JAR '$jarPath' is a header/stub JAR (Turbine/headers output). " +
                            "ravenhelper trivial-finder requires a full implementation JAR with bytecode method bodies."
                )
            }
        }

        // 3. Load classes from JARs in parallel
        val zipProcessor = ConcurrentZipProcessor(inputJars, options.numShards.get)
        val allClasses = ClassNodes.loadClassStructures(zipProcessor, checkDuplicates = false)

        val analyses = ConcurrentLinkedQueue<ClassAnalysisResult>()
        val concreteClassesCount = AtomicInteger(0)
        val emptyMethodClassesCount = AtomicInteger(0)

        zipProcessor.parallelForEach { entry ->
            val className = zipEntryNameToClassName(entry.name) ?: return@parallelForEach
            val dotName = className.replace('/', '.')

            if (!isPackageAllowed(dotName, options.includePackages, options.excludePackages)) {
                return@parallelForEach
            }

            val cr = ClassReader(entry.data)
            val fullClassNode = ClassNode()
            cr.accept(fullClassNode, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)

            if ((fullClassNode.access and (Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT)) == 0) {
                val concreteMethods = fullClassNode.methods?.filter {
                    (it.access and (Opcodes.ACC_ABSTRACT or Opcodes.ACC_NATIVE)) == 0
                } ?: emptyList()
                if (concreteMethods.isNotEmpty()) {
                    concreteClassesCount.incrementAndGet()
                    val allEmpty = concreteMethods.all {
                        it.instructions == null || it.instructions.size() == 0
                    }
                    if (allEmpty) {
                        emptyMethodClassesCount.incrementAndGet()
                    }
                }
            }

            analyses.add(ClassDependencyAnalyzer.analyze(fullClassNode, allClasses))
        }

        if (concreteClassesCount.get() > 0 && emptyMethodClassesCount.get() == concreteClassesCount.get()) {
            throw GeneralUserErrorException(
                "Input JAR(s) appear to be header/stub JARs (Turbine output without bytecode instructions). " +
                        "ravenhelper trivial-finder requires full implementation JARs (e.g. combined/framework.jar, classes.jar)."
            )
        }

        log.i("Analyzed ${analyses.size} class(es) across ${inputJars.size} JAR(s).")

        // 4. Run classification
        val csvFile = if (options.supportedApisCsv.isSet) {
            File(options.supportedApisCsv.get)
        } else {
            findDefaultStatsCsvFile().also { file ->
                if (file != null) {
                    log.i("Using default Ravenwood stats CSV file: ${file.path}")
                }
            }
        }

        val classifier = TrivialFinderClassifier(
            supportedApisCsvFile = csvFile,
        )
        val classifications = classifier.classify(analyses)

        // 5. Filter by maxTier (exclude UNSUPPORTED, annotations, and non-android packages)
        val filtered = classifications.filter {
            it.tier.level in 0..options.maxTier.get &&
                !it.isAnnotation &&
                isTargetPackage(it.dotName, options.includePackages)
        }

        // 6. Generate reports & policy snippet
        val reportText = formatReport(classifications, filtered, options.outFormat.get, inputJars)

        options.outFile.ifSet { outPath ->
            val f = File(outPath)
            f.parentFile?.mkdirs()
            f.writeText(reportText)
            log.i("Wrote report to ${f.path}")
        } ?: run {
            println(reportText)
        }

        options.generatePolicyFile.ifSet { policyPath ->
            generatePolicySnippet(filtered, File(policyPath), inputJars)
        }
    }

    private fun findDefaultStatsCsvFile(): File? {
        val top = System.getenv("ANDROID_BUILD_TOP") ?: "."
        val defaultCandidates = listOf(
            File(top, "out/soong/.intermediates/frameworks/base/ravenwood/framework-minus-apex.ravenwood-stats/android_common/gen/hoststubgen_framework-minus-apex_apis.csv"),
            File("out/soong/.intermediates/frameworks/base/ravenwood/framework-minus-apex.ravenwood-stats/android_common/gen/hoststubgen_framework-minus-apex_apis.csv"),
        )
        return defaultCandidates.firstOrNull { it.exists() }
    }

    private fun isTargetPackage(
        dotName: String,
        includePackages: List<String>,
    ): Boolean {
        if (includePackages.isNotEmpty()) {
            return includePackages.any { dotName.startsWith(it) }
        }
        return dotName.startsWith("android.") || dotName.startsWith("com.android.")
    }

    private fun isPackageAllowed(
        dotName: String,
        includePackages: List<String>,
        excludePackages: List<String>,
    ): Boolean {
        if (excludePackages.any { dotName.startsWith(it) }) {
            return false
        }
        if (includePackages.isNotEmpty() && !includePackages.any { dotName.startsWith(it) }) {
            return false
        }
        return true
    }

    private fun formatReport(
        all: List<ClassClassification>,
        filtered: List<ClassClassification>,
        format: String,
        inputJars: List<String>,
    ): String {
        return when (format) {
            "list" -> {
                val newCandidates = filtered.filter { !it.isAlreadyKept }
                    .sortedWith(compareBy({ it.tier.level }, { it.dotName }))
                val sb = StringBuilder()
                var prevClass: ClassClassification? = null
                for (c in newCandidates) {
                    val currPkg = c.dotName.substringBeforeLast('.', "")
                    val prevPkg = prevClass?.dotName?.substringBeforeLast('.', "")
                    if (prevClass == null || prevClass.tier != c.tier || prevPkg != currPkg) {
                        if (prevClass != null) {
                            sb.appendLine()
                        }
                        sb.appendLine("# Package $currPkg")
                    } else if (isNestedToOutermostTransition(prevClass.dotName, c.dotName)) {
                        sb.appendLine()
                    }
                    val prefix = if (c.isAnonymousOrSynthetic) "# " else ""
                    sb.appendLine("$prefix${c.dotName}")
                    prevClass = c
                }
                sb.toString().trimEnd()
            }
            "policy" -> buildPolicySnippetString(filtered, inputJars)
            "csv" -> buildCsvString(all)
            "json" -> buildJsonString(filtered)
            else -> buildSummaryString(all, filtered)
        }
    }

    private fun buildSummaryString(
        all: List<ClassClassification>,
        filtered: List<ClassClassification>,
    ): String {
        val sb = StringBuilder()
        val total = all.size
        val alreadyKeptCount = all.count { it.isAlreadyKept }

        sb.appendLine("=======================================================")
        sb.appendLine("Ravenwood Trivial Class Finder Report")
        sb.appendLine("=======================================================")
        sb.appendLine("Total classes analyzed: $total")
        sb.appendLine("Already supported / kept: $alreadyKeptCount")
        sb.appendLine()

        val byTier = all.groupBy { it.tier }
        for (tier in CandidateTier.values()) {
            val list = byTier[tier] ?: emptyList()
            val newCandidates = list.count { !it.isAlreadyKept }
            sb.appendLine("${tier.title}: ${list.size} classes ($newCandidates new candidates)")
        }

        sb.appendLine()
        sb.appendLine("-------------------------------------------------------")
        sb.appendLine("Top Eligible Candidates (up to Tier ${filtered.map { it.tier.level }.maxOrNull() ?: 0}):")
        sb.appendLine("-------------------------------------------------------")

        val newCandidates = filtered.filter { !it.isAlreadyKept }
            .sortedWith(compareBy({ it.tier.level }, { it.dotName }))
        if (newCandidates.isEmpty()) {
            sb.appendLine("(No new candidate classes found)")
        } else {
            val topList = newCandidates.take(50)
            var prevClass: ClassClassification? = null
            topList.forEach { c ->
                val currPkg = c.dotName.substringBeforeLast('.', "")
                val prevPkg = prevClass?.dotName?.substringBeforeLast('.', "")
                if (prevClass == null || prevClass.tier != c.tier || prevPkg != currPkg) {
                    if (prevClass != null) {
                        sb.appendLine()
                    }
                    sb.appendLine("  # Package $currPkg")
                } else if (isNestedToOutermostTransition(prevClass.dotName, c.dotName)) {
                    sb.appendLine()
                }
                val prefix = if (c.isAnonymousOrSynthetic) "# " else ""
                val suffix = formatCandidateSuffix(c)
                sb.appendLine("  $prefix[Tier ${c.tier.level}] ${c.dotName}$suffix")
                prevClass = c
            }
            if (newCandidates.size > 50) {
                sb.appendLine()
                sb.appendLine("  ... and ${newCandidates.size - 50} more. Use --out-format list/policy to see all.")
            }
        }

        return sb.toString()
    }

    private fun formatCandidateSuffix(c: ClassClassification): String {
        val sb = StringBuilder()
        if (c.isException) {
            sb.append(" - exception")
        }
        if (c.isTopLevelUnsupported) {
            sb.append(" [top level class unsupported]")
        }
        if (c.isAnonymousOrSynthetic) {
            sb.append(" [anonymous/synthetic]")
        }
        return sb.toString()
    }

    private fun buildHeaderLine(inputJars: List<String>): String {
        val jarNames = if (inputJars.isEmpty()) {
            "(unknown jar)"
        } else {
            inputJars.joinToString(", ") { File(it).name }
        }
        val timestamp = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        )
        return "# Generated by ravenhelper trivial-finder from $jarNames at $timestamp"
    }

    private fun isNestedToOutermostTransition(prevDotName: String, currDotName: String): Boolean {
        val prevIsNested = prevDotName.substringAfterLast('.').contains('$')
        val currIsNested = currDotName.substringAfterLast('.').contains('$')
        return prevIsNested && !currIsNested
    }

    private fun buildPolicySnippetString(candidates: List<ClassClassification>, inputJars: List<String>): String {
        val sb = StringBuilder()
        sb.appendLine(buildHeaderLine(inputJars))
        val newCandidates = candidates.filter { !it.isAlreadyKept }
            .sortedWith(compareBy({ it.tier.level }, { it.dotName }))
        sb.appendLine("# Total candidate classes: ${newCandidates.size}")
        sb.appendLine()
        var prevClass: ClassClassification? = null
        for (c in newCandidates) {
            val currPkg = c.dotName.substringBeforeLast('.', "")
            val prevPkg = prevClass?.dotName?.substringBeforeLast('.', "")
            if (prevClass == null || prevClass.tier != c.tier || prevPkg != currPkg) {
                if (prevClass != null) {
                    sb.appendLine()
                }
                sb.appendLine("# Package $currPkg")
            } else if (isNestedToOutermostTransition(prevClass.dotName, c.dotName)) {
                sb.appendLine()
            }
            val prefix = if (c.isAnonymousOrSynthetic) "# " else ""
            val suffix = formatCandidateSuffix(c)
            sb.appendLine("${prefix}class ${c.dotName} keepclass # Tier ${c.tier.level}$suffix")
            prevClass = c
        }
        return sb.toString()
    }

    private fun buildCsvString(all: List<ClassClassification>): String {
        val sb = StringBuilder()
        sb.appendLine("DotName,InternalName,Tier,TierLevel,AlreadyKept,HasNative,HasUnsafeClinit,IsException,IsTopLevelUnsupported,IsAnonymousOrSynthetic,UnsupportedDependencies")
        for (c in all) {
            val depsStr = c.unsupportedDependencies.joinToString(";")
            sb.appendLine("${c.dotName},${c.internalName},${c.tier.name},${c.tier.level},${c.isAlreadyKept},${c.hasNativeMethods},${c.hasUnsafeClinit},${c.isException},${c.isTopLevelUnsupported},${c.isAnonymousOrSynthetic},\"$depsStr\"")
        }
        return sb.toString()
    }

    private fun buildJsonString(candidates: List<ClassClassification>): String {
        val gson = GsonBuilder().setPrettyPrinting().create()
        return gson.toJson(candidates)
    }

    private fun generatePolicySnippet(candidates: List<ClassClassification>, outputFile: File, inputJars: List<String>) {
        outputFile.parentFile?.mkdirs()
        outputFile.writeText(buildPolicySnippetString(candidates, inputJars))
        log.i("Generated policy snippet at ${outputFile.path}")
    }
}
